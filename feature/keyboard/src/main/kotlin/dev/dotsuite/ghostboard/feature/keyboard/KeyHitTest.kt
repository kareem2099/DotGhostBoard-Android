package dev.dotsuite.ghostboard.feature.keyboard

/** Where a key sits on screen, in the key grid's own coordinates. */
data class KeyRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

object KeyHitTest {
    /**
     * Finds the key a touch belongs to: the one under it, or the closest one if it landed in
     * the gap between keys. Fast typists hit those gaps often, and a tap must never be lost.
     *
     * @return the index into [keys], or -1 if there are no keys.
     */
    fun nearest(keys: List<KeyRect>, x: Float, y: Float): Int {
        var best = -1
        var bestDistance = Float.MAX_VALUE
        keys.forEachIndexed { index, key ->
            val dx = maxOf(key.left - x, 0f, x - key.right)
            val dy = maxOf(key.top - y, 0f, y - key.bottom)
            val distance = dx * dx + dy * dy
            if (distance < bestDistance) {
                best = index
                bestDistance = distance
            }
        }
        return best
    }
}
