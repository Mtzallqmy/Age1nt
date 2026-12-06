package dev.maagent.mcp

import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.maagent.R
import dev.maagent.security.CapabilityGate
import dev.maagent.ui.design.AgentPanel

@Composable
fun LocalMcpPanel(enabled: Boolean, modifier: Modifier = Modifier) {
    val owner = LocalLifecycleOwner.current
    val session = remember(owner,enabled) { LocalMcpSession(nowMillis = SystemClock::elapsedRealtime) }
    // Nothing containing user input is saveable, persisted, logged, spoken or sent over a network.
    var connected by remember(session) { mutableStateOf(false) }
    var input by remember(session) { mutableStateOf("") }
    var review by remember(session) { mutableStateOf<CapabilityGate.Proposal?>(null) }
    var counts by remember(session) { mutableStateOf<LocalStats?>(null) }
    var failure by remember(session) { mutableStateOf(false) }
    var revoked by remember(session) { mutableStateOf(false) }
    fun clear() {
        session.disconnect()
        connected = false; input = ""; review = null; counts = null; failure = false; revoked = true
    }
    DisposableEffect(owner,session) {
        val obs = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) clear() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); session.disconnect() }
    }
    fun live() = enabled && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    AgentPanel(modifier) {
        Text(stringResource(R.string.mcp_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.mcp_intro))
        if (!enabled || revoked) Text(stringResource(R.string.mcp_revoked))
        if (!connected) {
            OutlinedButton(enabled = enabled, onClick = { if (live()) {
                connected = session.connect(); failure = !connected; revoked = false
            } }) { Text(stringResource(R.string.mcp_discover)) }
        } else {
            Text(stringResource(R.string.mcp_discovered))
            OutlinedTextField(value = input, onValueChange = {
                if (it.length <= MAX_TEXT) { input = it; review = null; counts = null; failure = false; session.cancel() }
            }, modifier = Modifier.fillMaxWidth(), maxLines = 4, label = { Text(stringResource(R.string.mcp_input)) })
            Button(enabled = enabled && validateInput(input), onClick = { if (live()) {
                review = session.review(input); failure = review == null
            } }) { Text(stringResource(R.string.mcp_review)) }
            OutlinedButton(onClick = { clear() }) { Text(stringResource(R.string.mcp_disconnect)) }
        }
        counts?.let { Text(stringResource(R.string.mcp_counts, it.words, it.codePoints)) }
        if (failure) Text(stringResource(R.string.mcp_failure))
        val last = session.audit.takeLast(4)
        if (last.isNotEmpty()) {
            Text(stringResource(R.string.mcp_audit), style = MaterialTheme.typography.labelMedium)
            for (decision in last) Text(stringResource(when(decision.outcome) {
                CapabilityGate.Outcome.REVIEW_READY -> R.string.mcp_log_review
                CapabilityGate.Outcome.APPROVED_ONCE -> R.string.mcp_log_approve
                CapabilityGate.Outcome.DISPATCH_AUTHORIZED -> R.string.mcp_log_dispatch
                CapabilityGate.Outcome.DENIED -> R.string.mcp_log_deny
                CapabilityGate.Outcome.EXPIRED -> R.string.mcp_log_expire
                CapabilityGate.Outcome.REVOKED -> R.string.mcp_log_revoke
                CapabilityGate.Outcome.STOPPED -> R.string.mcp_log_stop
                CapabilityGate.Outcome.RESUMED -> R.string.mcp_log_resume
            }), style = MaterialTheme.typography.bodySmall)
        }
    }
    val current = review
    if (current != null) {
        fun cancel() { session.cancel(); review = null }
        AlertDialog(onDismissRequest = ::cancel,
            title = { Text(stringResource(R.string.mcp_review)) },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text(stringResource(R.string.mcp_review_explain))
                    // Entire input is already visible in the editable field; make dialog content scrollable.
                    androidx.compose.foundation.text.BasicTextField(value=input, onValueChange={}, readOnly=true, maxLines=5,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface))
                }
            },
            confirmButton = { TextButton(onClick = {
                if (live()) {
                    val result = session.confirm(current,input)
                    review = null
                    if(result == null) { clear(); failure = true } else { counts = result; input = ""; failure = false }
                } else clear()
            }) { Text(stringResource(R.string.mcp_approve)) } },
            dismissButton = { TextButton(onClick = ::cancel) { Text(stringResource(android.R.string.cancel)) } })
    }
}
