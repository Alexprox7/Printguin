package io.github.alexprox7.printguin

import io.github.alexprox7.printguin.print.*
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LayoutTest {
    private val a4 = Size(210.0, 297.0)
    private val a0 = Size(841.0, 1189.0)
    private val m = BROTHER_MARGINS
    private fun s(fit: Fit, vararg p: Int) = Settings(fit = fit, pages = p.toList())
    private fun near(e: Double, a: Double, d: Double = 0.01) = assertEquals(e, a, d)

    @Test fun rasterMatchesTheSizeTestedWithTheDriver() = assertEquals(4825 to 6816, rasterSize(PAPERS[0], m))

    @Test fun suggestsThePaperOfTheDocument() {
        assertEquals("A4", suggestPaper(Size(297.0, 210.0))?.id)
        assertEquals("Letter", suggestPaper(Size(215.9, 279.4))?.id)
        assertNull(suggestPaper(a0))
        assertEquals("A0", formatName(a0))
        assertEquals("300 × 500 mm", formatName(Size(300.0, 500.0)))
    }

    @Test fun actualSizeKeepsAnA4InPlace() = layout(listOf(a4), s(Fit.Actual, 0)).single().let {
        near(1.0, it.scale); near(0.0, it.x); near(0.0, it.y); assertFalse(it.overflows(PAPERS[0]))
    }

    @Test fun fitStaysInsideThePrintableArea() {
        for (page in listOf(a4, a0, Size(1189.0, 841.0), Size(50.0, 400.0))) for (back in listOf(false, true)) {
            val sheet = layout(listOf(page, page), s(Fit.Page, 0, 1).copy(duplex = true))[if (back) 1 else 0]
            val t = toView(sheet).then(viewToRaster(sheet, PAPERS[0], m))
            val corners = listOf(0.0 to 0.0, page.w to 0.0, 0.0 to page.h, page.w to page.h).map { t.map(it.first / 25.4 * 72, it.second / 25.4 * 72) }
            val (w, h) = rasterSize(PAPERS[0], m)
            assertTrue("$page $back $corners", corners.all { it.first in -3.0..w + 3.0 && it.second in -3.0..h + 3.0 })
        }
    }

    @Test fun eachPageUsesItsOwnSize() {
        val r = layout(listOf(a4, Size(148.0, 210.0), Size(297.0, 210.0)), s(Fit.Page, 0, 1, 2))
        assertTrue(r[1].scale > 1.35 && r[0].scale < 1.0)
        assertEquals(listOf(false, false, true), r.map { it.landscape })
    }

    @Test fun posterCoversTheWholeDrawing() {
        for (size in listOf(a0, Size(1189.0, 841.0), Size(420.0, 297.0))) {
            val sheets = layout(listOf(size), s(Fit.Tiles, 0).copy(duplex = true))
            assertTrue(sheets.none { it.back })
            // Ogni punto del disegno cade nell'area stampabile di almeno un foglio.
            for (i in 0..40) for (j in 0..40) {
                val x = size.w * i / 40; val y = size.h * j / 40
                assertTrue("$size $x $y", sheets.any {
                    val v = viewSize(PAPERS[0], it.landscape); val g = viewMargins(m, it.landscape, false)
                    x + it.x in g.left - 1e-6..v.w - g.right + 1e-6 && y + it.y in g.top - 1e-6..v.h - g.bottom + 1e-6
                })
            }
        }
        assertEquals(18, layout(listOf(a0), s(Fit.Tiles, 0)).size)
        assertNull(layout(listOf(Size(190.0, 270.0)), s(Fit.Tiles, 0)).single().tile)
    }

    @Test fun userRotationTurnsClockwise() {
        // L'angolo alto a sinistra della pagina, girata di un quarto, finisce in alto a destra.
        val sheet = layout(listOf(a4), s(Fit.Actual, 0).copy(turns = mapOf(0 to 1))).single()
        assertTrue(sheet.landscape)
        val (x, y) = toView(sheet).map(0.0, 0.0)
        near(297.0, x); near(0.0, y)
    }

    @Test fun backOfAPortraitSheetIsUpsideDownOnTheWholeSheet() {
        val (front, back) = layout(listOf(a4, a4), s(Fit.Actual, 0, 1).copy(duplex = true))
        // Stesso punto della pagina, a 100 mm dai bordi: sul retro deve cadere a 100 mm dai bordi opposti.
        fun px(sheet: Sheet) = toView(sheet).then(viewToRaster(sheet, PAPERS[0], m)).map(100 / 25.4 * 72, 100 / 25.4 * 72)
        val f = px(front); val b = px(back); val k = DPI / 25.4
        near(100 - m.left, f.first / k); near(100 - m.top, f.second / k)
        near(110 - m.left, b.first / k); near(197 - m.top, b.second / k)
    }

    @Test fun landscapeBackIsNotUpsideDown() =
        assertFalse(layout(listOf(Size(297.0, 210.0), Size(297.0, 210.0)), s(Fit.Page, 0, 1).copy(duplex = true))[1].upsideDown)

    @Test fun onlyChosenPagesArePrinted() {
        val r = s(Fit.Actual, 2, 0, 1).copy(duplex = true)
        assertEquals(listOf(listOf(2, 0), listOf(1)), units(layout(listOf(a4, a4, a4), r), r).map { u -> u.map { it.page } })
    }

    @Test fun oversizedPagesAreReported() = assertTrue(abs(1.0 - layout(listOf(a0), s(Fit.Actual, 0)).single().scale) < 1e-9 &&
        layout(listOf(a0), s(Fit.Actual, 0)).single().overflows(PAPERS[0]))
}
