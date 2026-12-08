package dev.maagent.domain.engine

import dev.maagent.domain.Kind
import dev.maagent.domain.LocalPlanner
import dev.maagent.domain.Step
import dev.maagent.domain.kind
import java.util.UUID

/** Local execution state; only an exact, current approval can turn a preview into an action. */
sealed interface EngineState {
    data object Idle : EngineState
    data class AwaitingApproval(
        val token: String,
        val step: Step,
        val position: Int,
        val total: Int,
        val kinds: List<Kind>,
    ) : EngineState {
        // A Room/framework logger must not receive note content or a live approval token.
        override fun toString(): String = "AwaitingApproval($position/$total, kind=${step.kind})"
    }
    data class Paused(val position: Int, val total: Int, val kinds: List<Kind>) : EngineState
    data class Acting(val position: Int, val total: Int) : EngineState
    data class Verifying(val position: Int, val total: Int) : EngineState
    data class Completed(val total: Int) : EngineState
    data class Halted(val reason: HaltReason, val completed: Int, val total: Int) : EngineState
}

enum class HaltReason {
    INVALID_INPUT, REJECTED, STOPPED, APPROVAL_EXPIRED, ACTION_TIMEOUT, ACTION_FAILED, UNVERIFIED,
}

/** The only executable value; never construct from free text, a model, or a screen observation. */
class ApprovedAction internal constructor(
    val id: String,
    val step: Step,
    val position: Int,
    val total: Int,
) {
    override fun toString(): String = "ApprovedAction($position/$total, kind=${step.kind})"
}

/** Evidence comes from trusted local adapters, not from commands, a model, or third-party content. */
sealed interface Evidence {
    /** Result of re-reading the committed note from the local store. */
    data class NoteReadback(val text: String?) : Evidence {
        override fun toString(): String = "NoteReadback(redacted)"
    }
    /** Trusted timer finished its interval; the engine also checks the monotonic lower bound. */
    data class TextCounts(val words: Int, val codePoints: Int) : Evidence
    data class ForegroundPackage(val name: String) : Evidence
    data class PageRead(val url: String, val characters: Int) : Evidence
    data object FocusElapsed : Evidence
    /** Android accepted the settings intent; this never attests to any change in Wi-Fi state. */
    data object WifiSettingsDispatched : Evidence
}

/**
 * In-memory Observe → Think → Act → Verify workflow for the closed set of local operations.
 * The driver invokes exactly one side effect per returned action, then reports read-only evidence.
 * Never persist outstanding approval tokens or automatically resume this workflow after process death.
 */
