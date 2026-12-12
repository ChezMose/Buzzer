package io.github.chezmose.buzzer.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Process
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min

/**
 * Joue les sons avec le moins de délai possible entre l'appui et le son.
 *
 * - Le son est calculé à la fréquence native du téléphone : sans conversion, Android peut utiliser
 *   sa voie audio rapide (mode basse latence).
 * - Tant que l'app est à l'écran ([start] / [stop]), un fil audio joue du silence en continu : la sortie
 *   reste éveillée, et un appui ([play]) injecte le son dans le prochain bloc, sans démarrage à froid.
 * - Le tampon est le plus petit possible, et grandit seulement si le téléphone n'arrive pas à suivre.
 */
class BuzzerPlayer(context: Context) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val sampleRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        ?.toIntOrNull() ?: Sound.SAMPLE_RATE
    // Taille d'un bloc de la sortie audio : écrire par blocs de cette taille évite d'attendre.
    private val burst = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
        ?.toIntOrNull()?.takeIf { it > 0 } ?: 256
    // Les sons sont calculés par le fil audio au démarrage, pas par l'interface (voir SoundBank).

    // Son demandé par le dernier appui, pas encore pris en compte par le fil audio.
    private val pending = AtomicReference<Sound?>(null)
    @Volatile private var running = false
    private var thread: Thread? = null

    /** Ouvre la sortie audio. À appeler quand l'app passe à l'écran. */
    fun start() {
        if (thread != null) return
        running = true
        thread = Thread(::render, "buzzer-audio").apply { start() }
    }

    /** Ferme la sortie audio, pour ne pas consommer de batterie en arrière-plan. */
    fun stop() {
        running = false
        thread?.join()
        thread = null
    }

    /** Joue ce son depuis le début, même si le précédent n'est pas terminé. */
    fun play(sound: Sound) {
        pending.set(sound)
    }

    private fun render() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val block = ShortArray(burst)
        val sounds = Sound.entries.associateWith { SoundBank.samples(it, sampleRate) }
        var current = sounds.getValue(Sound.DEFAULT)
        var position = -1 // position dans le son en cours, -1 pour du silence
        while (running) {
            val track = try {
                createTrack()
            } catch (_: UnsupportedOperationException) {
                // Sortie audio indisponible pour l'instant : nouvel essai juste après.
                Thread.sleep(RETRY_DELAY_MS)
                continue
            }
            // Tampon réduit à deux blocs : c'est lui qui fixe le délai avant que le buzz soit entendu.
            track.setBufferSizeInFrames(burst * 2)
            var underruns = track.underrunCount
            try {
                track.play()
                while (running) {
                    pending.getAndSet(null)?.let {
                        current = sounds.getValue(it)
                        position = 0
                    }
                    if (position >= 0) {
                        val count = min(burst, current.size - position)
                        current.copyInto(block, 0, position, position + count)
                        block.fill(0, count, burst)
                        position += count
                        if (position >= current.size) position = -1
                    } else {
                        block.fill(0)
                    }
                    // Bloquant : attend qu'il y ait de la place, ce qui cadence la boucle.
                    // En erreur (sortie audio changée, casque branché…), on recrée la sortie.
                    if (track.write(block, 0, burst) < 0) break

                    // Le téléphone n'a pas suivi (son haché) : agrandir le tampon d'un bloc.
                    val newUnderruns = track.underrunCount
                    if (newUnderruns > underruns && track.bufferSizeInFrames < track.bufferCapacityInFrames) {
                        track.setBufferSizeInFrames(track.bufferSizeInFrames + burst)
                    }
                    underruns = newUnderruns
                }
            } catch (_: IllegalStateException) {
                // Sortie audio indisponible : nouvel essai juste après.
            } finally {
                track.release()
            }
            if (running) Thread.sleep(RETRY_DELAY_MS)
        }
    }

    private fun createTrack(): AudioTrack {
        val minBufferBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minBufferBytes, burst * 2 * Short.SIZE_BYTES))
            .build()
    }

    private companion object {
        const val RETRY_DELAY_MS = 50L
    }
}

/**
 * Sons calculés une seule fois par processus (le calcul prend une fraction de seconde) : l'activité
 * recréée, par exemple en tournant l'écran, ne les recalcule pas.
 */
private object SoundBank {
    private val cache = ConcurrentHashMap<Pair<Sound, Int>, ShortArray>()

    fun samples(sound: Sound, sampleRate: Int): ShortArray =
        cache.getOrPut(sound to sampleRate) { sound.samples(sampleRate) }
}
