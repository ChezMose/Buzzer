package io.github.chezmose.buzzer.sound

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Les sons de l'app, calculés plutôt qu'enregistrés : aucun fichier audio, aucun droit d'auteur.
 *
 * Chaque son est une somme d'harmoniques ([harmonics]) dont on règle l'intensité une à une : c'est ce qui
 * donne le timbre (cuivré, nasal, râpeux…), sans le grésillement des ondes carrées brutes dans les aigus.
 * Ils diffèrent par la hauteur, la durée et le caractère, pour reconnaître chaque téléphone quand plusieurs
 * sonnent en même temps. Tous sont normalisés à la même crête.
 *
 * Les haut-parleurs de téléphone ne rendent pas les graves sous ~300 Hz : l'oreille reconstitue la note
 * à partir des harmoniques, d'où des timbres riches même pour la corne de brume.
 *
 * Le nom des constantes est enregistré dans les réglages ([SoundSettings]) : ne pas les renommer.
 */
enum class Sound(val label: String) {
    BUZZER("Buzzer"),
    CORNE_DE_BRUME("Corne de brume"),
    BUZZER_AIGU("Buzzer aigu"),
    VACHE("Vache"),
    ;

    /** Échantillons PCM 16 bits mono, prêts à jouer. Calcul de quelques dizaines de millisecondes. */
    fun samples(sampleRate: Int = SAMPLE_RATE): ShortArray {
        val signal = when (this) {
            BUZZER -> gameShowBuzzer(sampleRate)
            CORNE_DE_BRUME -> foghorn(sampleRate)
            BUZZER_AIGU -> bugleBuzzer(sampleRate)
            VACHE -> moo(sampleRate)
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
 * Buzzer de jeu télévisé, « mauvaise réponse » : deux tons presque carrés vers 200 Hz, à un demi-ton
 * d'écart (la dissonance le rend agressif), qui retombent sur la fin, puis saturés.
 */
private fun gameShowBuzzer(sampleRate: Int): DoubleArray {
    val seconds = 1.0
    val pitch = { t: Double -> if (t < 0.7) 200.0 else 200 - 25 * (t - 0.7) / 0.3 }
    val low = harmonics(sampleRate, seconds, pitch, { _, _, k -> squareish(k) })
    val high = harmonics(sampleRate, seconds, { t -> pitch(t) * 1.06 }, { _, _, k -> squareish(k) })
    val signal = DoubleArray(low.size) { i ->
        val t = i.toDouble() / sampleRate
        (low[i] + 0.7 * high[i]) * envelope(t, seconds, attack = 0.005, release = 0.08)
    }
    return saturate(signal, drive = 2.5)
}

/**
 * Buzzer aigu, façon clairon : dent de scie vers 660 Hz avec un léger vibrato, renforcée vers 2 kHz pour
 * l'éclat, doublée d'une voix fixe un peu désaccordée.
 */
private fun bugleBuzzer(sampleRate: Int): DoubleArray {
    val seconds = 0.6
    val main = harmonics(
        sampleRate, seconds,
        { t -> 660 * (1 + 0.01 * sin(2 * PI * 6 * t)) },
        { _, freq, k -> bright(freq, k) },
        maxFreq = 12_000.0,
    )
    val second = harmonics(sampleRate, seconds, { 663.0 }, { _, freq, k -> bright(freq, k) }, maxFreq = 12_000.0)
    val signal = DoubleArray(main.size) { i ->
        val t = i.toDouble() / sampleRate
        (main[i] + 0.5 * second[i]) * envelope(t, seconds, attack = 0.008, release = 0.05)
    }
    return saturate(signal, drive = 1.8)
}

/** Dent de scie (harmoniques en 1/k) renforcée autour de 2 kHz. */
private fun bright(freq: Double, k: Int): Double = (0.3 + resonance(freq, 2000.0, 800.0)) / k

/** Attaque et extinction linéaires. */
private fun envelope(t: Double, seconds: Double, attack: Double, release: Double): Double =
    min(1.0, min(t / attack, (seconds - t) / release))

/** Surtout les harmoniques impairs (son carré), un peu de pairs pour le corps. */
private fun squareish(k: Int): Double = if (k % 2 == 1) 1.0 / k else 0.2 / k

/**
 * Corne de brume : note très grave et longue, timbre cuivré (résonance du pavillon vers 400 Hz), deux anches
 * légèrement désaccordées qui battent lentement, attaque lente et « grognement » final qui descend.
 */
private fun foghorn(sampleRate: Int): DoubleArray {
    val seconds = 1.8
    val grunt = 0.35 // durée du grognement final
    val pitch = { t: Double ->
        when {
            t < 0.15 -> 62 + (72 - 62) * t / 0.15
            t > seconds - grunt -> 72 - (72 - 52) * (t - (seconds - grunt)) / grunt
            else -> 72.0
        } * (1 + 0.003 * sin(2 * PI * 4 * t))
    }
    val reedA = harmonics(sampleRate, seconds, pitch, { _, freq, k -> brass(freq, k) }, maxFreq = 4000.0)
    val reedB = harmonics(sampleRate, seconds, { t -> pitch(t) * 1.012 }, { _, freq, k -> brass(freq, k) }, maxFreq = 4000.0)
    val signal = DoubleArray(reedA.size) { i ->
        val t = i.toDouble() / sampleRate
        val attack = smoothstep(t / 0.15)
        val release = if (t > seconds - grunt) exp(-(t - (seconds - grunt)) / 0.12) else 1.0
        (reedA[i] + reedB[i]) * attack * release
    }
    return saturate(signal, drive = 1.5)
}

/** Timbre cuivré : harmoniques décroissants, renforcés autour de la résonance du pavillon. */
private fun brass(freq: Double, k: Int): Double = k.toDouble().pow(-0.7) * (0.15 + resonance(freq, 400.0, 350.0))

/**
 * Meuglement, par synthèse vocale : une voix grave dont trois résonances (formants) passent d'un « mmm »
 * bouche fermée à un « ôôô » ouvert, puis se referment en « ou ». La hauteur monte puis retombe.
 */
private fun moo(sampleRate: Int): DoubleArray {
    val seconds = MOO_TIMES.last()
    val raw = harmonics(sampleRate, seconds, { t -> mooPitch(t) }, { t, freq, k -> mooVoice(t, freq, k) }, maxFreq = 4000.0)
    val signal = DoubleArray(raw.size) { i ->
        val t = i.toDouble() / sampleRate
        val swell = 1 + 0.15 * smoothstep((t - 0.3) / 0.2) // s'enfle à l'ouverture
        val envelope = smoothstep(t / 0.2) * smoothstep((seconds - t) / 0.3)
        raw[i] * swell * envelope
    }
    return saturate(signal, drive = 1.3)
}

// Points clés du meuglement : hauteur, deux premiers formants, ouverture de la bouche (0 nasale, 1 ouverte).
private val MOO_TIMES = doubleArrayOf(0.0, 0.3, 0.5, 1.05, 1.4)
private val MOO_PITCH = doubleArrayOf(100.0, 128.0, 135.0, 125.0, 88.0)
private val MOO_F1 = doubleArrayOf(250.0, 260.0, 550.0, 520.0, 350.0)
private val MOO_F2 = doubleArrayOf(900.0, 900.0, 950.0, 900.0, 750.0)
private val MOO_OPEN = doubleArrayOf(0.0, 0.1, 1.0, 1.0, 0.5)

/** Hauteur, avec vibrato et légères irrégularités : une voix animale n'est pas stable. */
private fun mooPitch(t: Double): Double = interpolate(t, MOO_TIMES, MOO_PITCH) *
    (1 + 0.015 * sin(2 * PI * 4.5 * t) + 0.01 * sin(2 * PI * 7.3 * t) + 0.008 * sin(2 * PI * 11.1 * t))

/** Intensité d'un harmonique : source vocale en 1/k, filtrée par les formants du moment. */
private fun mooVoice(t: Double, freq: Double, k: Int): Double {
    val open = interpolate(t, MOO_TIMES, MOO_OPEN)
    val formants = resonance(freq, interpolate(t, MOO_TIMES, MOO_F1), 90.0) +
        0.5 * open * resonance(freq, interpolate(t, MOO_TIMES, MOO_F2), 120.0) +
        0.15 * open * resonance(freq, 2400.0, 200.0)
    return formants / k
}

/**
 * Somme d'harmoniques d'une note dont la hauteur peut varier ([pitch], en Hz, selon le temps).
 * [amplitude] donne l'intensité de chaque harmonique k (de fréquence `freq`) à l'instant t.
 * Aucun harmonique au-delà de [maxFreq] ni de la moitié de la fréquence d'échantillonnage.
 */
private inline fun harmonics(
    sampleRate: Int,
    seconds: Double,
    pitch: (t: Double) -> Double,
    amplitude: (t: Double, freq: Double, k: Int) -> Double,
    maxFreq: Double = 10_000.0,
): DoubleArray {
    val limit = min(maxFreq, sampleRate / 2.0)
    val out = DoubleArray((sampleRate * seconds).toInt())
    var cycles = 0.0 // phase de la fondamentale, en tours
    for (i in out.indices) {
        val t = i.toDouble() / sampleRate
        val f0 = pitch(t)
        cycles += f0 / sampleRate
        var sum = 0.0
        var k = 1
        while (k * f0 < limit) {
            sum += amplitude(t, k * f0, k) * sin(2 * PI * ((k * cycles) % 1.0))
            k++
        }
        out[i] = sum
    }
    return out
}

/** Résonance (formant, pavillon) centrée sur [center], de largeur [width] : 1 au centre. */
private fun resonance(freq: Double, center: Double, width: Double): Double {
    val x = (freq - center) / width
    return 1 / (1 + x * x)
}

/** Interpolation linéaire entre des points clés. */
private fun interpolate(t: Double, times: DoubleArray, values: DoubleArray): Double {
    if (t <= times.first()) return values.first()
    for (i in 1 until times.size) {
        if (t <= times[i]) {
            val fraction = (t - times[i - 1]) / (times[i] - times[i - 1])
            return values[i - 1] + (values[i] - values[i - 1]) * fraction
        }
    }
    return values.last()
}

/** Montée douce de 0 à 1 quand x va de 0 à 1. */
private fun smoothstep(x: Double): Double {
    val c = x.coerceIn(0.0, 1.0)
    return c * c * (3 - 2 * c)
}

/** Normalise puis sature doucement : le son paraît plus fort et plus « sale » à crête égale. */
private fun saturate(signal: DoubleArray, drive: Double): DoubleArray {
    val max = signal.maxOf { abs(it) }.takeIf { it > 0 } ?: 1.0
    val normalization = tanh(drive)
    return DoubleArray(signal.size) { tanh(drive * signal[it] / max) / normalization }
}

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
