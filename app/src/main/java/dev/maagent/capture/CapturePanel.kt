package dev.maagent.capture

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import dev.maagent.R
import dev.maagent.ui.design.AgentPanel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun CapturePanel(enabled: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = context.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val permitted by rememberUpdatedState(enabled)
    val state by FrameSession.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var pickerId by remember { mutableStateOf<String?>(null) }
    var notificationInfo by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationInfo = !it
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = pickerId
        pickerId = null
        if (id != null) {
            val data = result.data
            if (result.resultCode != Activity.RESULT_OK || data == null) {
                FrameSession.fail(id)
            } else scope.launch {
                // ActivityResult may arrive before onResume. Never start capture from the background.
                val started = withTimeoutOrNull(3500) {
                    lifecycle.withResumed {
                        if (!permitted || !FrameCaptureService.noticeAvailable(app)) return@withResumed false
                        val manager = context.getSystemService(WindowManager::class.java) ?: return@withResumed false
                        val size = if (Build.VERSION.SDK_INT >= 30) {
                            val bounds = manager.maximumWindowMetrics.bounds
                            FramePolicy.size(bounds.width(), bounds.height())
                        } else {
                            val metrics = android.util.DisplayMetrics()
                            @Suppress("DEPRECATION")
                            manager.defaultDisplay.getRealMetrics(metrics)
                            FramePolicy.size(metrics.widthPixels, metrics.heightPixels)
                        } ?: return@withResumed false
                        if (!FrameSession.authorize(id, data, size)) return@withResumed false
                        runCatching {
                            app.startForegroundService(Intent(app, FrameCaptureService::class.java)
                                .putExtra(FrameCaptureService.ID, id)) != null
                        }.getOrDefault(false)
                    }
                }
                if (started != true) FrameSession.fail(id)
            }
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            // An already-approved single frame may arrive just after Android foregrounds the selected app.
            // No new capture can start here; the service still enforces its original five-second deadline.
            if (event == Lifecycle.Event.ON_STOP && FrameSession.state.value.status !in
                setOf(FrameStatus.PICKER, FrameStatus.WAITING)) {
                FrameSession.cancel(app)
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            FrameSession.cancel(app)
        }
    }
    LaunchedEffect(enabled) { if (!enabled) { pickerId = null; FrameSession.cancel(app) } }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AgentPanel(accent = true) {
            Text(stringResource(R.string.capture_title), Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.capture_explanation))
            Text(stringResource(R.string.capture_privacy), style = MaterialTheme.typography.bodySmall)
        }
        AgentPanel {
            when (state.status) {
                FrameStatus.PICKER, FrameStatus.WAITING -> {
                    Text(stringResource(R.string.capture_wait))
                    OutlinedButton({ pickerId = null; FrameSession.cancel(app) }) { Text(stringResource(R.string.capture_stop)) }
                }
                FrameStatus.READY -> {
                    state.bitmap?.let { bitmap ->
                        Image(remember(bitmap) { bitmap.asImageBitmap() }, stringResource(R.string.capture_result),
                            Modifier.fillMaxWidth().heightIn(max = 340.dp), contentScale = ContentScale.Fit)
                    }
                    Text(stringResource(R.string.capture_ready), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton({ FrameSession.cancel(app) }) { Text(stringResource(R.string.capture_clear)) }
                }
                FrameStatus.IDLE, FrameStatus.FAILED -> {
                    if (state.status == FrameStatus.FAILED) Text(stringResource(R.string.capture_failed))
                    Button({
                        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@Button
                        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            notificationInfo = true
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else if (!FrameCaptureService.noticeAvailable(app)) {
                            notificationInfo = true
                        } else {
                            notificationInfo = false
                            val id = FrameSession.begin()
                            pickerId = id
                            try {
                                val manager = context.getSystemService(MediaProjectionManager::class.java) ?: error("No projection service")
                                picker.launch(manager.createScreenCaptureIntent())
                            }
                            catch (_: RuntimeException) { pickerId = null; FrameSession.fail(id) }
                        }
                    }, enabled = enabled) { Text(stringResource(R.string.capture_request)) }
                    if (notificationInfo) Text(stringResource(R.string.capture_need_notices), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
