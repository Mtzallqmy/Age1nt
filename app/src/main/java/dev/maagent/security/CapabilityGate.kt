package dev.maagent.security

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * An exact, static app/tool/domain/action/destination coordinate. There are no wildcard,
 * canonicalization or descendant grants; callers must choose coordinates for their own
 * trusted adapter. This object is not evidence of permission.
 */
data class Capability(
    val appId: String,
    val toolId: String,
    val domain: String,
    val action: String,
    val destination: String,
) {
    internal fun isValid(): Boolean =
        packageName.matches(appId) && domainName.matches(domain) &&
            coordinate.matches(toolId) && coordinate.matches(action) && coordinate.matches(destination)

    override fun toString(): String = "Capability(redacted)"

    private companion object {
        val packageName = Regex("[a-z][a-z0-9_]{0,31}(?:\\.[a-z][a-z0-9_]{0,31}){1,7}")
        val domainName = Regex("[a-z0-9](?:[a-z0-9-]{0,30}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,30}[a-z0-9])?){0,7}")
        val coordinate = Regex("[a-zA-Z0-9][a-zA-Z0-9._:/-]{0,95}")
    }
}

/**
 * In-memory, deny-by-default authorization for a trusted adapter. UI must only call [approve]
 * after a real user gesture on the matching review. Adapter must pass the exact bytes it
 * actually intends to dispatch, not a lossy summary or inputs mutable by another thread.
 * [consume] immediately precedes dispatch; revocation prevents later dispatch, not work
 * already dispatched. Never persists grants, tokens, time values, arguments, or destinations.
 */
class CapabilityGate(
    allowed: Set<Capability> = emptySet(),
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    // Equality is reference identity. A different gate (or a forged object) cannot reuse these.
    class Proposal internal constructor() {
        override fun toString() = "Proposal(redacted)"
    }

    class Permit internal constructor() {
        override fun toString() = "Permit(redacted)"
    }

    enum class Outcome {
        REVIEW_READY, APPROVED_ONCE, DISPATCH_AUTHORIZED, DENIED, EXPIRED,
        REVOKED, STOPPED, RESUMED,
    }

    /** Bounded structural metadata, not a claim about whether dispatch actually completed. */
    data class Decision(val sequence: Long, val outcome: Outcome)

    private val allowed = allowed.toSet().also {
        require(it.size <= MAX_SCOPES && it.all(Capability::isValid)) { "Invalid capability allowlist" }
    }
    private val key = SecretKeySpec(ByteArray(32).also(SecureRandom()::nextBytes), "HmacSHA256")
    private val audit = ArrayDeque<Decision>()
    private var sequence = 0L
    private var stopped = false
    private var pending: Pending? = null
    private var armed: Armed? = null

    private class Pending(
        val token: Proposal,
        val capability: Capability,
        val binding: ByteArray,
        val at: Long,
    )

    private class Armed(val permit: Permit, val request: Pending, val at: Long)

    /** Preparing a different review cancels any in-flight approval, including when rejected. */
    @Synchronized
    fun prepare(capability: Capability, parameters: ByteArray): Proposal? {
        clear()
        if (stopped || capability !in allowed || parameters.size > MAX_PARAMETER_BYTES) {
            record(Outcome.DENIED)
            return null
        }
        val token = Proposal()
        pending = Pending(token, capability, digest(parameters), nowMillis())
        record(Outcome.REVIEW_READY)
        return token
    }

    @Synchronized
    fun approve(proposal: Proposal): Permit? {
        val request = pending
        if (stopped || request == null || request.token !== proposal) {
            record(Outcome.DENIED)
            return null
        }
        pending = null
        val now = nowMillis()
        if (!fresh(now, request.at, REVIEW_TTL_MILLIS)) {
            request.binding.fill(0)
            record(Outcome.EXPIRED)
            return null
        }
        val permit = Permit()
        armed = Armed(permit, request, now)
        record(Outcome.APPROVED_ONCE)
        return permit
    }

    /** A matching handle is burned before checking parameters or destination. */
    @Synchronized
    fun consume(permit: Permit, capability: Capability, parameters: ByteArray): Boolean {
        val actual = armed
        if (stopped || actual == null || actual.permit !== permit) {
            record(Outcome.DENIED)
            return false
        }
        armed = null
        val binding = actual.request.binding
        try {
            val now = nowMillis()
            if (!fresh(now, actual.at, PERMIT_TTL_MILLIS) ||
                !fresh(now, actual.request.at, REVIEW_TTL_MILLIS)
            ) {
                record(Outcome.EXPIRED)
                return false
            }
            if (capability != actual.request.capability || parameters.size > MAX_PARAMETER_BYTES ||
                !MessageDigest.isEqual(binding, digest(parameters))
            ) {
                record(Outcome.DENIED)
                return false
            }
            record(Outcome.DISPATCH_AUTHORIZED)
            return true
        } finally {
            binding.fill(0)
        }
    }

    @Synchronized
    fun revoke() {
        clear()
        record(Outcome.REVOKED)
    }

    @Synchronized
    fun emergencyStop() {
        stopped = true
        clear()
        record(Outcome.STOPPED)
    }

    /** A human may re-enable review creation; no previous review or permit is restored. */
    @Synchronized
    fun resumeAfterStop() {
        if (!stopped) return
        stopped = false
        record(Outcome.RESUMED)
    }

    @Synchronized
    fun snapshot(): List<Decision> = audit.toList()

    private fun clear() {
        pending?.binding?.fill(0)
        armed?.request?.binding?.fill(0)
        pending = null
        armed = null
    }

    private fun fresh(now: Long, since: Long, ttl: Long) =
        now >= since && now - since in 0 until ttl

    private fun digest(bytes: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(key) }.doFinal(bytes)

    private fun record(outcome: Outcome) {
        if (audit.size == MAX_AUDIT) audit.removeFirst()
        audit.addLast(Decision(++sequence, outcome))
    }

    companion object {
        const val MAX_PARAMETER_BYTES = 8192
        const val REVIEW_TTL_MILLIS = 60_000L
        const val PERMIT_TTL_MILLIS = 10_000L
        private const val MAX_SCOPES = 64
        private const val MAX_AUDIT = 32
    }
}
