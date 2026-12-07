package dev.maagent.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.maagent.R
import dev.maagent.ui.SessionTurn
import dev.maagent.ui.Status
import dev.maagent.ui.design.AgentPanel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private fun Status.archiveOutcome(): ArchiveOutcome? = when (this) {
    Status.DONE -> ArchiveOutcome.Completed
    Status.STOPPED -> ArchiveOutcome.Stopped
    Status.FAILED -> ArchiveOutcome.Failed
    Status.EXPIRED -> ArchiveOutcome.Expired
    Status.DISPATCHED -> ArchiveOutcome.SettingsHandedOff
    else -> null
}

private fun ArchiveOutcome.label(): Int = when (this) {
    ArchiveOutcome.Completed -> R.string.done
    ArchiveOutcome.Stopped -> R.string.event_stopped
    ArchiveOutcome.Failed -> R.string.event_failed
    ArchiveOutcome.Expired -> R.string.approval_expired
    ArchiveOutcome.SettingsHandedOff -> R.string.wifi_dispatched
}

/** No writes from composition, status updates, or an external tool. Only the confirm button writes. */
@Composable
fun SaveArchivedTurn(turn: SessionTurn, enabled: Boolean = true) {
    val outcome = turn.outcome.archiveOutcome() ?: return
    val display = remember(turn) { ArchivePolicy.commandForDisplay(turn.command) } ?: return
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val vault = remember(context) { ConversationVault(context) }
    val scope = rememberCoroutineScope()
    var review by remember(turn) { mutableStateOf(false) }
    var busy by remember(turn) { mutableStateOf(false) }
    var saved by remember(turn) { mutableStateOf(false) }
    var failed by remember(turn) { mutableStateOf(false) }

    DisposableEffect(lifecycle, turn) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) review = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(enabled) { if (!enabled) review = false }

    TextButton(onClick = { failed = false; review = true }, enabled = enabled && !busy && !saved) {
        Text(stringResource(if (saved) R.string.vault_history_saved else R.string.vault_history_save))
    }
    if (failed) {
        Text(stringResource(R.string.vault_history_save_failed),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
    }
    if (review && enabled) {
        AlertDialog(
            onDismissRequest = { review = false },
            title = { Text(stringResource(R.string.vault_history_save)) },
            text = {
                Column(Modifier.heightIn(max = 370.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.vault_history_save_notice))
                    HorizontalDivider()
                    Text(display)
                    Text(stringResource(outcome.label()), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (!review || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@TextButton
                    review = false
                    busy = true
                    scope.launch {
                        try {
                            vault.save(display, outcome)
                            saved = true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(stringResource(R.string.vault_history_confirm_save)) }
            },
            dismissButton = { TextButton({ review = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun ArchivedHistoryPanel(enabled: Boolean, onReview: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val archive = remember(context) { ConversationVault(context) }
    val scope = rememberCoroutineScope()
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val format = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale) }
    var reading by remember { mutableStateOf<Job?>(null) }
    var open by remember { mutableStateOf<List<ArchivedTurn>?>(null) }
    var erasePrompt by remember { mutableStateOf(false) }
    var erasing by remember { mutableStateOf(false) }
    var message by remember { mutableIntStateOf(0) }

    var query by remember { mutableStateOf("") }
    fun hide() { query = ""; reading?.cancel(); reading = null; open = null; erasePrompt = false }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) hide() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); reading?.cancel() }
    }
    LaunchedEffect(enabled) { if (!enabled) hide() }
    BackHandler(open != null) { hide() }

    AgentPanel {
        Text(stringResource(R.string.vault_history_title), Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.vault_history_about, ArchivePolicy.MAX_ENTRIES),
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = {
            if (reading != null || erasing || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@OutlinedButton
            message = 0
            reading = scope.launch {
                try {
                    val entries = archive.open()
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) open = entries
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    message = R.string.vault_history_read_failed
                } finally {
                    reading = null
                }
            }
        }, enabled = enabled && reading == null && !erasing, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.vault_history_view))
        }
        TextButton({ message = 0; erasePrompt = true }, enabled = enabled && reading == null && !erasing,
            modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.vault_history_erase), color = if (enabled && !erasing)
                MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (message != 0) {
            Text(stringResource(message), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall)
        }
    }

    if (enabled) open?.let { entries ->
        AlertDialog(onDismissRequest = { hide() },
            title = { Text(stringResource(R.string.vault_history_title)) },
            text = {
                if (entries.isEmpty()) Text(stringResource(R.string.vault_history_empty))
                else LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        androidx.compose.material3.OutlinedTextField(
                            query, { query = it.take(160) }, singleLine = true,
                            label = { Text(stringResource(R.string.vault_search)) })
                    }
                    val matches = ArchiveSearch.find(entries, query)
                    if (matches.isEmpty()) item { Text(stringResource(R.string.vault_no_matches)) }
                    items(matches) { item ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.command, style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(item.outcome.label()), style = MaterialTheme.typography.labelMedium)
                            Text(format.format(Date(item.savedAtMillis)), style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(bottom = 4.dp))
                            if (item.outcome == ArchiveOutcome.Completed || item.outcome == ArchiveOutcome.SettingsHandedOff) {
                                TextButton({
                                    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@TextButton
                                    hide()
                                    onReview(item.command)
                                }) { Text(stringResource(R.string.vault_reuse)) }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            },
            confirmButton = { TextButton({ hide() }) { Text(stringResource(R.string.ui_close)) } },
        )
    }
    if (erasePrompt && enabled) {
        AlertDialog(onDismissRequest = { erasePrompt = false },
            title = { Text(stringResource(R.string.vault_history_erase)) },
            text = { Text(stringResource(R.string.vault_history_confirm_erase)) },
            confirmButton = {
                TextButton(onClick = {
                    if (!erasePrompt || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@TextButton
                    erasePrompt = false
                    erasing = true
                    open = null
                    scope.launch {
                        try {
                            archive.erase()
                            message = R.string.vault_history_erased
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            message = R.string.vault_history_erase_failed
                        } finally {
                            erasing = false
                        }
                    }
                }) { Text(stringResource(R.string.vault_history_erase)) }
            },
            dismissButton = { TextButton({ erasePrompt = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
