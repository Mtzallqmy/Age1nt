package dev.maagent.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.maagent.R
import dev.maagent.ui.design.AgentPanel

/** The browser is user-operated. There is deliberately no reference to the planner or local vault here. */
@Composable
fun AgentBrowser(onClose: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val focus = LocalFocusManager.current
    var search by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<BrowserDestination?>(null) }
    var message by remember { mutableIntStateOf(0) }
    val max = if (search) BrowserPolicy.MAX_QUERY else BrowserPolicy.MAX_URL
    val chooser = stringResource(R.string.browser_chooser)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { preview = null; draft = ""; message = 0 }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    BackHandler { if (preview != null) preview = null else onClose() }

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AgentPanel(accent = true) {
            Text(stringResource(R.string.browser_title), Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.browser_explanation))
            Text(stringResource(R.string.browser_manual), style = MaterialTheme.typography.bodySmall)
        }
        AgentPanel {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (useSearch in listOf(false, true)) {
                    FilterChip(selected = search == useSearch,
                        onClick = { if (search != useSearch) { draft = ""; search = useSearch; preview = null; message = 0 } },
                        label = { Text(stringResource(if (useSearch) R.string.browser_search else R.string.browser_address)) })
                }
            }
            OutlinedTextField(value = draft, onValueChange = {
                draft = it.take(max + 1); preview = null; message = 0
            }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = if (search) KeyboardType.Text else KeyboardType.Uri),
                label = { Text(stringResource(if (search) R.string.browser_search_input else R.string.browser_address_input)) })
            Text(stringResource(if (search) R.string.browser_search_hint else R.string.browser_address_hint),
                style = MaterialTheme.typography.bodySmall)
            Button(onClick = {
                focus.clearFocus()
                preview = if (search) BrowserPolicy.search(draft) else BrowserPolicy.address(draft)
                message = if (preview == null) R.string.browser_invalid else 0
            }, enabled = draft.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.browser_preview))
            }
            if (message != 0) Text(stringResource(message), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.browser_close)) }
    }
    preview?.let { target ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text(stringResource(R.string.browser_confirm_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(target.host, style = MaterialTheme.typography.titleMedium)
                    Text(target.url, style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.browser_confirm_details))
                }
            }, confirmButton = {
                TextButton(onClick = confirm@{
                    // Consume this exact preview before dispatch, including double taps and old callbacks.
                    if (preview !== target) return@confirm
                    preview = null
                    val started = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                        BrowserHandoff.open(context, target, chooser)
                    message = if (started) R.string.browser_dispatched else R.string.browser_unavailable
                    if (started) draft = ""
                }) { Text(stringResource(R.string.browser_open)) }
            }, dismissButton = { TextButton({ preview = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
