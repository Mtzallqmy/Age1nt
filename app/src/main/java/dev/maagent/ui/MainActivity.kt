package dev.maagent.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.maagent.R
import dev.maagent.automation.AutomationPanel
import dev.maagent.brief.TextBriefPanel
import dev.maagent.capture.CapturePanel
import dev.maagent.history.ArchivedHistoryPanel
import dev.maagent.mcp.RemoteMcpPanel
import dev.maagent.phone.PhonePanel
import dev.maagent.handoff.HandoffPanel
import dev.maagent.mcp.LocalMcpPanel
import dev.maagent.history.SaveArchivedTurn
import dev.maagent.schedule.ReminderPanel
import dev.maagent.ui.browser.AgentBrowser
import dev.maagent.domain.Kind
import dev.maagent.domain.Plan
import dev.maagent.domain.Step
import dev.maagent.ui.dashboard.AgentDashboard
import dev.maagent.ui.design.AgentMarkdown
import dev.maagent.ui.design.AgentPanel
import dev.maagent.ui.design.AgentTheme
import dev.maagent.ui.design.AgentThemeMode
import dev.maagent.ui.media.AgentAttachments
import dev.maagent.ui.media.AgentVoiceControls

class MainActivity : ComponentActivity() {
    private val model: AgentViewModel by viewModels()
    private val preferences by lazy { getSharedPreferences("appearance", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.decorView.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS)
        }
        setContent {
            var mode by remember {
                mutableStateOf(AgentThemeMode.entries.firstOrNull { it.name == preferences.getString("theme", null) }
                    ?: AgentThemeMode.System)
            }
            val useLightIconsBackground = mode == AgentThemeMode.Light ||
                (mode == AgentThemeMode.System && !isSystemInDarkTheme())
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = useLightIconsBackground
                    isAppearanceLightNavigationBars = useLightIconsBackground
                }
            }
            AgentTheme(mode) {
                AgentScreen(model, mode, { next ->
                    mode = next
                    preferences.edit().putString("theme", next.name).apply()
                }, openPrivacy = {
                    runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null))) }.isSuccess
                }) {
                    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                        throw ActivityNotFoundException("Approval screen is no longer active")
                    startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                }
            }
        }
    }

    override fun onPause() { model.hideNote(); super.onPause() }
    override fun onStop() { model.background(); super.onStop() }
}

