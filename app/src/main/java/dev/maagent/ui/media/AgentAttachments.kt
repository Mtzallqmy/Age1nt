package dev.maagent.ui.media

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withStarted
import dev.maagent.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume

private data class ChosenFile(val uri: Uri, val image: Boolean)
private data class PickedFile(val chosen: ChosenFile, val name: String?, val size: Long?)

private class LocalContentPicker : ActivityResultContracts.GetContent() {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

/**
 * Holds one explicit Android picker result in memory while this screen is visible.
 * Documents are never opened, persisted, uploaded, or provided to the task planner.
 */
@Composable
fun AgentAttachments(enabled: Boolean, onImageChosen: (Uri) -> Unit, onImageCleared: () -> Unit = {}) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val canPick by rememberUpdatedState(enabled)
    val clearImage by rememberUpdatedState(onImageCleared)
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var attachment by remember { mutableStateOf<PickedFile?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var generation by remember { mutableLongStateOf(0L) }
    fun clear() {
        generation++
        job?.cancel()
        job = null
        attachment = null
        loading = false
        failed = false
    }
    fun picked(uri: Uri?, isImage: Boolean) {
        if (uri == null || !canPick) return
        clear()
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank()) {
            failed = true
            return
        }
        clearImage()
        val chosen = ChosenFile(uri, image = isImage)
        loading = true
        val id = generation
        job = scope.launch {
            try {
                // Android can deliver the activity result before its host starts again.
                val stillAllowed = withTimeout(5000L) { lifecycle.withStarted { canPick } }
                if (!stillAllowed) return@launch
                val result = try {
                    withTimeout(3000L) { describe(context.applicationContext.contentResolver, chosen) }
                } catch (_: TimeoutCancellationException) {
                    PickedFile(chosen, null, null)
                }
                if (id == generation) attachment = result
            } catch (_: TimeoutCancellationException) {
                // If the user never returns to this screen, discard the selection.
            } catch (c: CancellationException) {
                throw c
            } finally {
                if (id == generation) loading = false
            }
        }
    }
    val documentPicker = rememberLauncherForActivityResult(remember { LocalContentPicker() }) { picked(it, false) }
    val imagePicker = rememberLauncherForActivityResult(remember { LocalContentPicker() }) { picked(it, true) }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) clear()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); clear() }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.media_attachment_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.media_attachment_privacy), style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = {
            runCatching { documentPicker.launch("*/*") }.onFailure { failed = true }
        }, enabled = enabled && !loading, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.media_choose_file))
        }
        OutlinedButton(onClick = {
            runCatching { imagePicker.launch("image/*") }.onFailure { failed = true }
        }, enabled = enabled && !loading, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.media_choose_image))
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (failed) Text(stringResource(R.string.media_attachment_error), color = MaterialTheme.colorScheme.error)
        attachment?.let { selected ->
            Text(selected.name ?: stringResource(R.string.media_attachment_unnamed), style = MaterialTheme.typography.bodyMedium)
            selected.size?.let { size ->
                Text(android.text.format.Formatter.formatFileSize(context, size), style = MaterialTheme.typography.labelMedium)
            }
            if (selected.chosen.image && Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                Text(stringResource(R.string.media_ocr_oreo_formats), style = MaterialTheme.typography.bodySmall)
            }
            if (selected.chosen.image) {
                TextButton(onClick = { onImageChosen(selected.chosen.uri) }, enabled = enabled) {
                    Text(stringResource(R.string.media_inspect_image))
                }
            }
            TextButton(onClick = {
                clear()
                if (selected.chosen.image) clearImage()
            }) {
                Text(stringResource(R.string.media_remove_attachment))
            }
        }
    }
}

// Even a faulty provider cannot tie up the UI, dispatch unlimited pending queries,
// or prevent the app from falling back to an unnamed attachment at its deadline.
private val metadataQueries = ThreadPoolExecutor(
    0, 1, 10L, TimeUnit.SECONDS, ArrayBlockingQueue(1),
    { job -> Thread(job, "ma-agent-file-metadata").apply { isDaemon = true } },
)

private suspend fun describe(resolver: ContentResolver, item: ChosenFile): PickedFile =
    suspendCancellableCoroutine { continuation ->
        val fallback = PickedFile(item, null, null)
        val cancellation = CancellationSignal()
        val task = FutureTask<Unit> {
            if (!continuation.isActive) return@FutureTask
            val metadata = try {
                resolver.query(item.uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null, null, null, cancellation)?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use null
                    val displayName = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }
                        ?.let { cursor.getString(it) }
                    val size = cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }
                        ?.let { cursor.getLong(it) }
                    PickedFile(item, MediaPolicy.displayName(displayName), MediaPolicy.declaredSize(size))
                }
            } catch (_: RuntimeException) {
                null
            }
            if (continuation.isActive) continuation.resume(metadata ?: fallback)
        }
        continuation.invokeOnCancellation {
            task.cancel(true)
            metadataQueries.remove(task)
            Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable { runCatching { cancellation.cancel() } })
        }
        try {
            metadataQueries.execute(task)
        } catch (_: RejectedExecutionException) {
            if (continuation.isActive) continuation.resume(fallback)
        }
    }
