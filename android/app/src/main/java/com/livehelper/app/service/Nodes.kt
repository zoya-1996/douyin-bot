package com.livehelper.app.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

internal fun AccessibilityNodeInfo.screenBounds(): Rect = Rect().also { getBoundsInScreen(it) }

/** 节点上能读到的所有文字：正文、无障碍描述、输入框占位提示。 */
internal fun AccessibilityNodeInfo.labels(): List<String> =
    listOfNotNull(text, contentDescription, hintText)
        .map { it.toString().trim() }
        .filter { it.isNotEmpty() }

/** 广度优先遍历子树；[visit] 返回 true 时提前结束。 */
internal inline fun AccessibilityNodeInfo.forEachNode(
    limit: Int = 2500,
    visit: (AccessibilityNodeInfo) -> Boolean,
) {
    val queue = ArrayDeque<AccessibilityNodeInfo>()
    queue.addLast(this)
    var seen = 0
    while (queue.isNotEmpty() && seen < limit) {
        val node = queue.removeFirst()
        seen++
        if (visit(node)) return
        for (index in 0 until node.childCount) {
            val child = try {
                node.getChild(index)
            } catch (_: Exception) {
                null
            }
            if (child != null) queue.addLast(child)
        }
    }
}

internal fun AccessibilityNodeInfo.findByText(text: String): List<AccessibilityNodeInfo> =
    try {
        findAccessibilityNodeInfosByText(text) ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }
