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
import dev.maagent.observation.OcrResult
import dev.maagent.observation.ScreenOcr
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class Status { READY, INVALID, DONE, STOPPED, FAILED, NO_NOTE, ERASED, EXPIRED, DISPATCHED }
data class UiState(val input: String = "", val pending: Plan? = null, val busy: Boolean = false,
                   val secondsLeft: Int? = null, val status: Status = Status.READY, val revealed: String? = null,
                   val position: Int = 1, val total: Int = 1, val kinds: List<Kind> = emptyList())
data class ObservationUi(val loading: Boolean = false, val result: OcrResult? = null, val failed: Boolean = false)
class AgentViewModel(application: Application) : AndroidViewModel(application) {
    private val engine = TaskEngine(nowMillis = { SystemClock.elapsedRealtime() })
    private val store = LocalStore(AgentDatabase.get(application).ledger())
    val events = store.recent
    private val mutable = MutableStateFlow(UiState())
    val state = mutable.asStateFlow()
    private var active: Job? = null
    private var inspection: Job? = null
    private var committing = false
    private var stopAfterCommit = false
    private val ocr by lazy { ScreenOcr(application) }
    private val observation = MutableStateFlow(ObservationUi())
    val imageObservation = observation.asStateFlow()
    private var observing: Job? = null
    fun clearObservation() {
        observing?.cancel()
        observation.value = ObservationUi()
    }
    fun observeImage(uri: Uri) {
        if (mutable.value.busy || mutable.value.pending != null) return
        clearObservation()
        observation.value = ObservationUi(loading = true)
        observing = viewModelScope.launch {
            try {
                val result = ocr.recognize(uri)
                ensureActive()
                observation.value = ObservationUi(result = result)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                observation.value = ObservationUi(failed = true)
            }
        }
    }
    fun edit(value: String) {
        if (mutable.value.busy) return
        inspection?.cancel()
        engine.stop()
        mutable.update { it.copy(input = value.take(TaskEngine.MAX_INPUT_LENGTH + 1), pending = null, revealed = null, status = Status.READY) }
    }
    fun preview() {
        if (mutable.value.busy) return
        inspection?.cancel()
        val next = engine.start(mutable.value.input)
        renderEngine(next, if (next is EngineState.AwaitingApproval) Status.READY else Status.INVALID)
    }
    private fun renderEngine(next: EngineState, status: Status, clearInput: Boolean = false) {
        val upcoming = next as? EngineState.AwaitingApproval
        mutable.update { it.copy(
            pending = upcoming?.let { action -> Plan(action.token, action.step) },
            position = upcoming?.position ?: it.position, total = upcoming?.total ?: it.total,
            kinds = upcoming?.kinds ?: emptyList(),
            revealed = null, busy = false, secondsLeft = null,
            status = status, input = if (clearInput) "" else it.input,
        ) }
    }
    fun reject(id: String) {
        if (mutable.value.busy || mutable.value.pending?.id != id) return
        engine.reject(id)
        renderEngine(engine.state, Status.STOPPED, clearInput = true)
    }
    fun approve(id: String, openSettings: () -> Unit) {
        if (mutable.value.busy) return
        val approved = engine.approve(id) ?: run {
            if (mutable.value.pending?.id == id && engine.state !is EngineState.AwaitingApproval) {
                renderEngine(engine.state, Status.EXPIRED, clearInput = true)
            }
            return
        }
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
                    is Step.Note -> {
                        finalizeAction { store.save(step.text, Outcome.COMMITTED) }
                        check(engine.acted(approved.id))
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
                            delay(minOf(remaining, 250L))
                        }
                        check(engine.acted(approved.id))
                        engine.verify(approved.id, Evidence.FocusElapsed).also { result ->
                            if (result !is EngineState.Halted) finalizeAction { store.log(step.kind, Outcome.DONE) }
                        }
                    }
                    Step.WifiSettings -> {
                        openSettings()
                        check(engine.acted(approved.id))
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
        clearObservation()
        if (committing) {
            stopAfterCommit = true
            return
        }
        engine.stop()
        inspection?.cancel()
        active?.cancel()
        mutable.update { it.copy(pending = null, revealed = null, input = "", status = Status.STOPPED) }
    }
    fun background() {
        clearObservation()
        inspection?.cancel()
        if (active?.isActive == true || mutable.value.pending != null) stop()
        mutable.update { it.copy(revealed = null, input = "") }
    }
    fun showNote() {
        if (mutable.value.busy || mutable.value.pending != null) return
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
        if (mutable.value.busy || mutable.value.pending != null) return
        inspection?.cancel()
        mutable.update { it.copy(busy = true, revealed = null) }
        viewModelScope.launch {
            val status = try { finalizeAction { store.clear() }; Status.ERASED } catch (_: Exception) { Status.FAILED }
            mutable.value = UiState(status = status)
        }
    }
}
