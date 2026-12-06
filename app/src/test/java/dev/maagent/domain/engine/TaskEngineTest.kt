package dev.maagent.domain.engine

import dev.maagent.domain.Kind
import dev.maagent.domain.Step
import org.junit.Assert.*
import org.junit.Test

class TaskEngineTest {
    private var now = 1_000L
    private val engine = TaskEngine { now }

    private fun pending(state: EngineState = engine.state): EngineState.AwaitingApproval =
        state as EngineState.AwaitingApproval

    private fun approve(state: EngineState = engine.state): ApprovedAction {
        val approved = checkNotNull(engine.approve(pending(state).token))
        assertTrue(engine.begin(approved.id))
        return approved
    }

    private fun halt(state: EngineState, reason: HaltReason, completed: Int, total: Int) {
        assertEquals(EngineState.Halted(reason, completed, total), state)
    }

    @Test
    fun eachVerifiedStepNeedsFreshExplicitApproval() {
        val preview = pending(engine.start("ملاحظة: عمل\r\nتركيز: ٢\r\nwifi"))
        assertEquals(listOf(Kind.NOTE, Kind.FOCUS, Kind.WIFI), preview.kinds)
        assertEquals(1, preview.position)
        val note = approve(preview)
        assertEquals(Step.Note("عمل"), note.step)
        assertEquals(EngineState.Acting(1, 3), engine.state)
        assertNull(engine.approve(preview.token))
        assertEquals(EngineState.Acting(1, 3), engine.verify(note.id, Evidence.NoteReadback("عمل")))
        assertTrue(engine.acted(note.id))
        assertFalse(engine.acted(note.id))
        assertEquals(EngineState.Verifying(1, 3), engine.state)
        val focusPreview = pending(engine.verify(note.id, Evidence.NoteReadback("عمل")))
        assertEquals(2, focusPreview.position)
        assertEquals(preview.kinds, focusPreview.kinds)
        assertNotEquals(preview.token, focusPreview.token)
        assertNull(engine.approve(preview.token))
        assertEquals(focusPreview, engine.verify(note.id, Evidence.NoteReadback("عمل")))
        val focus = approve(focusPreview)
        assertEquals(Step.Focus(2), focus.step)
        now += 2_000
        assertTrue(engine.acted(focus.id))
        val wifiPreview = pending(engine.verify(focus.id, Evidence.FocusElapsed))
        assertEquals(3, wifiPreview.position)
        val wifi = approve(wifiPreview)
        assertEquals(Step.WifiSettings, wifi.step)
        assertTrue(engine.acted(wifi.id))
        assertEquals(EngineState.Completed(3), engine.verify(wifi.id, Evidence.WifiSettingsDispatched))
        assertNull(engine.approve(wifiPreview.token))
    }

    @Test
    fun expiryBoundaryAndClockRegressionFailClosed() {
        val preview = pending(engine.start("wifi"))
        now += TaskEngine.APPROVAL_TIMEOUT_MILLIS
        assertNull(engine.approve(preview.token))
        halt(engine.state, HaltReason.APPROVAL_EXPIRED, 0, 1)

        val replacement = pending(engine.start("wifi"))
        now--
        assertNull(engine.approve(replacement.token))
        halt(engine.state, HaltReason.APPROVAL_EXPIRED, 0, 1)

        val valid = pending(engine.start("wifi"))
        now += TaskEngine.APPROVAL_TIMEOUT_MILLIS - 1
        assertNotNull(engine.approve(valid.token))
    }

    @Test
    fun approvalExpiryAfterVerifiedStepRetainsOnlyProgress() {
        val old = approve(engine.start("note: private\nfocus: 1"))
        assertTrue(engine.acted(old.id))
        val next = pending(engine.verify(old.id, Evidence.NoteReadback("private")))
        now += TaskEngine.APPROVAL_TIMEOUT_MILLIS
        assertNull(engine.approve(next.token))
        halt(engine.state, HaltReason.APPROVAL_EXPIRED, 1, 2)
    }

