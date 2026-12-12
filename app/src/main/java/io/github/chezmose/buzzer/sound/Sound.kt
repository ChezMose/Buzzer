package io.github.chezmose.buzzer.sound

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Les sons de l'app, calculés plutôt qu'enregistrés : aucun fichier audio, aucun droit d'auteur.
 *
 * Ils diffèrent à la fois par la hauteur et par le rythme, pour reconnaître chaque téléphone quand
 * plusieurs sonnent en même temps. Tous sont normalisés à la même crête.
 *
 * Le nom des constantes est enregistré dans les réglages ([SoundSettings]) : ne pas les renommer.
 */
enum class Sound(val label: String) {
    BUZZER("Buzzer"),
    CLOCHE("Cloche"),
    BIPS("Bips"),
    SIRENE("Sirène"),
    ;

    /** Échantillons PCM 16 bits mono, prêts à jouer. */
    fun samples(sampleRate: Int = SAMPLE_RATE): ShortArray {
        val signal = when (this) {
            BUZZER -> buzzer(sampleRate)
            CLOCHE -> cloche(sampleRate)
            BIPS -> bips(sampleRate)
            SIRENE -> sirene(sampleRate)
        }
        return toPcm(signal, sampleRate)
    }

    companion object {
        /** Fréquence par défaut, la plus courante ; le lecteur utilise celle du téléphone. */
        const val SAMPLE_RATE = 48_000

        val DEFAULT = BUZZER

        fun fromName(name: String?): Sound = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * Buzzer de jeu télévisé, grave et continu : une onde carrée et une dent de scie à un demi-ton d'écart
 * (le battement fait « grésiller » le son), saturées.
 */
private fun buzzer(sampleRate: Int): DoubleArray {
    val duration = 0.9
    return signal(sampleRate, duration) { t ->
        val square = if (sin(2 * PI * 146.8 * t) >= 0) 1.0 else -1.0
        val saw = 2 * ((155.6 * t) % 1.0) - 1
        val release = min(1.0, (duration - t) / 0.08)
        tanh(2.5 * (square + saw) / 2) * release
    }
}

/** Partiels d'une cloche (rapport à la fondamentale, amplitude) : non harmoniques, d'où le timbre métallique. */
private val BELL_PARTIALS = listOf(1.0 to 1.0, 2.0 to 0.6, 2.76 to 0.5, 5.4 to 0.25, 8.93 to 0.12)

/** « Ding » aigu frappé d'un coup, qui résonne puis s'éteint ; les partiels aigus s'éteignent plus vite. */
private fun cloche(sampleRate: Int): DoubleArray = signal(sampleRate, 1.3) { t ->
    var sum = 0.0
    BELL_PARTIALS.forEachIndexed { k, (ratio, amplitude) ->
        sum += amplitude * sin(2 * PI * 988.0 * ratio * t) * exp(-t * (2.5 + 3.0 * k))
    }
    tanh(1.5 * sum)
}

/** Trois bips courts et très aigus. */
private fun bips(sampleRate: Int): DoubleArray {
    val beep = 0.11
    val period = 0.17 // bip + silence
    return signal(sampleRate, 2 * period + beep) { t ->
        val inPeriod = t % period
        if (inPeriod < beep) {
            val envelope = min(1.0, min(inPeriod / 0.004, (beep - inPeriod) / 0.004))
            envelope * tanh(4 * sin(2 * PI * 1760.0 * t))
        } else {
            0.0
        }
    }
}

/** Deux montées rapides « wiou-wiou ». */
private fun sirene(sampleRate: Int): DoubleArray {
    val sweep = 0.4
    val from = 600.0
    val to = 1500.0
    return signal(sampleRate, 2 * sweep) { t ->
        val tau = t % sweep
        // Phase d'une fréquence qui monte linéairement de `from` à `to`.
        val phase = 2 * PI * (from * tau + (to - from) * tau * tau / (2 * sweep))
        val envelope = min(1.0, min(tau / 0.005, (sweep - tau) / 0.03))
        envelope * tanh(3 * sin(phase))
    }
}

private inline fun signal(sampleRate: Int, seconds: Double, value: (Double) -> Double): DoubleArray =
    DoubleArray((sampleRate * seconds).toInt()) { value(it.toDouble() / sampleRate) }

private const val PEAK = 0.9 // marge sous le maximum du 16 bits
private const val FADE_SECONDS = 0.002

/** Normalise à la crête commune, et adoucit le début et la fin pour éviter tout claquement. */
private fun toPcm(signal: DoubleArray, sampleRate: Int): ShortArray {
    val max = signal.maxOf { abs(it) }.takeIf { it > 0 } ?: 1.0
    val fade = sampleRate * FADE_SECONDS
    val last = signal.size - 1
    return ShortArray(signal.size) { i ->
        val envelope = min(1.0, min(i / fade, (last - i) / fade))
        (signal[i] / max * envelope * PEAK * Short.MAX_VALUE).toInt().toShort()
    }
}
