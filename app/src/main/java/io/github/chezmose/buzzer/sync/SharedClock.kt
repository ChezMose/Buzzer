package io.github.chezmose.buzzer.sync

import java.util.Locale

/**
 * Horloge commune à plusieurs téléphones : l'horloge interne du téléphone (qui ne bouge pas quand on change
 * l'heure, et repart de zéro au redémarrage) plus un décalage, choisi pour que tous les téléphones d'une même
 * session affichent la même heure. Elle vaut zéro à la création de la session.
 *
 * @property uncertaintyNanos précision estimée par rapport au téléphone qui a créé l'horloge ;
 *   elle s'additionne à chaque synchronisation en chaîne.
 * @property syncedAtNanos heure interne de la dernière synchronisation de ce téléphone.
 */
data class SharedClock(
    val sessionId: Long,
    val offsetNanos: Long,
    val uncertaintyNanos: Long,
    val syncedAtNanos: Long,
) {
    /** Heure commune correspondant à une heure interne de ce téléphone. */
    fun at(rawNanos: Long): Long = rawNanos + offsetNanos

    val session: Session get() = Session.of(sessionId)

    val info: ClockInfo get() = ClockInfo(sessionId, offsetNanos, uncertaintyNanos)
}

/** Nom d'une horloge, tiré de son identifiant : un animal et une couleur, pour la reconnaître d'un coup d'œil. */
data class Session(val animal: String, val emoji: String, val colorName: String, val color: Long) {
    val label: String get() = "$emoji $animal"

    /** Avec la couleur en toutes lettres, pour les phrases. */
    val longLabel: String get() = "$emoji $animal ($colorName)"

    companion object {
        private val ANIMALS = listOf(
            "Renard" to "🦊", "Ours" to "🐻", "Hibou" to "🦉", "Grenouille" to "🐸",
            "Pieuvre" to "🐙", "Lion" to "🦁", "Pingouin" to "🐧", "Tortue" to "🐢",
            "Girafe" to "🦒", "Abeille" to "🐝", "Dauphin" to "🐬", "Licorne" to "🦄",
        )

        // Teintes claires : le nom s'écrit en noir dessus.
        private val COLORS = listOf(
            "orange" to 0xFFFFB74D, "bleu" to 0xFF64B5F6, "vert" to 0xFF81C784, "violet" to 0xFFBA68C8,
            "jaune" to 0xFFFFF176, "rose" to 0xFFF48FB1, "turquoise" to 0xFF4DD0E1, "gris" to 0xFFB0BEC5,
        )

        fun of(sessionId: Long): Session {
            val (animal, emoji) = ANIMALS[sessionId.mod(ANIMALS.size.toLong()).toInt()]
            val (colorName, color) = COLORS[sessionId.floorDiv(ANIMALS.size.toLong()).mod(COLORS.size.toLong()).toInt()]
            return Session(animal, emoji, colorName, color)
        }
    }
}

/** Heure commune lisible, au millième : « 04:12,345 », ou « 1:04:12,345 » au-delà d'une heure. */
fun formatClock(nanos: Long): String {
    val totalMillis = maxOf(0L, nanos) / 1_000_000
    val millis = totalMillis % 1000
    val seconds = totalMillis / 1000 % 60
    val minutes = totalMillis / 60_000 % 60
    val hours = totalMillis / 3_600_000
    return if (hours > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    } else {
        String.format(Locale.ROOT, "%02d:%02d,%03d", minutes, seconds, millis)
    }
}
