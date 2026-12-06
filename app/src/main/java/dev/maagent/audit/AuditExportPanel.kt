package dev.maagent.audit

import android.content.ContentResolver
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import dev.maagent.R
import dev.maagent.data.Event
import dev.maagent.ui.design.AgentPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun AuditExportPanel(events: List<Event>, enabled: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val canExport by rememberUpdatedState(enabled)
    var confirm by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<ByteArray?>(null) }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) confirm = false }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val payload = pending
        pending = null
        if (payload != null && uri?.scheme == ContentResolver.SCHEME_CONTENT && !uri.authority.isNullOrBlank()) {
            working = true
            scope.launch {
                try {
                    val allowed = withTimeoutOrNull(4000L) { lifecycle.withResumed { canExport } } == true
                    val written = if (!allowed) false else withTimeoutOrNull(5000L) {
                        runInterruptible(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(uri, "w")?.use { it.write(payload); true } ?: false
                        }
                    } == true
                    status = if (written) R.string.audit_export_done else R.string.audit_export_error
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    status = R.string.audit_export_error
                } finally { working = false }
            }
        } else if (uri != null) status = R.string.audit_export_error
    }
    AgentPanel {
        Text(stringResource(R.string.audit_export_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.audit_export_notice), style = MaterialTheme.typography.bodySmall)
        OutlinedButton({ confirm = true; status = 0 }, enabled = enabled && !working && pending == null && events.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.audit_export_choose)) }
        if (status != 0) Text(stringResource(status), style = MaterialTheme.typography.bodySmall)
    }
    if (confirm && enabled) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.audit_export_title)) },
        text = { Text(stringResource(R.string.audit_export_confirm)) },
        confirmButton = {
            TextButton({
                if (!confirm || !canExport || pending != null) return@TextButton
                confirm = false
                pending = AuditExport.encode(events)
                runCatching { picker.launch("MA-Agent-audit.csv") }.onFailure {
                    pending = null; status = R.string.audit_export_error
                }
            }) { Text(stringResource(R.string.audit_export_choose)) }
        }, dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } })
}
