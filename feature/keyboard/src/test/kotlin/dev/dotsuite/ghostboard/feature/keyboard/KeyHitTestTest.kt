package dev.dotsuite.ghostboard.feature.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyHitTestTest {
    // Two rows of two keys, with 4px gaps between keys and 6px between rows.
    private val keys = listOf(
        KeyRect(0f, 0f, 100f, 50f),
        KeyRect(104f, 0f, 204f, 50f),
        KeyRect(0f, 56f, 100f, 106f),
        KeyRect(104f, 56f, 204f, 106f),
    )

    @Test
    fun touchOnAKeyPicksThatKey() {
        assertEquals(0, KeyHitTest.nearest(keys, 50f, 25f))
        assertEquals(3, KeyHitTest.nearest(keys, 150f, 80f))
    }

    @Test
    fun touchInAGapPicksTheClosestKeyInsteadOfNothing() {
        assertEquals(0, KeyHitTest.nearest(keys, 101f, 25f))
        assertEquals(1, KeyHitTest.nearest(keys, 103f, 25f))
        assertEquals(0, KeyHitTest.nearest(keys, 50f, 52f))
        assertEquals(2, KeyHitTest.nearest(keys, 50f, 55f))
    }

    @Test
    fun touchOutsideTheGridPicksTheEdgeKey() {
        assertEquals(1, KeyHitTest.nearest(keys, 300f, -20f))
        assertEquals(2, KeyHitTest.nearest(keys, -10f, 200f))
    }

    @Test
    fun noKeysMeansNoHit() {
        assertEquals(-1, KeyHitTest.nearest(emptyList(), 10f, 10f))
    }
}
