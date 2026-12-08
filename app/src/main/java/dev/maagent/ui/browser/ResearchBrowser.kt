package dev.maagent.ui.browser

import dev.maagent.provider.ProviderTransport
import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class PageLink(val title: String, val url: String)
internal class ResearchPage(val url: String, val title: String, val text: String, val links: List<PageLink>) {
    override fun toString() = "ResearchPage(redacted)"
}

/** Fetch a single approved public HTTPS document. No cookies, scripts, subresources, or redirect following. */
internal object ResearchBrowser {
    private val client by lazy { ProviderTransport.publicClient() }
    private const val MAX_BYTES = 512L * 1024

    fun parse(html: String, target: BrowserDestination): ResearchPage {
        val doc = Jsoup.parse(html, target.url)
        doc.select("script,style,template,noscript,iframe,object,embed,svg,[hidden],[aria-hidden=true]").remove()
        val links = doc.select("a[href]").asSequence().mapNotNull { el ->
            // Resolve against the approved document. A foreign base element cannot change origin implicitly.
            val resolved = runCatching { java.net.URI(target.url).resolve(el.attr("href")).toString() }.getOrNull()
            val dest = resolved?.let(BrowserPolicy::address) ?: return@mapNotNull null
            val label = display(el.text(), 100).ifBlank { dest.host }
            PageLink(label, dest.url)
        }.distinctBy { it.url }.take(24).toList()
        return ResearchPage(target.url, display(doc.title(), 180), display(doc.body().text(), 9000), links)
    }

    private fun display(value: String, limit: Int) = value.filterNot {
        Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt()
    }.take(limit)

    suspend fun load(url: String): ResearchPage {
        val target = BrowserPolicy.address(url) ?: throw IOException()
        val request = Request.Builder().url(target.url).header("Accept", "text/html, text/plain")
            .header("Accept-Encoding", "identity").get().build()
        return suspendCancellableCoroutine { waiting ->
            val call = client.newCall(request)
            waiting.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { waiting.resumeWithException(e) }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val page = response.use {
                            val body = it.body ?: throw IOException()
                            val mime = body.contentType() ?: throw IOException()
                            if (it.code != 200 || mime.type != "text" || mime.subtype !in setOf("html", "plain") ||
                                body.contentLength() > MAX_BYTES || it.header("Content-Disposition") != null) throw IOException()
                            val source = body.source()
                            if (source.request(MAX_BYTES + 1)) throw IOException()
                            val text = source.readString(mime.charset(Charsets.UTF_8) ?: Charsets.UTF_8)
                            if (mime.subtype == "plain") ResearchPage(target.url, target.host, display(text, 9000), emptyList())
                            else parse(text, target)
                        }
                        if (page.text.isBlank()) throw IOException()
                        waiting.resume(page)
                    } catch (e: Exception) { waiting.resumeWithException(e) }
                }
            })
        }
    }
}
