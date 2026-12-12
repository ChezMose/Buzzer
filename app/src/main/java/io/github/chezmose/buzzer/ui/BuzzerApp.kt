package io.github.chezmose.buzzer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import io.github.chezmose.buzzer.sound.Sound
import io.github.chezmose.buzzer.ui.share.ShareScreen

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

/** Deux écrans seulement : le buzzer, et le partage par-dessus. */
@Composable
fun BuzzerApp(sound: Sound, onSoundSelected: (Sound) -> Unit, onBuzz: () -> Unit) {
    var sharing by rememberSaveable { mutableStateOf(false) }
    if (sharing) {
        BackHandler { sharing = false }
        ShareScreen(onBack = { sharing = false })
    } else {
        BuzzerScreen(
            sound = sound,
            onSoundSelected = onSoundSelected,
            onBuzz = onBuzz,
            onShare = { sharing = true },
        )
    }
}
