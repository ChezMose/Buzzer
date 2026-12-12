package io.github.chezmose.buzzer.sync

import java.nio.ByteBuffer
import kotlin.random.Random

/*
 * Protocole de synchronisation entre deux téléphones collés dos à dos, par NFC.
 *
 * Android ne permet plus l'échange direct entre téléphones : l'un joue le lecteur, l'autre une carte sans
 * contact (émulation de carte, HCE). Le lecteur mène l'échange et prend toutes les décisions :
 *
 * 1. SELECT : il sélectionne l'application Buzzer de l'autre téléphone, qui répond par son état ([Hello]).
 * 2. PING × N : il mesure l'écart entre les deux horloges internes, comme NTP. Il note l'heure d'envoi et de
 *    réception, la carte répond par son heure ; l'aller-retour le plus court donne l'estimation la plus sûre.
 * 3. COMMIT : il décide ([SyncProtocol.decide]) et envoie à la carte ce qu'elle doit faire ([Commit]).
 */

/** Une horloge telle qu'elle voyage entre deux téléphones. */
data class ClockInfo(val sessionId: Long, val offsetNanos: Long, val uncertaintyNanos: Long)

/** Session absente (aucun identifiant de session ne vaut zéro). */
const val NO_SESSION = 0L

/**
 * État d'un téléphone au moment du contact.
 * @property tiebreak tirage au sort, pour départager deux téléphones quand il faut choisir.
 * @property yieldTo session que ce téléphone a accepté de prendre au prochain contact ([NO_SESSION] sinon).
 */
data class Hello(val clock: ClockInfo?, val tiebreak: Long, val yieldTo: Long = NO_SESSION)

/** Ce qui est arrivé à un téléphone, vu de ce téléphone. */
enum class Outcome {
    /** Aucun n'avait d'horloge : une nouvelle est créée, partagée par les deux. */
    CREATED,

    /** Ce téléphone a pris l'horloge de l'autre. */
    JOINED,

    /** L'autre téléphone a pris l'horloge de celui-ci. */
    SHARED,

    /** Même horloge des deux côtés (la plus précise a pu affiner l'autre). */
    SAME,

    /** Horloges différentes : il faut choisir laquelle garder. */
    CONFLICT,
}

/**
 * Instruction du lecteur à la carte.
 * @property clock nouvelle horloge de la carte, si elle change.
 * @property otherSessionId en cas de conflit, la session du lecteur.
 */
data class Commit(val outcome: Outcome, val clock: ClockInfo?, val otherSessionId: Long = NO_SESSION)

/** Décision du lecteur, pour lui-même et pour la carte. */
data class Decision(
    val readerClock: ClockInfo?,
    val readerOutcome: Outcome,
    val readerOtherSessionId: Long,
    val commit: Commit,
)

/** Un aller-retour PING : heures internes du lecteur à l'envoi et à la réception, heure interne de la carte. */
data class Sample(val sentNanos: Long, val remoteNanos: Long, val receivedNanos: Long) {
    val rttNanos: Long get() = receivedNanos - sentNanos

    /** Horloge interne de la carte moins celle du lecteur, en supposant l'aller et le retour de même durée. */
    val deltaNanos: Long get() = remoteNanos - (sentNanos + rttNanos / 2)
}

object SyncProtocol {
    const val VERSION: Byte = 1

    /** Identifiant d'application NFC de Buzzer : F0 (propriétaire) suivi de « BUZZER » en ASCII. */
    val AID = byteArrayOf(0xF0.toByte(), 0x42, 0x55, 0x5A, 0x5A, 0x45, 0x52)

    private const val CLA_ISO: Byte = 0x00
    private const val CLA_PROPRIETARY: Byte = 0x80.toByte()
    private const val INS_SELECT: Byte = 0xA4.toByte()
    const val INS_PING: Byte = 0x10
    const val INS_COMMIT: Byte = 0x20

    const val SW_OK = 0x9000

    /** L'autre téléphone n'est pas sur l'écran Synchroniser. */
    const val SW_NOT_LISTENING = 0x6985
    const val SW_UNKNOWN = 0x6D00

    private const val HELLO_SIZE = 2 + 5 * Long.SIZE_BYTES
    private const val COMMIT_SIZE = 2 + 4 * Long.SIZE_BYTES

    // Commandes (APDU) envoyées par le lecteur

