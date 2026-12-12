package io.github.chezmose.buzzer.sync

import android.nfc.cardemulation.HostApduService
import android.os.Bundle

/**
 * Rôle « carte sans contact » de la synchronisation : répond au téléphone qui joue le lecteur.
 * Android l'appelle quand un lecteur sélectionne l'identifiant de Buzzer ([SyncProtocol.AID]).
 */
class SyncApduService : HostApduService() {
    override fun onCreate() {
        super.onCreate()
        SyncEngine.init(this)
    }

    override fun processCommandApdu(commandApdu: ByteArray, extras: Bundle?): ByteArray =
        SyncEngine.processCommand(commandApdu)

    override fun onDeactivated(reason: Int) {
        SyncEngine.onCardDeactivated()
    }
}