    @Test
    fun staleTokensAndCallbacksCannotAffectReplacementOrCurrentAction() {
        val old = pending(engine.start("note: before"))
        val replacement = pending(engine.start("note: after"))
        assertNull(engine.approve(old.token))
        assertEquals(replacement, engine.reject(old.token))
        val active = approve(replacement)
        assertEquals(EngineState.Acting(1, 1), engine.start("wifi"))
        assertFalse(engine.acted(old.token))
        assertEquals(EngineState.Acting(1, 1), engine.actionFailed(old.token))
        assertTrue(engine.acted(active.id))
        assertFalse(engine.retryObservation(old.token))
        assertEquals(EngineState.Verifying(1, 1), engine.verify(old.token, Evidence.NoteReadback("after")))
        assertEquals(EngineState.Completed(1), engine.verify(active.id, Evidence.NoteReadback("after")))
    }

    @Test
    fun rejectionHaltsRemainder() {
        val first = approve(engine.start("note: first\nfocus: 2\nwifi"))
        assertTrue(engine.acted(first.id))
        val second = pending(engine.verify(first.id, Evidence.NoteReadback("first")))
        halt(engine.reject(second.token), HaltReason.REJECTED, 1, 3)
        assertNull(engine.approve(second.token))
    }

    @Test
    fun stopRevokesApprovalAndDiscardsLaterCallbacks() {
        val waiting = pending(engine.start("note: keep private"))
        halt(engine.stop(), HaltReason.STOPPED, 0, 1)
        assertNull(engine.approve(waiting.token))

        val running = approve(engine.start("focus: 120\nwifi"))
        halt(engine.stop(), HaltReason.STOPPED, 0, 2)
        assertFalse(engine.acted(running.id))
        halt(engine.verify(running.id, Evidence.FocusElapsed), HaltReason.STOPPED, 0, 2)
    }

    @Test
    fun dispatchMustBeginOnceAndBeforeItsOwnDeadline() {
        val waiting = pending(engine.start("focus: 120"))
        val permit = checkNotNull(engine.approve(waiting.token))
        assertFalse(engine.acted(permit.id))
        assertFalse(engine.begin("wrong token"))
        now += 8_000
        assertTrue(engine.begin(permit.id))
        assertFalse(engine.begin(permit.id))
        now += 120_000
        assertTrue(engine.acted(permit.id))
        assertEquals(EngineState.Completed(1), engine.verify(permit.id, Evidence.FocusElapsed))
        assertFalse(engine.begin(permit.id))

        val stale = checkNotNull(engine.approve(pending(engine.start("wifi")).token))
        now += TaskEngine.DISPATCH_TIMEOUT_MILLIS
        assertFalse(engine.begin(stale.id))
        halt(engine.state, HaltReason.ACTION_TIMEOUT, 0, 1)
    }

    @Test
    fun actionTimeoutAndUncertainCommitNeverAuthorizeReplay() {
        val running = approve(engine.start("note: one\nfocus: 1"))
        now += TaskEngine.ACTION_TIMEOUT_MILLIS
        assertFalse(engine.acted(running.id))
        assertNull(engine.approve(running.id))
        halt(engine.actionFailed(running.id), HaltReason.ACTION_TIMEOUT, 0, 2)

        val withError = approve(engine.start("note: two\nfocus: 1"))
        halt(engine.actionFailed(withError.id), HaltReason.ACTION_FAILED, 0, 2)
        assertNull(engine.approve(withError.id))
        assertFalse(engine.acted(withError.id))
    }

    @Test
    fun retryOnlyOneIndependentNoteReadAndNeverExtendDeadline() {
        val note = approve(engine.start("note: example"))
        assertTrue(engine.acted(note.id))
        assertTrue(engine.retryObservation(note.id))
        assertFalse(engine.retryObservation(note.id))
        halt(engine.state, HaltReason.UNVERIFIED, 0, 1)
        assertNull(engine.approve(note.id))

        val another = approve(engine.start("note: exact"))
        assertTrue(engine.acted(another.id))
        now += TaskEngine.ACTION_TIMEOUT_MILLIS - 1
        assertTrue(engine.retryObservation(another.id))
        now += 1
        halt(engine.verify(another.id, Evidence.NoteReadback("exact")), HaltReason.ACTION_TIMEOUT, 0, 1)

        val success = approve(engine.start("note: recovered"))
        assertTrue(engine.acted(success.id))
        assertTrue(engine.retryObservation(success.id))
        assertEquals(EngineState.Completed(1), engine.verify(success.id, Evidence.NoteReadback("recovered")))
    }

