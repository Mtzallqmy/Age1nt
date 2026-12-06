package dev.maagent.brief

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withStarted
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import dev.maagent.R
import dev.maagent.ui.design.AgentPanel

private class LocalBriefFilePicker : ActivityResultContracts.GetContent() {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/plain", "text/html"))
}

@Composable
fun TextBriefPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val locale = LocalConfiguration.current.locales[0]
    var input by remember { mutableStateOf("") }
    var extracts by remember { mutableStateOf<List<String>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf<Job?>(null) }
    fun clear() {
        reading?.cancel(); reading = null
        input = ""; extracts = null; loading = false; failed = false
    }
    val picker = rememberLauncherForActivityResult(remember { LocalBriefFilePicker() }) { uri ->
        if (uri != null) {
            clear()
            loading = true
            reading = scope.launch {
                val started = withTimeoutOrNull(5000L) { lifecycle.withStarted { true } } ?: false
                val result = if (started) withTimeoutOrNull(3000L) {
                    BriefDocumentReader.read(context.applicationContext.contentResolver, uri)
                } else null
                loading = false
                failed = result == null
                if (result != null) input = result
            }
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) clear() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            AgentPanel(accent = true) {
                Text(stringResource(R.string.brief_title), Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.brief_explain), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(input, { input = it.take(TextBrief.MAX_INPUT); extracts = null; failed = false }, enabled = !loading,
                    label = { Text(stringResource(R.string.brief_paste)) }, modifier = Modifier.fillMaxWidth(),
                    minLines = 3, maxLines = 7,
                    supportingText = { Text(stringResource(R.string.brief_limit, input.length, TextBrief.MAX_INPUT)) })
                OutlinedButton({ runCatching { picker.launch("text/*") }.onFailure { failed = true } },
                    enabled = !loading, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.brief_choose_file)) }
                if (loading) Text(stringResource(R.string.brief_importing))
                if (failed) Text(stringResource(R.string.brief_import_error), color = MaterialTheme.colorScheme.error)
                Button({ extracts = TextBrief.extract(input, locale) }, enabled = !loading && input.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.brief_extract)) }
                if (input.isNotEmpty()) TextButton(::clear) { Text(stringResource(R.string.brief_clear)) }
            }
        }
        extracts?.let { result ->
            item {
                AgentPanel {
                    Text(stringResource(R.string.brief_result), Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleMedium)
                    if (result.isEmpty()) Text(stringResource(R.string.brief_empty))
                    else result.forEach { Text(it) }
                }
            }
        }
    }
}
