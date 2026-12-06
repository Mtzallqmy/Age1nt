package dev.maagent.mcp

/**
 * Local independent verification for the one supported statistics action.
 * It never runs or trusts returned prose, tool calls, or further instructions.
 */
internal fun verifyLocalStats(input: String, words: Int, codePoints: Int): Boolean {
    if (input.length > 8_192 || words !in 0..input.length || codePoints !in 0..input.length) return false
    val boundaries = input.indices.count { index ->
        !input[index].isWhitespace() && (index == 0 || input[index - 1].isWhitespace())
    }
    val numberOfSurrogatePairs = (1 until input.length).count {
        input[it].isLowSurrogate() && input[it - 1].isHighSurrogate()
    }
    return words == boundaries && codePoints == input.length - numberOfSurrogatePairs
}