    fun selectApdu(): ByteArray =
        byteArrayOf(CLA_ISO, INS_SELECT, 0x04, 0x00, AID.size.toByte()) + AID + byteArrayOf(0x00)

    fun pingApdu(): ByteArray = byteArrayOf(CLA_PROPRIETARY, INS_PING, 0x00, 0x00, 0x00)

    fun commitApdu(commit: Commit): ByteArray {
        val data = encodeCommit(commit)
        return byteArrayOf(CLA_PROPRIETARY, INS_COMMIT, 0x00, 0x00, data.size.toByte()) + data + byteArrayOf(0x00)
    }

    // Lecture des commandes, côté carte

    fun isSelect(apdu: ByteArray): Boolean =
        apdu.size >= 5 + AID.size &&
            apdu[0] == CLA_ISO &&
            apdu[1] == INS_SELECT &&
            apdu[4].toInt() == AID.size &&
            apdu.copyOfRange(5, 5 + AID.size).contentEquals(AID)

    /** Instruction d'une commande propre à Buzzer, ou null. */
    fun instruction(apdu: ByteArray): Byte? =
        if (apdu.size >= 4 && apdu[0] == CLA_PROPRIETARY) apdu[1] else null

    /** Données d'une commande (après l'en-tête et la longueur), ou null si elle est mal formée. */
    fun commandData(apdu: ByteArray): ByteArray? {
        if (apdu.size < 5) return null
        val length = apdu[4].toInt() and 0xFF
        return if (apdu.size >= 5 + length) apdu.copyOfRange(5, 5 + length) else null
    }

    // Réponses : données suivies d'un mot d'état sur deux octets

    fun response(data: ByteArray, statusWord: Int = SW_OK): ByteArray = data + statusBytes(statusWord)

    fun statusBytes(statusWord: Int): ByteArray = byteArrayOf((statusWord shr 8).toByte(), statusWord.toByte())

    fun statusWord(response: ByteArray): Int =
        if (response.size < 2) -1
        else ((response[response.size - 2].toInt() and 0xFF) shl 8) or (response[response.size - 1].toInt() and 0xFF)

    /** Données d'une réponse réussie, ou null. */
    fun payload(response: ByteArray): ByteArray? =
        if (statusWord(response) == SW_OK) response.copyOfRange(0, response.size - 2) else null

    // Encodage

    fun encodeLong(value: Long): ByteArray = ByteBuffer.allocate(Long.SIZE_BYTES).putLong(value).array()

    fun decodeLong(data: ByteArray): Long? = if (data.size == Long.SIZE_BYTES) ByteBuffer.wrap(data).long else null

    fun encodeHello(hello: Hello): ByteArray = ByteBuffer.allocate(HELLO_SIZE)
        .put(VERSION)
        .put(flag(hello.clock != null))
        .putLong(hello.clock?.sessionId ?: NO_SESSION)
        .putLong(hello.clock?.offsetNanos ?: 0L)
        .putLong(hello.clock?.uncertaintyNanos ?: 0L)
        .putLong(hello.tiebreak)
        .putLong(hello.yieldTo)
        .array()

    /** null si ce n'est pas un état de Buzzer de cette version. */
    fun decodeHello(data: ByteArray): Hello? {
        if (data.size != HELLO_SIZE || data[0] != VERSION) return null
        val buffer = ByteBuffer.wrap(data, 1, HELLO_SIZE - 1)
        val hasClock = buffer.get() == 1.toByte()
        val clock = ClockInfo(buffer.long, buffer.long, buffer.long)
        return Hello(clock.takeIf { hasClock }, tiebreak = buffer.long, yieldTo = buffer.long)
    }

    fun encodeCommit(commit: Commit): ByteArray = ByteBuffer.allocate(COMMIT_SIZE)
        .put(commit.outcome.ordinal.toByte())
        .put(flag(commit.clock != null))
        .putLong(commit.clock?.sessionId ?: NO_SESSION)
        .putLong(commit.clock?.offsetNanos ?: 0L)
        .putLong(commit.clock?.uncertaintyNanos ?: 0L)
        .putLong(commit.otherSessionId)
        .array()

    fun decodeCommit(data: ByteArray): Commit? {
        if (data.size != COMMIT_SIZE) return null
        val buffer = ByteBuffer.wrap(data)
        val outcome = Outcome.entries.getOrNull(buffer.get().toInt()) ?: return null
        val hasClock = buffer.get() == 1.toByte()
        val clock = ClockInfo(buffer.long, buffer.long, buffer.long)
        return Commit(outcome, clock.takeIf { hasClock }, otherSessionId = buffer.long)
    }

