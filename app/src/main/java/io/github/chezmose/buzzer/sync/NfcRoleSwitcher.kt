package io.github.chezmose.buzzer.sync

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * Fait alterner ce téléphone entre lecteur NFC et carte NFC, à un rythme aléatoire, tant que l'écran
 * Synchroniser est affiché. Deux téléphones collés finissent ainsi par avoir des rôles complémentaires,
 * sans que personne ait à choisir.
 *
 * Pendant la phase « carte », Android cherche quand même des cartes : la répartition au premier plan
 * ([NfcAdapter.enableForegroundDispatch]) récupère l'autre téléphone s'il le trouve, au lieu d'afficher
 * « type de tag non pris en charge », et l'activité lance l'échange ([SyncEngine.runReader]).
 */
class NfcRoleSwitcher(private val activity: Activity, private val adapter: NfcAdapter) {
    private val canEmulateCard =
        activity.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)

    /** Tourne jusqu'à l'annulation (l'écran quitte le premier plan). */
    suspend fun run() {
        SyncEngine.listening = true
        enableForegroundDispatch()
        try {
            if (!canEmulateCard) {
                // Sans émulation de carte, ce téléphone ne peut être que lecteur.
                readerOn()
                awaitCancellation()
            }
            while (true) {
                readerOn()
                delay(phaseMillis())
                while (SyncEngine.isReading) delay(POLL_MS)

                readerOff()
                delay(phaseMillis())
                while (SyncEngine.cardRecentlyActive()) delay(POLL_MS)
            }
        } finally {
            readerOff()
            runCatching { adapter.disableForegroundDispatch(activity) }
            SyncEngine.listening = false
        }
    }

    private fun readerOn() {
        adapter.enableReaderMode(
            activity,
            { tag -> SyncEngine.runReader(tag) },
            NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
            null,
        )
    }

    private fun readerOff() {
        runCatching { adapter.disableReaderMode(activity) }
    }

    private fun enableForegroundDispatch() {
        val intent = Intent(activity, activity.javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        // Modifiable : Android y ajoute le tag découvert.
        val pending = PendingIntent.getActivity(activity, 0, intent, PendingIntent.FLAG_MUTABLE)
        runCatching { adapter.enableForegroundDispatch(activity, pending, null, null) }
    }

    private fun phaseMillis(): Long = Random.nextLong(250, 700)

    private companion object {
        const val POLL_MS = 50L
    }
}
