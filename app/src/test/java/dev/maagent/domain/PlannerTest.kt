package dev.maagent.domain

import org.junit.Assert.*
import org.junit.Test

class PlannerTest {
    private var index = 0
    private val planner = LocalPlanner { (++index).toString() }

    @Test fun notesAreData() {
        assertEquals(Step.Note("https://example.org"), planner.plan("note: https://example.org")?.step)
        assertEquals(Step.Note("أهلاً"), planner.plan("ملاحظة: أهلاً")?.step)
    }
    @Test fun rejectUnknownAndOverlong() {
        listOf("", "open arbitrary app", "shell: ls", "note: ", "note: " + "a".repeat(501), "note: a\nb", "wifi;open").forEach {
            assertNull(it, planner.plan(it))
        }
    }
    @Test fun timerHasBounds() {
        for (str in listOf("0", "121", "-1", "1.5", "1s")) assertNull(planner.plan("focus: $str"))
        assertEquals(Step.Focus(1), planner.plan("focus: 1")?.step)
        assertEquals(Step.Focus(120), planner.plan("تركيز: ١٢٠")?.step)
    }
    @Test fun wifiHasExactVerbs() {
        assertEquals(Step.WifiSettings, planner.plan("Open WiFi Settings")?.step)
        assertEquals(Step.WifiSettings, planner.plan("إعدادات الواي فاي")?.step)
        assertNull(planner.plan("wifi: disable"))
    }
    @Test fun approvalIsSingleUseAndBoundToPlan() {
        val gate = ApprovalGate()
        val a = planner.plan("wifi")!!
        val b = planner.plan("focus: 10")!!
        gate.stage(a); gate.stage(b)
        assertNull(gate.take(a.id)); assertEquals(b, gate.take(b.id)); assertNull(gate.take(b.id))
    }
    @Test fun emergencyStopRevokesApproval() {
        val gate = ApprovalGate()
        val p = planner.plan("note: tea")!!
        gate.stage(p); gate.stop()
        assertNull(gate.take(p.id))
    }
    @Test fun approvalExpiresAtDeadlineAndCannotBeRevived() {
        var now = 100L
        val gate = ApprovalGate(ttlMillis = 20) { now }
        val old = planner.plan("wifi")!!
        gate.stage(old)
        now = 119L
        assertEquals(old, gate.pending)
        now = 120L
        assertNull(gate.take(old.id))
        val fresh = planner.plan("wifi")!!
        gate.stage(fresh)
        assertNull(gate.take(old.id))
        assertEquals(fresh, gate.take(fresh.id))
    }
}
