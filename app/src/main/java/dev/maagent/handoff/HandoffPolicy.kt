package dev.maagent.handoff

internal class ShareRequest(val value: String) {
    override fun toString() = "ShareRequest(redacted)"
}

internal object HandoffPolicy {
    const val MAX_SHARE_CHARS = 2000

    fun review(value: String): ShareRequest? {
        if (value.length !in 1..MAX_SHARE_CHARS || value.isBlank()) return null
        if (value.any { (it.isISOControl() && it !in "\n\t") ||
                it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }) return null
        return ShareRequest(value)
    }

    fun dispatchable(review: ShareRequest?, clicked: ShareRequest): Boolean =
        review === clicked
}
