package com.orbit.app

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class OrbitAccessibilityService : AccessibilityService() {

    companion object {
        var instance: OrbitAccessibilityService? = null
        @Volatile var stopped = false
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    fun readScreenText(): String {
        val root = rootInActiveWindow ?: return "Screen nahi padh paya."
        val sb = StringBuilder()
        collect(root, sb)
        return sb.toString().take(3000).ifBlank { "Screen par text nahi mila." }
    }

    private fun collect(node: AccessibilityNodeInfo?, sb: StringBuilder) {
        if (node == null) return
        node.text?.let { if (it.isNotBlank()) sb.append(it).append('\n') }
        for (i in 0 until node.childCount) collect(node.getChild(i), sb)
    }
}
