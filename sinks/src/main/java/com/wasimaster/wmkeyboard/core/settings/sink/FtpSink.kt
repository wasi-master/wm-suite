package com.wasimaster.wmkeyboard.core.settings.sink

import com.wasimaster.wmsuite.sinks.net.BackupTraffic
import com.wasimaster.wmsuite.sinks.net.NetLog
import com.wasimaster.wmkeyboard.core.settings.FtpConfig
import com.wasimaster.wmsuite.sinks.net.runCancellable
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.internal.tls.OkHostnameVerifier

/**
 * A [BackupSink] over FTP, with TLS unless the user turns it off.
 *
 * Written against sockets rather than a library, deliberately: the alternative
 * was a dependency for a protocol whose control channel is line-based text.
 * What that costs is that every awkward corner is handled here — passive mode,
 * TLS session reuse on the data channel, and the fact that `LIST` output has no
 * defined format. [FtpListing] holds the parsing, and is tested.
 *
 * **On plain FTP.** With [FtpConfig.secure] off, the password crosses the
 * network as text. This app refuses that for WebDAV and for S3, and allows it
 * here only because a lot of old NAS boxes offer nothing else, and because the
 * screen says plainly what it costs. Encrypting the backup itself is the
 * mitigation worth having.
 */
class FtpSink(private val config: FtpConfig) : BackupSink {

    override val id: String get() = ID

    override suspend fun readiness(): Result<Unit> = withContext(Dispatchers.IO) {
        runCancellable {
            if (config.host.isEmpty() || config.user.isEmpty()) {
                throw BackupSinkException(SinkError.NOT_CONFIGURED)
            }
            connect().use { it.changeToBackupDirectory() }
        }
    }

    override suspend fun write(
        name: String,
        mimeType: String,
        body: (OutputStream) -> Unit,
    ): Result<SinkEntry> = withContext(Dispatchers.IO) {
        runCancellable {
            val bytes = ByteArrayOutputStream().also(body).toByteArray()
            connect().use { session ->
                session.changeToBackupDirectory()
                val partName = name + AutoBackupNaming.PART_SUFFIX
                session.store(partName, bytes)
                // FTP has a real rename, and unlike SAF every server has it.
                // A stale target would make RNTO fail, so it goes first.
                runCatching { session.command("DELE $name") }
                session.rename(partName, name)
            }
            SinkEntry(id = name, name = name, sizeBytes = bytes.size.toLong(), modifiedAtMs = 0L)
        }
    }

    override suspend fun list(): Result<List<SinkEntry>> = withContext(Dispatchers.IO) {
        runCancellable {
            connect().use { session ->
                session.changeToBackupDirectory()
                session.listing()
                    .filter { !it.isDirectory && AutoBackupNaming.isListed(it.name) }
                    .map {
                        SinkEntry(
                            id = it.name,
                            name = it.name,
                            sizeBytes = it.sizeBytes,
                            modifiedAtMs = it.modifiedAtMs,
                        )
                    }
            }
        }
    }

    override suspend fun read(entry: SinkEntry): Result<InputStream> =
        withContext(Dispatchers.IO) {
            runCancellable {
                connect().use { session ->
                    session.changeToBackupDirectory()
                    session.retrieve(entry.name).inputStream()
                }
            }
        }

    override suspend fun delete(entry: SinkEntry): Result<Unit> = withContext(Dispatchers.IO) {
        // Explicitly Unit: already gone is success, so the discarded result
        // of the delete below must not become the return value.
        runCancellable<Unit> {
            connect().use { session ->
                session.changeToBackupDirectory()
                runCatching { session.command("DELE ${entry.name}") }
            }
        }
    }

    private fun connect(): Session = Session(config)

    /**
     * One control connection, and whatever data connections it opens.
     *
     * Short-lived on purpose: a backup runs once a day, and a socket held open
     * between runs is a socket that has silently died since.
     */
    private class Session(private val config: FtpConfig) : Closeable {

        private val control: Socket
        private var reader: BufferedReader
        private var writer: OutputStream
        private var sslFactory: SSLSocketFactory? = null

        /**
         * One network activity log row for the whole session. The files carry
         * the bytes worth counting; the control chatter is left out.
         */
        private val netCall = NetLog.callTo(
            method = "FTP",
            scheme = if (config.secure) "ftps" else "ftp",
            host = config.host,
            port = config.port,
            route = config.path.trim().ifEmpty { null },
            background = BackupTraffic.unattended,
        )

