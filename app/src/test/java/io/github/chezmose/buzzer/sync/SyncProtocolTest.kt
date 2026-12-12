package io.github.chezmose.buzzer.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncProtocolTest {
    // Situation commune : horloge interne du lecteur à 1 000 000, celle de la carte en avance de 500 000.
    private val readerNow = 1_000_000L
    private val delta = 500_000L
    private val halfRtt = 3_000L
    private val newId = 42L

    private fun decide(reader: Hello, card: Hello) =
        SyncProtocol.decide(reader, card, delta, halfRtt, readerNow, newId)

    /** Heure commune du lecteur et de la carte au même instant. */
    private fun readerTime(clock: ClockInfo) = readerNow + clock.offsetNanos
    private fun cardTime(clock: ClockInfo) = readerNow + delta + clock.offsetNanos

    @Test
    fun `aucune horloge : une nouvelle, à zéro, identique des deux côtés`() {
        listOf(5L to 3L, 3L to 5L).forEach { (readerTiebreak, cardTiebreak) ->
            val decision = decide(Hello(null, readerTiebreak), Hello(null, cardTiebreak))
            val readerClock = decision.readerClock!!
            val cardClock = decision.commit.clock!!
            assertEquals(Outcome.CREATED, decision.readerOutcome)
            assertEquals(Outcome.CREATED, decision.commit.outcome)
            assertEquals(newId, readerClock.sessionId)
            assertEquals(newId, cardClock.sessionId)
            assertEquals(0L, readerTime(readerClock))
            assertEquals(0L, cardTime(cardClock))
            // Le gagnant du tirage est l'origine, l'autre hérite de l'erreur de mesure.
            assertEquals(setOf(0L, halfRtt), setOf(readerClock.uncertaintyNanos, cardClock.uncertaintyNanos))
        }
    }

    @Test
    fun `seule la carte a une horloge : le lecteur la prend`() {
        val cardClock = ClockInfo(7, offsetNanos = 123_456, uncertaintyNanos = 2_000)
        val decision = decide(Hello(null, 1), Hello(cardClock, 2))
        assertEquals(Outcome.JOINED, decision.readerOutcome)
        assertEquals(Outcome.SHARED, decision.commit.outcome)
        assertNull(decision.commit.clock)
        val readerClock = decision.readerClock!!
        assertEquals(7L, readerClock.sessionId)
        assertEquals(cardTime(cardClock), readerTime(readerClock))
        assertEquals(2_000 + halfRtt, readerClock.uncertaintyNanos)
    }

    @Test
    fun `seul le lecteur a une horloge : la carte la prend`() {
        val readerClock = ClockInfo(7, offsetNanos = -999, uncertaintyNanos = 0)
        val decision = decide(Hello(readerClock, 1), Hello(null, 2))
        assertEquals(Outcome.SHARED, decision.readerOutcome)
        assertEquals(Outcome.JOINED, decision.commit.outcome)
        assertNull(decision.readerClock)
        val cardClock = decision.commit.clock!!
        assertEquals(7L, cardClock.sessionId)
        assertEquals(readerTime(readerClock), cardTime(cardClock))
        assertEquals(halfRtt, cardClock.uncertaintyNanos)
    }

    @Test
    fun `même horloge : la plus précise affine l'autre, seulement si c'est mieux`() {
        val precise = ClockInfo(7, offsetNanos = 0, uncertaintyNanos = 1_000)
        val rough = ClockInfo(7, offsetNanos = -400_000, uncertaintyNanos = 20_000)

        val readerRefined = decide(Hello(rough, 1), Hello(precise, 2))
        assertEquals(Outcome.SAME, readerRefined.readerOutcome)
        assertEquals(cardTime(precise), readerTime(readerRefined.readerClock!!))
        assertNull(readerRefined.commit.clock)

        val cardRefined = decide(Hello(precise, 1), Hello(rough, 2))
        assertNull(cardRefined.readerClock)
        assertEquals(readerTime(precise), cardTime(cardRefined.commit.clock!!))

        val equal = decide(Hello(precise, 1), Hello(precise.copy(uncertaintyNanos = 2_000), 2))
        assertNull(equal.readerClock)
        assertNull(equal.commit.clock)
        assertEquals(Outcome.SAME, equal.commit.outcome)
    }

    @Test
    fun `horloges différentes sans accord : conflit des deux côtés`() {
        val decision = decide(Hello(ClockInfo(1, 0, 0), 1), Hello(ClockInfo(2, 0, 0), 2))
        assertEquals(Outcome.CONFLICT, decision.readerOutcome)
        assertEquals(2L, decision.readerOtherSessionId)
        assertEquals(Outcome.CONFLICT, decision.commit.outcome)
        assertEquals(1L, decision.commit.otherSessionId)
        assertNull(decision.readerClock)
        assertNull(decision.commit.clock)
    }

    @Test
    fun `horloges différentes : celui qui a accepté de céder prend celle de l'autre`() {
        val mine = ClockInfo(1, 10, 0)
        val theirs = ClockInfo(2, 20_000, 0)

        val readerYields = decide(Hello(mine, 1, yieldTo = 2), Hello(theirs, 2))
        assertEquals(Outcome.JOINED, readerYields.readerOutcome)
        assertEquals(2L, readerYields.readerClock!!.sessionId)

        val cardYields = decide(Hello(mine, 1), Hello(theirs, 2, yieldTo = 1))
        assertEquals(Outcome.JOINED, cardYields.commit.outcome)
        assertEquals(1L, cardYields.commit.clock!!.sessionId)

        // Accord pour une autre session : ne compte pas.
        val elsewhere = decide(Hello(mine, 1, yieldTo = 99), Hello(theirs, 2))
        assertEquals(Outcome.CONFLICT, elsewhere.readerOutcome)
    }

    @Test
    fun `les deux acceptent de céder : le tirage au sort départage`() {
        val mine = ClockInfo(1, 0, 0)
        val theirs = ClockInfo(2, 0, 0)
        val readerLoses = decide(Hello(mine, 1, yieldTo = 2), Hello(theirs, 9, yieldTo = 1))
        assertEquals(Outcome.JOINED, readerLoses.readerOutcome)
        val readerWins = decide(Hello(mine, 9, yieldTo = 2), Hello(theirs, 1, yieldTo = 1))
        assertEquals(Outcome.SHARED, readerWins.readerOutcome)
    }

    @Test
    fun `l'aller-retour le plus court est retenu`() {
        val samples = listOf(
            Sample(sentNanos = 0, remoteNanos = 5_000_500, receivedNanos = 9_000),
            Sample(sentNanos = 100, remoteNanos = 5_001_100, receivedNanos = 2_100),
            Sample(sentNanos = 200, remoteNanos = 5_009_000, receivedNanos = 20_200),
        )
        val best = SyncProtocol.bestSample(samples)
        assertEquals(2_000L, best.rttNanos)
        assertEquals(5_000_000L, best.deltaNanos)
    }

    @Test
    fun `les messages survivent au transport`() {
        val hello = Hello(ClockInfo(-7, Long.MIN_VALUE + 1, 12_345), tiebreak = -1, yieldTo = 99)
        assertEquals(hello, SyncProtocol.decodeHello(SyncProtocol.encodeHello(hello)))
        val empty = Hello(null, tiebreak = 5)
        assertEquals(empty, SyncProtocol.decodeHello(SyncProtocol.encodeHello(empty)))

        Outcome.entries.forEach { outcome ->
            val commit = Commit(outcome, ClockInfo(3, -4, 5), otherSessionId = 6)
            assertEquals(commit, SyncProtocol.decodeCommit(SyncProtocol.encodeCommit(commit)))
        }
        val noClock = Commit(Outcome.SAME, null)
        assertEquals(noClock, SyncProtocol.decodeCommit(SyncProtocol.encodeCommit(noClock)))

        assertEquals(-42L, SyncProtocol.decodeLong(SyncProtocol.encodeLong(-42)))
    }

    @Test
    fun `les commandes se reconnaissent côté carte`() {
        assertTrue(SyncProtocol.isSelect(SyncProtocol.selectApdu()))
        assertEquals(SyncProtocol.INS_PING, SyncProtocol.instruction(SyncProtocol.pingApdu()))

        val commit = Commit(Outcome.JOINED, ClockInfo(1, 2, 3))
        val apdu = SyncProtocol.commitApdu(commit)
        assertEquals(SyncProtocol.INS_COMMIT, SyncProtocol.instruction(apdu))
        assertEquals(commit, SyncProtocol.decodeCommit(SyncProtocol.commandData(apdu)!!))

        // Sélection d'une autre application (une carte bancaire, par exemple) : pas pour Buzzer.
        val otherSelect = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, 0x02, 0x01, 0x02, 0x00)
        assertTrue(!SyncProtocol.isSelect(otherSelect))
    }

    @Test
    fun `réponses et mots d'état`() {
        val ok = SyncProtocol.response(byteArrayOf(1, 2))
        assertEquals(SyncProtocol.SW_OK, SyncProtocol.statusWord(ok))
        assertArrayEquals(byteArrayOf(1, 2), SyncProtocol.payload(ok))

        val refused = SyncProtocol.statusBytes(SyncProtocol.SW_NOT_LISTENING)
        assertEquals(SyncProtocol.SW_NOT_LISTENING, SyncProtocol.statusWord(refused))
        assertNull(SyncProtocol.payload(refused))
        assertNull(SyncProtocol.decodeHello(byteArrayOf(9, 9)))
    }

    @Test
    fun `identifiant de session jamais nul`() {
        repeat(1000) { assertNotEquals(NO_SESSION, SyncProtocol.newSessionId()) }
    }

    @Test
    fun `nom d'horloge stable, même pour un identifiant négatif`() {
        assertEquals(Session.of(123), Session.of(123))
        assertNotNull(Session.of(Long.MIN_VALUE))
        assertNotNull(Session.of(-1))
        val names = (0L until 96L).map { Session.of(it).let { s -> s.animal to s.colorName } }.toSet()
        assertEquals(96, names.size)
    }

    @Test
    fun `heure lisible au millième`() {
        assertEquals("00:00,000", formatClock(0))
        assertEquals("01:02,345", formatClock(62_345_000_000))
        assertEquals("1:00:00,007", formatClock(3_600_007_000_000))
        assertEquals("00:00,000", formatClock(-5))
    }
}
