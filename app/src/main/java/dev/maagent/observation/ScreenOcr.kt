package dev.maagent.observation

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlin.math.min

enum class OcrFailure { UNSUPPORTED_SOURCE, IMAGE_UNREADABLE, RECOGNITION_FAILED }

class OcrException(val reason: OcrFailure) : Exception(reason.name)

class InspectedImage(val result: OcrResult, val preview: Bitmap?) {
    override fun toString() = "InspectedImage(redacted)"
}

/**
 * In-memory, bundled Latin OCR for a URI explicitly returned by the Android image picker.
 * The caller owns the picker grant and must discard cancelled results. This class neither
 * requests persistent URI access nor stores or logs the image or any extracted text.
 */
class ScreenOcr(context: Context) {
    private val resolver = context.applicationContext.contentResolver

    suspend fun recognize(uri: Uri): InspectedImage {
        // No legacy BitmapFactory fallback: it cannot provide the same rejection of
        // animated and partially decoded images. Do not even open the URI on Oreo.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) throw OcrException(OcrFailure.UNSUPPORTED_SOURCE)
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank()) {
            throw OcrException(OcrFailure.UNSUPPORTED_SOURCE)
        }
        return recognitionLock.withLock {
            withContext(Dispatchers.IO) {
                val bitmap = try {
                    StrictDecoder28.decode(readImage(uri))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    throw OcrException(OcrFailure.IMAGE_UNREADABLE)
                } catch (_: RuntimeException) {
                    throw OcrException(OcrFailure.IMAGE_UNREADABLE)
                }
                try {
                    ensureActive()
                    // ML Kit's process task is not cancellable. Keep the bitmap alive, and
                    // keep the process-wide lock held, until native recognition finishes.
                    val extracted = try {
                        withContext(NonCancellable) { recognizeBitmap(bitmap) }
                    } catch (_: Exception) {
                        // A native failure must not replace a user's already-cancelled result.
                        ensureActive()
                        throw OcrException(OcrFailure.RECOGNITION_FAILED)
                    }
                    ensureActive()
                    val (w, h) = OcrPolicy.previewSize(bitmap.width, bitmap.height)
                    val thumbnail = if (w == bitmap.width && h == bitmap.height) bitmap.copy(Bitmap.Config.ARGB_8888, false)
                        else Bitmap.createScaledBitmap(bitmap, w, h, true)
                    InspectedImage(OcrPolicy.displayResult(extracted), thumbnail)
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }

    private suspend fun readImage(uri: Uri): ByteArray {
        val buffer = ByteArray(32 * 1024)
        val bytes = ByteArrayOutputStream(buffer.size)
        resolver.openInputStream(uri)?.use { input ->
            var total = 0
            while (true) {
                kotlin.coroutines.coroutineContext.ensureActive()
                val count = input.read(buffer, 0, min(buffer.size, OcrPolicy.MAX_ENCODED_BYTES + 1 - total))
                if (count == -1) break
                if (count == 0 || total + count > OcrPolicy.MAX_ENCODED_BYTES) throw IOException()
                bytes.write(buffer, 0, count)
                total += count
            }
        } ?: throw IOException()
        if (bytes.size() == 0) throw IOException()
        return bytes.toByteArray()
    }

    // Keep all references to the newer framework decoder behind the API boundary.
    @RequiresApi(Build.VERSION_CODES.P)
    private object StrictDecoder28 {
        fun decode(encoded: ByteArray): Bitmap {
            val source = ImageDecoder.createSource(ByteBuffer.wrap(encoded))
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                if (info.isAnimated || info.mimeType !in SUPPORTED_MIME_TYPES) throw IOException()
                val (width, height) = OcrPolicy.targetSize(info.size.width, info.size.height)
                    ?: throw IOException()
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                decoder.setTargetSize(width, height)
                decoder.setOnPartialImageListener { false }
            }
        }
    }

    private suspend fun recognizeBitmap(bitmap: Bitmap): String {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            suspendCoroutine { continuation ->
                recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnCompleteListener(DIRECT) { task ->
                        if (task.isSuccessful) {
                            continuation.resume(task.result.text)
                        } else {
                            continuation.resumeWithException(OcrException(OcrFailure.RECOGNITION_FAILED))
                        }
                    }
            }
        } finally {
            recognizer.close()
        }
    }

    private companion object {
        private val recognitionLock = Mutex()
        private val DIRECT = java.util.concurrent.Executor { task -> task.run() }
        private val SUPPORTED_MIME_TYPES = setOf("image/jpeg", "image/png", "image/webp")
    }
}
