package com.auralock.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegraphPlaceholderTest {
    private val samplePattern = listOf(
        "............",
        "............",
        "....#####-..",
        "....###-#-..",
        "..#.#####-..",
        "..#.#--##-..",
        "..#.#..##-..",
        "..#.#####-..",
        "..#-........",
        "..-#####....",
        "............",
        "............",
    )

    private fun rgb(shade: Int): Int =
        (0xFF shl 24) or (shade shl 16) or (shade shl 8) or shade

    @Test
    fun matchesKnown107x107TelegraphGrayNotePlaceholder() {
        val size = 107
        val matched = matchesTelegraphPlaceholder(size, size) { x, y ->
            val col = (x * 12 / size).coerceIn(0, 11)
            val row = (y * 12 / size).coerceIn(0, 11)
            when (samplePattern[row][col]) {
                '#' -> rgb(0x5a)
                '.' -> rgb(0x2d)
                else -> rgb(0x44)
            }
        }
        assertTrue(matched)
    }

    @Test
    fun rejectsBlackAndWhiteAlbumCoverAndInvalidDimensions() {
        // Pure dark cover shouldn't match (note pixels are #2d instead of #5a).
        assertFalse(matchesTelegraphPlaceholder(107, 107) { _, _ -> rgb(0x2d) })
        // Pure white cover shouldn't match.
        assertFalse(matchesTelegraphPlaceholder(107, 107) { _, _ -> rgb(0xff) })
        // Non-square or out-of-range sizes shouldn't match.
        assertFalse(matchesTelegraphPlaceholder(107, 100) { _, _ -> rgb(0x2d) })
        assertFalse(matchesTelegraphPlaceholder(16, 16) { _, _ -> rgb(0x2d) })
        assertFalse(matchesTelegraphPlaceholder(1024, 1024) { _, _ -> rgb(0x2d) })
    }
}
