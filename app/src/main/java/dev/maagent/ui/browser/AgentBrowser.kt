package dev.maagent.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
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

/** Each navigation reviews its exact HTTPS destination. Tabs contain only transient text. */
@Composable
fun AgentBrowser(onClose: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val focus = LocalFocusManager.current
    var search by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<BrowserDestination?>(null) }
    var message by remember { mutableIntStateOf(0) }
    val pages = remember { mutableStateListOf<ResearchPage>() }
    var selected by remember { mutableIntStateOf(0) }
    var fetch by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    var reviewedAt by remember { mutableLongStateOf(0L) }
    fun review(target: BrowserDestination?) {
        reviewedAt = android.os.SystemClock.elapsedRealtime()
        preview = target
    }
    fun clearSession() {
        fetch?.cancel()
        fetch = null
        pages.clear()
        selected = 0
        preview = null
        draft = ""
        message = 0
    }
    val max = if (search) BrowserPolicy.MAX_QUERY else BrowserPolicy.MAX_URL
    val chooser = stringResource(R.string.browser_chooser)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) clearSession()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); clearSession() }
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
                review(if (search) BrowserPolicy.search(draft) else BrowserPolicy.address(draft))
                message = if (preview == null) R.string.browser_invalid else 0
            }, enabled = draft.isNotBlank() && fetch == null, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.browser_preview))
            }
            if (message != 0) Text(stringResource(message), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        if (fetch != null) {
            Text(stringResource(R.string.browser_loading))
            TextButton({ fetch?.cancel(); fetch = null }) { Text(stringResource(R.string.cancel)) }
        }
        if (pages.isNotEmpty()) {
            AgentPanel {
                pages.forEachIndexed { index, page ->
                    FilterChip(selected == index, { selected = index }, { Text(page.title.ifBlank { page.url }.take(64)) })
                }
                pages.getOrNull(selected)?.let { page ->
                    Text(page.url, style = MaterialTheme.typography.labelMedium)
                    Text(page.text)
                    page.links.forEach { link ->
                        TextButton({ review(BrowserPolicy.address(link.url)) }, enabled = fetch == null) { Text(link.title) }
                    }
                    OutlinedButton({
                        pages.removeAt(selected)
                        selected = selected.coerceAtMost((pages.size - 1).coerceAtLeast(0))
                    }) { Text(stringResource(R.string.browser_close_tab)) }
                }
            }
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
                Column {
                    TextButton(onClick = read@{
                        if (preview !== target || fetch != null || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@read
                        preview = null
                        if (android.os.SystemClock.elapsedRealtime() - reviewedAt !in 0 until 60_000L) return@read
                        message = 0
                        fetch = scope.launch {
                            val self = coroutineContext[Job]
                            try {
                                val page = ResearchBrowser.load(target.url)
                                if (pages.size == 4) pages.removeAt(0)
                                pages.add(page)
                                selected = pages.lastIndex
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { message = R.string.browser_unavailable }
                            finally { if (fetch === self) fetch = null }
                        }
                    }) { Text(stringResource(R.string.browser_read)) }
                TextButton(onClick = confirm@{
                    // Consume this exact preview before dispatch, including double taps and old callbacks.
                    if (preview !== target) return@confirm
                    preview = null
                    if (android.os.SystemClock.elapsedRealtime() - reviewedAt !in 0 until 60_000L) return@confirm
                    val started = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                        BrowserHandoff.open(context, target, chooser)
                    message = if (started) R.string.browser_dispatched else R.string.browser_unavailable
                    if (started) draft = ""
                }) { Text(stringResource(R.string.browser_external)) }
                }
            }, dismissButton = { TextButton({ preview = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