        /** The first failing reply of the session, which becomes the row's status. */
        private var failedCode = 0

        init {
            control = try {
                Socket().apply {
                    soTimeout = READ_TIMEOUT_MS
                    connect(InetSocketAddress(config.host, config.port), CONNECT_TIMEOUT_MS)
                }
            } catch (failure: Throwable) {
                netCall.fail(failure)
                netCall.end()
                throw BackupSinkException(SinkError.IO, failure)
            }
            reader = control.getInputStream().bufferedReader()
            writer = control.getOutputStream()

            try {
                expect(readReply(), 220)
                if (config.secure) upgradeToTls()
                login()
                // Binary. The default is ASCII, which on some servers rewrites line
                // endings inside the file and quietly corrupts an encrypted bundle.
                command("TYPE I")
            } catch (failure: Throwable) {
                // Nobody will close a session that never finished opening.
                runCatching { control.close() }
                netCall.status = failedCode
                netCall.fail(failure)
                netCall.end()
                throw failure
            }
        }

        private fun upgradeToTls() {
            expect(command("AUTH TLS"), 234)
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            sslFactory = factory
            val secure = factory.createSocket(control, config.host, config.port, false) as SSLSocket
            secure.useClientMode = true
            secure.startHandshake()
            // SSLSocket checks the chain, never the name: any certificate any CA signed for
            // any domain passed, and with it the password and the file.
            verifyHost(secure)
            reader = secure.inputStream.bufferedReader()
            writer = secure.outputStream
            // Protect the data channel too. Without these two the file itself
            // would cross in the clear while only the password was encrypted.
            expect(command("PBSZ 0"), 200)
            expect(command("PROT P"), 200)
        }

        private fun login() {
            val userReply = command("USER ${config.user}")
            val code = codeOf(userReply)
            if (code == 331) {
                val passReply = command("PASS ${config.password}")
                if (codeOf(passReply) !in 200..299) {
                    throw BackupSinkException(SinkError.PERMISSION_LOST)
                }
            } else if (code !in 200..299) {
                throw BackupSinkException(SinkError.PERMISSION_LOST)
            }
        }

        fun changeToBackupDirectory() {
            val path = config.path.trim().trim('/')
            if (path.isEmpty()) return
            val reply = command("CWD $path")
            if (codeOf(reply) !in 200..299) throw BackupSinkException(SinkError.TARGET_MISSING)
        }

        fun listing(): List<FtpListing.Entry> {
            // MLSD first: it is the only listing with a defined format. LIST is
            // the fallback, and its output is prose.
            val machine = runCatching { dataCommand("MLSD", SinkLimits.LISTING_BYTES) }.getOrNull()
            if (machine != null) {
                val parsed = FtpListing.parseMlsd(machine.toString(Charsets.UTF_8).lines())
                if (parsed.isNotEmpty()) return parsed
            }
            val human = dataCommand("LIST", SinkLimits.LISTING_BYTES)
            return FtpListing.parseList(
                human.toString(Charsets.UTF_8).lines(),
                System.currentTimeMillis(),
            )
        }

        fun retrieve(name: String): ByteArray = dataCommand("RETR $name", SinkLimits.FILE_BYTES)

        fun store(name: String, bytes: ByteArray) {
            openDataConnection().use { data ->
                val reply = command("STOR $name")
                if (codeOf(reply) !in 100..199) throw BackupSinkException(statusError(reply))
                data.getOutputStream().use { it.write(bytes) }
                netCall.sent(bytes.size.toLong())
            }
            val done = readReply()
            if (codeOf(done) !in 200..299) throw BackupSinkException(statusError(done))
        }

        fun rename(from: String, to: String) {
            expect(command("RNFR $from"), 350)
            val reply = command("RNTO $to")
            if (codeOf(reply) !in 200..299) throw BackupSinkException(statusError(reply))
        }

