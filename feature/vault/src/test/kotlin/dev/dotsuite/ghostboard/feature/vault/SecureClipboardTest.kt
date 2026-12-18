package dev.dotsuite.ghostboard.feature.vault

import org.junit.Assert.assertEquals
import org.junit.Test

class SecureClipboardTest {
    @Test
    fun expiredTimerOnlyClearsItsOwnReadableCopy() {
        var clears = 0
        for (newer in listOf(null, "another-copy", "another-secret-from-this-app")) {
            clearIfCurrentCopy("original", { newer }) { clears++ }
        }
        clearIfCurrentCopy("original", { throw SecurityException() }) { clears++ }
        assertEquals(0, clears)
        clearIfCurrentCopy("original", { "original" }) { clears++ }
        assertEquals(1, clears)
    }
}
