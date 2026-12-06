package dev.maagent.ui.media

import dev.maagent.domain.engine.TaskEngine
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class MediaPolicyTest {
    @Test fun attachmentNameStripsControlPathsAndBidiOverrides() {
        assertEquals("ملف.txt", MediaPolicy.displayName("  ملف/\u202e\\.txt\n  "))
        assertNull(MediaPolicy.displayName("\u202e/\\\u0000"))
    }

    @Test fun metadataLimitsNameCodePointsWithoutSplittingSupplementaryCharacters() {
        val name = MediaPolicy.displayName("📄".repeat(200))!!
        assertEquals(140, name.codePointCount(0, name.length))
        assertEquals("📄".repeat(140), name)
        assertNull(MediaPolicy.declaredSize(-1))
        assertEquals(0L, MediaPolicy.declaredSize(0))
    }

    @Test fun dictationStaysASingleEditableBoundedDraft() {
        assertEquals("note milk wifi", MediaPolicy.editableTranscript(" note milk\r\nwifi "))
        assertEquals("ملاحظة اختبار", MediaPolicy.editableTranscript("ملاحظة\u2028اختبار"))
        assertEquals(TaskEngine.MAX_INPUT_LENGTH + 1, MediaPolicy.editableTranscript("a".repeat(TaskEngine.MAX_INPUT_LENGTH + 100))!!.length)
        assertNull(MediaPolicy.editableTranscript("\n\r"))
    }

    @Test fun speechBoundsAndLocaleRejectAnUnrelatedVoice() {
        val arabic = Locale.forLanguageTag("ar-YE")
        assertEquals(2, MediaPolicy.voiceLocaleScore(arabic, arabic))
        assertEquals(1, MediaPolicy.voiceLocaleScore(arabic, Locale.forLanguageTag("ar-SA")))
        assertEquals(0, MediaPolicy.voiceLocaleScore(arabic, Locale.US))
        assertEquals(240, MediaPolicy.speakableStatus("a".repeat(500))!!.length)
    }
}
