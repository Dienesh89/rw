package com.example.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockPageVisibilityTest {

    @Test
    fun `continuousPageIndex uses valid launcher step`() {
        assertEquals(0f, ClockPageVisibility.continuousPageIndex(0f, 0.5f, 5), 0.001f)
        assertEquals(1f, ClockPageVisibility.continuousPageIndex(0.5f, 0.5f, 5), 0.001f)
        assertEquals(2f, ClockPageVisibility.continuousPageIndex(1f, 0.5f, 5), 0.001f)
        assertEquals(1.5f, ClockPageVisibility.continuousPageIndex(0.75f, 0.5f, 5), 0.001f)
    }

    @Test
    fun `continuousPageIndex falls back to configured page count when step unavailable`() {
        assertEquals(0f, ClockPageVisibility.continuousPageIndex(0f, 0f, 4), 0.001f)
        assertEquals(1.5f, ClockPageVisibility.continuousPageIndex(0.5f, 0f, 4), 0.001f)
        assertEquals(3f, ClockPageVisibility.continuousPageIndex(1f, -1f, 4), 0.001f)
    }

    @Test
    fun `detectPageCountFromStep computes expected page totals`() {
        assertEquals(0, ClockPageVisibility.detectPageCountFromStep(0f))
        assertEquals(2, ClockPageVisibility.detectPageCountFromStep(1f))
        assertEquals(3, ClockPageVisibility.detectPageCountFromStep(0.5f))
        assertEquals(4, ClockPageVisibility.detectPageCountFromStep(1f / 3f))
        assertEquals(5, ClockPageVisibility.detectPageCountFromStep(0.25f))
    }

    @Test
    fun `computeHomeHideFactor shows clock only on selected pages and transitions smoothly`() {
        val visible = setOf(1, 3)

        // Page 1 visible
        assertEquals(0f, ClockPageVisibility.computeHomeHideFactor(0f, visible), 0.001f)
        // Swiping from Page 1 -> Page 2 slides left (+)
        assertEquals(0.59f, ClockPageVisibility.computeHomeHideFactor(0.5f, visible), 0.001f)
        // Page 2 hidden off-screen right ready to slide in to Page 3
        assertEquals(-1.18f, ClockPageVisibility.computeHomeHideFactor(1f, visible), 0.001f)
        // Swiping from Page 2 -> Page 3 slides in from right (-)
        assertEquals(-0.59f, ClockPageVisibility.computeHomeHideFactor(1.5f, visible), 0.001f)
        // Page 3 visible
        assertEquals(0f, ClockPageVisibility.computeHomeHideFactor(2f, visible), 0.001f)
        // Swiping from Page 3 -> Page 4 slides out left (+)
        assertEquals(0.59f, ClockPageVisibility.computeHomeHideFactor(2.5f, visible), 0.001f)
        // Page 4 & 5 hidden
        assertEquals(1.18f, ClockPageVisibility.computeHomeHideFactor(3f, visible), 0.001f)
    }

    @Test
    fun `computeHomeHideFactor stays locked visible between adjacent selected pages`() {
        val visible = setOf(2, 3)
        assertEquals(0f, ClockPageVisibility.computeHomeHideFactor(1f, visible), 0.001f)
        assertEquals(0f, ClockPageVisibility.computeHomeHideFactor(1.5f, visible), 0.001f)
        assertEquals(0f, ClockPageVisibility.computeHomeHideFactor(2f, visible), 0.001f)
    }

    @Test
    fun `computeHomeHideFactor hides everywhere when selection is empty`() {
        assertEquals(1.18f, ClockPageVisibility.computeHomeHideFactor(0f, emptySet()), 0.001f)
        assertEquals(1.18f, ClockPageVisibility.computeHomeHideFactor(2f, emptySet()), 0.001f)
    }

    @Test
    fun `parsePages and serializePages round-trip safely`() {
        assertEquals(setOf(1), ClockPageVisibility.parsePages(null))
        assertTrue(ClockPageVisibility.parsePages("").isEmpty())
        assertEquals(setOf(1, 3, 5), ClockPageVisibility.parsePages("5, 1, 3, 99, bad"))
        assertEquals("1,3,5", ClockPageVisibility.serializePages(setOf(5, 1, 3)))
    }
}
