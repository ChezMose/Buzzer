package io.github.chezmose.buzzer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import io.github.chezmose.buzzer.sound.Sound
import io.github.chezmose.buzzer.sync.SyncEngine
import io.github.chezmose.buzzer.ui.share.ShareScreen
import io.github.chezmose.buzzer.ui.sync.SyncScreen

private val BuzzerColors = darkColorScheme(
    primary = Color(0xFFFF8A80),
    background = Color(0xFF121212),
    surface = Color(0xFF121212),
)

/** Thème sombre, pour que le bouton rouge ressorte. */
@Composable
fun BuzzerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = BuzzerColors, content = content)
}

private enum class Screen { BUZZER, SYNC, SHARE }

/**
 * Le buzzer, et par-dessus les écrans Synchroniser et Partager.
 *
 * Synchronisé, le premier appui fige l'heure du buzz sur l'horloge commune et verrouille le buzzer :
 * les appuis suivants ne font rien (ni son, ni nouvelle heure) jusqu'à « Réarmer ».
 */
@Composable
fun BuzzerApp(sound: Sound, onSoundSelected: (Sound) -> Unit, onBuzz: () -> Unit) {
    var screen by rememberSaveable { mutableStateOf(Screen.BUZZER) }
    val clock by SyncEngine.clock.collectAsState()

    // Dernier buzz : l'horloge sur laquelle il a eu lieu, et son heure sur cette horloge.
    var buzzSession by rememberSaveable { mutableStateOf<Long?>(null) }
    var buzzTime by rememberSaveable { mutableStateOf<Long?>(null) }
    // Un buzz sur une autre horloge ne compte plus.
    val buzzedAt = buzzTime.takeIf { buzzSession != null && buzzSession == clock?.sessionId }

    when (screen) {
        Screen.SHARE -> {
            BackHandler { screen = Screen.BUZZER }
            ShareScreen(onBack = { screen = Screen.BUZZER })
        }
        Screen.SYNC -> {
            BackHandler { screen = Screen.BUZZER }
            SyncScreen(onBack = { screen = Screen.BUZZER })
        }
        Screen.BUZZER -> BuzzerScreen(
            sound = sound,
            onSoundSelected = onSoundSelected,
            clock = clock,
            buzzedAt = buzzedAt,
            onPress = { uptimeMillis ->
                // Lire l'état au moment de l'appui, pas celui de la dernière recomposition :
                // deux appuis dans la même image ne doivent pas buzzer deux fois.
                val current = clock
                when {
                    current == null -> onBuzz()
                    buzzTime == null || buzzSession != current.sessionId -> {
                        buzzSession = current.sessionId
                        buzzTime = current.at(SyncEngine.rawFromUptime(uptimeMillis))
                        onBuzz()
                    }
                    else -> Unit // verrouillé jusqu'à « Réarmer »
                }
            },
            onRearm = {
                buzzSession = null
                buzzTime = null
            },
            onSync = { screen = Screen.SYNC },
            onShare = { screen = Screen.SHARE },
        )
    }
}
