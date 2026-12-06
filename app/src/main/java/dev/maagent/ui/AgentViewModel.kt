package dev.maagent.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.maagent.data.*
import dev.maagent.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class Status { READY, INVALID, DONE, STOPPED, FAILED, NO_NOTE, ERASED, EXPIRED }
data class UiState(val input: String = "", val pending: Plan? = null, val busy: Boolean = false,
                   val secondsLeft: Int? = null, val status: Status = Status.READY, val revealed: String? = null)
class AgentViewModel(application: Application) : AndroidViewModel(application) {
    private val planner = LocalPlanner()
    private val gate = ApprovalGate()
    private val store = LocalStore(AgentDatabase.get(application).ledger())
    val events = store.recent
    private val mutable = MutableStateFlow(UiState())
    val state = mutable.asStateFlow()
    private var active: Job? = null
    private var inspection: Job? = null
    private var committing = false
    fun edit(value: String) {
        if (mutable.value.busy) return
        inspection?.cancel()
        gate.stop()
        mutable.update { it.copy(input = value.take(540), pending = null, revealed = null, status = Status.READY) }
    }
    fun preview() {
        if (mutable.value.busy) return
        inspection?.cancel()
        val plan = planner.plan(mutable.value.input)
        gate.stage(plan)
        mutable.update { it.copy(pending = plan, revealed = null, status = if (plan == null) Status.INVALID else Status.READY) }
    }
    fun approve(id: String, openSettings: () -> Unit) {
        if (mutable.value.busy) return
        val plan = gate.take(id) ?: run {
            if (mutable.value.pending?.id == id && gate.pending == null) {
                mutable.update { it.copy(pending = null, status = Status.EXPIRED) }
            }
            return
        }
        mutable.update { it.copy(pending = null, busy = true, revealed = null, secondsLeft = (plan.step as? Step.Focus)?.seconds) }
        active = viewModelScope.launch {
            var status = Status.DONE
            try {
                store.log(plan.step.kind, Outcome.APPROVED)
                ensureActive()
                when (val step = plan.step) {
                    is Step.Note -> finalizeAction { store.save(step.text) }
                    is Step.Focus -> {
                        val end = SystemClock.elapsedRealtime() + 1000L * step.seconds
                        while (true) {
                            val remaining = end - SystemClock.elapsedRealtime()
                            if (remaining <= 0L) break
                            mutable.update { it.copy(secondsLeft = ((remaining + 999L) / 1000L).toInt()) }
                            delay(minOf(remaining, 250L))
                        }
                        finalizeAction { store.log(step.kind, Outcome.DONE) }
                    }
                    Step.WifiSettings -> { openSettings(); finalizeAction { runCatching { store.log(step.kind, Outcome.DONE) } } }
                }
            } catch (e: CancellationException) {
                status = Status.STOPPED
                withContext(NonCancellable) { runCatching { store.log(plan.step.kind, Outcome.STOPPED) } }
                throw e
            } catch (_: Exception) {
                status = Status.FAILED
                runCatching { store.log(plan.step.kind, Outcome.FAILED) }
            } finally {
                mutable.update { it.copy(busy = false, input = "", secondsLeft = null, revealed = null, status = status) }
            }
        }
    }
    private suspend fun finalizeAction(action: suspend () -> Unit) {
        committing = true
        try { withContext(NonCancellable) { action() } }
        finally { committing = false }
    }
    fun stop() {
        if (committing) return
        gate.stop()
        inspection?.cancel()
        active?.cancel()
        mutable.update { it.copy(pending = null, revealed = null, input = "", status = Status.STOPPED) }
    }
    fun background() {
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
