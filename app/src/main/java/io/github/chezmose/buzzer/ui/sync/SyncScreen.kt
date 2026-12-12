package io.github.chezmose.buzzer.ui.sync

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.nfc.NfcAdapter
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.chezmose.buzzer.sync.NfcRoleSwitcher
import io.github.chezmose.buzzer.sync.Session
import io.github.chezmose.buzzer.sync.SharedClock
import io.github.chezmose.buzzer.sync.SyncEngine
import io.github.chezmose.buzzer.sync.SyncStatus
import io.github.chezmose.buzzer.ui.RunningClock
import io.github.chezmose.buzzer.ui.SessionChip
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val adapter = remember(context) { NfcAdapter.getDefaultAdapter(context) }
    val lifecycleOwner = LocalLifecycleOwner.current

    // L'utilisateur peut activer le NFC dans les réglages puis revenir : revérifier au retour.
    var nfcEnabled by remember { mutableStateOf(adapter?.isEnabled == true) }
    DisposableEffect(lifecycleOwner, adapter) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) nfcEnabled = adapter?.isEnabled == true
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Le NFC n'écoute que sur cet écran, et seulement au premier plan.
    if (adapter != null && activity != null && nfcEnabled) {
        LaunchedEffect(lifecycleOwner, adapter, activity) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                NfcRoleSwitcher(activity, adapter).run()
            }
        }
    }

    val clock by SyncEngine.clock.collectAsState()
    val status by SyncEngine.status.collectAsState()
    val exchanging by SyncEngine.exchanging.collectAsState()
    var confirmForget by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Synchroniser") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ClockPanel(clock)

            when {
                adapter == null -> Notice("Ce téléphone n'a pas de NFC : il ne peut pas se synchroniser.")
                !nfcEnabled -> {
                    Notice("Le NFC est désactivé. Active-le pour synchroniser ce téléphone.")
                    Button(onClick = { context.openNfcSettings() }) { Text("Activer le NFC") }
                }
                else -> {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Colle ce téléphone dos à dos avec un autre, ouvert lui aussi sur cet écran, " +
                                "et garde-les collés une seconde.",
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                    val message = if (exchanging) "Synchronisation… garde les téléphones collés." else statusText(status)
                    if (message != null) {
                        Text(
                            message,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            if (clock == null) {
                Button(onClick = SyncEngine::startClock) { Text("Lancer une horloge") }
            } else {
                TextButton(onClick = { confirmForget = true }) { Text("Oublier cette horloge") }
            }
        }
    }

    val conflict = status as? SyncStatus.Conflict
    val current = clock
    if (conflict != null && current != null && !exchanging) {
        ConflictDialog(mine = current.session, other = Session.of(conflict.otherSessionId), otherId = conflict.otherSessionId)
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Oublier cette horloge ?") },
            text = { Text("Ce téléphone ne sera plus synchronisé. Il faudra le recoller à un téléphone de la partie.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmForget = false
                    SyncEngine.forgetClock()
                }) { Text("Oublier") }
            },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Annuler") } },
        )
    }
}

/** L'horloge de ce téléphone : son nom, l'heure qui défile, sa précision. */
@Composable
private fun ClockPanel(clock: SharedClock?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (clock == null) {
            Text("Pas encore d'horloge", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Lance une horloge, ou colle ce téléphone à un autre pour prendre la sienne.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        } else {
            SessionChip(clock.session, style = MaterialTheme.typography.titleLarge)
            RunningClock(clock, style = MaterialTheme.typography.displayMedium)
            Text(
                clockDetails(clock),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** « Précision ±1,4 ms · synchronisée il y a 3 min », mis à jour chaque seconde. */
@Composable
private fun clockDetails(clock: SharedClock): String {
    val minutes by produceState(ageMinutes(clock), clock) {
        while (true) {
            value = ageMinutes(clock)
            delay(1000)
        }
    }
    val precision = if (clock.uncertaintyNanos == 0L) {
        "Horloge d'origine"
    } else {
        String.format(Locale.FRANCE, "Précision ±%.1f ms", clock.uncertaintyNanos / 1_000_000.0)
    }
    val age = if (minutes < 1) "synchronisée à l'instant" else "synchronisée il y a $minutes min"
    return "$precision · $age"
}

private fun ageMinutes(clock: SharedClock): Long = (SyncEngine.rawNow() - clock.syncedAtNanos) / 60_000_000_000

private fun statusText(status: SyncStatus): String? = when (status) {
    SyncStatus.Idle -> null
    is SyncStatus.Created -> "Nouvelle horloge ${Session.of(status.sessionId).label} lancée avec l'autre téléphone."
    is SyncStatus.Joined -> "Synchronisé : ce téléphone a rejoint l'horloge ${Session.of(status.sessionId).label}."
    is SyncStatus.Shared -> "Synchronisé : l'autre téléphone a rejoint l'horloge ${Session.of(status.sessionId).label}."
    SyncStatus.Same -> "Déjà sur la même horloge."
    is SyncStatus.Conflict -> "Les deux téléphones ont des horloges différentes."
    SyncStatus.ConflictKept -> "Horloges différentes : ce téléphone garde la sienne."
    is SyncStatus.YieldPending ->
        "Recolle les téléphones pour prendre l'horloge ${Session.of(status.sessionId).label}."
    SyncStatus.Lost -> "Contact perdu : recolle les téléphones une seconde."
    SyncStatus.OtherNotListening -> "Ouvre l'écran Synchroniser sur l'autre téléphone."
}

/** Deux horloges différentes : l'un des deux téléphones doit céder. */
@Composable
private fun ConflictDialog(mine: Session, other: Session, otherId: Long) {
    AlertDialog(
        onDismissRequest = { SyncEngine.keepMine(otherId) },
        title = { Text("Deux horloges différentes") },
        text = {
            Text(
                "Ce téléphone est sur l'horloge ${mine.longLabel}, l'autre sur l'horloge ${other.longLabel}.\n\n" +
                    "Pour jouer ensemble, l'un des deux doit prendre l'horloge de l'autre. " +
                    "Les téléphones déjà synchronisés avec celui qui change devront être recollés.",
            )
        },
        confirmButton = {
            TextButton(onClick = { SyncEngine.yieldTo(otherId) }) { Text("Prendre ${other.label}") }
        },
        dismissButton = {
            TextButton(onClick = { SyncEngine.keepMine(otherId) }) { Text("Garder ${mine.label}") }
        },
    )
}

@Composable
private fun Notice(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
}

private fun Context.openNfcSettings() {
    try {
        startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
