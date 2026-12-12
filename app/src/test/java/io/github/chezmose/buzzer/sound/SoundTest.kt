package io.github.chezmose.buzzer.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SoundTest {
    private val all = Sound.entries.associateWith { it.samples() }

    @Test
    fun `chaque son dure entre 0,3 et 1,5 seconde`() {
        all.forEach { (sound, samples) ->
            val seconds = samples.size.toDouble() / Sound.SAMPLE_RATE
            assertTrue("$sound dure $seconds s", seconds in 0.3..1.5)
        }
    }

    @Test
    fun `s'adapte à la fréquence du téléphone`() {
        Sound.entries.forEach { sound ->
            val ratio = sound.samples(44_100).size.toDouble() / all.getValue(sound).size
            assertEquals("$sound", 44_100.0 / Sound.SAMPLE_RATE, ratio, 0.001)
        }
    }

    @Test
    fun `chaque son commence et finit en silence, sans claquement`() {
        all.forEach { (sound, samples) ->
            assertEquals("$sound début", 0, samples.first().toInt())
            assertEquals("$sound fin", 0, samples.last().toInt())
        }
    }

    @Test
    fun `chaque son est fort sans saturer le 16 bits`() {
        all.forEach { (sound, samples) ->
            val peak = samples.maxOf { abs(it.toInt()) }
            assertTrue("$sound crête trop faible : $peak", peak > Short.MAX_VALUE * 0.8)
            assertTrue("$sound crête trop forte : $peak", peak <= Short.MAX_VALUE * 0.9 + 1)
        }
    }

    @Test
    fun `les sons sont tous différents`() {
        val durations = all.values.map { it.size }
        assertEquals("deux sons ont la même durée", durations.size, durations.toSet().size)
    }

    @Test
    fun `le buzzer reste fort pendant tout le son`() {
        val samples = all.getValue(Sound.BUZZER)
        // Hors attaque et extinction, chaque tranche de 10 ms doit être bruyante.
        val window = Sound.SAMPLE_RATE / 100
        samples.copyOfRange(window, samples.size - 10 * window).toList().chunked(window).forEach { chunk ->
            val chunkPeak = chunk.maxOf { abs(it.toInt()) }
            assertTrue("tranche trop faible : $chunkPeak", chunkPeak > Short.MAX_VALUE * 0.5)
        }
    }

    @Test
    fun `un nom inconnu donne le son par défaut`() {
        assertEquals(Sound.CLOCHE, Sound.fromName("CLOCHE"))
        assertEquals(Sound.DEFAULT, Sound.fromName(null))
        assertEquals(Sound.DEFAULT, Sound.fromName("SON_SUPPRIMÉ"))
        assertNotEquals(Sound.DEFAULT, Sound.CLOCHE)
    }
}
