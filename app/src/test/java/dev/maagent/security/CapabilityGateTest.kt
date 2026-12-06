package dev.maagent.security

import org.junit.Assert.*
import org.junit.Test

class CapabilityGateTest {
    private val scope = Capability("dev.maagent", "text.stats", "local.mcp", "tools/call", "in-process")
    private val text = "النص المحلي".toByteArray()
    private var now = 0L
    private val gate = CapabilityGate(setOf(scope)) { now }

    private fun issue(): CapabilityGate.Permit =
        checkNotNull(gate.approve(checkNotNull(gate.prepare(scope, text))))

    @Test fun noImplicitOrWildcardScopesAndDefensiveAllowlistSnapshot() {
        assertNull(CapabilityGate().prepare(scope, text))
        assertNull(gate.prepare(scope.copy(toolId = "text.*"), text))
        assertNull(gate.prepare(scope.copy(domain = "local.mcp.attacker"), text))
        assertNull(gate.prepare(scope, ByteArray(CapabilityGate.MAX_PARAMETER_BYTES + 1)))
        val trustedList = mutableSetOf(scope)
        val independent = CapabilityGate(trustedList)
        val another = scope.copy(destination = "outside")
        trustedList += another
        assertNull(independent.prepare(another, text))
    }

    @Test fun scopesBindEveryCoordinateAndBurnMismatchedPermit() {
        val others = listOf(
            scope.copy(appId = "dev.example"),
            scope.copy(toolId = "text.other"),
            scope.copy(domain = "remote.mcp"),
            scope.copy(action = "tools/list"),
            scope.copy(destination = "elsewhere"),
        )
        for (other in others) {
            val gate = CapabilityGate(others.toSet() + scope)
            val token = checkNotNull(gate.prepare(scope, text))
            val permit = checkNotNull(gate.approve(token))
            assertFalse(gate.consume(permit, other, text))
            assertFalse(gate.consume(permit, scope, text))
        }
    }

    @Test fun bindsByteExactArgumentsAndPermitCanOnlySucceedOnce() {
        val edited = text.copyOf().apply { this[0] = (this[0] + 1).toByte() }
        val old = issue()
        assertFalse(gate.consume(old, scope, edited))
        assertFalse(gate.consume(old, scope, text))
        val new = issue()
        assertTrue(gate.consume(new, scope, text.copyOf()))
        assertFalse(gate.consume(new, scope, text))
    }

    @Test fun priorReviewAndForgedHandleCannotAffectNewReview() {
        val first = checkNotNull(gate.prepare(scope, text))
        val second = checkNotNull(gate.prepare(scope, text))
        assertNull(gate.approve(first))
        assertNull(gate.approve(CapabilityGate.Proposal()))
        val permit = checkNotNull(gate.approve(second))
        assertFalse(gate.consume(CapabilityGate.Permit(), scope, text))
        assertTrue(gate.consume(permit, scope, text))
    }

    @Test fun bothDeadlinesAndClockRegressionFailClosed() {
        val old = checkNotNull(gate.prepare(scope, text))
        now = CapabilityGate.REVIEW_TTL_MILLIS
        assertNull(gate.approve(old))
        val short = issue()
        now += CapabilityGate.PERMIT_TTL_MILLIS
        assertFalse(gate.consume(short, scope, text))
        val review = checkNotNull(gate.prepare(scope, text))
        now += CapabilityGate.REVIEW_TTL_MILLIS - 1
        val lastMoment = checkNotNull(gate.approve(review))
        now++
        assertFalse(gate.consume(lastMoment, scope, text))
        val reversal = issue()
        now--
        assertFalse(gate.consume(reversal, scope, text))
    }

    @Test fun revocationAndEmergencyStopCannotBeReplayedAfterResume() {
        val one = issue()
        gate.revoke()
        assertFalse(gate.consume(one, scope, text))
        val two = issue()
        gate.emergencyStop()
        assertNull(gate.prepare(scope, text))
        gate.revoke()
        assertNull(gate.prepare(scope, text))
        gate.resumeAfterStop()
        assertFalse(gate.consume(two, scope, text))
        val three = issue()
        assertTrue(gate.consume(three, scope, text))
    }

    @Test fun decisionLogIsBoundedAndContainsNoRawData() {
        val secret = "DELIBERATE_TEST_SENTINEL".toByteArray()
        val token = checkNotNull(gate.prepare(scope, secret))
        assertFalse(token.toString().contains("SENTINEL"))
        val permit = checkNotNull(gate.approve(token))
        assertFalse(permit.toString().contains("SENTINEL"))
        assertTrue(gate.consume(permit, scope, secret))
        repeat(50) { gate.revoke() }
        val decisions = gate.snapshot()
        assertEquals(32, decisions.size)
        assertTrue(decisions.zipWithNext().all { (a, b) -> a.sequence < b.sequence })
        assertTrue(decisions.all { it.outcome == CapabilityGate.Outcome.REVOKED })
        assertFalse(decisions.toString().contains("SENTINEL"))
        assertFalse(decisions.toString().contains("in-process"))
    }
}
