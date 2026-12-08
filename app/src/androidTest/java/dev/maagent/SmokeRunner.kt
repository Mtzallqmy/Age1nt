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
            click(R.string.example_focus, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            click(R.string.preview, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            // A preview normally opens the dialog immediately; recover via the review button if it does not.
            awaitControl(R.string.approve, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
                click = true, openFirst = R.string.plan)
            awaitControl(R.string.ui_running, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            click(R.string.ui_emergency)
            awaitControl(R.string.stopped, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        } finally {
            runOnMainSync { act.finish() }
        }
    }

    // UI fixture only: never inspect or scroll another package to recover this test.
    private fun awaitControl(id: Int, scrollAction: Int? = null, click: Boolean = false,
                             openFirst: Int? = null) {
        val label = targetContext.getString(id)
        val deadline = SystemClock.elapsedRealtime() + 12000
        var sawApp = false
        var scrolls = 0
        var opened = false
        val opener = openFirst?.let(targetContext::getString)
        while (SystemClock.elapsedRealtime() < deadline) {
            val root = uiAutomation.rootInActiveWindow
            if (root != null && root.packageName?.toString() == targetContext.packageName) {
                sawApp = true
                val candidates = exactControls(root, label)
                if (!click && candidates.isNotEmpty()) return
                if (click && candidates.any(::performClick)) return
                if (candidates.isEmpty() && !opened && opener != null &&
                    exactControls(root, opener).any(::performClick)) {
                    opened = true
                    SystemClock.sleep(350)
                    continue
                }
                if (candidates.isEmpty() && scrollAction != null && scrolls < 8 &&
                    scrollList(root, scrollAction)) {
                    scrolls++
                    SystemClock.sleep(350)
                    continue
                }
            }
            SystemClock.sleep(150)
        }
        error("MA Agent control not ${if (click) "clickable" else "visible"}: $label " +
            "(app window seen=$sawApp, scrolls=$scrolls)")
    }

    private fun exactControls(root: AccessibilityNodeInfo, label: String) =
        visibleAppNodes(root).filter {
            it.isVisibleToUser && (it.text?.toString() == label ||
                it.contentDescription?.toString() == label)
        }.toList()

    private fun performClick(candidate: AccessibilityNodeInfo): Boolean {
        var node: AccessibilityNodeInfo? = candidate
        while (node != null && node.packageName?.toString() == targetContext.packageName) {
            if (node.isEnabled && node.isClickable &&
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            node = node.parent
        }
        return false
    }

    private fun scrollList(root: AccessibilityNodeInfo, action: Int): Boolean =
        visibleAppNodes(root).any { node ->
            node.isScrollable && node.actionList.any { it.id == action } && node.performAction(action)
        }

    // Walk Compose's virtual accessibility nodes directly rather than relying on text search
    // supplied by the node provider. Bound both depth work and queued children.
    private fun visibleAppNodes(root: AccessibilityNodeInfo) = sequence {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addLast(root)
        var discovered = 1
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.packageName?.toString() != targetContext.packageName) continue
            if (node.isVisibleToUser) yield(node)
            for (index in 0 until node.childCount.coerceAtMost(256 - discovered)) {
                node.getChild(index)?.let {
                    queue.addLast(it)
                    discovered++
                }
            }
        }
    }

    private fun click(id: Int, scrollAction: Int? = null) =
        awaitControl(id, scrollAction, click = true)
}
