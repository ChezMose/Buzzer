package io.github.chezmose.buzzer.sound

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/**
 * Joue le buzz. Le son est calculé une seule fois et chargé en mémoire (mode statique),
 * pour démarrer sans délai dès que le doigt touche le bouton.
 */
class BuzzerPlayer {
    private val track: AudioTrack

    init {
        val samples = BuzzerSound.samples()
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(BuzzerSound.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * Short.SIZE_BYTES)
            .build()
        track.write(samples, 0, samples.size)
    }

    /** Joue le buzz depuis le début, même si le précédent n'est pas terminé. */
    fun play() {
        track.stop()
        track.reloadStaticData()
        track.play()
    }

    fun release() {
        track.release()
    }
}
