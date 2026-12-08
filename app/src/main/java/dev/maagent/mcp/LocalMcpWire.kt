package dev.maagent.mcp

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader

/** Bounded, duplicate-rejecting JSON profile for the built-in transport. No reflection. */
internal object LocalJson {
    fun read(raw: String, remote: Boolean = false): JsonObject {
        require(raw.length in 1..if (remote) 32768 else 8192)
        val reader = JsonReader(StringReader(raw)).apply { strictness = Strictness.STRICT }
        var nodes = 0
        fun value(depth: Int): JsonElement {
            require(depth <= 12 && ++nodes <= if (remote) 2048 else 160)
            return when (reader.peek()) {
                JsonToken.BEGIN_OBJECT -> JsonObject().also { out ->
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        require(key.length <= 96 && !out.has(key))
                        out.add(key, value(depth + 1))
                    }
                    reader.endObject()
                }
                JsonToken.BEGIN_ARRAY -> JsonArray().also { out ->
                    reader.beginArray()
                    while (reader.hasNext()) out.add(value(depth + 1))
                    reader.endArray()
                }
                JsonToken.STRING -> JsonPrimitive(reader.nextString().also { require(it.length <= if (remote) 12000 else 2048) })
                JsonToken.BOOLEAN -> JsonPrimitive(reader.nextBoolean())
                JsonToken.NUMBER -> JsonPrimitive(reader.nextString().let {
                    require(it.matches(Regex("-?(0|[1-9][0-9]{0,8})")))
                    it.toInt()
                })
                JsonToken.NULL -> { require(remote); reader.nextNull(); com.google.gson.JsonNull.INSTANCE }
                else -> error("Unsupported JSON token")
            }
        }
        return reader.use {
            val result = value(0)
            require(it.peek() == JsonToken.END_DOCUMENT && result.isJsonObject)
            result.asJsonObject
        }
    }
}

internal const val MCP_REV = "2026-07-28"
internal const val TOOL_ID = "text.stats"
internal const val MAX_TEXT = 1024
internal const val META_PREFIX = "io.modelcontextprotocol/"
internal fun strings(vararg entries: Pair<String, String>) = JsonObject().also { o ->
    entries.forEach { (k,v) -> o.addProperty(k,v) }
}
private fun array(vararg values: JsonElement) = JsonArray().also { a -> values.forEach(a::add) }
internal fun validateInput(s: String): Boolean =
    s.length in 1..MAX_TEXT && s.isNotBlank() && s.indices.all { i ->
        val c = s[i]
        when {
            c.isHighSurrogate() -> s.getOrNull(i + 1)?.isLowSurrogate() == true
            c.isLowSurrogate() -> s.getOrNull(i - 1)?.isHighSurrogate() == true
            c == '\n' || c == '\t' -> true
            c.isISOControl() || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069' -> false
            else -> true
        }
    }
internal fun toolSchema() = LocalJson.read("""{"type":"object","properties":{"text":{"type":"string","minLength":1,"maxLength":1024}},"required":["text"],"additionalProperties":false}""")
internal fun clientMeta() = JsonObject().apply {
    addProperty(META_PREFIX+"protocolVersion", MCP_REV)
    add(META_PREFIX+"clientInfo", strings("name" to "ma-agent", "version" to "1"))
    add(META_PREFIX+"clientCapabilities", JsonObject())
}

internal fun interface LocalWire { fun exchange(request: String): String }

/** Statically linked, non-exported transport. Does not take a hostname, URI or process command. */
internal class BundledStatsServer : LocalWire {
    override fun exchange(request: String): String {
        val req = LocalJson.read(request)
        val id = req["id"]
        require(id != null && id.isJsonPrimitive && id.asJsonPrimitive.isNumber)
        val response = strings("jsonrpc" to "2.0").apply { add("id", id) }
        fun fail(code: Int, msg: String, data: JsonObject? = null): String {
            response.add("error", strings("message" to msg).apply {
                addProperty("code", code); if (data != null) add("data",data)
            })
            return response.toString()
        }
        if (req.keySet() != setOf("id","jsonrpc","params","method") || req["jsonrpc"] != JsonPrimitive("2.0"))
            return fail(-32600,"Invalid request")
        val params = req["params"]?.takeIf { it.isJsonObject }?.asJsonObject ?: return fail(-32602,"Invalid parameters")
        val meta = params["_meta"]?.takeIf { it.isJsonObject }?.asJsonObject ?: return fail(-32602,"Missing metadata")
        if (meta[META_PREFIX+"protocolVersion"] != JsonPrimitive(MCP_REV))
            return fail(-32022,"Unsupported protocol version", JsonObject().apply {
                add("supported", array(JsonPrimitive(MCP_REV)))
                meta[META_PREFIX+"protocolVersion"]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString && it.asString.length <= 10 }?.let { add("requested",it) }
            })
        if (meta != clientMeta()) return fail(-32602,"Unexpected client metadata")
        val result = strings("resultType" to "complete")
        when (req["method"]) {
            JsonPrimitive("server/discover") -> {
                if (params.size()!=1) return fail(-32602,"Invalid parameters")
                result.add("supportedVersions", array(JsonPrimitive(MCP_REV)))
                result.add("capabilities", JsonObject().apply { add("tools", JsonObject()) })
                result.add("_meta", JsonObject().apply { add(META_PREFIX+"serverInfo", strings("name" to "ma-bundled","version" to "1")) })
            }
            JsonPrimitive("tools/list") -> {
                if (params.size()!=1) return fail(-32602,"Invalid parameters")
                result.add("tools", array(strings("name" to TOOL_ID).apply { add("inputSchema", toolSchema()) }))
            }
            JsonPrimitive("tools/call") -> {
                val args = params["arguments"]?.takeIf { it.isJsonObject }?.asJsonObject
                val text = args?.get("text")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
                if (params.keySet()!= setOf("_meta","name","arguments") || params["name"]!=JsonPrimitive(TOOL_ID) ||
                    args?.size()!=1 || text == null || !validateInput(text)) return fail(-32602,"Invalid parameters")
                var inside = false
                var words = 0
                for (ch in text) {
                    if (ch.isWhitespace()) inside = false
                    else if (!inside) { words++; inside = true }
                }
                val counts = JsonObject().apply { addProperty("words",words); addProperty("codePoints", text.codePointCount(0,text.length)) }
                result.add("content", array(strings("type" to "text","text" to counts.toString())))
                result.add("structuredContent", counts)
                result.addProperty("isError",false)
            }
            else -> return fail(-32601,"Unknown method")
        }
        response.add("result", result)
        return response.toString()
    }
}