class TaskEngine(
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val parser = LocalPlanner { "unused-engine-parse-id" }
    private var steps: List<Step> = emptyList()
    private var current: EngineState = EngineState.Idle
    private var approvalAt = 0L
    private var pausedAt = 0L
    private var approvedAt = 0L
    private var actionAt: Long? = null
    private var inFlight: ApprovedAction? = null
    private var observationRetries = 0
    private var stagedKinds: List<Kind> = emptyList()

    val state: EngineState
        @Synchronized get() = refresh()

    /** One explicit supported command per line, maximum five. No inferred actions. */
    @Synchronized
    fun start(input: String): EngineState {
        when (refresh()) {
            is EngineState.Acting, is EngineState.Verifying -> return current
            else -> Unit
        }
        val parsed = parse(input)
        if (parsed == null) return finish(EngineState.Halted(HaltReason.INVALID_INPUT, 0, 0))
        steps = parsed
        stagedKinds = parsed.map { it.kind }
        return stage(0)
    }

    /** Revoke the pending approval. Pausing never suspends an already dispatched side effect. */
    @Synchronized
    fun pause(token: String): EngineState {
        val pending = refresh() as? EngineState.AwaitingApproval ?: return current
        if (pending.token != token) return current
        steps = listOf(pending.step) + steps
        pausedAt = nowMillis()
        return EngineState.Paused(pending.position, pending.total, pending.kinds).also { current = it }
    }

    /** Resume by issuing a fresh review, not by running or replaying an action. */
    @Synchronized
    fun resume(): EngineState {
        val paused = refresh() as? EngineState.Paused ?: return current
        return stage(paused.position - 1)
    }

    /** Consumes the current token atomically. Wrong/expired/consumed tokens yield no side effect. */
    @Synchronized
    fun approve(token: String): ApprovedAction? {
        val pending = refresh() as? EngineState.AwaitingApproval ?: return null
        if (pending.token != token) return null
        val action = ApprovedAction(pending.token, pending.step, pending.position, pending.total)
        approvedAt = nowMillis()
        actionAt = null
        observationRetries = 0
        inFlight = action
        current = EngineState.Acting(action.position, action.total)
        return action
    }

    @Synchronized
    fun reject(token: String): EngineState {
        val pending = refresh() as? EngineState.AwaitingApproval ?: return current
        if (pending.token != token) return current
        return finish(EngineState.Halted(HaltReason.REJECTED, pending.position - 1, pending.total))
    }

    /**
     * Consumes the dispatch permit once, after the driver's pre-dispatch checks and immediately
     * before its side effect. Prep delays do not eat into a legitimate two-minute Focus timer.
     */
    @Synchronized
    fun begin(actionId: String): Boolean {
        if (refresh() !is EngineState.Acting || inFlight?.id != actionId || actionAt != null) return false
        actionAt = nowMillis()
        return true
    }

    /** Signals that the driver ran this action; verification still needs independent evidence. */
    @Synchronized
    fun acted(actionId: String): Boolean {
        if (refresh() !is EngineState.Acting || actionAt == null) return false
        val action = inFlight?.takeIf { it.id == actionId } ?: return false
        current = EngineState.Verifying(action.position, action.total)
        return true
    }

    /**
     * Allows one repeated read of an unavailable note observation only. It never re-issues an
     * approved action, extends a deadline, or retries a mismatch. On exhaustion the task halts.
     */
    @Synchronized
    fun retryObservation(actionId: String): Boolean {
        if (refresh() !is EngineState.Verifying) return false
        val action = inFlight?.takeIf { it.id == actionId } ?: return false
        if (action.step !is Step.Note || observationRetries != 0) {
            finishHalted(HaltReason.UNVERIFIED, action)
            return false
        }
        observationRetries += 1
        return true
    }

    @Synchronized
    fun verify(actionId: String, evidence: Evidence): EngineState {
        if (refresh() !is EngineState.Verifying) return current
        val action = inFlight?.takeIf { it.id == actionId } ?: return current
        val verified = when (val step = action.step) {
            is Step.RemoteStats -> evidence is Evidence.TextCounts && dev.maagent.mcp.verifyLocalStats(step.text, evidence.words, evidence.codePoints)
            is Step.OpenApp -> evidence is Evidence.ForegroundPackage && evidence.name == step.component.substringBefore('/')
            is Step.Research -> evidence is Evidence.PageRead && evidence.url == step.url && evidence.characters in 1..9000
            is Step.Note -> evidence is Evidence.NoteReadback && evidence.text == step.text
            is Step.Focus -> evidence == Evidence.FocusElapsed &&
                actionAt?.let(::elapsed)?.let { it >= step.seconds * 1_000L } == true
            Step.WifiSettings -> evidence == Evidence.WifiSettingsDispatched
        }
        if (!verified) return finishHalted(HaltReason.UNVERIFIED, action)
        return if (action.position == action.total) {
            finish(EngineState.Completed(action.total))
        } else {
            stage(action.position)
        }
    }

    /** Ambiguous or confirmed action failure is never automatically retried, even after timeout. */
    @Synchronized
    fun actionFailed(actionId: String): EngineState {
        val now = refresh()
        if (now !is EngineState.Acting && now !is EngineState.Verifying) return current
        val action = inFlight?.takeIf { it.id == actionId } ?: return current
        return finishHalted(HaltReason.ACTION_FAILED, action)
    }

    @Synchronized
    fun stop(): EngineState {
        return when (val now = refresh()) {
            is EngineState.Paused ->
                finish(EngineState.Halted(HaltReason.STOPPED, now.position - 1, now.total))
            is EngineState.AwaitingApproval ->
                finish(EngineState.Halted(HaltReason.STOPPED, now.position - 1, now.total))
            is EngineState.Acting, is EngineState.Verifying ->
                inFlight?.let { finishHalted(HaltReason.STOPPED, it) } ?: now
            else -> now
        }
    }

    private fun parse(input: String): List<Step>? {
        if (input.length > MAX_INPUT_LENGTH) return null
        // Permit CR only as part of CRLF. Suppress embedded direction overrides or isolates in the
        // preview so note data can't visually masquerade as one of the approval UI labels.
        val normalized = input.replace("\r\n", "\n")
        if (normalized.any { it == '\r' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }) return null
        val rows = normalized.trim().split('\n', limit = MAX_STEPS + 1)
        if (rows.size !in 1..MAX_STEPS) return null
        val parsed = rows.map { parser.plan(it)?.step ?: return null }
        if (parsed.dropLast(1).any { it == Step.WifiSettings || it is Step.OpenApp }) return null
        return parsed
    }

    private fun stage(index: Int): EngineState {
        // Preserve non-sensitive kinds, not completed payloads.
        val step = steps.first()
        steps = steps.drop(1)
        inFlight = null
        actionAt = null
        observationRetries = 0
        approvalAt = nowMillis()
        return EngineState.AwaitingApproval(
            UUID.randomUUID().toString(), step, index + 1, stagedKinds.size, stagedKinds.toList(),
        ).also { current = it }
    }

    private fun refresh(): EngineState {
        when (val now = current) {
            is EngineState.Paused ->
                if (expired(pausedAt, PAUSE_TIMEOUT_MILLIS)) {
                    return finish(EngineState.Halted(HaltReason.APPROVAL_EXPIRED, now.position - 1, now.total))
                }
            is EngineState.AwaitingApproval ->
                if (expired(approvalAt, APPROVAL_TIMEOUT_MILLIS)) {
                    return finish(EngineState.Halted(HaltReason.APPROVAL_EXPIRED, now.position - 1, now.total))
                }
            is EngineState.Acting, is EngineState.Verifying -> {
                val started = actionAt
                val timedOut = if (started == null) expired(approvedAt, DISPATCH_TIMEOUT_MILLIS)
                    else expired(started, ACTION_TIMEOUT_MILLIS)
                if (timedOut) inFlight?.let { return finishHalted(HaltReason.ACTION_TIMEOUT, it) }
            }
            else -> Unit
        }
        return current
    }

    private fun elapsed(since: Long): Long? {
        val now = nowMillis()
        if (now < since) return null
        return (now - since).takeIf { it >= 0 }
    }

    private fun expired(since: Long, after: Long): Boolean = elapsed(since)?.let { it >= after } ?: true

    private fun finishHalted(reason: HaltReason, action: ApprovedAction): EngineState =
        finish(EngineState.Halted(reason, action.position - 1, action.total))

    private fun finish(terminal: EngineState): EngineState {
        steps = emptyList()
        stagedKinds = emptyList()
        inFlight = null
        actionAt = null
        observationRetries = 0
        current = terminal
        return terminal
    }

    companion object {
        const val MAX_STEPS = 5
        const val MAX_INPUT_LENGTH = 2_704
        const val APPROVAL_TIMEOUT_MILLIS = 120_000L
        const val PAUSE_TIMEOUT_MILLIS = 120_000L
        const val DISPATCH_TIMEOUT_MILLIS = 10_000L
        const val ACTION_TIMEOUT_MILLIS = 125_000L
    }
}
