package dev.maagent.automation

/**
 * A preset contains only local parameters. No page text, URL, notes, credentials, approval
 * tokens, or arbitrary application actions can be stored here.
 */
@ConsistentCopyVisibility
data class WorkflowTemplate private constructor(
    val seconds: Int, val repeats: Int, val opensWifiLast: Boolean,
) {
    /**
     * Expand into the existing closed command set. Each repeated timer remains a separate
     * approval. A verified predecessor is required by the engine to stage the next step.
     */
    fun commands(arabic: Boolean): String = buildList {
        repeat(repeats) { add(if (arabic) "تركيز: $seconds" else "focus: $seconds") }
        if (opensWifiLast) add(if (arabic) "إعدادات الواي فاي" else "wifi")
    }.joinToString("\n")

    fun encode(): String = "v1:$seconds:$repeats:${if (opensWifiLast) 1 else 0}"

    companion object {
        val durationOptions = listOf(10, 30, 60, 120)
        val repeatOptions = 1..4
        val default = WorkflowTemplate(30, 1, false)

        fun create(seconds: Int, repeats: Int, opensWifiLast: Boolean): WorkflowTemplate? =
            if (seconds in durationOptions && repeats in repeatOptions) {
                WorkflowTemplate(seconds, repeats, opensWifiLast)
            } else null

        fun decode(value: String?): WorkflowTemplate? {
            if (value == null || value.length > 12) return null
            val fields = value.split(':')
            if (fields.size != 4 || fields[0] != "v1") return null
            val seconds = fields[1].toIntOrNull() ?: return null
            val repeats = fields[2].toIntOrNull() ?: return null
            val wifi = when (fields[3]) {
                "0" -> false
                "1" -> true
                else -> return null
            }
            return create(seconds, repeats, wifi)?.takeIf { it.encode() == value }
        }
    }
}
