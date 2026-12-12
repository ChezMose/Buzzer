package io.github.chezmose.buzzer.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import io.github.chezmose.buzzer.R
import io.github.chezmose.buzzer.sound.Sound

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuzzerScreen(
    sound: Sound,
    onSoundSelected: (Sound) -> Unit,
    onBuzz: () -> Unit,
    onShare: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    SoundMenu(sound = sound, onSoundSelected = onSoundSelected)
                    TextButton(onClick = onShare) {
                        Icon(Icons.Filled.Share, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Partager")
                    }
                },
            )
        },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            BigRedButton(onPress = onBuzz, modifier = Modifier.size(min(maxWidth, maxHeight)))
        }
    }
}

/** Menu « Son » : choisir un des sons, coché quand il est choisi. Le choisir le fait entendre. */
@Composable
private fun SoundMenu(sound: Sound, onSoundSelected: (Sound) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) {
            Text("Son")
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            Sound.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        expanded = false
                        onSoundSelected(option)
                    },
                    leadingIcon = {
                        if (option == sound) {
                            Icon(Icons.Filled.Check, contentDescription = "Son choisi")
                        } else {
                            Spacer(Modifier.size(24.dp))
                        }
                    },
                )
            }
        }
    }
}

/**
 * Gros bouton rouge sur son socle, vu de trois quarts.
 * Le buzz part dès que le doigt touche le bouton, sans attendre qu'il le relâche.
 */
@Composable
private fun BigRedButton(onPress: () -> Unit, modifier: Modifier = Modifier) {
    val currentOnPress by rememberUpdatedState(onPress)
    var pressed by remember { mutableStateOf(false) }
    // 0 : bouton relevé, 1 : bouton enfoncé.
    val depression by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(durationMillis = 60),
        label = "depression",
    )

    Canvas(
        modifier
            .semantics {
                role = Role.Button
                contentDescription = "Buzzer"
                onClick { currentOnPress(); true }
            }
            .pointerInput(Unit) {
                // Lecture directe du toucher : le buzz part pendant le traitement de l'appui lui-même,
                // sans passer par le détecteur de gestes (qui peut décaler d'une image).
                awaitEachGesture {
                    awaitFirstDown()
                    currentOnPress()
                    pressed = true
                    waitForUpOrCancellation()
                    pressed = false
                }
            },
    ) {
        val radius = size.minDimension / 2
        // Socle
        drawCircle(Color(0xFF2E2E2E), radius, center)
        drawCircle(Color(0xFF4A4A4A), radius * 0.93f, center)

        val buttonRadius = radius * 0.80f
        // Hauteur du bouton au-dessus du socle : il s'enfonce quand on appuie.
        val lift = buttonRadius * (0.10f - 0.08f * depression)
        val base = center + Offset(0f, buttonRadius * 0.05f)
        val top = base - Offset(0f, lift)

        // Flanc du bouton, visible sous le dessus
        drawCircle(Color(0xFF7F0000), buttonRadius, base)

        // Dessus, éclairé en haut à gauche, un peu plus sombre quand il est enfoncé
        val shade = 0.25f * depression
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    lerp(Color(0xFFFF6E66), Color.Black, shade),
                    lerp(Color(0xFFE53935), Color.Black, shade),
                    lerp(Color(0xFFB71C1C), Color.Black, shade),
                ),
                center = top + Offset(-buttonRadius * 0.3f, -buttonRadius * 0.35f),
                radius = buttonRadius * 1.4f,
            ),
            radius = buttonRadius,
            center = top,
        )

        // Reflet
        val glare = Size(buttonRadius * 0.55f, buttonRadius * 0.3f)
        drawOval(
            color = Color.White.copy(alpha = 0.22f * (1 - depression * 0.5f)),
            topLeft = top + Offset(-buttonRadius * 0.6f, -buttonRadius * 0.7f),
            size = glare,
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun BuzzerScreenPreview() {
    BuzzerTheme {
        BuzzerScreen(sound = Sound.BUZZER, onSoundSelected = {}, onBuzz = {}, onShare = {})
    }
}
