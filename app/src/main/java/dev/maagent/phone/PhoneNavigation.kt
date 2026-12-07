package dev.maagent.phone

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import dev.maagent.domain.Step
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

/** Monitor only the exact approved destination while its launch is in flight. */
class NavigationObserver : AccessibilityService() {
    override fun onServiceConnected() {
        serviceInfo = serviceInfo.apply { packageNames = arrayOf(INACTIVE_PACKAGE) }
        instance = this
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val target = pending ?: return
        if (event.eventTime >= target.started && event.packageName?.toString() == target.app) {
            target.observed.complete(target.app)
        }
    }
    override fun onInterrupt() { cancelObservation() }
    override fun onDestroy() {
        if (instance === this) { cancelObservation(); instance = null }
        super.onDestroy()
    }

    private class Pending(val app: String, val started: Long, val observed: CompletableDeferred<String>)
    private var pending: Pending? = null
    private fun cancelObservation() {
        pending?.observed?.cancel()
        pending = null
        serviceInfo?.let { info -> info.packageNames = arrayOf(INACTIVE_PACKAGE); serviceInfo = info }
    }
    companion object {
        private const val INACTIVE_PACKAGE = "dev.maagent.inactive"
        private var instance: NavigationObserver? = null
        val available get() = instance != null

        suspend fun launch(context: Context, step: Step.OpenApp, start: (Intent) -> Unit): String {
            val observer = checkNotNull(instance)
            check(PhoneNavigation.approved == step && observer.pending == null)
            val component = ComponentName.unflattenFromString(step.component) ?: error("Invalid component")
            check(PhoneNavigation.target(context, component) == step)
            val awaiting = Pending(component.packageName, SystemClock.uptimeMillis(), CompletableDeferred())
            observer.pending = awaiting
            try {
                observer.serviceInfo = observer.serviceInfo.apply { packageNames = arrayOf(component.packageName) }
                start(Intent.makeMainActivity(component))
                return withTimeout(5000) { awaiting.observed.await() }
            } finally {
                observer.cancelObservation()
            }
        }

        fun revoke() { instance?.cancelObservation() }
    }
}

internal object PhoneNavigation {
    var approved: Step.OpenApp? = null
        private set

    fun revoke() { approved = null; NavigationObserver.revoke() }

    @Suppress("DEPRECATION")
    fun target(context: Context, component: ComponentName): Step.OpenApp? = runCatching {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(component.packageName)
        check(pm.queryIntentActivities(launcher, 0).any {
            it.activityInfo.exported && it.activityInfo.enabled && it.activityInfo.packageName == component.packageName &&
                it.activityInfo.name == component.className && component.packageName != context.packageName
        })
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageInfo(component.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
        } else pm.getPackageInfo(component.packageName, PackageManager.GET_SIGNATURES).signatures
        // A changed signer, ambiguous signer set or missing launcher needs a new user selection.
        val cert = requireNotNull(signatures?.singleOrNull())
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(cert.toByteArray())
        val signer = digest.joinToString("") { "%02x".format(java.util.Locale.ROOT, it.toInt() and 255) }
        Step.OpenApp(component.flattenToShortString(), signer)
    }.getOrNull()

    fun allow(context: Context, component: ComponentName): Step.OpenApp? {
        revoke()
        return target(context, component).also { approved = it }
    }
}
