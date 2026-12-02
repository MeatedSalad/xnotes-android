package com.xnotes.core.infinite

import com.xnotes.core.geometry.Pt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PptxGridLayoutTest {
    private val ratios = List(8) { 0.5625 }

    @Test fun wideningTheDeckAddsColumnsWithoutStretchingSlides() {
        val one = PptxGridLayout.responsive(ratios, containerWidth = 100.0, baseTileWidth = 100.0, gap = 10.0, center = Pt.ZERO)!!
        val two = PptxGridLayout.responsive(ratios, containerWidth = 210.0, baseTileWidth = 100.0, gap = 10.0, center = Pt.ZERO)!!
        val three = PptxGridLayout.responsive(ratios, containerWidth = 320.0, baseTileWidth = 100.0, gap = 10.0, center = Pt.ZERO)!!

        assertEquals(1, one.columns)
        assertEquals(2, two.columns)
        assertEquals(3, three.columns)
        for (grid in listOf(one, two, three)) {
            grid.rects.forEach { rect -> assertEquals(0.5625, rect.h / rect.w, 1e-9) }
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
}
