package dev.maagent.mcp

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RemoteStatsSessionTest {
    private class Server(var incorrect: Boolean = false) : RemotePost {
        val calls = mutableListOf<String>()
        override suspend fun send(method: String, request: JsonObject, session: String?, revision: String?): RpcResponse {
            calls += method
            if (method != "initialize") {
                assertEquals("session", session)
                assertEquals("2025-11-25", revision)
            }
            val result = when (method) {
                "initialize" -> strings("protocolVersion" to "2025-11-25").apply {
                    add("capabilities", JsonObject().apply { add("tools", JsonObject()) })
                }
                "notifications/initialized" -> return RpcResponse(null, null)
                "tools/list" -> JsonObject().apply {
                    add("tools", JsonArray().apply {
                        add(strings("name" to TOOL_ID).apply { add("inputSchema", toolSchema()) })
                    })
                }
                "tools/call" -> JsonObject().apply {
                    assertEquals("ok", request.getAsJsonObject("params").getAsJsonObject("arguments")["text"].asString)
                    add("content", JsonArray())
                    add("structuredContent", JsonObject().apply {
                        addProperty("words", if (incorrect) 2 else 1)
                        addProperty("codePoints", 2)
                    })
                }
                else -> error("Unexpected method")
            }
            return RpcResponse(if (method == "initialize") "session" else null, strings("jsonrpc" to "2.0").apply {
                add("id", request["id"]); add("result", result)
            })
        }
    }
    @Test fun initializationAndDiscoveryNeverDispatchTheTool() = runBlocking {
        val server = Server()
        var now = 100L
        val client = RemoteStatsSession("https://example.org/mcp", server) { now }
        assertEquals(listOf(TOOL_ID), client.connect())
        assertEquals(listOf("initialize", "notifications/initialized", "tools/list"), server.calls)
        assertEquals(LocalStats(1, 2), client.count("ok"))
        server.incorrect = true
        assertTrue(runCatching { client.count("ok") }.isFailure)
        now += 300_000
        val prior = server.calls.size
        assertTrue(runCatching { client.count("ok") }.isFailure)
        assertEquals(prior, server.calls.size)
        client.close()
        assertTrue(runCatching { client.connect() }.isFailure)
    }
    @Test fun rejectsPrivateAndCredentialBearingEndpoints() {
        for (url in listOf("http://example.org/mcp", "https://user@example.org/mcp", "https://127.0.0.1/mcp",
            "https://example.org/mcp?token=private", "https://example.org/mcp#fragment")) assertNull(remoteEndpoint(url))
    }
}
