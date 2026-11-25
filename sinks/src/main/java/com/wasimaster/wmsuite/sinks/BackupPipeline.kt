package com.wasimaster.wmsuite.sinks

import com.wasimaster.wmkeyboard.core.settings.sink.AutoBackupNaming
import com.wasimaster.wmkeyboard.core.settings.sink.BackupSink
import com.wasimaster.wmkeyboard.core.settings.sink.BackupSinkException
import com.wasimaster.wmkeyboard.core.settings.sink.SinkEntry
import com.wasimaster.wmkeyboard.core.settings.sink.SinkError
import com.wasimaster.wmsuite.sinks.net.runCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * One backup to one destination, in the only order that is safe: check the
 * destination, write, read back what actually landed and compare it, and only
 * then delete old copies. A backup that fails any step leaves every older copy
 * where it was, because rotating first is how a bad run costs you the good ones.
 *
 * [prefix] and [extension] are the whole of what marks a file as ours. The
 * destination may be a folder the user keeps other things in, so rotation never
 * looks at a name that lacks both.
 */
public class BackupPipeline(
    private val prefix: String,
    private val extension: String,
    private val mimeType: String = "application/octet-stream",
) {
    init {
        // Sinks list only the names AutoBackupNaming knows, so without this a folder sink
        // listed none of these files and rotation never deleted one.
        AutoBackupNaming.registerFiles(prefix, extension)
    }

    /** What a successful run left behind. */
    public data class Outcome(val written: SinkEntry, val deleted: Int, val deleteFailures: Int)

    /**
     * Writes [payload] as `prefix + stamp + extension`, verifies it, and keeps
     * the newest [keep] copies. [verify] gets the bytes read back and may check
     * more than equality, such as that a vault file still parses; returning
     * false fails the run and the file it wrote is removed.
     */
    public suspend fun run(
        sink: BackupSink,
        payload: ByteArray,
        stamp: String,
        keep: Int,
        verify: (ByteArray) -> Boolean = { true },
    ): Result<Outcome> = runCancellable {
        require(keep >= 1) { "A rotation that keeps nothing is a delete." }
        // One run per destination at a time: two runs overlapping (the scheduled job and
        // "Back up now") each spared only its own new copy, and with keep = 1 deleted the other's.
        locks.getOrPut(sink.id) { Mutex() }.withLock { runLocked(sink, payload, stamp, keep, verify) }
    }

    private suspend fun runLocked(
        sink: BackupSink,
        payload: ByteArray,
        stamp: String,
        keep: Int,
        verify: (ByteArray) -> Boolean,
    ): Outcome {
        sink.readiness().getOrThrow()
        val entry = sink.write(prefix + stamp + extension, mimeType) { it.write(payload) }.getOrThrow()
        val readBack = sink.read(entry).getOrThrow().use { it.readBytes() }
        val same = MessageDigest.isEqual(sha256(readBack), sha256(payload))
        if (!same || !verify(readBack)) {
            sink.delete(entry)
            throw BackupSinkException(SinkError.IO, IOException("Backup did not read back the same"))
        }
        var deleted = 0
        var failures = 0
        // A listing that fails here is not a failed backup: the new copy is
        // safe, and the old ones can wait for the next run.
        val all = sink.list().getOrNull().orEmpty()
        for (old in doomed(all, keep, entry)) {
            if (sink.delete(old).isSuccess) deleted++ else failures++
        }
        return Outcome(entry, deleted, failures)
    }

    /**
     * Which of [entries] rotation removes: ours only, oldest first past [keep],
     * and never [fresh], whatever a coarse clock on the far side says about it.
     */
    public fun doomed(entries: List<SinkEntry>, keep: Int, fresh: SinkEntry? = null): List<SinkEntry> =
        entries.asSequence()
            .filter { it.name.startsWith(prefix) && it.name.endsWith(extension) }
            // Only names stamped the way [fresh] is: since listings return these files, a copy the user
            // made and named ("wmpass-before-reset.wmvault") would otherwise be rotated away with ours.
            .filter { fresh == null || it.id != fresh.id && shape(it.name) == shape(fresh.name) }
            // The name breaks ties: a provider that reports no time gives every copy 0, and the
            // stamp in the name still sorts them.
            .sortedWith(compareByDescending<SinkEntry> { it.modifiedAtMs }.thenByDescending { it.name })
            .drop((keep - if (fresh == null) 0 else 1).coerceAtLeast(0))
            .toList()

    /** The stamp between prefix and extension with each digit as 0: "2026-11-26-0930" is "0000-00-00-0000". */
    private fun shape(name: String): String =
        name.substring(prefix.length, name.length - extension.length).map { if (it in '0'..'9') '0' else it }.joinToString("")

    private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    private companion object {
        val locks = ConcurrentHashMap<String, Mutex>()
    }
}
