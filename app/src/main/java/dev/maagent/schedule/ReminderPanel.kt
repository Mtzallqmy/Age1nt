package dev.maagent.schedule

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.maagent.R
import dev.maagent.ui.design.AgentPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
fun ReminderPanel(modifier: Modifier = Modifier, enabled: Boolean = true) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val canEdit by rememberUpdatedState(enabled)
    var slot by remember { mutableStateOf<ReminderSlot?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var notifications by remember { mutableStateOf(false) }
    var delay by remember { mutableStateOf(ReminderDelay.FifteenMinutes) }
    var repeat by remember { mutableStateOf(ReminderRepeat.Once) }
    var restoreAfterBoot by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }

    suspend fun refresh(recover: Boolean) {
        val refreshed = withContext(Dispatchers.IO) {
            val row = if (recover) ReminderScheduler.refresh(context) else ReminderScheduler.snapshot(context)
            row to ReminderScheduler.notificationsAvailable(context)
        }
        slot = refreshed.first
        notifications = refreshed.second
        loaded = true
    }

    fun schedule() {
        if (!canEdit) { working = false; return }
        val selectedDelay = delay
        val selectedRepeat = repeat
        val restore = restoreAfterBoot
        scope.launch {
            try {
                val success = withContext(Dispatchers.IO) { ReminderScheduler.schedule(context, selectedDelay, selectedRepeat, restore) }
                refresh(recover = false)
                error = when {
                    success -> null
                    !notifications -> R.string.reminder_permission_denied
                    else -> R.string.reminder_failed
                }
            } finally {
                working = false
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) schedule()
        else {
            working = false
            error = R.string.reminder_permission_denied
        }
    }

    LaunchedEffect(context, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            refresh(recover = true)
        }
    }

    DisposableEffect(context) {
        val prefs = context.getSharedPreferences("private-reminder", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            scope.launch { refresh(recover = false) }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val locale = LocalConfiguration.current.locales[0]
    val dateFormat = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale) }
    AgentPanel(modifier.fillMaxWidth()) {
        Text(stringResource(R.string.reminder_title), Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.reminder_about), style = MaterialTheme.typography.bodySmall)
        if (!loaded || working) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        val scheduled = slot
        if (scheduled != null) {
            Text(stringResource(R.string.reminder_due, remember(scheduled.earliestMillis, dateFormat) {
                dateFormat.format(Date(scheduled.earliestMillis))
            }), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(repeatLabel(scheduled.repeat)), style = MaterialTheme.typography.bodySmall)
            if (scheduled.restoreAfterBoot) Text(stringResource(R.string.reminder_restore),
                style = MaterialTheme.typography.bodySmall)
            if (!notifications) Text(stringResource(R.string.reminder_permission_denied), color = MaterialTheme.colorScheme.error)
            OutlinedButton(enabled = enabled && !working, onClick = {
                working = true
                scope.launch {
                    try {
                        val ok = withContext(Dispatchers.IO) { ReminderScheduler.cancel(context) }
                        refresh(recover = false)
                        error = if (ok) null else R.string.reminder_failed
                    } finally {
                        working = false
                    }
                }
            }) {
                Text(stringResource(R.string.reminder_cancel))
            }
        } else if (loaded) {
            ChoiceMenu(R.string.reminder_when, ReminderDelay.entries, delay, ::delayLabel,
                enabled && !working) { delay = it }
            ChoiceMenu(R.string.reminder_repeat, ReminderRepeat.entries, repeat, ::repeatLabel,
                enabled && !working) { repeat = it }
            FilterChip(selected = restoreAfterBoot, onClick = { restoreAfterBoot = !restoreAfterBoot },
                label = { Text(stringResource(R.string.reminder_restore)) }, enabled = enabled && !working)
            Button(enabled = enabled && !working, onClick = {
                working = true
                error = null
                if (ReminderScheduler.runtimeGrant(context)) schedule()
                else runCatching { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
                    .onFailure { working = false; error = R.string.reminder_permission_denied }
            }) {
                Text(stringResource(R.string.reminder_schedule))
            }
        }
        error?.let {
            Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun <T> ChoiceMenu(title: Int, entries: List<T>, selected: T, label: (T) -> Int, enabled: Boolean, onChoose: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.reminder_choice, stringResource(title), stringResource(label(selected))),
                Modifier.padding(vertical = 2.dp))
        }
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            entries.forEach { option ->
                DropdownMenuItem(text = { Text(stringResource(label(option))) }, onClick = {
                    expanded = false
                    onChoose(option)
                })
            }
        }
    }
}

private fun delayLabel(choice: ReminderDelay) = when (choice) {
    ReminderDelay.FifteenMinutes -> R.string.reminder_15m
    ReminderDelay.OneHour -> R.string.reminder_hour
    ReminderDelay.OneDay -> R.string.reminder_day
}

private fun repeatLabel(choice: ReminderRepeat) = when (choice) {
    ReminderRepeat.Once -> R.string.reminder_once
    ReminderRepeat.Daily -> R.string.reminder_daily
    ReminderRepeat.Weekly -> R.string.reminder_weekly
}
