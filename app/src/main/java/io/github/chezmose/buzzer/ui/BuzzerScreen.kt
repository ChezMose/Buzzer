package io.github.chezmose.buzzer.ui

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import io.github.chezmose.buzzer.sound.Sound
import io.github.chezmose.buzzer.sync.SharedClock
import io.github.chezmose.buzzer.sync.formatClock

/**
 * Écran principal. Sans horloge commune, le bouton buzze à chaque appui.
 * Synchronisé ([clock] non nul), il affiche l'horloge, fige l'heure du premier buzz ([buzzedAt])
 * et reste verrouillé jusqu'à « Réarmer ».
 */
@Composable
fun BuzzerScreen(
    sound: Sound,
    onSoundSelected: (Sound) -> Unit,
    clock: SharedClock?,
    buzzedAt: Long?,
    onPress: (uptimeMillis: Long) -> Unit,
    onRearm: () -> Unit,
    onSync: () -> Unit,
    onShare: () -> Unit,
) {
    Scaffold(
        topBar = { TopMenu(sound = sound, onSoundSelected = onSoundSelected, onSync = onSync, onShare = onShare) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (clock != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SessionChip(clock.session)
                    RunningClock(clock, style = MaterialTheme.typography.titleLarge)
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = if (buzzedAt != null) "Buzz à ${formatClock(buzzedAt)}" else "Prêt à buzzer",
                    style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Monospace),
                    color = if (buzzedAt != null) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                BigRedButton(
                    locked = clock != null && buzzedAt != null,
                    onPress = onPress,
                    modifier = Modifier.size(min(maxWidth, maxHeight)),
                )
            }
            if (clock != null) {
                Button(
                    onClick = onRearm,
                    enabled = buzzedAt != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Text("Réarmer", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

/** Barre du haut : trois entrées réparties sur la largeur. */
@Composable
private fun TopMenu(sound: Sound, onSoundSelected: (Sound) -> Unit, onSync: () -> Unit, onShare: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(64.dp)
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SoundMenu(sound = sound, onSoundSelected = onSoundSelected)
            TextButton(onClick = onSync) { Text("Synchroniser") }
            TextButton(onClick = onShare) { Text("Partager") }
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
 * Le buzz part dès que le doigt touche le bouton, sans attendre qu'il le relâche ; [onPress] reçoit l'heure
 * du toucher fournie par l'écran tactile (base `SystemClock.uptimeMillis`).
 * Verrouillé ([locked]), il est grisé et ne réagit plus.
 */
@Composable
private fun BigRedButton(locked: Boolean, onPress: (uptimeMillis: Long) -> Unit, modifier: Modifier = Modifier) {
    val currentOnPress by rememberUpdatedState(onPress)
    val currentLocked by rememberUpdatedState(locked)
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
                contentDescription = if (locked) "Buzzer verrouillé" else "Buzzer"
                onClick { currentOnPress(SystemClock.uptimeMillis()); true }
            }
            .pointerInput(Unit) {
                // Lecture directe du toucher : le buzz part pendant le traitement de l'appui lui-même,
                // sans passer par le détecteur de gestes (qui peut décaler d'une image).
                awaitEachGesture {
                    val down = awaitFirstDown()
                    currentOnPress(down.uptimeMillis)
                    if (!currentLocked) {
                        pressed = true
                        waitForUpOrCancellation()
                        pressed = false
                    }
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

        // Verrouillé : couleurs ternies vers le gris.
        val dim = if (locked) 0.7f else 0f
        fun tint(color: Color) = lerp(color, Color(0xFF555555), dim)

        // Flanc du bouton, visible sous le dessus
        drawCircle(tint(Color(0xFF7F0000)), buttonRadius, base)

        // Dessus, éclairé en haut à gauche, un peu plus sombre quand il est enfoncé
        val shade = 0.25f * depression
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    lerp(tint(Color(0xFFFF6E66)), Color.Black, shade),
                    lerp(tint(Color(0xFFE53935)), Color.Black, shade),
                    lerp(tint(Color(0xFFB71C1C)), Color.Black, shade),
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
        BuzzerScreen(
            sound = Sound.BUZZER,
            onSoundSelected = {},
            clock = null,
            buzzedAt = null,
            onPress = {},
            onRearm = {},
            onSync = {},
            onShare = {},
        )
    }
}
