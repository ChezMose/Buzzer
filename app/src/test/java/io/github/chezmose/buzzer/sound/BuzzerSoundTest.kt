package io.github.chezmose.buzzer.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BuzzerSoundTest {
    private val samples = BuzzerSound.samples()

    @Test
    fun `dure le temps prévu`() {
        assertEquals((BuzzerSound.SAMPLE_RATE * BuzzerSound.DURATION_SECONDS).toInt(), samples.size)
    }

    @Test
    fun `s'adapte à la fréquence du téléphone`() {
        assertEquals((44_100 * BuzzerSound.DURATION_SECONDS).toInt(), BuzzerSound.samples(44_100).size)
    }

    @Test
    fun `commence et finit en silence, sans claquement`() {
        assertEquals(0, samples.first().toInt())
        assertEquals(0, samples.last().toInt())
    }

    @Test
    fun `est fort sans saturer le 16 bits`() {
        val peak = samples.maxOf { abs(it.toInt()) }
        assertTrue("crête trop faible : $peak", peak > Short.MAX_VALUE * 0.8)
        assertTrue("crête trop forte : $peak", peak <= Short.MAX_VALUE * 0.9 + 1)
    }

    @Test
    fun `reste fort pendant tout le buzz`() {
        // Hors attaque et extinction, chaque tranche de 10 ms doit être bruyante.
        val window = BuzzerSound.SAMPLE_RATE / 100
        val middle = samples.copyOfRange(window, samples.size - 10 * window)
        middle.toList().chunked(window).forEach { chunk ->
            val chunkPeak = chunk.maxOf { abs(it.toInt()) }
            assertTrue("tranche trop faible : $chunkPeak", chunkPeak > Short.MAX_VALUE * 0.5)
        }
    }
}
