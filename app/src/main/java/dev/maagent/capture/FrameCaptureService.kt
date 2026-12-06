package dev.maagent.capture

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import androidx.annotation.RequiresApi
import dev.maagent.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class FrameStatus { IDLE, PICKER, WAITING, READY, FAILED }
internal class FrameView(val status: FrameStatus = FrameStatus.IDLE, val bitmap: Bitmap? = null)
internal class FrameTicket(val consent: Intent, val width: Int, val height: Int, val deadline: Long)

/** Main-thread only. Nothing crosses process boundaries except the explicit FGS start/stop intent. */
internal object FrameSession {
    private val handler = Handler(Looper.getMainLooper())
    private val gate = FrameGate(SystemClock::elapsedRealtime)
    private var token: String? = null
    private var ticket: FrameTicket? = null
    private val mutable = MutableStateFlow(FrameView())
    val state = mutable.asStateFlow()

    fun begin(): String {
        erase()
        val id = gate.begin()
        token = id
        mutable.value = FrameView(FrameStatus.PICKER)
        handler.postDelayed({ if (token == id && gate.stage == FrameGate.Stage.PICKER) erase(true) }, FramePolicy.PICKER_TTL)
        return id
    }
    fun authorize(id: String, grant: Intent, size: Pair<Int, Int>): Boolean {
        if (!gate.approve(id)) return false
        ticket = FrameTicket(grant, size.first, size.second, SystemClock.elapsedRealtime() + FramePolicy.FRAME_TTL)
        mutable.value = FrameView(FrameStatus.WAITING)
        handler.postDelayed({
            if (token == id && gate.stage in setOf(FrameGate.Stage.APPROVED, FrameGate.Stage.CAPTURING)) erase(true)
        }, FramePolicy.FRAME_TTL)
        return true
    }
    fun claim(id: String): FrameTicket? {
        if (!gate.claim(id)) return null
        return ticket.also { ticket = null }
    }
    fun mayRead(id: String) = gate.matches(id, FrameGate.Stage.CAPTURING)
    fun finish(id: String, bitmap: Bitmap): Boolean {
        if (!gate.finish(id)) return false
        mutable.value = FrameView(FrameStatus.READY, bitmap)
        handler.postDelayed({ if (token == id) erase() }, FramePolicy.PREVIEW_TTL)
        return true
    }
    fun fail(id: String?) { if (id != null && id == token) erase(true) }
    fun erase(error: Boolean = false) {
        handler.removeCallbacksAndMessages(null)
        gate.reset(); token = null; ticket = null
        mutable.value = FrameView(if (error) FrameStatus.FAILED else FrameStatus.IDLE)
    }
    @RequiresApi(34)
    fun cancel(context: Context) {
        erase()
        context.stopService(Intent(context, FrameCaptureService::class.java))
    }
}

class FrameCaptureService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var output: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var sessionId: String? = null
    private var ended = false
    private val stopped = object : MediaProjection.Callback() {
        override fun onStop() = finish(null)
    }
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The component is declared for the entire APK; fail closed if an older device
        // ever starts it independently of the Android 14+ Compose entry point.
        if (Build.VERSION.SDK_INT < 34) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        return startFrame(intent, startId)
    }

    @RequiresApi(34)
    private fun startFrame(intent: Intent?, startId: Int): Int {
        if (intent?.action == STOP) {
            if (intent.getStringExtra(ID) == sessionId) finish(null)
            else if (sessionId == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (sessionId != null) return START_NOT_STICKY
        val id = intent?.getStringExtra(ID)
        val ticket = id?.let(FrameSession::claim)
        if (id == null || ticket == null || !noticeAvailable(this)) {
            FrameSession.fail(id); stopSelf(startId); return START_NOT_STICKY
        }
        sessionId = id
        try {
            val stop = PendingIntent.getService(this, 613, Intent(this, FrameCaptureService::class.java)
                .setAction(STOP).putExtra(ID, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT)
            val notification = Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_camera).setOngoing(true)
                .setContentTitle(getString(R.string.capture_notice_title)).setContentText(getString(R.string.capture_notice_body))
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(Notification.Action.Builder(null, getString(R.string.capture_stop), stop).build()).build()
            startForeground(614, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            val manager = getSystemService(MediaProjectionManager::class.java) ?: error("No projection service")
            val p = manager.getMediaProjection(Activity.RESULT_OK, ticket.consent) ?: error("No consent")
            projection = p
            p.registerCallback(stopped, handler)
            val images = ImageReader.newInstance(ticket.width, ticket.height, PixelFormat.RGBA_8888, 2)
            reader = images
            images.setOnImageAvailableListener({ source ->
                if (!ended) {
                    if (!FrameSession.mayRead(id) || getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false ||
                        getSystemService(PowerManager::class.java)?.isInteractive != true) {
                        finish(null)
                        return@setOnImageAvailableListener
                    }
                    val frame = try {
                        source.acquireLatestImage()?.use { image ->
                            val plane = image.planes.singleOrNull() ?: return@use null
                            val packed = FramePolicy.pack(plane.buffer, image.width, image.height, plane.pixelStride, plane.rowStride)
                                ?: return@use null
                            if (!FramePolicy.hasVisibleContent(packed)) return@use null
                            Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(packed) }
                        }
                    } catch (_: RuntimeException) { null }
                    finish(frame)
                }
            }, handler)
            output = p.createVirtualDisplay("MA single preview", ticket.width, ticket.height,
                resources.configuration.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                images.surface, null, handler) ?: error("No display")
            handler.postDelayed({ finish(null) }, (ticket.deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        } catch (_: RuntimeException) {
            finish(null)
        }
        return START_NOT_STICKY
    }
    private fun finish(bitmap: Bitmap?) {
        if (ended) { bitmap?.recycle(); return }
        ended = true
        clean()
        val id = sessionId
        if (bitmap == null || id == null || !FrameSession.finish(id, bitmap)) {
            bitmap?.recycle(); FrameSession.fail(id)
        }
        stopSelf()
    }
    private fun clean() {
        handler.removeCallbacksAndMessages(null)
        reader?.runCatching { setOnImageAvailableListener(null, null) }
        output?.runCatching { release() }; output = null
        reader?.runCatching { close() }; reader = null
        projection?.runCatching { unregisterCallback(stopped) }
        projection?.runCatching { stop() }; projection = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }
    override fun onDestroy() {
        if (!ended) { ended = true; clean(); FrameSession.fail(sessionId) }
        super.onDestroy()
    }

    companion object {
        internal const val ID = "dev.maagent.capture.REQUEST"
        private const val STOP = "dev.maagent.capture.STOP"
        private const val CHANNEL = "one-frame-capture-v1"
        internal fun noticeAvailable(c: Context): Boolean {
            if (c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
            val nm = c.getSystemService(NotificationManager::class.java) ?: return false
            nm.createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.capture_notice_title),
                NotificationManager.IMPORTANCE_LOW))
            return nm.areNotificationsEnabled() && nm.getNotificationChannel(CHANNEL)?.importance?.let {
                it >= NotificationManager.IMPORTANCE_LOW
            } == true
        }
    }
}