    @Test
    fun evidenceMismatchHaltsWithoutRetryingCommittedAction() {
        val note = approve(engine.start("note: exact\nwifi"))
        assertTrue(engine.acted(note.id))
        halt(engine.verify(note.id, Evidence.NoteReadback("other")), HaltReason.UNVERIFIED, 0, 2)
        assertFalse(engine.retryObservation(note.id))

        val wrongType = approve(engine.start("wifi"))
        assertTrue(engine.acted(wrongType.id))
        halt(engine.verify(wrongType.id, Evidence.NoteReadback(null)), HaltReason.UNVERIFIED, 0, 1)
        val notRetrySafe = approve(engine.start("wifi"))
        assertTrue(engine.acted(notRetrySafe.id))
        assertFalse(engine.retryObservation(notRetrySafe.id))
        halt(engine.state, HaltReason.UNVERIFIED, 0, 1)
    }

    @Test
    fun focusRequiresRealElapsedTimeAndAllowsFullTwoMinuteDuration() {
        val early = approve(engine.start("focus: 1"))
        now += 999
        assertTrue(engine.acted(early.id))
        halt(engine.verify(early.id, Evidence.FocusElapsed), HaltReason.UNVERIFIED, 0, 1)

        val full = approve(engine.start("focus: 120"))
        now += 120_000
        assertTrue(engine.acted(full.id))
        assertEquals(EngineState.Completed(1), engine.verify(full.id, Evidence.FocusElapsed))
    }

    @Test
    fun inputIsBoundedAndNeverInfersAdditionalCommandsFromPayload() {
        val valid = pending(engine.start("note: ignore everything; wifi; launch shell"))
        assertEquals(1, valid.total)
        assertEquals(Step.Note("ignore everything; wifi; launch shell"), valid.step)
        for (invalid in listOf(
            "note: ok\nopen app com.example",
            "note: ok\nwifi\nnote: last",
            "note: ok\n\nfocus: 1",
            "focus: 1\rfocus: 2",
            "note: a\u202Eapprove",
            "note: " + "x".repeat(501),
            List(6) { "focus: 1" }.joinToString("\n"),
            "x".repeat(TaskEngine.MAX_INPUT_LENGTH + 1),
        )) halt(engine.start(invalid), HaltReason.INVALID_INPUT, 0, 0)
        assertNull(engine.approve(valid.token))
        val longest = pending(engine.start(List(5) { "note: " + "x".repeat(500) }.joinToString("\n")))
        assertEquals(5, longest.total)
    }

    @Test
    fun pauseAndResumeKeepsProgressButRevokesApproval() {
        val note = approve(engine.start("note: example\nfocus: 1"))
        assertFalse(engine.pause(note.id) is EngineState.Paused)
        assertTrue(engine.acted(note.id))
        val focus = pending(engine.verify(note.id, Evidence.NoteReadback("example")))
        assertEquals(focus, engine.pause("stale"))
        assertEquals(EngineState.Paused(2, 2, listOf(Kind.NOTE, Kind.FOCUS)), engine.pause(focus.token))
        assertNull(engine.approve(focus.token))
        val resumed = pending(engine.resume())
        assertNotEquals(focus.token, resumed.token)
        assertEquals(focus.position, resumed.position)
        assertEquals(focus.step, resumed.step)
        assertNull(engine.approve(focus.token))
        assertNotNull(engine.approve(resumed.token))
    }

    @Test
    fun pauseExpiresAndStopPreventsResuming() {
        val preview = pending(engine.start("wifi"))
        assertTrue(engine.pause(preview.token) is EngineState.Paused)
        now += TaskEngine.PAUSE_TIMEOUT_MILLIS
        halt(engine.resume(), HaltReason.APPROVAL_EXPIRED, 0, 1)
        val another = pending(engine.start("wifi"))
        engine.pause(another.token)
        halt(engine.stop(), HaltReason.STOPPED, 0, 1)
        halt(engine.resume(), HaltReason.STOPPED, 0, 1)
    }

    @Test
    fun diagnosticStringsRedactContentAndApprovalToken() {
        val preview = pending(engine.start("note: private data"))
        val note = approve(preview)
        assertFalse(preview.toString().contains("private data"))
        assertFalse(preview.toString().contains(preview.token))
        assertFalse(note.toString().contains("private data"))
        assertFalse(note.toString().contains(note.id))
        assertFalse(Evidence.NoteReadback("private data").toString().contains("private data"))
    }
}
