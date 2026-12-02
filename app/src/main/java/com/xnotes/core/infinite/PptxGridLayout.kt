package com.xnotes.core.infinite

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import kotlin.math.floor

/** A responsive arrangement for the rendered slides of one PowerPoint deck. */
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

        /**
         * Fill the resized deck width while preserving slide proportions. As the user widens the
         * group, each slide grows until another column fits, then the deck wraps to that column count.
         */
        fun responsive(
            heightToWidth: List<Double>,
            containerWidth: Double,
            baseTileWidth: Double,
            gap: Double,
            center: Pt,
        ): PptxGridLayout? {
            if (heightToWidth.isEmpty() || !containerWidth.isFinite() || containerWidth <= 0.0) return null
            if (!baseTileWidth.isFinite() || baseTileWidth <= 0.0 || !gap.isFinite() || gap < 0.0) return null
            val columns = floor((containerWidth + gap) / (baseTileWidth + gap))
                .toInt()
                .coerceIn(1, heightToWidth.size)
            val tileWidth = ((containerWidth - gap * (columns - 1)) / columns).coerceAtLeast(1.0)
            return fixed(heightToWidth, columns, tileWidth, gap, center)
        }
    }
}
