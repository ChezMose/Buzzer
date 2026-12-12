package io.github.chezmose.buzzer.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.chezmose.buzzer.sync.Session
import io.github.chezmose.buzzer.sync.SharedClock
import io.github.chezmose.buzzer.sync.SyncEngine
import io.github.chezmose.buzzer.sync.formatClock

/** Nom de l'horloge sur sa couleur : les téléphones d'une même horloge affichent la même étiquette. */
@Composable
fun SessionChip(session: Session, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.titleMedium) {
    Surface(modifier = modifier, shape = RoundedCornerShape(50), color = Color(session.color)) {
        Text(
            session.label,
            style = style,
            color = Color.Black,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

/** Heure commune qui défile, au millième, mise à jour à chaque image. */
@Composable
fun RunningClock(clock: SharedClock, style: TextStyle, modifier: Modifier = Modifier) {
    val now by produceState(clock.at(SyncEngine.rawNow()), clock) {
        while (true) {
            withFrameNanos { value = clock.at(SyncEngine.rawNow()) }
        }
    }
    Text(formatClock(now), style = style.copy(fontFamily = FontFamily.Monospace), modifier = modifier)
}
