package dev.maagent.handoff

import java.security.SecureRandom

internal object ProviderReturnContract {
    const val REQUEST_ID = "dev.maagent.provider.REQUEST_ID"
    const val RESULT_TEXT = "dev.maagent.provider.RESULT_TEXT"
    const val INPUT_TOKENS = "dev.maagent.provider.INPUT_TOKENS"
    const val OUTPUT_TOKENS = "dev.maagent.provider.OUTPUT_TOKENS"
    val required = setOf(REQUEST_ID, RESULT_TEXT)
    val withUsage = required + setOf(INPUT_TOKENS, OUTPUT_TOKENS)
}

internal class ProviderReply(val text: String, val inputTokens: Int?, val outputTokens: Int?) {
    override fun toString() = "ProviderReply(redacted)"
}

/** Non-persistent one-return correlation. It grants no command skill or write permission. */
internal class ProviderReturnGate(
    private val now: () -> Long,
    private val nonce: () -> String = { ByteArray(16).also(SecureRandom()::nextBytes)
        .joinToString("") { byte -> "%02x".format(java.util.Locale.ROOT, byte.toInt() and 0xff) } },
) {
    private data class Ticket(val id: String, val at: Long)
    private var ticket: Ticket? = null

    fun open(): String {
        val id = nonce()
        check(id.matches(Regex("[a-f0-9]{32}")))
        ticket = Ticket(id, now())
        return id
    }

    fun cancel() { ticket = null }

    fun accept(expectedSigner: Boolean, returned: Map<String, Any?>): ProviderReply? {
        val pending = ticket
        ticket = null // Burn on cancel, mismatch, invalid response, or successful delivery.
        if (!expectedSigner || pending == null || (now() - pending.at) !in 0L until TTL ||
            returned[ProviderReturnContract.REQUEST_ID] != pending.id) return null
        if (returned.keys != ProviderReturnContract.required && returned.keys != ProviderReturnContract.withUsage) return null
        val text = returned[ProviderReturnContract.RESULT_TEXT] as? String ?: return null
        if (!validText(text)) return null
        val input = returned[ProviderReturnContract.INPUT_TOKENS] as? Int
        val output = returned[ProviderReturnContract.OUTPUT_TOKENS] as? Int
        if (returned.keys == ProviderReturnContract.withUsage && (input == null || output == null || input < 0 || output < 0))
            return null
        return ProviderReply(text, input, output)
    }

    private fun validText(text: String): Boolean =
        text.length in 1..6000 && text.isNotBlank() && !secret.containsMatchIn(text) && text.indices.all { i ->
            val c = text[i]
            when {
                c.isHighSurrogate() -> text.getOrNull(i + 1)?.isLowSurrogate() == true
                c.isLowSurrogate() -> text.getOrNull(i - 1)?.isHighSurrogate() == true
                c == '\n' || c == '\t' -> true
                else -> !c.isISOControl() && c !in '\u202a'..'\u202e' && c !in '\u2066'..'\u2069'
            }
        }

    companion object {
        private const val TTL = 10 * 60 * 1000L
        // Defense in depth for recognized credentials only, not comprehensive PII detection.
        private val secret = Regex(
            """-----BEGIN [A-Z0-9 ]{0,45}PRIVATE KEY-----|\b(?:sk-|gh[pousr]_|github_pat_)[A-Za-z0-9_-]{18,}|\b(?:AKIA|ASIA)[A-Z0-9]{16}\b|\bbearer[ 	]+[A-Za-z0-9._~-]{18,}|(?:\botp\b|verification code|one.time code|رمز التحقق)[ 	:=#-]{0,8}[0-9٠-٩۰-۹]{4,8}(?![0-9٠-٩۰-۹])""",
            RegexOption.IGNORE_CASE,
        )
    }
}
