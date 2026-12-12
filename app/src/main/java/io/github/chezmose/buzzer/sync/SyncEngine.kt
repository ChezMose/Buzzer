package io.github.chezmose.buzzer.sync

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/** Dernier résultat de synchronisation, affiché sur l'écran Synchroniser. */
sealed interface SyncStatus {
    data object Idle : SyncStatus
    data class Created(val sessionId: Long) : SyncStatus
    data class Joined(val sessionId: Long) : SyncStatus
    data class Shared(val sessionId: Long) : SyncStatus
    data object Same : SyncStatus
    data class Conflict(val otherSessionId: Long) : SyncStatus

    /** Conflit déjà vu, et ce téléphone a choisi de garder son horloge. */
    data object ConflictKept : SyncStatus
    data class YieldPending(val sessionId: Long) : SyncStatus
    data object Lost : SyncStatus
    data object OtherNotListening : SyncStatus
}

/**
 * Horloge commune de ce téléphone, et synchronisation NFC avec les autres (voir [SyncProtocol]).
 *
 * Partagé entre l'interface (lecteur NFC) et [SyncApduService] (carte NFC), qui tournent dans le même processus.
 * L'horloge est mémorisée jusqu'au redémarrage du téléphone, où son horloge interne repart de zéro.
 */
@SuppressLint("StaticFieldLeak") // seulement le contexte de l'application
object SyncEngine {
    private const val PINGS = 20
    private const val TIMEOUT_MS = 1000
    private const val CARD_ACTIVITY_MS = 400

    private const val KEY_SESSION = "session"
    private const val KEY_OFFSET = "offset"
    private const val KEY_UNCERTAINTY = "uncertainty"
    private const val KEY_SYNCED_AT = "synced_at"
    private const val KEY_BOOT = "boot"

    private val lock = Any()
    private var context: Context? = null
    private lateinit var prefs: SharedPreferences

    private val _clock = MutableStateFlow<SharedClock?>(null)
    val clock: StateFlow<SharedClock?> = _clock.asStateFlow()

    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    /** Un échange est en cours : garder les téléphones collés. */
    private val _exchanging = MutableStateFlow(false)
    val exchanging: StateFlow<Boolean> = _exchanging.asStateFlow()

    /** Session que ce téléphone a accepté de prendre au prochain contact. */
    @Volatile private var yieldTo: Long = NO_SESSION

    /** Conflit que ce téléphone a choisi d'ignorer en gardant son horloge. */
    @Volatile private var keptAgainst: Long = NO_SESSION

    /** L'écran Synchroniser est affiché : sinon, la carte NFC refuse tout échange. */
    @Volatile var listening = false

    private val reading = AtomicBoolean(false)
    val isReading: Boolean get() = reading.get()

    @Volatile private var lastCardCommandAt = 0L

    /** La carte NFC vient de répondre : ne pas passer en lecteur au milieu d'un échange. */
    fun cardRecentlyActive(): Boolean = SystemClock.elapsedRealtime() - lastCardCommandAt < CARD_ACTIVITY_MS

    fun init(appContext: Context) {
        synchronized(lock) {
            if (context != null) return
            context = appContext.applicationContext
            prefs = appContext.getSharedPreferences("sync", Context.MODE_PRIVATE)
            _clock.value = load()
        }
    }

    /** Horloge interne : monotone, ne bouge pas quand on change l'heure du téléphone. */
    fun rawNow(): Long = SystemClock.elapsedRealtimeNanos()

    /** Horloge interne au moment d'un événement tactile, daté dans la base de temps des événements. */
    fun rawFromUptime(uptimeMillis: Long): Long =
        (uptimeMillis + SystemClock.elapsedRealtime() - SystemClock.uptimeMillis()) * 1_000_000

    // Actions de l'utilisateur

    /** Lance une nouvelle horloge sur ce téléphone, à zéro. */
    fun startClock() = synchronized(lock) {
        val now = rawNow()
        setClock(SharedClock(SyncProtocol.newSessionId(), -now, 0, now))
        _status.value = SyncStatus.Idle
    }

    fun forgetClock() = synchronized(lock) {
        setClock(null)
        _status.value = SyncStatus.Idle
    }

    /** Conflit : prendre l'horloge de l'autre téléphone au prochain contact. */
    fun yieldTo(sessionId: Long) {
        yieldTo = sessionId
        _status.value = SyncStatus.YieldPending(sessionId)
    }

    /** Conflit : garder son horloge, sans redemander tant que les téléphones restent collés. */
    fun keepMine(otherSessionId: Long) {
        keptAgainst = otherSessionId
        _status.value = SyncStatus.ConflictKept
    }

    // Rôle lecteur : mène l'échange et décide

    /** Échange avec le téléphone touché. Bloquant : à appeler hors du fil principal. */
    fun runReader(tag: Tag) {
        if (!listening || !reading.compareAndSet(false, true)) return
        try {
            val isoDep = IsoDep.get(tag) ?: return
            isoDep.use { exchangeAsReader(it) }
        } catch (_: IOException) {
            if (_exchanging.value) _status.value = SyncStatus.Lost
        } finally {
            _exchanging.value = false
            reading.set(false)
        }
    }

