package dev.maagent.brief

import android.content.ContentResolver
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume

/** A faulty content provider can occupy at most one read worker and one pending request. */
internal object BriefDocumentReader {
    private val worker = ThreadPoolExecutor(0, 1, 10L, TimeUnit.SECONDS, ArrayBlockingQueue(1),
        { runnable -> Thread(runnable, "ma-agent-brief-file").apply { isDaemon = true } })

    suspend fun read(resolver: ContentResolver, uri: Uri): String? = suspendCancellableCoroutine { continuation ->
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank()) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }
        val signal = CancellationSignal()
        val task = FutureTask<Unit> {
            if (!continuation.isActive) return@FutureTask
            val result = runCatching {
                val type = resolver.getType(uri)?.lowercase(java.util.Locale.ROOT)
                if (type != "text/plain" && type != "text/html") return@runCatching null
                val descriptor = resolver.openFileDescriptor(uri, "r", signal) ?: return@runCatching null
                ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { stream ->
                    if (type == "text/html") SavedHtmlImport.read(stream) { !continuation.isActive }
                    else PlainPageImport.read(stream) { !continuation.isActive }
                }
            }.getOrNull()
            if (continuation.isActive) continuation.resume(result)
        }
        continuation.invokeOnCancellation {
            task.cancel(true)
            worker.remove(task)
            Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable { runCatching { signal.cancel() } })
        }
        try {
            worker.execute(task)
        } catch (_: RejectedExecutionException) {
            if (continuation.isActive) continuation.resume(null)
        }
    }
}
