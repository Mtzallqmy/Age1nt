package dev.maagent.ui.dashboard

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.maagent.R
import dev.maagent.audit.AuditExportPanel
import dev.maagent.data.Event
import dev.maagent.data.Outcome
import dev.maagent.domain.Kind
import dev.maagent.ui.design.AgentPanel
import java.text.DateFormat
import java.util.Date

@Composable
fun AgentDashboard(
    events: List<Event>, active: Boolean, canManageData: Boolean, revealedNote: String?,
    onToggleNote: () -> Unit, onEraseLocalData: () -> Unit, onOpenPrivacy: () -> Boolean,
    modifier: Modifier = Modifier,
    templateContent: @Composable () -> Unit = {},
    reminderContent: @Composable () -> Unit = {},
    historyContent: @Composable () -> Unit = {},
    handoffContent: @Composable () -> Unit = {},
    mcpContent: @Composable () -> Unit = {},
) {
    var settingsUnavailable by remember { mutableStateOf(false) }
    val finished = remember(events) { events.count { it.outcome == Outcome.DONE.name } }
    val errors = remember(events) { events.count { it.outcome == Outcome.FAILED.name } }
    val locale = LocalConfiguration.current.locales[0]
    val dateFormat = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("execution") {
            AgentPanel(accent = true) {
                DashboardTitle(R.string.dashboard_execution)
                Text(stringResource(if (active) R.string.dashboard_active else R.string.dashboard_idle))
                Text(stringResource(R.string.dashboard_finished_count, finished))
                Text(stringResource(R.string.dashboard_error_count, errors),
                    color = if (errors > 0) MaterialTheme.colorScheme.error else LocalContentColor.current)
                Text(stringResource(R.string.dashboard_no_schedule), style = MaterialTheme.typography.bodySmall)
            }
        }
        item("models") {
            AgentPanel {
                DashboardTitle(R.string.dashboard_models)
                Text(stringResource(R.string.dashboard_local_engine))
                Text(stringResource(R.string.dashboard_no_cloud), style = MaterialTheme.typography.bodySmall)
            }
        }
        item("data") {
            AgentPanel {
                DashboardTitle(R.string.storage)
                Text(stringResource(R.string.dashboard_storage_policy), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onToggleNote, enabled = canManageData, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (revealedNote == null) R.string.show_note else R.string.hide_note))
                }
                revealedNote?.let { Text(it) }
                OutlinedButton({ settingsUnavailable = !onOpenPrivacy() }, enabled = canManageData,
                    modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.dashboard_permissions))
                }
                if (settingsUnavailable) Text(stringResource(R.string.dashboard_permissions_failed),
                    color = MaterialTheme.colorScheme.error)
                TextButton(onEraseLocalData, enabled = canManageData, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.erase), color = if (canManageData) MaterialTheme.colorScheme.error else LocalContentColor.current)
                }
            }
        }
        item("template", content = { templateContent() })
        item("reminders", content = { reminderContent() })
        item("handoff", content = { handoffContent() })
        item("mcp", content = { mcpContent() })
        item("archive", content = { historyContent() })
        item("history") {
            DashboardTitle(R.string.history)
            Text(stringResource(if (events.isEmpty()) R.string.no_history else R.string.dashboard_log_limit),
                style = MaterialTheme.typography.bodySmall)
        }
        item("audit_export") { AuditExportPanel(events, enabled = canManageData) }
        items(events, key = { it.id }) { event ->
            val title = when (event.kind) {
                Kind.NOTE.name -> R.string.example_note; Kind.FOCUS.name -> R.string.example_focus
                Kind.REMOTE_STATS.name -> R.string.remote_title
                Kind.OPEN_APP.name -> R.string.phone_title
                Kind.RESEARCH.name -> R.string.research_label
                Kind.WIFI.name -> R.string.wifi_label; else -> R.string.dashboard_unknown
            }
            val outcome = when (event.outcome) {
                Outcome.APPROVED.name -> R.string.approved
                Outcome.COMMITTED.name -> R.string.event_committed
                Outcome.DONE.name -> if (event.kind == Kind.WIFI.name) R.string.wifi_dispatched else R.string.completed
                Outcome.STOPPED.name -> R.string.event_stopped; Outcome.FAILED.name -> R.string.event_failed
                else -> R.string.dashboard_unknown
            }
            AgentPanel {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(outcome), color = if (event.outcome == Outcome.FAILED.name)
                    MaterialTheme.colorScheme.error else LocalContentColor.current)
                Text(remember(event.time, dateFormat) { dateFormat.format(Date(event.time)) },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DashboardTitle(title: Int) {
    Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}
