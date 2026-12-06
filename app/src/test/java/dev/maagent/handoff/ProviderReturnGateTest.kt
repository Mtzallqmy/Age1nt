package dev.maagent.handoff

import org.junit.Assert.*
import org.junit.Test

class ProviderReturnGateTest {
    private val id = "a".repeat(32)
    private var elapsed = 100L
    private val gate = ProviderReturnGate({ elapsed }, { id })
    private fun response(nonce: String = id, text: String = "صنعاء 🟢") =
        mapOf(ProviderReturnContract.REQUEST_ID to nonce, ProviderReturnContract.RESULT_TEXT to text)

    @Test fun approvedReturnIsBoundedDisplayDataOnlyAndCannotReplay() {
        assertEquals(id,gate.open())
        val result = gate.accept(true, response() + (ProviderReturnContract.INPUT_TOKENS to 10)
            + (ProviderReturnContract.OUTPUT_TOKENS to 2))
        assertEquals("صنعاء 🟢",result?.text)
        assertEquals(10,result?.inputTokens)
        assertFalse(result.toString().contains("صنعاء"))
        assertNull(gate.accept(true,response()))
    }

    @Test fun wrongSignerOrRequestConsumesTheSlot() {
        gate.open()
        assertNull(gate.accept(false,response()))
        assertNull(gate.accept(true,response()))
        gate.open()
        assertNull(gate.accept(true,response("b".repeat(32))))
        assertNull(gate.accept(true,response()))
    }

    @Test fun rejectsExtraInstructionsMalformedTextAndUsage() {
        for (invalid in listOf(response()+("actions" to "run"),
            response(text="opaque\u202e"), response(text="x".repeat(6001)),
            response(text="رمز التحقق: ١٢٣٤٥٦"),
            response()+(ProviderReturnContract.OUTPUT_TOKENS to 10),
            response()+(ProviderReturnContract.OUTPUT_TOKENS to 10)+(ProviderReturnContract.INPUT_TOKENS to "10"))) {
            gate.open()
            assertNull(gate.accept(true,invalid))
        }
    }

    @Test fun resultNeedsFreshInMemoryTicket() {
        assertNull(gate.accept(true,response()))
        gate.open()
        elapsed += 600_000L
        assertNull(gate.accept(true,response()))
        gate.open()
        gate.cancel()
        assertNull(gate.accept(true,response()))
    }
}
