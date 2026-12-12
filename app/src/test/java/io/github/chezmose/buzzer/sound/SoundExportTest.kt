package io.github.chezmose.buzzer.sound

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Écrit chaque son en WAV dans `app/build/sounds/`, publié par GitHub Actions comme artefact `sounds` :
 * pour les écouter sur un ordinateur sans installer l'app (`gh run download <id> -n sounds`).
 */
class SoundExportTest {
    @Test
    fun `exporte les sons en WAV`() {
        val dir = File("build/sounds").apply { mkdirs() }
        Sound.entries.forEach { sound ->
            val file = File(dir, "${sound.ordinal + 1}-${sound.name.lowercase()}.wav")
            file.writeBytes(wav(sound.samples(), Sound.SAMPLE_RATE))
            assertTrue(file.length() > 44)
        }
    }

    /** WAV PCM 16 bits mono. */
    private fun wav(samples: ShortArray, sampleRate: Int): ByteArray {
        val dataSize = samples.size * 2
        val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        buffer.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        buffer.put("data".toByteArray()).putInt(dataSize)
        samples.forEach { buffer.putShort(it) }
        return buffer.array()
    }
}
