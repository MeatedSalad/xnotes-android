package com.xnotes.core.infinite

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import kotlin.math.max

/** An explicit column arrangement for the rendered slides of one PowerPoint deck. */
data class PptxGridLayout(val columns: Int, val rects: List<Rect>) {
    companion object {
        /** Arrange the slides at a chosen column count and tile width, preserving each slide ratio. */
        fun fixed(
            heightToWidth: List<Double>,
            columns: Int,
            tileWidth: Double,
            gap: Double,
            center: Pt,
        ): PptxGridLayout? {
            if (heightToWidth.isEmpty() || columns !in 1..heightToWidth.size) return null
            if (!tileWidth.isFinite() || tileWidth <= 0.0 || !gap.isFinite() || gap < 0.0) return null
            if (heightToWidth.any { !it.isFinite() || it <= 0.0 }) return null

            val rows = (heightToWidth.size + columns - 1) / columns
            val rowHeights = (0 until rows).map { row ->
                (row * columns until minOf((row + 1) * columns, heightToWidth.size))
                    .maxOf { tileWidth * heightToWidth[it] }
            }
            val totalHeight = rowHeights.sum() + gap * (rows - 1)
            val rowTops = DoubleArray(rows)
            var nextTop = center.y - totalHeight / 2.0
            for (row in 0 until rows) {
                rowTops[row] = nextTop
                nextTop += rowHeights[row] + gap
            }
            val rects = heightToWidth.mapIndexed { index, ratio ->
                val row = index / columns
                val column = index % columns
                val rowWidth = columns * tileWidth + (columns - 1) * gap
                val x = center.x - rowWidth / 2.0 + column * (tileWidth + gap)
                val height = tileWidth * ratio
                Rect(x, rowTops[row] + (rowHeights[row] - height) / 2.0, tileWidth, height)
            }
            return PptxGridLayout(columns, rects)
        }

        /** Read the column count from an existing, upright deck layout. */
        fun columnsIn(rects: List<Rect>): Int {
            if (rects.isEmpty()) return 0
            val widths = rects.map { it.w }.filter { it.isFinite() && it > 0.0 }.sorted()
            val tolerance = max(1.0, (widths.getOrNull(widths.size / 2) ?: 1.0) * 0.05)
            val xs = rects.map { it.x }.filter { it.isFinite() }.sorted()
            if (xs.isEmpty()) return 0
            var columns = 1
            var columnX = xs.first()
            for (x in xs.drop(1)) {
                if (x - columnX > tolerance) {
                    columns++
                    columnX = x
                }
            }
            return columns
        }
    }
}
