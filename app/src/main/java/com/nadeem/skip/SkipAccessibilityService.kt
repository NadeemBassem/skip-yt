package com.nadeem.skip

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * يدوس «تخطي الإعلان» في يوتيوب لوحده.
 * التعرّف بالنص مش بالشكل، ومحدود على باكدج يوتيوب من إعدادات الخدمة.
 */
class SkipAccessibilityService : AccessibilityService() {

    companion object {
        const val YOUTUBE_PACKAGE = "com.google.android.youtube"
        const val ACTION_SKIP_COUNT_CHANGED = "com.nadeem.skip.SKIP_COUNT_CHANGED"

        @Volatile
        private var instance: SkipAccessibilityService? = null

        /** بترجع false لو الخدمة مش مفعّلة أو النسخة مش بتدعم قفل الشاشة. */
        fun lockScreen(): Boolean {
            val service = instance ?: return false
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
            return service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        }

        fun isConnected() = instance != null
    }

    private var lastClickAt = 0L
    private var lastCheckedAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        if (ev.packageName?.toString() != YOUTUBE_PACKAGE) return
        if (!Prefs.skipEnabled(this)) return

        val now = System.currentTimeMillis()
        // throttle: مش أكتر من فحص كل ٣٥٠ مللي
        if (now - lastCheckedAt < 350) return
        lastCheckedAt = now

        val root = rootInActiveWindow ?: return
        try {
            if (findAndClickSkip(root, now)) return
        } catch (_: Exception) {
            // شجرة الواجهة بتتغيّر بسرعة؛ أي خطأ هنا مش مشكلة
        } finally {
            try {
                root.recycle()
            } catch (_: Exception) {
            }
        }
    }

    private fun findAndClickSkip(root: AccessibilityNodeInfo, now: Long): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 400) {
            val node = queue.removeFirst()
            visited++
            if (handleNode(node, now)) return true
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return false
    }

    private fun handleNode(node: AccessibilityNodeInfo, now: Long): Boolean {
        val raw = node.text?.toString() ?: node.contentDescription?.toString()
        if (raw.isNullOrBlank()) return false
        val text = normalize(raw)
        if (text.isEmpty()) return false
        if (looksLikeCountdown(text)) return false
        if (!isSkipLabel(text)) return false
        if (now - lastClickAt < 1200) return false

        val target = clickableTarget(node) ?: return false
        if (!target.isEnabled) return false
        val clicked = target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (clicked) {
            lastClickAt = now
            val count = Prefs.bumpSkipCount(this)
            sendBroadcast(Intent(ACTION_SKIP_COUNT_CHANGED).setPackage(packageName))
            if (count > 0) lastClickAt = now
        }
        return clicked
    }

    /** بيدور على أب قابل للدوس (الزرار نفسه أو الـcontainer بتاعه). */
    private fun clickableTarget(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 4) {
            if (current.isClickable && current.isVisibleToUser) return current
            current = current.parent
            depth++
        }
        return null
    }

    private fun normalize(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '\u064B'..'\u0652', '\u0670', '\u0640' -> {}
                '\u0623', '\u0625', '\u0622' -> sb.append('\u0627')
                '\u0649' -> sb.append('\u064A')
                '\u0629' -> sb.append('\u0647')
                else -> sb.append(ch)
            }
        }
        return sb.toString().lowercase().trim().replace(Regex("\\s+"), " ")
    }

    /** «Skip in 5s» / «تخطي خلال ٥» — بنستنى لما يبقى زرار. */
    private fun looksLikeCountdown(text: String): Boolean {
        if (text.contains("خلال")) return true
        if (Regex("skip\\s*(ad|ads)?\\s*in").containsMatchIn(text)) return true
        if (Regex("^skip\\s*[0-9٠-٩]+$").containsMatchIn(text)) return true
        return false
    }

    private fun isSkipLabel(text: String): Boolean {
        if (text == "skip" || text == "تخطي" || text == "تخطي الاعلان" ||
            text == "تخطي الاعلانات" || text == "تخطى الاعلان"
        ) return true
        if (text.startsWith("skip ad")) return true
        if (text.startsWith("skip ads")) return true
        if (text.startsWith("تخطي الاعلان") || text.startsWith("تخطي الاعلانات")) return true
        return false
    }
}
