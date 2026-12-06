package dev.maagent.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.maagent.R
import dev.maagent.data.Outcome
import dev.maagent.domain.Kind
import dev.maagent.domain.Step
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    private val model: AgentViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xff006a62),
                secondary = Color(0xff496461), background = Color(0xfff6f8f6))) {
                AgentScreen(model) {
                    if (!hasWindowFocus() || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
                        throw ActivityNotFoundException("Approval screen is no longer active")
                    startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                }
            }
        }
    }
    override fun onStop() { model.background(); super.onStop() }
}

@Composable
private fun AgentScreen(vm: AgentViewModel, openWifi: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    val events by vm.events.collectAsStateWithLifecycle(initialValue = emptyList())
    var erasePrompt by remember { mutableStateOf(false) }
    val note = stringResource(R.string.sample_note)
    val focus = stringResource(R.string.sample_focus)
    val wifi = stringResource(R.string.sample_wifi)
    val shape = MaterialTheme.shapes.large
    Scaffold(bottomBar = {
        if (s.pending != null || s.secondsLeft != null) {
            Surface(tonalElevation = 3.dp) {
                OutlinedButton(vm::stop, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Text(stringResource(R.string.stop))
                }
            }
        }
    }) { inset ->
        Column(Modifier.fillMaxSize().padding(inset).imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.eyebrow), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
            Text(stringResource(R.string.headline), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.intro))
            OutlinedTextField(value = s.input, onValueChange = vm::edit, label = { Text(stringResource(R.string.command)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !s.busy)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(R.string.example_note to note, R.string.example_focus to focus, R.string.example_wifi to wifi).forEach { (label, value) ->
                    AssistChip(onClick = { vm.edit(value) }, label = { Text(stringResource(label)) }, enabled = !s.busy)
                }
            }
            Button(vm::preview, enabled = s.input.isNotBlank() && !s.busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.preview))
            }
            s.pending?.let { plan ->
                val summary = when (val step = plan.step) {
                    is Step.Note -> stringResource(R.string.note_summary, step.text)
                    is Step.Focus -> stringResource(R.string.focus_summary, step.seconds)
                    Step.WifiSettings -> stringResource(R.string.wifi_summary)
                }
                Surface(shape = shape, color = MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.plan), style = MaterialTheme.typography.titleMedium)
                        Text(summary)
                        Button({ vm.approve(plan.id, openWifi) }) { Text(stringResource(R.string.approve)) }
                    }
                }
            }
            s.secondsLeft?.let { Text(stringResource(R.string.remaining, it), style = MaterialTheme.typography.headlineSmall) }
            val status = when (s.status) {
                Status.READY -> null; Status.INVALID -> R.string.invalid; Status.DONE -> R.string.done
                Status.STOPPED -> R.string.stopped; Status.FAILED -> R.string.failed
                Status.NO_NOTE -> R.string.empty_note; Status.ERASED -> R.string.erased; Status.EXPIRED -> R.string.approval_expired
            }
            status?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.primary) }
            HorizontalDivider()
            Text(stringResource(R.string.storage), style = MaterialTheme.typography.titleMedium)
            OutlinedButton(vm::showNote, enabled = !s.busy && s.pending == null) {
                Text(stringResource(if (s.revealed == null) R.string.show_note else R.string.hide_note))
            }
            s.revealed?.let { Text(it) }
            Text(stringResource(R.string.history), style = MaterialTheme.typography.titleMedium)
            if (events.isEmpty()) Text(stringResource(R.string.no_history))
            for (e in events) {
                val kind = when (e.kind) {
                    Kind.NOTE.name -> R.string.example_note
                    Kind.FOCUS.name -> R.string.example_focus
                    else -> R.string.wifi_label
                }
                val outcome = when (e.outcome) {
                    Outcome.APPROVED.name -> R.string.approved
                    Outcome.DONE.name -> R.string.completed
                    Outcome.STOPPED.name -> R.string.event_stopped
                    else -> R.string.event_failed
                }
                Text(listOf(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(e.time)), stringResource(kind),
                    stringResource(outcome)).joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium)
            }
            TextButton({ erasePrompt = true }, enabled = !s.busy && s.pending == null) { Text(stringResource(R.string.erase)) }
        }
    }
    if (erasePrompt) AlertDialog(onDismissRequest = { erasePrompt = false },
        title = { Text(stringResource(R.string.erase)) }, text = { Text(stringResource(R.string.confirm_erase)) },
        confirmButton = { TextButton({ erasePrompt = false; vm.clear() }) { Text(stringResource(R.string.erase)) } },
        dismissButton = { TextButton({ erasePrompt = false }) { Text(stringResource(R.string.cancel)) } })
}