        /** Runs a command whose answer arrives on a data connection, of at most [limit] bytes. */
        private fun dataCommand(request: String, limit: Long): ByteArray {
            val bytes = openDataConnection().use { data ->
                val reply = command(request)
                if (codeOf(reply) !in 100..199) throw BackupSinkException(statusError(reply))
                data.getInputStream().readCapped(limit, "FTP ${request.substringBefore(' ')}").also { netCall.received(it.size.toLong()) }
            }
            val done = readReply()
            if (codeOf(done) !in 200..299) throw BackupSinkException(statusError(done))
            return bytes
        }

        /**
         * A passive-mode data socket.
         *
         * `EPSV` first, then `PASV`. `EPSV` gives only a port, so the data
         * connection goes to the same host as the control one — which is what
         * works through NAT, where `PASV` hands out the server's own private
         * address and nothing can reach it.
         */
        private fun openDataConnection(): Socket {
            val epsv = runCatching { command("EPSV") }.getOrNull()
            val target = epsv
                ?.takeIf { codeOf(it) == 229 }
                ?.let(FtpListing::parseEpsv)
                ?.let { config.host to it }
                // Only PASV's port, as curl does: its address is the server's own idea of
                // itself, private behind NAT, and a hostile server's could be anywhere.
                ?: FtpListing.parsePasv(command("PASV"))?.let { config.host to it.second }
                ?: throw BackupSinkException(SinkError.IO)

            val plain = try {
                Socket().apply {
                    soTimeout = READ_TIMEOUT_MS
                    connect(InetSocketAddress(target.first, target.second), CONNECT_TIMEOUT_MS)
                }
            } catch (failure: Throwable) {
                throw BackupSinkException(SinkError.IO, failure)
            }
            val factory = sslFactory ?: return plain
            return (factory.createSocket(plain, target.first, target.second, true) as SSLSocket)
                .apply {
                    useClientMode = true
                    startHandshake()
                    verifyHost(this)
                }
        }

        private fun verifyHost(secure: SSLSocket) {
            if (!OkHostnameVerifier.verify(config.host, secure.session)) {
                runCatching { secure.close() }
                throw BackupSinkException(SinkError.UNSAFE, javax.net.ssl.SSLPeerUnverifiedException("certificate is not for ${config.host}"))
            }
        }

        fun command(request: String): String {
            writer.write("$request\r\n".toByteArray(Charsets.UTF_8))
            writer.flush()
            return readReply()
        }

        /**
         * One reply, including a multi-line one.
         *
         * A multi-line reply opens with `250-` and ends with a line starting
         * `250 ` — the same code and a space. Reading only the first line would
         * leave the rest in the buffer and desynchronise every command after.
         */
        private fun readReply(): String {
            // Capped, line and reply: a server that never ends a line or a reply ran the memory out.
            val first = reader.readLineCapped(MAX_REPLY_CHARS, "FTP") ?: throw BackupSinkException(SinkError.IO)
            if (failedCode == 0 && codeOf(first) >= 400) failedCode = codeOf(first)
            if (first.length < 4 || first[3] != '-') return first
            val code = first.substring(0, 3)
            val all = StringBuilder(first)
            while (true) {
                val line = reader.readLineCapped(MAX_REPLY_CHARS, "FTP") ?: break
                all.append('\n').append(line)
                if (all.length > MAX_REPLY_CHARS) throw IOException("FTP: reply over $MAX_REPLY_CHARS characters")
                if (line.startsWith("$code ")) break
            }
            return all.toString()
        }

        private fun codeOf(reply: String): Int =
            reply.take(3).toIntOrNull() ?: 0

        private fun expect(reply: String, code: Int) {
            if (codeOf(reply) != code) throw BackupSinkException(statusError(reply))
        }

        private fun statusError(reply: String): SinkError = when (codeOf(reply)) {
            530, 532 -> SinkError.PERMISSION_LOST
            550, 553 -> SinkError.TARGET_MISSING
            452, 552 -> SinkError.OUT_OF_SPACE
            else -> SinkError.IO
        }

        override fun close() {
            runCatching { command("QUIT") }
            runCatching { control.close() }
            // FTP's own codes are the status: 226 is "closing, transfer done".
            netCall.status = if (failedCode != 0) failedCode else 226
            netCall.end()
        }
    }

    companion object {
        const val ID = "ftp"

        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000

        /** The longest control reply, all its lines together; a FEAT or HELP answer is a few hundred. */
        private const val MAX_REPLY_CHARS = 1024 * 1024
    }
}
