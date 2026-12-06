package dev.maagent.handoff

import dev.maagent.domain.engine.EngineState
import dev.maagent.domain.engine.TaskEngine
import org.junit.Assert.*
import org.junit.Test

class SuggestedPlanTest {
    @Test fun providerStepsEnterTheNormalReviewGate() {
        val commands = SuggestedPlan.commands("""{"steps":[{"note":"مرحبا"},{"focus":15},{"wifi_settings":true}]}""")
        val engine = TaskEngine()
        val plan = engine.start(requireNotNull(commands)) as EngineState.AwaitingApproval
        assertEquals(3, plan.total)
        assertNull(engine.approve("provider"))
        engine.stop()
        assertNull(engine.approve(plan.token))
    }

    @Test fun rejectAmbiguousOrUnboundedProposalsAsAWhole() {
        for (reply in listOf(
            """{"steps":[{"note":"x\nfocus: 2"}]}""",
            """{"steps":[{"focus":"2"}]}""",
            """{"steps":[{"focus":1,"focus":2}]}""",
            """{"steps":[],"steps":[{"focus":1}]}""",
            """{"steps":[{"focus":121}]}""",
            """{"steps":[{"focus":1},{"send":"x"}]}""",
            """{"steps":[{"wifi_settings":true},{"note":"x"}]}""",
            """{"steps":[{"focus":1}]}true""",
            """{"steps":[{"focus":1}],"approved":true}""",
            """{"steps":[{"focus":1},{"focus":2},{"focus":3},{"focus":4},{"focus":5},{"focus":6}]}"""
        )) assertNull(reply, SuggestedPlan.commands(reply))
    }
}
