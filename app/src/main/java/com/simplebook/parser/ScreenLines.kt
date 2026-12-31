package com.simplebook.parser

/** 标签和对应值常被识别成两个文本块。先按文字高度对齐行，再按从左到右的顺序解析。 */
internal data class ScreenLine(val text: String, val left: Int, val top: Int, val bottom: Int) {
    private val y get() = top + (bottom - top) / 2
    private val height get() = (bottom - top).coerceAtLeast(1)

    companion object {
        fun inReadingOrder(lines: List<ScreenLine>): List<String> {
            val sorted = lines.sortedBy { it.y }
            return buildList {
                var start = 0
                while (start < sorted.size) {
                    val anchor = sorted[start]
                    var end = start + 1
                    while (end < sorted.size) {
                        val line = sorted[end]
                        if (line.y - anchor.y > minOf(line.height, anchor.height) / 2) break
                        end++
                    }
                    for (line in sorted.subList(start, end).sortedBy { it.left }) {
                        if (line.text.isNotBlank() && line.text != lastOrNull()) add(line.text)
                    }
                    start = end
                }
            }
        }
    }
}
