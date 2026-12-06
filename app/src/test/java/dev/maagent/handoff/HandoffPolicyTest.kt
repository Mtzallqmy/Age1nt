package dev.maagent.handoff

import org.junit.Assert.*
import org.junit.Test

class HandoffPolicyTest {
    @Test fun exactBilingualTextButNoHiddenOrOverlongContent() {
        val approved = checkNotNull(HandoffPolicy.review("صنعاء\nText for sharing"))
        assertEquals("صنعاء\nText for sharing", approved.value)
        assertFalse(approved.toString().contains("sharing"))
        for (bad in listOf(" ", "a\u202eb", "a\u0000b", "x".repeat(2001))) {
            assertNull(HandoffPolicy.review(bad))
        }
    }

    @Test fun staleOrIdenticalLookingReplacementDoesNotApproveAnotherPreview() {
        val old = checkNotNull(HandoffPolicy.review("Original"))
        val replacement = checkNotNull(HandoffPolicy.review("Original"))
        assertFalse(HandoffPolicy.dispatchable(replacement, old))
        assertTrue(HandoffPolicy.dispatchable(old, old))
        assertFalse(HandoffPolicy.dispatchable(null, old))
    }
}
