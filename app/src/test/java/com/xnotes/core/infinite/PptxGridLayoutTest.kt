package com.xnotes.core.infinite

import com.xnotes.core.geometry.Pt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PptxGridLayoutTest {
    private val ratios = List(8) { 0.5625 }

    @Test fun chosenColumnCountIsAppliedExactlyAndPreservesSlideRatios() {
        for (columns in 1..ratios.size) {
            val layout = PptxGridLayout.fixed(
                heightToWidth = ratios,
                columns = columns,
                tileWidth = 100.0,
                gap = 10.0,
                center = Pt.ZERO,
            )!!

            assertEquals(columns, layout.columns)
            assertEquals(columns, PptxGridLayout.columnsIn(layout.rects))
            layout.rects.forEach { rect -> assertEquals(0.5625, rect.h / rect.w, 1e-9) }
        }
    }

    @Test fun gridIsCenteredAndKeepsRowsAligned() {
        val grid = PptxGridLayout.fixed(ratios.take(5), columns = 2, tileWidth = 100.0, gap = 20.0, center = Pt(300.0, 400.0))!!
        assertEquals(2, grid.columns)
        assertEquals(5, grid.rects.size)
        assertEquals(grid.rects[0].y, grid.rects[1].y, 1e-9)
        assertEquals(grid.rects[2].y, grid.rects[3].y, 1e-9)
        assertTrue(grid.rects[0].x < grid.rects[1].x)
        val top = grid.rects.minOf { it.y }
        val bottom = grid.rects.maxOf { it.bottom }
        assertEquals(400.0, (top + bottom) / 2.0, 1e-9)
    }

    @Test fun columnsKeepEachSlidesPositionAndAspectRatio() {
        val ratios = listOf(0.5, 0.75, 1.0, 0.25)
        val layout = PptxGridLayout.fixed(ratios, columns = 2, tileWidth = 120.0, gap = 16.0, center = Pt.ZERO)!!

        assertEquals(2, layout.columns)
        assertEquals(ratios.size, layout.rects.size)
        layout.rects.forEachIndexed { index, rect -> assertEquals(ratios[index], rect.h / rect.w, 1e-9) }
        assertEquals(layout.rects[0].centerY, layout.rects[1].centerY, 1e-9)
        assertEquals(layout.rects[2].centerY, layout.rects[3].centerY, 1e-9)
    }
}
