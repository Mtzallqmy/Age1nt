package dev.maagent.observation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrPolicyTest {
    @Test fun previewPreservesAspectRatioWithoutUpscaling() {
        assertEquals(640 to 320, OcrPolicy.previewSize(2048, 1024))
        assertEquals(213 to 640, OcrPolicy.previewSize(400, 1200))
        assertEquals(40 to 80, OcrPolicy.previewSize(40, 80))
        assertEquals(1 to 640, OcrPolicy.previewSize(1, 2048))
    }

    @Test fun rejectsInvalidOrOversizeDimensions() {
        assertNull(OcrPolicy.targetSize(0, 100))
        assertNull(OcrPolicy.targetSize(-15, 100))
        assertNull(OcrPolicy.targetSize(Int.MAX_VALUE, Int.MAX_VALUE))
        assertNull(OcrPolicy.targetSize(6_000, 6_000))
    }

    @Test fun preservesSmallImageAndCapsBothAxesAndArea() {
        assertEquals(800 to 600, OcrPolicy.targetSize(800, 600))
        assertEquals(1024 to 2048, OcrPolicy.targetSize(2_000, 4_000))
        val (width, height) = requireNotNull(OcrPolicy.targetSize(4_000, 4_000))
        assertEquals(width, height)
        assertTrue(width * height <= 2_500_000)
        assertEquals(1 to 2048, OcrPolicy.targetSize(1, 16_384))
    }

    @Test fun stripsHiddenControlsButKeepsLineBreaks() {
        val result = OcrPolicy.displayResult("  Invoice\u202E12\u2068\u0000\nLine 2  ")
        assertEquals("Invoice12\nLine 2", result.text)
        assertFalse(result.isTruncated)
    }

    @Test fun truncatesWithoutSplittingAnEmoji() {
        val prefix = "a".repeat(2_399)
        assertEquals(OcrResult(prefix, true), OcrPolicy.displayResult(prefix + "😀"))
        assertEquals(OcrResult(prefix + "a", false), OcrPolicy.displayResult(prefix + "a"))
    }
}
