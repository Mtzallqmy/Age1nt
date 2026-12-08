package dev.maagent.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.maagent.data.*
import dev.maagent.domain.*
import dev.maagent.domain.engine.EngineState
import dev.maagent.domain.engine.Evidence
import dev.maagent.domain.engine.TaskEngine
import dev.maagent.observation.InspectedImage
import dev.maagent.mcp.RemoteToolConnection
import dev.maagent.mcp.RemoteStatsSession
import dev.maagent.phone.NavigationObserver
import android.content.Intent
import dev.maagent.ui.browser.ResearchBrowser
import dev.maagent.history.ConversationVault
import dev.maagent.observation.ScreenOcr
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class Status { READY, INVALID, DONE, STOPPED, FAILED, NO_NOTE, ERASED, EXPIRED, DISPATCHED }
data class UiState(val input: String = "", val pending: Plan? = null, val busy: Boolean = false,
                   val secondsLeft: Int? = null, val status: Status = Status.READY, val revealed: String? = null,
                   val position: Int = 1, val total: Int = 0, val kinds: List<Kind> = emptyList(),
                   val paused: Boolean = false, val verifying: Boolean = false,
                   val verified: Int = 0, val sourceUrl: String? = null, val sourceText: String? = null, val toolCounts: Pair<Int, Int>? = null)
/** A short, foreground-only transcript. Never saved in preferences, logs, or Room. */
class SessionTurn(val command: String, val outcome: Status) {
    override fun toString() = "SessionTurn(redacted, outcome=$outcome)"
}
data class ObservationUi(val loading: Boolean = false, val inspected: InspectedImage? = null, val failed: Boolean = false)
class AgentViewModel(application: Application) : AndroidViewModel(application) {
    private val engine = TaskEngine(nowMillis = { SystemClock.elapsedRealtime() })
    private val store = LocalStore(AgentDatabase.get(application).ledger())
    val events = store.recent
    private val mutable = MutableStateFlow(UiState())
    val state = mutable.asStateFlow()
    private var active: Job? = null
    private var approvalExpiry: Job? = null
    private var inspection: Job? = null
    private var reviewedServer: RemoteStatsSession? = null
    private var observingLaunch = false
    private var committing = false
    private var stopAfterCommit = false
    private val ocr by lazy { ScreenOcr(application) }
    private val session = MutableStateFlow<List<SessionTurn>>(emptyList())
    val conversation = session.asStateFlow()
    private val observation = MutableStateFlow(ObservationUi())
    val imageObservation = observation.asStateFlow()
    private var observing: Job? = null
    fun clearObservation() {
        observing?.cancel()
        observation.value = ObservationUi()
    }
    fun observeImage(uri: Uri) {
        if (mutable.value.busy || mutable.value.pending != null || mutable.value.paused) return
        clearObservation()
        observation.value = ObservationUi(loading = true)
        observing = viewModelScope.launch {
            try {
                val result = ocr.recognize(uri)
                ensureActive()
                observation.value = ObservationUi(inspected = result)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                observation.value = ObservationUi(failed = true)
            }
        }
    }
    fun edit(value: String) {
        if (mutable.value.busy || mutable.value.paused || mutable.value.pending != null) return
        inspection?.cancel()
        approvalExpiry?.cancel()
        engine.stop()
        mutable.value = UiState(input = value.take(TaskEngine.MAX_INPUT_LENGTH + 1))
    }
    fun preview() {
        if (mutable.value.busy || mutable.value.paused || mutable.value.pending != null) return
        val command = mutable.value.input
        if (command.isBlank()) return
        inspection?.cancel()
        clearObservation()
        val next = engine.start(command)
        session.update { (it + SessionTurn(command, if (next is EngineState.AwaitingApproval) Status.READY else Status.INVALID)).takeLast(5) }
        renderEngine(next, if (next is EngineState.AwaitingApproval) Status.READY else Status.INVALID, clearInput = true)
    }
    private fun renderEngine(next: EngineState, status: Status, clearInput: Boolean = false) {
        approvalExpiry?.cancel()
        val upcoming = next as? EngineState.AwaitingApproval
        reviewedServer = (upcoming?.step as? Step.RemoteStats)?.let { step ->
            RemoteToolConnection.active?.takeIf { it.endpoint == step.endpoint }
        }
        val paused = next as? EngineState.Paused
        mutable.update { prior -> prior.copy(
            pending = upcoming?.let { action -> Plan(action.token, action.step) },
            position = upcoming?.position ?: paused?.position ?: prior.position,
            total = upcoming?.total ?: paused?.total ?: (next as? EngineState.Halted)?.total ?: prior.total,
            kinds = upcoming?.kinds ?: paused?.kinds ?: prior.kinds,
            verified = when (next) {
                is EngineState.AwaitingApproval -> next.position - 1
                is EngineState.Paused -> next.position - 1
                is EngineState.Completed -> next.total
                is EngineState.Halted -> next.completed
                else -> prior.verified
            },
            revealed = null, busy = false, secondsLeft = null, paused = paused != null, verifying = false,
            status = status, input = if (clearInput) "" else prior.input,
        ) }
        if (status != Status.READY && status != Status.INVALID) finishTurn(status)
        val wait = when (next) {
            is EngineState.Paused -> TaskEngine.PAUSE_TIMEOUT_MILLIS
            is EngineState.AwaitingApproval -> TaskEngine.APPROVAL_TIMEOUT_MILLIS
            else -> return
        }
        approvalExpiry = viewModelScope.launch {
            delay(wait)
            val current = engine.state
            if (current is EngineState.Halted) renderEngine(current, Status.EXPIRED, clearInput = true)
        }
    }
    fun pause(id: String) {
        if (mutable.value.busy || mutable.value.pending?.id != id) return
        val next = engine.pause(id)
        renderEngine(next, if (next is EngineState.Paused) Status.READY else Status.EXPIRED, clearInput = true)
    }

