package com.wasimaster.wmkeyboard.core.settings

import com.wasimaster.wmkeyboard.core.settings.sink.AutoBackupNaming
import com.wasimaster.wmkeyboard.core.settings.sink.FtpListing
import com.wasimaster.wmkeyboard.core.settings.sink.nfs.XdrReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Stored values of the wrong shape, an empty passphrase, a leap-year listing and hostile lengths. */
class SinksThirdPassTest {

    /** `"s3": null` threw, and the whole location went with it. */
    @Test fun aMisshapenSectionKeepsTheLocation() {
        val raw = """[{"type":"s3","id":"abcd1234","name":"Bucket","s3":null,"ftp":[1],"enabled":{"x":1},"backup":"yes"},
            {"type":"webdav","id":"beef0000","name":{"no":"string"},"webDavUrl":"https://dav.example"}]"""
        val list = BackupLocation.decodeList(raw)
        assertEquals(listOf("abcd1234", "beef0000"), list.map { it.id })
        assertEquals("Bucket", list[0].name)
        assertTrue(list[0].enabled)
        assertEquals("", list[1].name)
        assertEquals("https://dav.example", list[1].webDavUrl)
    }

    /** `{"abcd1234":1}` threw while settings loaded. */
    @Test fun aMisshapenStatusIsSkipped() {
        val map = LocationStatus.decodeMap("""{"abcd1234":1,"beef0000":{"b":5,"be":{"x":1}},"cafe0000":[]}""")
        assertEquals(mapOf("beef0000" to LocationStatus(backupAtMs = 5)), map)
    }

    @Test fun anEmptyPassphraseIsAWrongOneNotACrash() {
        val sealed = ByteArrayOutputStream().also { BackupCrypto.encrypt(it, "pw".toCharArray(), BackupCrypto.newSalt(), "secret", iterations = 1_000) }.toByteArray()
        assertEquals(BackupCrypto.DecryptResult.BadPassphraseOrCorrupt, BackupCrypto.decrypt(ByteArrayInputStream(sealed), CharArray(0)))
        try {
            BackupCrypto.encrypt(ByteArrayOutputStream(), CharArray(0), BackupCrypto.newSalt(), "secret", iterations = 1_000)
            fail("sealed with no passphrase")
        } catch (_: IllegalArgumentException) {
        }
    }

    /** "Dec 31 23:00" seen on 2 January 2024 came out as 1 January: 365 days back across a 29 February. */
    @Test fun aRecentUnixDateFromLastYearIsThatDay() {
        val now = LocalDateTime.of(2024, 1, 2, 12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val entry = FtpListing.parseList(listOf("-rw-r--r--    1 ftp      ftp          4096 Dec 31 23:00 a.json"), now).single()
        assertEquals(LocalDateTime.of(2023, 12, 31, 23, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), entry.modifiedAtMs)
    }

    /** WM Calendar's backups were never listed, so its folder was never rotated. */
    @Test fun registeredFilesAreListedAndTheirPartsSwept() {
        assertFalse(AutoBackupNaming.isListed("wmtest-20261125-101010.wmtest.zip"))
        AutoBackupNaming.registerFiles("wmtest-", ".wmtest.zip")
        assertTrue(AutoBackupNaming.isListed("wmtest-20261125-101010.wmtest.zip"))
        assertFalse(AutoBackupNaming.isListed("wmtest-.wmtest.zip"))
        assertFalse(AutoBackupNaming.isListed("holiday.zip"))
        assertTrue(AutoBackupNaming.isPart("wmtest-20261125-101010.wmtest.zip.part"))
        // A folder provider that forces the MIME type's extension on.
        assertTrue(AutoBackupNaming.isPart("wmtest-20261125-101010.wmtest.zip.part.zip"))
        assertFalse(AutoBackupNaming.isPart("holiday.part.zip"))
        assertFalse(AutoBackupNaming.isPart("wmtest-20261125-101010.wmtest.zip"))
    }

    /** A length near Int.MAX_VALUE wrapped the bounds check and reached copyOfRange. */
    @Test fun aHugeXdrLengthIsShortNotACrash() {
        val buf = byteArrayOf(0x7f, 0xff.toByte(), 0xff.toByte(), 0xfd.toByte(), 1, 2, 3, 4)
        try {
            XdrReader(buf).opaque()
            fail("read a 2 GB opaque from 8 bytes")
        } catch (_: EOFException) {
        }
    }
}
