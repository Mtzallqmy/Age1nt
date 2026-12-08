package dev.maagent.handoff

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.maagent.R
import dev.maagent.ui.design.AgentPanel

@Composable
fun HandoffPanel(enabled: Boolean, onReviewPlan: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentEnabled by rememberUpdatedState(enabled)
    val chooser = stringResource(R.string.handoff_chooser)
    var text by remember { mutableStateOf("") }
    var review by remember { mutableStateOf<ShareRequest?>(null) }
    var status by remember { mutableIntStateOf(0) }
    var gatewayFailure by remember { mutableStateOf(false) }
    var gatewayPending by remember { mutableStateOf(false) }
    var gatewayReply by remember { mutableStateOf<ProviderReply?>(null) }
    var gatewayRejected by remember { mutableStateOf(false) }
    val providerGate = remember { ProviderReturnGate(SystemClock::elapsedRealtime) }
    val provider = remember { ComponentName(context.packageName, "dev.maagent.provider.ProviderActivity") }
    fun sameSigner() = context.packageManager.checkSignatures(context.packageName, provider.packageName) ==
        PackageManager.SIGNATURE_MATCH
    @Suppress("DEPRECATION")
    fun resultData(result: Intent): Map<String, Any?> {
        require(result.data == null && result.clipData == null && result.selector == null)
        val extras = requireNotNull(result.extras)
        val keys = extras.keySet()
        require(keys == ProviderReturnContract.required || keys == ProviderReturnContract.withUsage)
        return keys.associateWith { extras.get(it) }
    }
    val openProvider = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        gatewayPending = false
        gatewayRejected = false
        if (result.resultCode != Activity.RESULT_OK || !currentEnabled) {
            providerGate.cancel()
        } else {
            val reply = runCatching { providerGate.accept(sameSigner(), resultData(requireNotNull(result.data))) }
                .getOrNull()
            providerGate.cancel()
            gatewayReply = reply
            gatewayRejected = reply == null
        }
    }
    LaunchedEffect(enabled) {
        if (!enabled) {
            providerGate.cancel()
            gatewayPending = false
            gatewayReply = null
        }
    }
    fun clear() { text = ""; review = null; status = 0 }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) gatewayReply = null
            if (event == Lifecycle.Event.ON_STOP) clear()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); providerGate.cancel() }
    }
    AgentPanel {
        Text(stringResource(R.string.handoff_title), Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.handoff_note), style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(text, { text = it.take(HandoffPolicy.MAX_SHARE_CHARS + 1); review = null; status = 0 },
            enabled = enabled, label = { Text(stringResource(R.string.handoff_text)) }, modifier = Modifier.fillMaxWidth(),
            minLines = 2, maxLines = 5)
        Button({
            review = HandoffPolicy.review(text)
            status = if (review == null) R.string.handoff_invalid else 0
        }, enabled = enabled && text.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.handoff_review))
        }
        if (status != 0) Text(stringResource(status))
    }
    AgentPanel {
        Text(stringResource(R.string.provider_launch_title), Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.provider_launch_note), style = MaterialTheme.typography.bodySmall)
        OutlinedButton({
            if (!currentEnabled || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@OutlinedButton
            gatewayRejected = false
            gatewayReply = null
            gatewayFailure = !runCatching {
                if (!sameSigner()) false else {
                    val nonce = providerGate.open()
                    gatewayPending = true
                    openProvider.launch(Intent(Intent.ACTION_MAIN).setComponent(provider)
                        .putExtra(ProviderReturnContract.REQUEST_ID, nonce))
                    true
                }
            }.getOrDefault(false)
            if (gatewayFailure) { providerGate.cancel(); gatewayPending = false }
        }, enabled = enabled && !gatewayPending, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.provider_launch))
        }
        if (gatewayFailure) Text(stringResource(R.string.provider_unavailable))
        if (gatewayRejected) Text(stringResource(R.string.provider_result_rejected))
        gatewayReply?.let { reply ->
            Text(stringResource(R.string.provider_result_title), style = MaterialTheme.typography.titleSmall)
            val commands = remember(reply) { SuggestedPlan.commands(reply.text) }
            Text(reply.text)
            if (reply.inputTokens != null && reply.outputTokens != null)
                Text(stringResource(R.string.provider_result_usage, reply.inputTokens, reply.outputTokens))
            if (commands != null) {
                Button({
                    if (currentEnabled && gatewayReply === reply && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        gatewayReply = null
                        onReviewPlan(commands)
                    }
                }) { Text(stringResource(R.string.provider_review_plan)) }
            }
            TextButton({ gatewayReply = null }) { Text(stringResource(R.string.provider_result_clear)) }
        }
    }
    val proposal = review
    if (proposal != null && enabled) {
        AlertDialog(onDismissRequest = { review = null }, title = { Text(stringResource(R.string.handoff_review)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.handoff_confirm))
                    Text(proposal.value)
                }
            },
            confirmButton = {
                TextButton({
                    if (!currentEnabled || !HandoffPolicy.dispatchable(review, proposal) ||
                        !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@TextButton
                    review = null
                    val ok = runCatching {
                        val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, proposal.value)
                        context.startActivity(Intent.createChooser(share, chooser))
                    }.isSuccess
                    status = if (ok) R.string.handoff_handled else R.string.handoff_error
                    if (ok) text = ""
                }) { Text(stringResource(R.string.handoff_chooser)) }
            },
            dismissButton = { TextButton({ review = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
