package dev.maagent.mcp

import org.junit.Assert.*
import org.junit.Test

class LocalResultVerificationTest {
    @Test fun verifiesUnicodeAndIndependentWordBoundaryEvidence() {
        assertTrue(verifyLocalStats("صنعاء\n🌿", 2, 7))
        assertTrue(verifyLocalStats("", 0, 0))
        assertTrue(verifyLocalStats("a\u00a0b", 2, 3))
        assertFalse(verifyLocalStats("صنعاء\n🌿", 2, 8))
    }

    @Test fun doesNotAcceptUnboundedOrInventedEvidence() {
        assertFalse(verifyLocalStats("x".repeat(8193), 1, 8193))
        assertFalse(verifyLocalStats("Public text", 0, 11))
        assertFalse(verifyLocalStats("Public text", -2, 11))
        assertFalse(verifyLocalStats("Public text", 2, Int.MAX_VALUE))
    }
}