    private fun exchangeAsReader(isoDep: IsoDep) {
        isoDep.connect()
        isoDep.timeout = TIMEOUT_MS

        val selected = isoDep.transceive(SyncProtocol.selectApdu())
        if (SyncProtocol.statusWord(selected) == SyncProtocol.SW_NOT_LISTENING) {
            _status.value = SyncStatus.OtherNotListening
            return
        }
        // Pas un téléphone avec Buzzer (une carte bancaire, par exemple) : ignorer.
        val remote = SyncProtocol.payload(selected)?.let(SyncProtocol::decodeHello) ?: return
        _exchanging.value = true

        val local = localHello()
        val samples = List(PINGS) {
            val sent = rawNow()
            val response = isoDep.transceive(SyncProtocol.pingApdu())
            val received = rawNow()
            val remoteNanos = SyncProtocol.payload(response)?.let(SyncProtocol::decodeLong)
                ?: throw IOException("Réponse PING invalide")
            Sample(sent, remoteNanos, received)
        }
        val best = SyncProtocol.bestSample(samples)
        val decision = SyncProtocol.decide(
            reader = local,
            card = remote,
            deltaNanos = best.deltaNanos,
            halfRttNanos = best.rttNanos / 2,
            readerRawNow = rawNow(),
            newSessionId = SyncProtocol.newSessionId(),
        )
        val ack = isoDep.transceive(SyncProtocol.commitApdu(decision.commit))
        if (SyncProtocol.payload(ack) == null) throw IOException("COMMIT refusé")
        applyOutcome(decision.readerOutcome, decision.readerClock, decision.readerOtherSessionId)
    }

    // Rôle carte : répond au lecteur (appelé par SyncApduService, sur le fil principal)

    fun processCommand(apdu: ByteArray): ByteArray {
        lastCardCommandAt = SystemClock.elapsedRealtime()
        if (!listening) return SyncProtocol.statusBytes(SyncProtocol.SW_NOT_LISTENING)
        if (SyncProtocol.isSelect(apdu)) {
            _exchanging.value = true
            return SyncProtocol.response(SyncProtocol.encodeHello(localHello()))
        }
        return when (SyncProtocol.instruction(apdu)) {
            // L'heure d'abord : la mesure doit être la plus proche possible de la réception.
            SyncProtocol.INS_PING -> SyncProtocol.response(SyncProtocol.encodeLong(rawNow()))
            SyncProtocol.INS_COMMIT -> {
                val commit = SyncProtocol.commandData(apdu)?.let(SyncProtocol::decodeCommit)
                    ?: return SyncProtocol.statusBytes(SyncProtocol.SW_UNKNOWN)
                applyOutcome(commit.outcome, commit.clock, commit.otherSessionId)
                _exchanging.value = false
                SyncProtocol.statusBytes(SyncProtocol.SW_OK)
            }
            else -> SyncProtocol.statusBytes(SyncProtocol.SW_UNKNOWN)
        }
    }

    /** Le lecteur s'est éloigné. */
    fun onCardDeactivated() {
        if (_exchanging.value) {
            _exchanging.value = false
            _status.value = SyncStatus.Lost
        }
    }

    // État partagé

    private fun localHello(): Hello = synchronized(lock) {
        Hello(_clock.value?.info, tiebreak = Random.nextLong(), yieldTo = yieldTo)
    }

    private fun applyOutcome(outcome: Outcome, newClock: ClockInfo?, otherSessionId: Long) = synchronized(lock) {
        if (newClock != null) {
            setClock(SharedClock(newClock.sessionId, newClock.offsetNanos, newClock.uncertaintyNanos, rawNow()))
        }
        val sessionId = _clock.value?.sessionId ?: NO_SESSION
        val previous = _status.value
        _status.value = when (outcome) {
            Outcome.CREATED -> SyncStatus.Created(sessionId)
            Outcome.JOINED -> SyncStatus.Joined(sessionId)
            Outcome.SHARED -> SyncStatus.Shared(sessionId)
            // Téléphones restés collés après une synchronisation : garder le message de réussite.
            Outcome.SAME -> when (previous) {
                is SyncStatus.Created, is SyncStatus.Joined, is SyncStatus.Shared -> previous
                else -> SyncStatus.Same
            }
            Outcome.CONFLICT ->
                if (otherSessionId == keptAgainst) SyncStatus.ConflictKept else SyncStatus.Conflict(otherSessionId)
        }
    }

    private fun setClock(clock: SharedClock?) {
        if (clock?.sessionId != _clock.value?.sessionId) {
            yieldTo = NO_SESSION
            keptAgainst = NO_SESSION
        }
        _clock.value = clock
        prefs.edit {
            if (clock == null) {
                clear()
            } else {
                putLong(KEY_SESSION, clock.sessionId)
                putLong(KEY_OFFSET, clock.offsetNanos)
                putLong(KEY_UNCERTAINTY, clock.uncertaintyNanos)
                putLong(KEY_SYNCED_AT, clock.syncedAtNanos)
                putInt(KEY_BOOT, bootCount())
            }
        }
    }

    /** Horloge mémorisée, sauf si le téléphone a redémarré depuis : son horloge interne est repartie de zéro. */
    private fun load(): SharedClock? {
        if (!prefs.contains(KEY_SESSION)) return null
        val syncedAt = prefs.getLong(KEY_SYNCED_AT, 0)
        if (prefs.getInt(KEY_BOOT, -1) != bootCount() || syncedAt > rawNow()) return null
        return SharedClock(
            sessionId = prefs.getLong(KEY_SESSION, NO_SESSION),
            offsetNanos = prefs.getLong(KEY_OFFSET, 0),
            uncertaintyNanos = prefs.getLong(KEY_UNCERTAINTY, 0),
            syncedAtNanos = syncedAt,
        )
    }

    private fun bootCount(): Int =
        context?.let { Settings.Global.getInt(it.contentResolver, Settings.Global.BOOT_COUNT, -1) } ?: -1
}
