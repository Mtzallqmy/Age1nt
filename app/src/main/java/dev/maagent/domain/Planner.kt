package dev.maagent.domain

import dev.maagent.ui.browser.BrowserPolicy
import java.util.UUID

/** Untrusted input becomes data, never an Intent, shell command, or arbitrary app operation. */
sealed interface Step {
    data class Note(val text: String) : Step
    data class Focus(val seconds: Int) : Step
    data class RemoteStats(val endpoint: String, val text: String) : Step
    data class OpenApp(val component: String, val signer: String) : Step
    data class Research(val url: String) : Step
    data object WifiSettings : Step
}
enum class Kind { NOTE, FOCUS, WIFI, RESEARCH, OPEN_APP, REMOTE_STATS }
val Step.kind: Kind get() = when (this) {
    is Step.RemoteStats -> Kind.REMOTE_STATS
    is Step.OpenApp -> Kind.OPEN_APP
    is Step.Research -> Kind.RESEARCH
    is Step.Note -> Kind.NOTE
    is Step.Focus -> Kind.FOCUS
    Step.WifiSettings -> Kind.WIFI
}
data class Plan(val id: String, val step: Step)
class LocalPlanner(private val newId: () -> String = { UUID.randomUUID().toString() }) {
    fun plan(text: String): Plan? {
        if (text.length > 540) return null
        val input = text.trim()
        val step = when {
            input.lowercase() in setOf("wifi", "wi-fi", "open wifi settings", "الواي فاي", "إعدادات الواي فاي") -> Step.WifiSettings
            else -> {
                val parts = input.split(':', limit = 2)
                if (parts.size != 2) return null
                val value = parts[1].trim()
                when (parts[0].trim().lowercase()) {
                    "remote-stats" -> {
                        val fields = value.split(' ', limit = 2)
                        if (fields.size != 2 || !dev.maagent.mcp.validateInput(fields[1]) || fields[1].any(Char::isISOControl)) return null
                        val endpoint = dev.maagent.mcp.remoteEndpoint(fields[0]) ?: return null
                        Step.RemoteStats(endpoint, fields[1])
                    }
                    "launch" -> {
                        val fields = value.split(' ')
                        if (fields.size != 2 || !fields[0].matches(Regex("[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+")) ||
                            !fields[1].matches(Regex("[a-f0-9]{64}"))) return null
                        Step.OpenApp(fields[0], fields[1])
                    }
                    "research", "بحث" -> BrowserPolicy.address(value)?.let { Step.Research(it.url) } ?: return null
                    "note", "ملاحظة" -> {
                        if (value.isEmpty() || value.length > 500 || value.any { Character.isISOControl(it) }) return null
                        Step.Note(value)
                    }
                    "focus", "تركيز" -> {
                        val seconds = value.takeIf { it.length in 1..3 && it.all(Char::isDigit) }?.toIntOrNull()
                        if (seconds == null || seconds !in 1..120) return null
                        Step.Focus(seconds)
                    }
                    else -> return null
                }
            }
        }
        return Plan(newId(), step)
    }
}
/** Single-threaded, one-shot approval gate; a stale dialog can never run its replacement. */
class ApprovalGate(
    private val ttlMillis: Long = 120_000,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var staged: Plan? = null
    private var stagedAt = 0L
    val pending: Plan?
        get() {
            if (staged != null && nowMillis() - stagedAt >= ttlMillis) stop()
            return staged
        }
    fun stage(plan: Plan?) {
        staged = plan
        stagedAt = nowMillis()
    }
    fun take(id: String): Plan? = pending?.takeIf { it.id == id }?.also { stop() }
    fun stop() { staged = null }
}
