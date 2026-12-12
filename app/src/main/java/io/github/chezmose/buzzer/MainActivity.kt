package io.github.chezmose.buzzer

import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import io.github.chezmose.buzzer.sound.BuzzerPlayer
import io.github.chezmose.buzzer.sound.SoundSettings
import io.github.chezmose.buzzer.sync.SyncEngine
import io.github.chezmose.buzzer.ui.BuzzerApp
import io.github.chezmose.buzzer.ui.BuzzerTheme
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    private lateinit var player: BuzzerPlayer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Interface toujours sombre : icônes claires dans les barres système.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        // Les touches de volume règlent le volume du buzz, même quand aucun son ne joue.
        volumeControlStream = AudioManager.STREAM_MUSIC
        SyncEngine.init(this)
        player = BuzzerPlayer(this)
        val settings = SoundSettings(this)
        setContent {
            var sound by remember { mutableStateOf(settings.sound) }
            BuzzerTheme {
                BuzzerApp(
                    sound = sound,
                    onSoundSelected = {
                        sound = it
                        settings.sound = it
                        player.play(it) // pour l'entendre en le choisissant
                    },
                    onBuzz = { player.play(sound) },
                )
            }
        }
    }

    // La sortie audio reste ouverte seulement quand l'app est visible.
    override fun onStart() {
        super.onStart()
        player.start()
    }

    override fun onStop() {
        player.stop()
        super.onStop()
    }

    /**
     * Synchronisation : pendant sa phase « carte », l'écran Synchroniser récupère ici l'autre téléphone
     * quand Android le détecte (voir NfcRoleSwitcher), et l'échange démarre comme en phase « lecteur ».
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val tag = IntentCompat.getParcelableExtra(intent, NfcAdapter.EXTRA_TAG, Tag::class.java) ?: return
        thread(name = "buzzer-nfc") { SyncEngine.runReader(tag) }
    }
}
