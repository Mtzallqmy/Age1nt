package dev.maagent.mcp

import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import dev.maagent.provider.ProviderTransport
import dev.maagent.ui.browser.BrowserPolicy
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.IOException
import java.net.URI
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal fun remoteEndpoint(value: String): String? {
    val url = BrowserPolicy.address(value)?.url ?: return null
    val uri = URI(url)
    return url.takeIf { it.length <= 350 && uri.query == null && uri.fragment == null }
}

internal class RpcResponse(val session: String?, val body: JsonObject?)
internal fun interface RemotePost {
    suspend fun send(method: String, request: JsonObject, session: String?, revision: String?): RpcResponse
}

/** One caller-selected HTTPS endpoint. Never interpret server-initiated requests as client commands. */
internal class McpHttp(private val url: String, private val bearer: String) : RemotePost {
    init {
        require(remoteEndpoint(url) == url)
        require(bearer.length <= 1024 && bearer.all { it.code in 33..126 })
    }

    override suspend fun send(method: String, request: JsonObject, session: String?, revision: String?): RpcResponse {
        val bytes = request.toString().toByteArray(Charsets.UTF_8)
        val payload = object : RequestBody() {
            override fun contentType() = "application/json".toMediaType()
            override fun contentLength() = bytes.size.toLong()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) { sink.write(bytes) }
        }
        val builder = Request.Builder().url(url).post(payload)
            .header("Accept", "application/json, text/event-stream").header("Accept-Encoding", "identity")
        if (bearer.isNotEmpty()) builder.header("Authorization", "Bearer $bearer")
        session?.let { builder.header("Mcp-Session-Id", it) }
        revision?.let { builder.header("MCP-Protocol-Version", it) }
        val call = client.newCall(builder.build())
        return suspendCancellableCoroutine { waiter ->
            waiter.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { waiter.resumeWithException(e) }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        waiter.resume(response.use {
                            val ids = it.headers.values("Mcp-Session-Id")
                            require(ids.size <= 1 && ids.all { id -> id.length in 1..200 && id.all { c -> c.code in 33..126 } })
                            if (method == "notifications/initialized") {
                                require(it.code == 202)
                                return@use RpcResponse(ids.firstOrNull(), null)
                            }
                            require(it.code == 200)
                            val body = requireNotNull(it.body)
                            val mime = requireNotNull(body.contentType())
                            val src = body.source()
                            val json = when (mime.type + "/" + mime.subtype) {
                                "application/json" -> {
                                    require(!src.request(32769))
                                    LocalJson.read(Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(src.readByteArray())).toString(), remote = true)
                                }
                                "text/event-stream" -> {
                                    var used = 0
                                    var data = StringBuilder()
                                    var matched: JsonObject? = null
                                    while (matched == null && used < 32768) {
                                        val line = src.readUtf8LineStrict((32768 - used).toLong())
                                        used += line.toByteArray().size + 1
                                        if (line.isEmpty() && data.isNotEmpty()) {
                                            val event = LocalJson.read(data.toString(), remote = true)
                                            if (event["id"] == request["id"] && event.has("result")) matched = event
                                            data = StringBuilder()
                                        } else if (line.startsWith("data:")) {
                                            if (data.isNotEmpty()) data.append('\n')
                                            data.append(line.substring(5).removePrefix(" "))
                                        }
                                    }
                                    requireNotNull(matched)
                                }
                                else -> throw IOException()
                            }
                            RpcResponse(ids.firstOrNull(), json)
                        })
                    } catch (e: Exception) { waiter.resumeWithException(e) }
                }
            })
        }
    }
    companion object { private val client by lazy { ProviderTransport.publicClient() } }
}

internal class RemoteStatsSession(val endpoint: String, private val transport: RemotePost,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val openedAt = clock()
    private var sessionId: String? = null
    private var revision: String? = null
    private var sequence = 0
    private var connected = false
    private var closed = false
    private val revisions = setOf("2025-11-25", "2025-06-18", "2025-03-26")

    fun close() { closed = true; connected = false; sessionId = null; revision = null }

    private suspend fun rpc(method: String, params: JsonObject): JsonObject {
        check(!closed && sequence < 100 && clock() - openedAt in 0 until 300_000L)
        val id = ++sequence
        val request = strings("jsonrpc" to "2.0", "method" to method).apply { addProperty("id", id); add("params", params) }
        val reply = transport.send(method, request, sessionId, revision)
        check(!closed)
        if (method == "initialize") sessionId = reply.session else require(reply.session == null || reply.session == sessionId)
        val frame = requireNotNull(reply.body)
        require(frame.keySet() == setOf("jsonrpc", "id", "result") && frame["jsonrpc"] == JsonPrimitive("2.0"))
        require(frame["id"] == JsonPrimitive(id))
        return frame.getAsJsonObject("result")
    }

    suspend fun connect(): List<String> {
        check(sequence == 0)
        val init = rpc("initialize", strings("protocolVersion" to "2025-11-25").apply {
            add("capabilities", JsonObject())
            add("clientInfo", strings("name" to "ma-agent", "version" to "0.2.0-beta.1"))
        })
        revision = init["protocolVersion"]?.asString?.takeIf { it in revisions } ?: error("Unsupported revision")
        require(init.getAsJsonObject("capabilities")["tools"]?.isJsonObject == true)
        transport.send("notifications/initialized", strings("jsonrpc" to "2.0", "method" to "notifications/initialized"),
            sessionId, revision).also { require(it.session == null || it.session == sessionId) }
        val names = mutableSetOf<String>()
        var cursor: String? = null
        repeat(4) {
            val params = JsonObject().apply { cursor?.let { addProperty("cursor", it) } }
            val result = rpc("tools/list", params)
            for (entry in result.getAsJsonArray("tools")) {
                val item = entry.asJsonObject
                val name = item["name"].asString
                require(name.matches(Regex("[a-zA-Z0-9._-]{1,64}")) && names.add(name) && names.size <= 64)
                if (name == TOOL_ID) require(item["inputSchema"] == toolSchema())
            }
            cursor = result["nextCursor"]?.asString
            if (cursor == null) {
                connected = TOOL_ID in names
                return names.toList()
            }
            require(cursor!!.length in 1..256)
        }
        error("Discovery exceeded the configured page limit")
    }

    suspend fun count(input: String): LocalStats {
        check(connected && !closed && validateInput(input))
        val result = rpc("tools/call", strings("name" to TOOL_ID).apply { add("arguments", strings("text" to input)) })
        require(!result.has("isError") || result["isError"] == JsonPrimitive(false))
        require(result["content"]?.isJsonArray == true)
        val counts = result.getAsJsonObject("structuredContent")
        require(counts.keySet() == setOf("words", "codePoints"))
        fun integer(key: String): Int {
            val n = counts.getAsJsonPrimitive(key)
            require(n.isNumber)
            return n.asString.toInt().also { require(it in 0..MAX_TEXT) }
        }
        val words = integer("words")
        val points = integer("codePoints")
        require(verifyLocalStats(input, words, points))
        return LocalStats(words, points)
    }
}

/** Only the foreground configuration flow can supply a live session. Reconfiguration revokes the old one. */
internal object RemoteToolConnection {
    var active: RemoteStatsSession? = null
        private set
    fun disconnect() { active?.close(); active = null }
    fun replace(session: RemoteStatsSession) { disconnect(); active = session }
}
