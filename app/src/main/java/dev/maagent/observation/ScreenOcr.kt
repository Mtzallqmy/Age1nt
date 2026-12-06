package dev.maagent.observation

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.min

enum class OcrFailure { UNSUPPORTED_SOURCE, IMAGE_UNREADABLE, RECOGNITION_FAILED }

class OcrException(val reason: OcrFailure) : Exception(reason.name)

class InspectedImage(val result: OcrResult, val preview: Bitmap?) {
    override fun toString() = "InspectedImage(redacted)"
}

/**
 * In-memory, bundled Arabic and English OCR for a URI explicitly returned by the Android image picker.
 * The caller owns the picker grant and must discard cancelled results. This class neither
 * requests persistent URI access nor stores or logs the image or any extracted text.
 */
class ScreenOcr(context: Context) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver

    suspend fun recognize(uri: Uri): InspectedImage {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank()) {
            throw OcrException(OcrFailure.UNSUPPORTED_SOURCE)
        }
        return recognitionLock.withLock {
            withContext(Dispatchers.IO) {
                val bitmap = try {
                    val bytes = readImage(uri)
                    if (Build.VERSION.SDK_INT >= 28) StrictDecoder28.decode(bytes) else decodeOreo(bytes)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    throw OcrException(OcrFailure.IMAGE_UNREADABLE)
                } catch (_: RuntimeException) {
                    throw OcrException(OcrFailure.IMAGE_UNREADABLE)
                }
                try {
                    ensureActive()
                    val extracted = try {
                        recognizeBitmap(bitmap)
                    } catch (_: RuntimeException) {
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

    private fun decodeOreo(bytes: ByteArray): Bitmap {
        val (width, height) = OreoPng.dimensions(bytes) ?: throw IOException()
        val (w, h) = OcrPolicy.targetSize(width, height) ?: throw IOException()
        val options = BitmapFactory.Options().apply { inSampleSize = 1 }
        while ((width + options.inSampleSize - 1) / options.inSampleSize > w ||
            (height + options.inSampleSize - 1) / options.inSampleSize > h) {
            options.inSampleSize = options.inSampleSize * 2
        }
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: throw IOException()
    }

    private fun recognizeBitmap(bitmap: Bitmap): String {
        val root = File(app.noBackupFilesDir, "ocr-fast-v1")
        val directory = File(root, "tessdata")
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException()
        for (language in listOf("ara", "eng")) {
            val file = File(directory, "$language.traineddata")
            if (file.isFile) continue
            val temp = File.createTempFile("model", ".part", directory)
            try {
                app.assets.open("ocr/${file.name}").use { src -> temp.outputStream().use(src::copyTo) }
                if (!temp.renameTo(file)) throw IOException()
            } finally {
                temp.delete()
            }
        }
        val tess = TessBaseAPI()
        return try {
            check(tess.init(root.absolutePath, "ara+eng"))
            tess.setImage(bitmap)
            tess.getUTF8Text().orEmpty()
        } finally {
            tess.recycle()
        }
    }

    private companion object {
        private val recognitionLock = Mutex()
        private val SUPPORTED_MIME_TYPES = setOf("image/jpeg", "image/png", "image/webp")
    }
}