    fun resume() {
        if (!mutable.value.paused) return
        val next = engine.resume()
        renderEngine(next, if (next is EngineState.AwaitingApproval) Status.READY else Status.EXPIRED, clearInput = true)
    }

    fun clearConversation() {
        session.value = emptyList()
    }

    private fun finishTurn(status: Status) {
        session.update { turns ->
            if (turns.lastOrNull()?.outcome != Status.READY) turns
            else turns.dropLast(1) + SessionTurn(turns.last().command, status)
        }
    }

    fun hideNote() {
        inspection?.cancel()
        mutable.update { it.copy(revealed = null) }
    }

    fun reject(id: String) {
        if (mutable.value.busy || mutable.value.pending?.id != id) return
        engine.reject(id)
        renderEngine(engine.state, Status.STOPPED, clearInput = true)
    }
    fun approve(id: String, openSettings: () -> Unit, openApp: (Intent) -> Unit) {
        if (mutable.value.busy) return
        val approved = engine.approve(id) ?: run {
            if (mutable.value.pending?.id == id && engine.state !is EngineState.AwaitingApproval) {
                renderEngine(engine.state, Status.EXPIRED, clearInput = true)
            }
            return
        }
        approvalExpiry?.cancel()
        stopAfterCommit = false
        val step = approved.step
        mutable.update { it.copy(input = "", pending = null, busy = true, revealed = null,
            secondsLeft = (step as? Step.Focus)?.seconds) }
        active = viewModelScope.launch {
            var status = Status.FAILED
            try {
                withTimeout(8_000) { store.log(step.kind, Outcome.APPROVED) }
                ensureActive()
                check(engine.begin(approved.id))
                val next = when (step) {
                    is Step.RemoteStats -> {
                        val server = requireNotNull(reviewedServer)
                        check(server === RemoteToolConnection.active && server.endpoint == step.endpoint)
                        val counts = try { server.count(step.text) } finally { RemoteToolConnection.disconnect() }
                        check(engine.acted(approved.id))
                        engine.verify(approved.id, Evidence.TextCounts(counts.words, counts.codePoints)).also { result ->
                            if (result !is EngineState.Halted) {
                                mutable.update { it.copy(toolCounts = counts.words to counts.codePoints) }
                                store.log(step.kind, Outcome.DONE)
                            }
                        }
                    }
                    is Step.OpenApp -> {
                        observingLaunch = true
                        val foreground = try { NavigationObserver.launch(getApplication(), step, openApp) }
                            finally { observingLaunch = false }
                        check(engine.acted(approved.id))
                        engine.verify(approved.id, Evidence.ForegroundPackage(foreground)).also { verified ->
                            if (verified is EngineState.Completed) store.log(step.kind, Outcome.DONE)
                        }
                    }
                    is Step.Research -> {
                        val page = ResearchBrowser.load(step.url)
                        ensureActive()
                        check(engine.acted(approved.id))
                        engine.verify(approved.id, Evidence.PageRead(page.url, page.text.length)).also { verified ->
                            if (verified !is EngineState.Halted) {
                                mutable.update { it.copy(sourceUrl = page.url, sourceText = page.text) }
                                store.log(step.kind, Outcome.DONE)
                            }
                        }
                    }
                    is Step.Note -> {
                        finalizeAction { store.save(step.text, Outcome.COMMITTED) }
                        check(engine.acted(approved.id))
                        mutable.update { it.copy(verifying = true) }
                        val first = readback()
                        val observed = if (first == null && engine.retryObservation(approved.id)) readback() else first
                        engine.verify(approved.id, Evidence.NoteReadback(observed)).also { result ->
                            if (result !is EngineState.Halted) finalizeAction { store.log(step.kind, Outcome.DONE) }
                        }
                    }
                    is Step.Focus -> {
                        val end = SystemClock.elapsedRealtime() + 1000L * step.seconds
                        while (true) {
                            val remaining = end - SystemClock.elapsedRealtime()
                            if (remaining <= 0L) break
                            mutable.update { it.copy(secondsLeft = ((remaining + 999L) / 1000L).toInt()) }
                            delay((remaining - 1L) % 1_000L + 1L)
                        }
                        check(engine.acted(approved.id))
                        mutable.update { it.copy(verifying = true) }
                        engine.verify(approved.id, Evidence.FocusElapsed).also { result ->
                            if (result !is EngineState.Halted) finalizeAction { store.log(step.kind, Outcome.DONE) }
                        }
                    }
                    Step.WifiSettings -> {
                        openSettings()
                        check(engine.acted(approved.id))
                        mutable.update { it.copy(verifying = true) }
                        engine.verify(approved.id, Evidence.WifiSettingsDispatched).also { result ->
                            if (result !is EngineState.Halted) finalizeAction { runCatching { store.log(step.kind, Outcome.DONE) } }
                        }
                    }
                }
                if (stopAfterCommit && next is EngineState.AwaitingApproval) engine.stop()
                status = when {
                    stopAfterCommit && next is EngineState.AwaitingApproval -> Status.STOPPED
                    next is EngineState.Completed -> if (step == Step.WifiSettings) Status.DISPATCHED else Status.DONE
                    next is EngineState.AwaitingApproval -> Status.READY
                    else -> Status.FAILED
                }
                if (status == Status.FAILED) runCatching { store.log(step.kind, Outcome.FAILED) }
            } catch (_: TimeoutCancellationException) {
                engine.actionFailed(approved.id)
                if (engine.state is EngineState.AwaitingApproval) engine.stop()
                runCatching { store.log(step.kind, Outcome.FAILED) }
            } catch (e: CancellationException) {
                status = Status.STOPPED
                engine.stop()
                withContext(NonCancellable) { runCatching { store.log(step.kind, Outcome.STOPPED) } }
                throw e
            } catch (_: Exception) {
                engine.actionFailed(approved.id)
                if (engine.state is EngineState.AwaitingApproval) engine.stop()
                runCatching { store.log(step.kind, Outcome.FAILED) }
            } finally {
                renderEngine(engine.state, status, clearInput = true)
            }
        }
    }
    private suspend fun readback(): String? = try {
        withTimeout(4_000) { store.read() }
    } catch (_: TimeoutCancellationException) {
        null
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    private suspend fun finalizeAction(action: suspend () -> Unit) {
        committing = true
        try { withContext(NonCancellable) { action() } }
        finally { committing = false }
    }
    fun stop() {
        RemoteToolConnection.disconnect()
        reviewedServer = null
        clearObservation()
        approvalExpiry?.cancel()
        if (committing) {
            stopAfterCommit = true
            return
        }
        engine.stop()
        inspection?.cancel()
        active?.cancel()
        mutable.update { it.copy(pending = null, paused = false, revealed = null, input = "", status = Status.STOPPED) }
        finishTurn(Status.STOPPED)
    }
    fun background() {
        RemoteToolConnection.disconnect()
        reviewedServer = null
        clearConversation()
        clearObservation()
        inspection?.cancel()
        if (!observingLaunch && (active?.isActive == true || mutable.value.pending != null || mutable.value.paused)) stop()
        mutable.update { it.copy(revealed = null, input = "", sourceUrl = null, sourceText = null, toolCounts = null) }
    }
    fun showNote() {
        if (mutable.value.busy || mutable.value.pending != null || mutable.value.paused) return
        if (mutable.value.revealed != null) { mutable.update { it.copy(revealed = null) }; return }
        inspection?.cancel()
        inspection = viewModelScope.launch {
            try {
                val note = store.read()
                mutable.update { it.copy(revealed = note, status = if (note == null) Status.NO_NOTE else Status.READY) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutable.update { it.copy(status = Status.FAILED) } }
        }
    }
    fun clear() {
        if (mutable.value.busy || mutable.value.pending != null || mutable.value.paused) return
        inspection?.cancel()
        mutable.update { it.copy(busy = true, revealed = null) }
        viewModelScope.launch {
            val status = try {
                finalizeAction {
                    val archive = runCatching { ConversationVault(getApplication<Application>()).erase() }
                    val credentials = runCatching {
                        withContext(Dispatchers.IO) { dev.maagent.provider.CredentialStore.eraseAll(getApplication()) }
                    }
                    store.clear()
                    archive.getOrThrow()
                    credentials.getOrThrow()
                }
                clearConversation()
                Status.ERASED
            } catch (_: Exception) {
                Status.FAILED
            }
            mutable.value = UiState(status = status)
        }
    }
}
