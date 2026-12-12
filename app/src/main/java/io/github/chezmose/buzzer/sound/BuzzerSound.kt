package io.github.chezmose.buzzer.sound

import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Son de buzzer de jeu télévisé, calculé plutôt qu'enregistré : aucun fichier audio, aucun droit d'auteur.
 *
 * Deux ondes graves riches en harmoniques (carrée et dent de scie), à un demi-ton d'écart pour produire
 * un battement rugueux, puis saturées pour un son agressif. Une attaque et une extinction courtes évitent
 * les claquements au début et à la fin.
 */
object BuzzerSound {
    /** Fréquence par défaut, la plus courante ; le lecteur utilise celle du téléphone. */
    const val SAMPLE_RATE = 48_000
    const val DURATION_SECONDS = 0.9

    private const val SQUARE_HZ = 146.8 // ré grave
    private const val SAW_HZ = 155.6 // un demi-ton plus haut : la dissonance fait « grésiller » le son
    private const val DRIVE = 2.5 // saturation
    private const val ATTACK_SECONDS = 0.008
    private const val RELEASE_SECONDS = 0.08
    private const val PEAK = 0.9 // marge sous le maximum du 16 bits

    /** Échantillons PCM 16 bits mono. */
    fun samples(sampleRate: Int = SAMPLE_RATE): ShortArray {
        val count = (sampleRate * DURATION_SECONDS).toInt()
        val attack = sampleRate * ATTACK_SECONDS
        val release = sampleRate * RELEASE_SECONDS
        val normalization = tanh(DRIVE)
        return ShortArray(count) { i ->
            val t = i.toDouble() / sampleRate
            val square = if (sin(2 * PI * SQUARE_HZ * t) >= 0) 1.0 else -1.0
            val saw = 2 * ((SAW_HZ * t) % 1.0) - 1
            val shaped = tanh(DRIVE * (square + saw) / 2) / normalization
            val envelope = min(1.0, min(i / attack, (count - 1 - i) / release))
            (shaped * envelope * PEAK * Short.MAX_VALUE).toInt().toShort()
        }
    }
}
