package dev.maagent.schedule

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.annotation.WorkerThread
import dev.maagent.R
import dev.maagent.ui.MainActivity
import java.util.UUID
import java.util.concurrent.Executors

/**
 * At most one device-local reminder. The background receiver can post a notification only.
 * The immutable intents carry a one-use ID, never command text, content data, or approval tokens.
 */
internal object ReminderScheduler {
    private const val PREFS = "private-reminder"
    private const val KEY_ID = "id"
    private const val KEY_TIME = "earliest"
    private const val KEY_REPEAT = "repeat"
    private const val KEY_RESTORE = "restore_after_boot"
    private const val ACTION = "dev.maagent.schedule.REMINDER"
    private const val CHANNEL = "workspace-reminder"
    private const val NOTICE = 42
    private const val REQUEST = 43
    private const val OPEN = 44

    private fun store(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun active(prefs: SharedPreferences): ReminderSlot? {
        val id = prefs.getString(KEY_ID, null) ?: return null
        val time = prefs.getLong(KEY_TIME, -1L)
        val repeat = ReminderRepeat.entries.find { it.name == prefs.getString(KEY_REPEAT, null) }
        return if (time > 0L && repeat != null) ReminderSlot(id, time, repeat, prefs.getBoolean(KEY_RESTORE, false)) else null
    }

    private fun save(prefs: SharedPreferences, slot: ReminderSlot?) = prefs.edit().apply {
        clear()
        if (slot != null) {
            putString(KEY_ID, slot.id)
            putLong(KEY_TIME, slot.earliestMillis)
            putString(KEY_REPEAT, slot.repeat.name)
            putBoolean(KEY_RESTORE, slot.restoreAfterBoot)
        }
    }.commit()

    fun runtimeGrant(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notificationsAvailable(context: Context): Boolean {
        if (!runtimeGrant(context)) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    @Synchronized
    @WorkerThread
    fun snapshot(context: Context): ReminderSlot? = active(store(context))

    @Synchronized
    @WorkerThread
    fun schedule(context: Context, delay: ReminderDelay, repeat: ReminderRepeat, restoreAfterBoot: Boolean): Boolean {
        if (!notificationsAvailable(context)) return false
        val prefs = store(context)
        if (active(prefs) != null) return false
        val slot = ReminderSlot(UUID.randomUUID().toString(),
            ReminderPolicy.firstTime(System.currentTimeMillis(), delay), repeat, restoreAfterBoot)
        if (!save(prefs, slot)) return false
        if (!arm(context, slot)) {
            save(prefs, null)
            return false
        }
        return true
    }

    @Synchronized
    @WorkerThread
    fun cancel(context: Context): Boolean {
        val prefs = store(context)
        val slot = active(prefs)
        if (!save(prefs, null)) return false
        if (slot != null) revoke(context, slot)
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTICE)
        return true
    }

    /** Restore future alarms only; system boot restoration is a separate explicit opt-in. */
    @Synchronized
    @WorkerThread
    fun refresh(context: Context, fromBoot: Boolean = false): ReminderSlot? {
        val prefs = store(context)
        val slot = active(prefs) ?: return null
        if (fromBoot && !slot.restoreAfterBoot) return null
        if (pending(context, slot, PendingIntent.FLAG_NO_CREATE) != null) return slot
        val now = System.currentTimeMillis()
        val time = ReminderPolicy.recoveryTime(slot.earliestMillis, now, slot.repeat)
        val future = time?.let { slot.copy(id = UUID.randomUUID().toString(), earliestMillis = it) }
        if (future != null && notificationsAvailable(context) && save(prefs, future) && arm(context, future)) {
            return future
        }
        save(prefs, null)
        return null
    }

    @Synchronized
    @WorkerThread
    fun receive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val prefs = store(context)
        val slot = active(prefs) ?: return
        if (intent.data != address(slot)) return
        val now = System.currentTimeMillis()
        if (now < slot.earliestMillis) {
            // Device clock changed. No early notification or forged/stale repeat.
            if (!arm(context, slot)) save(prefs, null)
            return
        }
        val allowed = notificationsAvailable(context)
        val next = if (allowed) ReminderPolicy.nextTime(slot.earliestMillis, now, slot.repeat) else null
        val successor = next?.let { slot.copy(id = UUID.randomUUID().toString(), earliestMillis = it) }
        if (!save(prefs, successor)) {
            revoke(context, slot)
            return
        }
        revoke(context, slot)
        if (allowed) post(context)
        if (successor != null && !arm(context, successor)) save(prefs, null)
    }

    private fun address(slot: ReminderSlot): Uri = Uri.Builder().scheme("ma-reminder")
        .authority("workspace").appendPath(slot.id).build()

    private fun pending(context: Context, slot: ReminderSlot, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(context, REQUEST,
            Intent(context, ReminderReceiver::class.java).setAction(ACTION).setData(address(slot)),
            PendingIntent.FLAG_IMMUTABLE or flags)

    private fun arm(context: Context, slot: ReminderSlot): Boolean {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return false
        val target = pending(context, slot, 0) ?: return false
        return try {
            // Inexact and battery-friendly: no exact alarm privileges or Doze bypass.
            alarms.setWindow(AlarmManager.RTC_WAKEUP, slot.earliestMillis, ReminderPolicy.FLEX_MILLIS, target)
            true
        } catch (_: RuntimeException) {
            target.cancel()
            false
        }
    }

    private fun revoke(context: Context, slot: ReminderSlot) {
        pending(context, slot, PendingIntent.FLAG_NO_CREATE)?.let { target ->
            context.getSystemService(AlarmManager::class.java)?.cancel(target)
            target.cancel()
        }
    }

    private fun post(context: Context) {
        if (!runtimeGrant(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        try {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.reminder_title),
                NotificationManager.IMPORTANCE_DEFAULT).apply {
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            })
            if (!notificationsAvailable(context)) return
            val launch = PendingIntent.getActivity(context, OPEN,
                Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE)
            val notification = Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(context.getString(R.string.reminder_notice_title))
                .setContentText(context.getString(R.string.reminder_notice_text))
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(launch)
                .setAutoCancel(true)
                .build()
            // Keep the permission check adjacent to notify for Android Lint.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                manager.notify(NOTICE, notification)
            }
        } catch (_: SecurityException) {
            // Notification permission or channel access changed after the check.
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        worker.execute {
            try {
                val app = context.applicationContext
                if (intent.action == Intent.ACTION_BOOT_COMPLETED) ReminderScheduler.refresh(app, fromBoot = true)
                else ReminderScheduler.receive(app, intent)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor()
    }
}
