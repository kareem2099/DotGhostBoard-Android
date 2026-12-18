package dev.dotsuite.ghostboard.feature.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCodesTest {
    @Test fun keepsUniqueCodesExactlyAsExported() {
        val text = "Account user@example.org\r\n1. 0012 3456\t6. aBcd2-eF3gh\n" +
            "2026-11-23\n* 00123456\naBcd2-eF3gh\nKeep these safe\notpauth://totp/example"
        for (charset in listOf(Charsets.UTF_8, Charsets.UTF_16)) {
            assertEquals(listOf("0012 3456", "aBcd2-eF3gh", "00123456"),
                BackupCodes.read(text.byteInputStream(charset)))
        }
    }

    @Test fun includesAlphabeticCodesAndSkipsHeadings() {
        val text = "BACKUP-CODES\nrecoverycodes\nAccount\nA7X9B2QW\nKPTWRXQZ\nabcxyz\n"
        assertEquals(listOf("A7X9B2QW", "KPTWRXQZ", "abcxyz"), BackupCodes.read(text.byteInputStream()))
    }

    @Test fun rejectsOversizedInputAndBinary() {
        for (data in listOf(ByteArray(65537), byteArrayOf(0, 65))) {
            assertThrows(IllegalArgumentException::class.java) { BackupCodes.read(data.inputStream()) }
        }
    }
}
