package dev.maagent

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.room.Room
import dev.maagent.data.AgentDatabase
import dev.maagent.data.LocalStore
import dev.maagent.ui.MainActivity
import dev.maagent.ui.browser.BrowserPolicy
import dev.maagent.ui.browser.ResearchBrowser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.security.KeyStore
import java.util.UUID

/**
 * Test APK only. The isolated storage check doesn't read or write the user's note.
 * UI automation is confined to the MA Agent activity, never another app/window.
 * Run on an unlocked disposable Android device or emulator.
 */
class SmokeRunner : Instrumentation() {
    private var storageOnly = false
    override fun onCreate(args: Bundle?) {
        super.onCreate(args)
        storageOnly = args?.getString("storageOnly") == "true"
        start()
    }
    override fun onStart() {
        val result = Bundle()
        try {
            val db = Room.inMemoryDatabaseBuilder(targetContext, AgentDatabase::class.java).build()
            val fixtureAlias = "dev.maagent.instrumentation." + UUID.randomUUID()
            fun hasAlias(name: String): Boolean =
                KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias(name)
            try {
                val originalAppAlias = hasAlias("dev.maagent.note.v1")
                val store = LocalStore(db.ledger(), fixtureAlias)
                runBlocking {
                    store.save("private fixture")
                    check(store.read() == "private fixture")
                    check(store.recent.first().single().outcome == "DONE")
                    check(db.ledger().read()!!.ciphertext.toString(Charsets.UTF_8) != "private fixture")
                    check(hasAlias(fixtureAlias))
                    store.clear()
                    check(!hasAlias(fixtureAlias))
                    check(hasAlias("dev.maagent.note.v1") == originalAppAlias)
                    check(store.read() == null && store.recent.first().isEmpty())
                }
            } finally {
                val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                if (keys.containsAlias(fixtureAlias)) keys.deleteEntry(fixtureAlias)
                db.close()
            }
            if (!storageOnly) {
                runHtmlParser()
                runUi()
            }
            val cases = if (storageOnly) "Room/Keystore" else "Room/Keystore + UI approval and stop"
            result.putString("stream", "PASS: $cases\n" +
                if (storageOnly) "" else "PASS: offline HTML parsing\n")
            finish(Activity.RESULT_OK, result)
        } catch (e: Throwable) {
            result.putString("stream", "FAIL: ${e.message}\n")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    private fun runHtmlParser() {
        val destination = checkNotNull(BrowserPolicy.address("https://example.org/index.html"))
        val page = ResearchBrowser.parse(
            """<html><head><title>صفحة الاختبار</title><base href="https://elsewhere.example/"></head>
                <body><p>نص ظاهر</p><script>hidden_script</script><p hidden>hidden_fixture</p>
                <a href="/details">التفاصيل</a></body></html>""",
            destination,
        )
        check(page.title == "صفحة الاختبار")
        check("نص ظاهر" in page.text && "hidden_script" !in page.text && "hidden_fixture" !in page.text)
        check(page.links.single().url == "https://example.org/details")
    }

    private fun runUi() {
        val act = startActivitySync(Intent(targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            click(R.string.example_focus)
            click(R.string.preview)
            find(R.string.plan)
            click(R.string.approve)
            click(R.string.ui_emergency)
            find(R.string.stopped)
        } finally {
            runOnMainSync { act.finish() }
        }
    }
    private fun find(id: Int): AccessibilityNodeInfo {
        val value = targetContext.getString(id)
        val deadline = SystemClock.elapsedRealtime() + 12000
        while (SystemClock.elapsedRealtime() < deadline) {
            val root = uiAutomation.rootInActiveWindow
            if (root != null && root.packageName?.toString() == targetContext.packageName) {
                root.findAccessibilityNodeInfosByText(value).firstOrNull {
                    it.text?.toString() == value || it.contentDescription?.toString() == value
                }?.let { return it }
            }
            SystemClock.sleep(150)
        }
        error("MA Agent screen did not show: $value")
    }
    private fun click(id: Int) {
        var node: AccessibilityNodeInfo? = find(id)
        while (node != null) {
            if (node.isEnabled && node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            node = node.parent
        }
        error("Control not clickable: ${targetContext.getString(id)}")
    }
}