private enum class AgentSection { Workspace, Browser, Capture, Dashboard }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentScreen(vm: AgentViewModel, mode: AgentThemeMode, onTheme: (AgentThemeMode) -> Unit,
                        openPrivacy: () -> Boolean, openWifi: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val s by vm.state.collectAsStateWithLifecycle()
    val active = s.busy || s.pending != null || s.paused
    var section by rememberSaveable { mutableStateOf(AgentSection.Workspace) }
    fun select(destination: AgentSection) {
        if (destination == section) return
        vm.hideNote()
        vm.clearObservation()
        section = destination
    }
    var erasePrompt by remember { mutableStateOf(false) }
    var themePrompt by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<String?>(null) }
    val pending = s.pending
    LaunchedEffect(pending?.id) { review = pending?.id }
    Scaffold(bottomBar = {
        Surface(tonalElevation = 3.dp) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (active) FilledTonalButton(vm::stop, modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer)) {
                    Text(stringResource(R.string.ui_emergency))
                }
                FlowRow(Modifier.widthIn(max = 760.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgentSection.entries.forEach { destination ->
                        val title = when (destination) {
                            AgentSection.Workspace -> R.string.ui_chat
                            AgentSection.Browser -> R.string.ui_browser
                            AgentSection.Capture -> R.string.ui_capture_tab
                            AgentSection.Dashboard -> R.string.ui_dashboard
                        }
                        FilterChip(section == destination, { select(destination) },
                            { Text(stringResource(title)) },
                            enabled = !active || destination == AgentSection.Workspace || destination == AgentSection.Dashboard)
                    }
                }
            }
        }
    }) { inset ->
        Column(Modifier.fillMaxSize().padding(inset).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
                    Text("MA", Modifier.padding(10.dp), style = MaterialTheme.typography.titleSmall)
                }
                Text(stringResource(R.string.app_name), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
                TextButton({ themePrompt = true }) { Text(stringResource(R.string.ui_appearance)) }
            }
            val column = Modifier.weight(1f).widthIn(max = 760.dp).fillMaxWidth()
            when (section) {
                AgentSection.Dashboard -> {
                    val events by vm.events.collectAsStateWithLifecycle(initialValue = emptyList())
                    val reviewedCommands: (String) -> Unit = { commands ->
                        val current = vm.state.value
                        if (!current.busy && !current.paused && current.pending == null) {
                            select(AgentSection.Workspace)
                            vm.edit(commands)
                            vm.preview()
                        }
                    }
                    AgentDashboard(events = events, active = active, canManageData = !active, revealedNote = s.revealed,
                        onToggleNote = vm::showNote, onEraseLocalData = { erasePrompt = true }, onOpenPrivacy = openPrivacy,
                        modifier = column,
                        templateContent = {
                            AutomationPanel(enabled = !active, onReview = reviewedCommands)
                        },
                        reminderContent = { ReminderPanel(enabled = !active) },
                        historyContent = { ArchivedHistoryPanel(enabled = !active, onReview = reviewedCommands) },
                        handoffContent = {
                            PhonePanel(enabled = !active, onReview = reviewedCommands)
                            HandoffPanel(enabled = !active, onReviewPlan = reviewedCommands)
                        },
                        mcpContent = {
                            LocalMcpPanel(enabled = !active)
                            RemoteMcpPanel(enabled = !active, onReview = reviewedCommands)
                        })
                }
                AgentSection.Workspace -> AgentConversation(vm, s, active, { review = pending?.id }, column)
                AgentSection.Capture -> CapturePanel(enabled = !active, modifier = column)
                AgentSection.Browser -> BrowserWorkspace(onClose = { select(AgentSection.Workspace) }, modifier = column)
            }
        }
    }
    if (themePrompt) AlertDialog(onDismissRequest = { themePrompt = false },
        title = { Text(stringResource(R.string.ui_appearance)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                AgentThemeMode.entries.forEach { theme ->
                    val label = when (theme) {
                        AgentThemeMode.System -> R.string.ui_theme_system
                        AgentThemeMode.Light -> R.string.ui_theme_light
                        AgentThemeMode.Dark -> R.string.ui_theme_dark
                        AgentThemeMode.Amoled -> R.string.ui_theme_amoled
                    }
                    FilterChip(selected = mode == theme, onClick = { onTheme(theme); themePrompt = false },
                        label = { Text(stringResource(label)) }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = { TextButton({ themePrompt = false }) { Text(stringResource(R.string.ui_close)) } })
    if (pending != null && review == pending.id) {
        ReviewDialog(pending, onDismiss = { review = null },
            onApprove = { review = null; vm.approve(pending.id, openWifi) { intent ->
                check(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                context.startActivity(intent)
            } },
            onReject = { review = null; vm.reject(pending.id) })
    }
    if (erasePrompt && !active) AlertDialog(onDismissRequest = { erasePrompt = false },
        title = { Text(stringResource(R.string.erase)) }, text = { Text(stringResource(R.string.confirm_erase)) },
        confirmButton = { TextButton({ erasePrompt = false; vm.clear() }) { Text(stringResource(R.string.erase)) } },
        dismissButton = { TextButton({ erasePrompt = false }) { Text(stringResource(R.string.cancel)) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrowserWorkspace(onClose: () -> Unit, modifier: Modifier = Modifier) {
    var brief by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize()) {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!brief, { brief = false }, { Text(stringResource(R.string.brief_browser_tab)) })
            FilterChip(brief, { brief = true }, { Text(stringResource(R.string.brief_text_tab)) })
        }
        if (brief) TextBriefPanel(Modifier.weight(1f).fillMaxWidth())
        else AgentBrowser(onClose = onClose, modifier = Modifier.weight(1f).fillMaxWidth())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentConversation(vm: AgentViewModel, state: UiState, active: Boolean, onReview: () -> Unit, modifier: Modifier) {
    val observation by vm.imageObservation.collectAsStateWithLifecycle()
    val turns by vm.conversation.collectAsStateWithLifecycle()
    val status = statusResource(state.status)?.let { stringResource(it) }
    val intro = stringResource(R.string.intro)
    val headline = stringResource(R.string.headline)
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("intro") {
            AgentPanel(accent = true) {
                Text(stringResource(R.string.eyebrow), color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium)
                AgentMarkdown("## " + headline + "\n\n" + intro, Modifier.fillMaxWidth())
            }
        }
        if (state.total > 0) item("plan") { TaskCard(state, onReview, vm::pause, vm::resume, vm::stop) }
        state.toolCounts?.let { (words, points) ->
            item("tool-counts") { AgentPanel { Text(stringResource(R.string.remote_counts, words, points)) } }
        }
        state.sourceText?.let { text ->
            item("research-result") {
                AgentPanel {
                    Text(state.sourceUrl.orEmpty(), style = MaterialTheme.typography.labelMedium)
                    Text(text)
                }
            }
        }
        if (turns.isNotEmpty()) item("conversation") {
            // The last turn is on top so the active plan remains close to the top on small screens.
            AgentPanel {
                Text(stringResource(R.string.ui_session), Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                for (turn in turns.asReversed()) {
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
                        // Keep raw user text inert; never interpret strings as links or action buttons.
                        Text(turn.command, Modifier.fillMaxWidth().padding(12.dp), maxLines = 6,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    val reply = statusResource(turn.outcome)?.let { stringResource(it) } ?: stringResource(R.string.ui_review_ready)
                    AgentMarkdown(reply, Modifier.fillMaxWidth().padding(horizontal = 8.dp))
                    SaveArchivedTurn(turn, enabled = !active)
                }
                TextButton(vm::clearConversation) { Text(stringResource(R.string.ui_clear_session)) }
            }
        }
        if (status != null && turns.lastOrNull()?.outcome != state.status) item("status") {
            AgentPanel {
                AgentMarkdown(status, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        if (!active) item("composer") {
            AgentPanel {
                OutlinedTextField(value = state.input, onValueChange = vm::edit,
                    label = { Text(stringResource(R.string.command)) }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(R.string.example_note to R.string.sample_note, R.string.example_focus to R.string.sample_focus,
                        R.string.example_wifi to R.string.sample_wifi, R.string.example_multi to R.string.sample_multi)
                        .forEach { (label, example) ->
                            val value = stringResource(example)
                            AssistChip({ vm.edit(value) }, { Text(stringResource(label)) })
                        }
                }
                AgentVoiceControls(enabled = true, speechText = status ?: intro, observedDraft = state.input,
                    readDraft = { vm.state.value.input }, onTranscript = vm::edit)
                Button(vm::preview, enabled = state.input.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.preview))
                }
            }
        }
        if (!active) item("attachments") {
            AgentPanel {
                Text(stringResource(R.string.ocr_title), Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.ocr_description), style = MaterialTheme.typography.bodySmall)
                AgentAttachments(enabled = !observation.loading, onImageChosen = vm::observeImage, onImageCleared = vm::clearObservation)
                if (observation.loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    TextButton(vm::clearObservation) { Text(stringResource(R.string.cancel)) }
                }
                if (observation.failed) Text(stringResource(R.string.ocr_error), color = MaterialTheme.colorScheme.error)
                observation.inspected?.let { inspected ->
                    inspected.preview?.let { preview ->
                        val image = remember(preview) { preview.asImageBitmap() }
                        Image(image, contentDescription = stringResource(R.string.ui_image_preview),
                            modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp), contentScale = ContentScale.Fit)
                    }
                    Text(inspected.result.text.ifBlank { stringResource(R.string.ocr_empty) })
                    if (inspected.result.isTruncated) Text(stringResource(R.string.ocr_truncated))
                    TextButton(vm::clearObservation) { Text(stringResource(R.string.ocr_clear)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskCard(s: UiState, onReview: () -> Unit, onPause: (String) -> Unit, onResume: () -> Unit,
                     onCancel: () -> Unit) {
    AgentPanel {
        Text(stringResource(R.string.ui_task), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        val progress by animateFloatAsState(s.verified.toFloat() / s.total.coerceAtLeast(1), label = "verified steps")
        LinearProgressIndicator(progress = { progress },
            modifier = Modifier.fillMaxWidth())
        val phase = when {
            s.paused -> R.string.ui_paused
            s.verifying -> R.string.ui_verifying
            s.busy -> R.string.ui_running
            s.pending != null -> R.string.ui_awaiting
            else -> null
        }
        phase?.let {
            Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.primary)
        }
        if (phase != null) Text(stringResource(R.string.step_progress, s.position, s.total))
        for ((index, kind) in s.kinds.take(s.total).withIndex()) {
            val label = stringResource(when (kind) {
                Kind.REMOTE_STATS -> R.string.remote_title
                Kind.OPEN_APP -> R.string.phone_title
                Kind.RESEARCH -> R.string.research_label
                Kind.NOTE -> R.string.example_note
                Kind.FOCUS -> R.string.example_focus
                Kind.WIFI -> R.string.wifi_label
            })
            Text(stringResource(if (index < s.verified) R.string.ui_verified_step else R.string.ui_plan_step, index + 1, label),
                color = if (index < s.verified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        s.secondsLeft?.let { Text(stringResource(R.string.remaining, it), style = MaterialTheme.typography.headlineSmall) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            s.pending?.let {
                Button(onReview) { Text(stringResource(R.string.plan)) }
                OutlinedButton({ onPause(it.id) }) { Text(stringResource(R.string.ui_pause)) }
            }
            if (s.paused) {
                Button(onResume) { Text(stringResource(R.string.ui_resume)) }
                OutlinedButton(onCancel) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

@Composable
private fun ReviewDialog(plan: Plan, onDismiss: () -> Unit, onApprove: () -> Unit, onReject: () -> Unit) {
    val summary = when (val step = plan.step) {
        is Step.RemoteStats -> stringResource(R.string.remote_action, step.endpoint, step.text)
        is Step.OpenApp -> stringResource(R.string.phone_summary, step.component, step.signer)
        is Step.Research -> stringResource(R.string.research_summary, step.url)
        is Step.Note -> stringResource(R.string.note_summary, step.text)
        is Step.Focus -> stringResource(R.string.focus_summary, step.seconds)
        Step.WifiSettings -> stringResource(R.string.wifi_summary)
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.plan)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(summary) } },
        confirmButton = { Button(onApprove) { Text(stringResource(R.string.approve)) } },
        dismissButton = { TextButton(onReject) { Text(stringResource(R.string.cancel)) } })
}

private fun statusResource(status: Status): Int? = when (status) {
    Status.READY -> null
    Status.INVALID -> R.string.invalid
    Status.DONE -> R.string.done
    Status.STOPPED -> R.string.stopped
    Status.FAILED -> R.string.failed
    Status.DISPATCHED -> R.string.wifi_dispatched
    Status.NO_NOTE -> R.string.empty_note
    Status.ERASED -> R.string.erased
    Status.EXPIRED -> R.string.approval_expired
}
