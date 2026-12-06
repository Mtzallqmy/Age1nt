package dev.maagent.mcp

import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import dev.maagent.security.Capability
import dev.maagent.security.CapabilityGate

internal data class LocalStats(val words: Int, val codePoints: Int)

/** One foreground session. LocalWire is an internal test seam, never chosen from discovered metadata. */
internal class LocalMcpSession(
    private val wire: LocalWire = BundledStatsServer(),
    nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val scope = Capability("dev.maagent", TOOL_ID,"local.mcp","tools/call","in-process")
    private val gate = CapabilityGate(setOf(scope), nowMillis)
    private var next = 0
    private var connected = false
    private var pending: CapabilityGate.Proposal? = null
    val audit get() = gate.snapshot()

    fun disconnect() { connected = false; pending = null; gate.emergencyStop() }
    fun cancel() { pending = null; gate.revoke() }

    fun connect(): Boolean = try {
        disconnect()
        val found = rpc("server/discover")
        require(found.getAsJsonArray("supportedVersions").any { it == JsonPrimitive(MCP_REV) })
        require(found.getAsJsonObject("capabilities")["tools"]?.isJsonObject == true)
        val list = rpc("tools/list")
        require(!list.has("nextCursor"))
        val tools = list.getAsJsonArray("tools")
        val matches = tools.filter { it.isJsonObject && it.asJsonObject["name"] == JsonPrimitive(TOOL_ID) }
        require(matches.single().asJsonObject["inputSchema"] == toolSchema())
        // Server instructions, descriptive strings, unknown tools and annotations grant nothing.
        gate.resumeAfterStop()
        connected = true
        true
    } catch (_: Exception) { disconnect(); false }

    /** Parameters are canonical, encoded once for the gate and recreated immediately before dispatch. */
    fun review(input: String): CapabilityGate.Proposal? {
        cancel()
        if (!connected || !validateInput(input)) return null
        return gate.prepare(scope, args(input).toString().toByteArray()).also { pending = it }
    }
    fun confirm(proposal: CapabilityGate.Proposal, input: String): LocalStats? {
        if (!connected || proposal !== pending) return null
        pending = null
        if (!validateInput(input)) { cancel(); return null }
        val params = args(input)
        val permit = gate.approve(proposal) ?: return null
        if (!gate.consume(permit, scope, params.toString().toByteArray())) return null
        return try {
            val result = rpc("tools/call", params)
            require(result.keySet() == setOf("resultType","content","structuredContent","isError"))
            require(result["isError"] == JsonPrimitive(false))
            val stats = result.getAsJsonObject("structuredContent")
            require(stats.keySet() == setOf("words","codePoints"))
            val content = result.getAsJsonArray("content").single().asJsonObject
            require(content.keySet() == setOf("type","text") && content["type"] == JsonPrimitive("text"))
            require(content["text"] == JsonPrimitive(stats.toString()))
            val words = count(stats,"words")
            val points = count(stats,"codePoints")
            require(verifyLocalStats(input, words, points))
            LocalStats(words,points)
        } catch (_: Exception) { disconnect(); null }
    }
    private fun count(o: JsonObject, k: String): Int {
        val n = o.getAsJsonPrimitive(k)
        require(n.isNumber && n.asInt in 0..MAX_TEXT)
        return n.asInt
    }
    private fun args(input: String) = strings("name" to TOOL_ID).apply { add("arguments", strings("text" to input)) }
    private fun rpc(method: String, parameters: JsonObject = JsonObject()): JsonObject {
        // Only these fixed local RPCs exist; identifiers wrap only after earlier requests completed.
        next = if (next >= 999_999_999) 1 else next + 1
        val req = strings("jsonrpc" to "2.0","method" to method).apply {
            addProperty("id", next)
            add("params", parameters.deepCopy().apply { add("_meta",clientMeta()) })
        }
        val response = LocalJson.read(wire.exchange(req.toString()))
        require(response.keySet() == setOf("jsonrpc","id","result") && response["jsonrpc"] == JsonPrimitive("2.0"))
        require(response["id"] == JsonPrimitive(next))
        return response.getAsJsonObject("result").also { require(it["resultType"] == JsonPrimitive("complete")) }
    }
}
