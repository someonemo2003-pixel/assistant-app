package com.myassistant.app.control

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Reading what's on screen, node by node: labels, the numbered element list the agent acts on, and finding a store
 * card's own app. Kept apart from [ScreenService] (which owns the service and its guards); none of it keeps state.
 */
internal object ScreenNodes {
    val installWords = listOf("تثبيت", "Install", "تنزيل", "Get", "تحديث", "Update")
    val cancelWords = listOf("إلغاء", "Cancel")

    fun nodeLabel(n: AccessibilityNodeInfo) = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()

    /** Nodes on screen whose own label is exactly one of [words]. */
    fun exact(root: AccessibilityNodeInfo, words: List<String>): List<AccessibilityNodeInfo> =
        words.flatMap { w -> root.findAccessibilityNodeInfosByText(w).filter { nodeLabel(it).equals(w, true) } }
            .distinctBy { val r = Rect(); it.getBoundsInScreen(r); r.toShortString() }

    fun isTitle(label: String, name: String) =
        label.equals(name, true) || listOf(":", " -", " –", " |", " (").any { label.startsWith(name + it, true) } ||
            (com.myassistant.app.admin.DeviceOwner.isPrefixName(name) && label.startsWith("$name ", true) &&
                (label.contains("brows", true) || label.contains("متصفح") || label.contains("web", true)))

    /**
     * The card/page a button belongs to: climb up from the button until a parent also shows the blocked app's name.
     * If on the way the parent already holds more than 2 install buttons, the button belongs to some other app.
     */
    fun ownerCard(btn: AccessibilityNodeInfo, names: List<String>): AccessibilityNodeInfo? {
        var n: AccessibilityNodeInfo? = btn.parent
        while (n != null) {
            val node: AccessibilityNodeInfo = n
            if (exact(node, installWords).size > 2) return null
            val hasName = names.any { name -> node.findAccessibilityNodeInfosByText(name).any { isTitle(nodeLabel(it), name) } }
            if (hasName) return n
            n = n.parent
        }
        return null
    }

    fun collect(
        node: AccessibilityNodeInfo,
        out: MutableList<AccessibilityNodeInfo>,
        lines: MutableList<String>,
        depth: Int,
        max: Int,
    ) {
        if (out.size >= max || depth > 40) return
        if (!node.isVisibleToUser) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= 26) node.hintText?.toString()?.trim().orEmpty() else ""
        var label = listOf(text, desc, hint).firstOrNull { it.isNotEmpty() }.orEmpty()
        // Switches/checkboxes often have no text of their own: name them after the row they sit in.
        if (label.isEmpty() && node.isCheckable) label = rowLabel(node)?.let { "$it [switch]" } ?: "[switch]"
        val interesting = label.isNotEmpty() || node.isClickable || node.isEditable || node.isScrollable || node.isCheckable
        if (interesting && (label.isNotEmpty() || node.isEditable || node.isScrollable)) {
            out += node
            val flags = buildList {
                if (node.isClickable || node.isLongClickable || parentClickable(node)) add("tap")
                if (node.isEditable) add("type")
                if (node.isScrollable) add("scroll")
                if (node.isCheckable) add(if (node.isChecked) "on" else "off")
                if (!node.isEnabled) add("disabled")
            }.joinToString(",")
            val id = node.viewIdResourceName?.substringAfter(":id/")?.let { " #$it" }.orEmpty()
            lines += "[${out.size}] \"${label.take(60).replace('\n', ' ')}\"" + (if (flags.isNotEmpty()) " ($flags)" else "") + id
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collect(it, out, lines, depth + 1, max) }
        }
    }

    /** The first text in the row around a node (up to 3 levels up), e.g. the title next to a switch. */
    fun rowLabel(n: AccessibilityNodeInfo): String? {
        var p = n.parent
        var hops = 0
        while (p != null && hops < 3) {
            firstText(p, n, 0)?.let { return it }
            p = p.parent
            hops++
        }
        return null
    }

    fun firstText(node: AccessibilityNodeInfo, skip: AccessibilityNodeInfo, depth: Int): String? {
        if (depth > 4 || node == skip) return null
        val t = (node.text ?: node.contentDescription)?.toString()?.trim()
        if (!t.isNullOrEmpty()) return t.take(50)
        for (i in 0 until node.childCount) node.getChild(i)?.let { c -> firstText(c, skip, depth + 1)?.let { return it } }
        return null
    }

    fun parentClickable(n: AccessibilityNodeInfo): Boolean {
        var p = n.parent
        var hops = 0
        while (p != null && hops < 3) {
            if (p.isClickable) return true
            p = p.parent
            hops++
        }
        return false
    }
}
