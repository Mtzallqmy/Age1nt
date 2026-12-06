package dev.maagent.automation

import dev.maagent.domain.Kind
import dev.maagent.domain.engine.EngineState
import dev.maagent.domain.engine.Evidence
import dev.maagent.domain.engine.TaskEngine
import org.junit.Assert.*
import org.junit.Test

class WorkflowTemplateTest {
    @Test fun arabicAndEnglishExpandToTheSameBoundedPlan() {
        val template = checkNotNull(WorkflowTemplate.create(120, 4, true))
        val engine = TaskEngine()
        val latin = engine.start(template.commands(false)) as EngineState.AwaitingApproval
        val arabic = engine.start(template.commands(true)) as EngineState.AwaitingApproval
        assertEquals(5, arabic.total)
        assertEquals(listOf(Kind.FOCUS, Kind.FOCUS, Kind.FOCUS, Kind.FOCUS, Kind.WIFI), latin.kinds)
        assertEquals(latin.kinds, arabic.kinds)
        assertEquals(latin.step, arabic.step)
        assertNull(engine.approve(latin.token))
    }

    @Test fun repeatingDoesNotBypassFreshApprovalOrVerification() {
        var now = 5_000L
        val engine = TaskEngine { now }
        val preset = checkNotNull(WorkflowTemplate.create(10, 2, true))
        val pending = engine.start(preset.commands(false)) as EngineState.AwaitingApproval
        val permit = checkNotNull(engine.approve(pending.token))
        assertTrue(engine.begin(permit.id))
        assertTrue(engine.acted(permit.id))
        val failed = engine.verify(permit.id, Evidence.FocusElapsed) as EngineState.Halted
        assertEquals(0, failed.completed)
        val next = engine.start(preset.commands(false)) as EngineState.AwaitingApproval
        val valid = checkNotNull(engine.approve(next.token))
        assertTrue(engine.begin(valid.id))
        now += 10_000
        assertTrue(engine.acted(valid.id))
        val second = engine.verify(valid.id, Evidence.FocusElapsed) as EngineState.AwaitingApproval
        assertEquals(2, second.position)
        assertNull(engine.approve(next.token))
        assertEquals(second, engine.state)
    }

    @Test fun serializedPresetContainsOnlyCanonicalSafeSettings() {
        val preset = checkNotNull(WorkflowTemplate.create(10, 3, true))
        assertEquals("v1:10:3:1", preset.encode())
        assertEquals(preset, WorkflowTemplate.decode(preset.encode()))
        for (invalid in listOf(null, "", "v0:10:3:1", "v1:10:9:0", "v1:10:1:2",
            "v1:+10:1:1", "v1:10:1:1:wifi", "v1:10:1:1\n", "v1:57:1:0")) {
            assertNull(WorkflowTemplate.decode(invalid))
        }
        assertNull(WorkflowTemplate.create(30, 5, true))
    }
}
