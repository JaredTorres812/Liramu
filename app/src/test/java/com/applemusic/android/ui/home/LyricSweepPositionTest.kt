package com.applemusic.android.ui.home

import com.applemusic.android.data.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricSweepPositionTest {

    private val words = listOf(
        LyricWord(1_000L, 1_400L, "Let"),
        LyricWord(1_400L, 1_800L, " me"),
        LyricWord(1_800L, 2_600L, " talk")
    )
    private val starts = intArrayOf(0, 3, 6)

    private fun pos(ms: Long) = lyricSweepCharPosition(words, starts, ms)

    @Test
    fun beforeFirstWord_nothingLit() {
        assertEquals(0f, pos(500L), 0.001f)
        assertEquals(0f, pos(1_000L), 0.001f)
    }

    @Test
    fun midWord_interpolatesInsideWord() {
        // Mitad de "Let" -> 1.5 caracteres
        assertEquals(1.5f, pos(1_200L), 0.001f)
    }

    @Test
    fun leadingSpaceIsLitImmediately() {
        // Al empezar " me" el espacio inicial ya cuenta como cantado (posición 4 = después del espacio)
        assertEquals(4f, pos(1_401L), 0.02f)
        // Mitad de " me": espacio + 1 de 2 letras visibles
        assertEquals(5f, pos(1_600L), 0.001f)
    }

    @Test
    fun afterLastWord_wholeLineLit() {
        assertEquals(11f, pos(2_600L), 0.001f)
        assertEquals(11f, pos(9_000L), 0.001f)
    }

    @Test
    fun betweenWords_holdsAtEndOfPreviousWord() {
        val gapped = listOf(LyricWord(0L, 100L, "Hi"), LyricWord(500L, 900L, " you"))
        assertEquals(2f, lyricSweepCharPosition(gapped, intArrayOf(0, 2), 300L), 0.001f)
    }
}
