package dev.maagent.mcp

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.maagent.R
import dev.maagent.ui.design.AgentPanel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun RemoteMcpPanel(enabled: Boolean, onReview: (String) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var bearer by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var names by remember { mutableStateOf(emptyList<String>()) }
    var discovery by remember { mutableStateOf<Job?>(null) }
    var review by remember { mutableStateOf<String?>(null) }
    var handingOff by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun disconnect() {
        discovery?.cancel()
        discovery = null
        RemoteToolConnection.disconnect()
        names = emptyList()
        bearer = ""
        text = ""
        review = null
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) disconnect() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); discovery?.cancel(); if (!handingOff) RemoteToolConnection.disconnect() }
    }
    AgentPanel {
        Text(stringResource(R.string.remote_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.remote_about))
        OutlinedTextField(address, { disconnect(); address = it.take(350); failed = false }, singleLine = true,
            enabled = enabled && discovery == null, label = { Text(stringResource(R.string.remote_endpoint)) })
        OutlinedTextField(bearer, { names = emptyList(); RemoteToolConnection.disconnect(); bearer = it.take(1024) },
            singleLine = true, enabled = enabled && discovery == null, visualTransformation = PasswordVisualTransformation(),
            label = { Text(stringResource(R.string.remote_bearer)) })
        OutlinedButton({
            review = remoteEndpoint(address); failed = review == null
        }, enabled = enabled && discovery == null) { Text(stringResource(R.string.remote_discover)) }
        if (names.isNotEmpty()) Text(names.joinToString(", "))
        if (failed) Text(stringResource(R.string.remote_failed))
        if (TOOL_ID in names) {
            OutlinedTextField(text, { text = it.take(400) }, singleLine = true, enabled = enabled,
                label = { Text(stringResource(R.string.remote_text)) })
            Button({
                val endpoint = RemoteToolConnection.active?.endpoint
                if (endpoint != null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    val command = "remote-stats: $endpoint $text"
                    if (command.length <= 540 && validateInput(text) && text.none(Char::isISOControl)) { handingOff = true; onReview(command) }
                    else failed = true
                } else failed = true
            }, enabled = enabled && text.isNotBlank()) { Text(stringResource(R.string.remote_review)) }
        }
        if (names.isNotEmpty() || discovery != null) {
            TextButton({ disconnect() }) { Text(stringResource(R.string.remote_disconnect)) }
        }
    }
    review?.let { endpoint ->
        AlertDialog(onDismissRequest = { review = null }, title = { Text(stringResource(R.string.remote_discover)) },
            text = { Text(stringResource(R.string.remote_review_connection, endpoint)) }, confirmButton = {
                TextButton({
                    if (!enabled || review != endpoint || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@TextButton
                    review = null
                    names = emptyList()
                    RemoteToolConnection.disconnect()
                    val token = bearer
                    bearer = ""
                    discovery = scope.launch {
                        try {
                            val session = RemoteStatsSession(endpoint, McpHttp(endpoint, token))
                            names = session.connect()
                            if (TOOL_ID in names) RemoteToolConnection.replace(session) else session.close()
                            failed = TOOL_ID !in names
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { failed = true }
                        finally { if (discovery === coroutineContext[Job]) discovery = null }
                    }
                }) { Text(stringResource(R.string.remote_connect)) }
            }, dismissButton = { TextButton({ review = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
