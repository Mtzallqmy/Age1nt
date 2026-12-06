package dev.maagent.ui.browser

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle

/** Launches generic web browsers only. No binding, prefetching, cookies, referrer or page callbacks. */
internal object BrowserHandoff {
    private const val TABS = "android.support.customtabs.action.CustomTabsService"
    private const val SESSION = "android.support.customtabs.extra.SESSION"
    private const val TITLE = "android.support.customtabs.extra.TITLE_VISIBILITY"

    private fun view(url: String) = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)

    // Inspect the resolved public IntentFilter, not hidden browser-role fields. A handler
    // registered only for one app link, port, path, or scheme-specific URI is not a browser.
    private fun genericWebFilter(filter: IntentFilter?): Boolean {
        if (filter == null || !filter.hasAction(Intent.ACTION_VIEW) ||
            !filter.hasCategory(Intent.CATEGORY_BROWSABLE) || !filter.hasDataScheme("https") ||
            filter.countDataPaths() != 0 || filter.countDataSchemeSpecificParts() != 0 ||
            filter.countDataTypes() != 0) return false
        return filter.countDataAuthorities() == 0 || (0 until filter.countDataAuthorities()).any { i ->
            val authority = filter.getDataAuthority(i)
            authority.host == "*" && authority.port == -1
        }
    }

    @Suppress("DEPRECATION")
    fun open(context: Context, destination: BrowserDestination, chooserTitle: String): Boolean {
        val safe = BrowserPolicy.address(destination.url) ?: return false
        val pm = context.packageManager
        return try {
            // A neutral URI is used only for on-device package resolution, never launched or fetched.
            val probe = view("https://ma-agent.browser-probe.invalid/")
            val browsers = pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY or PackageManager.GET_RESOLVED_FILTER)
                .filter { it.activityInfo?.exported == true && genericWebFilter(it.filter) }
                .map { it.activityInfo.packageName }.distinct().take(16)
            if (browsers.isEmpty()) return false
            val default = pm.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            val candidates = if (default in browsers) listOfNotNull(default) else browsers
            val intents = candidates.map { browser ->
                val intent = view(safe.url).setPackage(browser)
                // A browser without Custom Tabs gets an ordinary ACTION_VIEW intent.
                if (pm.resolveService(Intent(TABS).setPackage(browser), 0) != null) {
                    intent.putExtras(Bundle().apply { putBinder(SESSION, null); putInt(TITLE, 1) })
                }
                intent
            }
            val dispatch = if (intents.size == 1) intents.first() else
                Intent.createChooser(intents.first(), chooserTitle).apply {
                    putExtra(Intent.EXTRA_INITIAL_INTENTS, intents.drop(1).toTypedArray())
                }
            context.startActivity(dispatch)
            true // Android accepted the handoff; not evidence that any page loaded or form was sent.
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