    private fun flag(value: Boolean): Byte = if (value) 1 else 0

    // Décision

    /** L'aller-retour le plus court : celui où l'attente a le moins faussé la mesure. */
    fun bestSample(samples: List<Sample>): Sample = samples.minBy { it.rttNanos }

    fun newSessionId(random: Random = Random.Default): Long {
        while (true) {
            val id = random.nextLong()
            if (id != NO_SESSION) return id
        }
    }

    /**
     * Décide, côté lecteur, de ce que deviennent les deux horloges.
     *
     * @param deltaNanos horloge interne de la carte moins celle du lecteur.
     * @param halfRttNanos demi-aller-retour : l'erreur possible de la mesure.
     * @param readerRawNow heure interne du lecteur, pour faire partir une nouvelle horloge de zéro.
     * @param newSessionId identifiant à utiliser si une horloge est créée.
     */
    fun decide(
        reader: Hello,
        card: Hello,
        deltaNanos: Long,
        halfRttNanos: Long,
        readerRawNow: Long,
        newSessionId: Long,
    ): Decision {
        // Même heure commune des deux côtés : lecteur (interne r) = carte (interne r + delta).
        fun forReader(clock: ClockInfo) =
            ClockInfo(clock.sessionId, clock.offsetNanos + deltaNanos, clock.uncertaintyNanos + halfRttNanos)

        fun forCard(clock: ClockInfo) =
            ClockInfo(clock.sessionId, clock.offsetNanos - deltaNanos, clock.uncertaintyNanos + halfRttNanos)

        fun readerJoins(cardClock: ClockInfo) =
            Decision(forReader(cardClock), Outcome.JOINED, NO_SESSION, Commit(Outcome.SHARED, null))

        fun cardJoins(readerClock: ClockInfo) =
            Decision(null, Outcome.SHARED, NO_SESSION, Commit(Outcome.JOINED, forCard(readerClock)))

        val readerClock = reader.clock
        val cardClock = card.clock

        if (readerClock == null && cardClock == null) {
            // Aucune horloge : le tirage au sort désigne celui qui la crée, à zéro maintenant.
            return if (reader.tiebreak >= card.tiebreak) {
                val created = ClockInfo(newSessionId, -readerRawNow, 0)
                Decision(created, Outcome.CREATED, NO_SESSION, Commit(Outcome.CREATED, forCard(created)))
            } else {
                val created = ClockInfo(newSessionId, -(readerRawNow + deltaNanos), 0)
                Decision(forReader(created), Outcome.CREATED, NO_SESSION, Commit(Outcome.CREATED, created))
            }
        }
        if (readerClock == null) return readerJoins(cardClock!!)
        if (cardClock == null) return cardJoins(readerClock)

        if (readerClock.sessionId == cardClock.sessionId) {
            // Même horloge : le plus précis affine l'autre, seulement si c'est vraiment mieux.
            return when {
                cardClock.uncertaintyNanos + halfRttNanos < readerClock.uncertaintyNanos ->
                    Decision(forReader(cardClock), Outcome.SAME, NO_SESSION, Commit(Outcome.SAME, null))
                readerClock.uncertaintyNanos + halfRttNanos < cardClock.uncertaintyNanos ->
                    Decision(null, Outcome.SAME, NO_SESSION, Commit(Outcome.SAME, forCard(readerClock)))
                else ->
                    Decision(null, Outcome.SAME, NO_SESSION, Commit(Outcome.SAME, null))
            }
        }

        // Horloges différentes : celui qui a accepté de céder prend l'horloge de l'autre.
        val readerYields = reader.yieldTo == cardClock.sessionId
        val cardYields = card.yieldTo == readerClock.sessionId
        return when {
            readerYields && cardYields ->
                if (reader.tiebreak < card.tiebreak) readerJoins(cardClock) else cardJoins(readerClock)
            readerYields -> readerJoins(cardClock)
            cardYields -> cardJoins(readerClock)
            else -> Decision(
                null,
                Outcome.CONFLICT,
                cardClock.sessionId,
                Commit(Outcome.CONFLICT, null, otherSessionId = readerClock.sessionId),
            )
        }
    }
}
