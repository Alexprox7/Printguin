// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin

import android.graphics.*
import io.github.alexprox7.printguin.doc.*
import io.github.alexprox7.printguin.print.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ComposeTest {
    /** Riquadri neri della facciata, in mm: sinistra, alto, destra, basso per ogni metà orizzontale. */
    private fun box(b: Bitmap, x0: Int, x1: Int, k: Double): List<Double>? {
        var l = 9999; var r = -1; var t = 9999; var d = -1
        for (y in 0 until b.height) for (x in x0 until x1) if (b.getPixel(x, y) and 255 < 128) { l = minOf(l, x); r = maxOf(r, x); t = minOf(t, y); d = maxOf(d, y) }
        return if (r < 0) null else listOf(l / k, t / k, (r + 1) / k, (d + 1) / k)
    }
    private fun near(e: List<Double>, g: List<Double>?) = assertTrue("atteso $e, trovato $g", g != null && e.zip(g).all { (a, b) -> kotlin.math.abs(a - b) < .7 })

    @Test fun bookletOrder() {
        assertEquals(listOf(listOf(7, 0), listOf(1, 6), listOf(5, 2), listOf(3, 4)), faces((0..7).toList(), PerSheet.BOOKLET))
        assertEquals(listOf(listOf(null, 0), listOf(1, null), listOf(null, 2), listOf(3, 4)), faces((0..4).toList(), PerSheet.BOOKLET))
    }

    @Test fun twoPagesSideBySide() {
        val s = Settings(pages = listOf(0, 1, 2), perSheet = PerSheet.TWO, duplex = true); val i = impose(FakeSource(List(3) { A4 }), s, listOf(Placed(written("X"), 1, 0, 150.0, 200.0, 30.0)))
        assertEquals(2, i.source.sizes.size); assertEquals(listOf(0, 2), listOf(i.first(0), i.first(1))); val sheets = layout(i.source.sizes, i.settings); assertEquals(1, units(sheets, i.settings).size); assertTrue(sheets[0].landscape)
        val k = 5.0; val b = preview(sheets[0], i.settings, i.source, i.placed, k); assertEquals(1485, b.width)
        val e = BROTHER_MARGINS.top; val w = (297 - 2 * e - 4) / 2; val h = 210 - 2 * e; val z = minOf(w / 210, h / 297); val x = e + (w - 210 * z) / 2; val y = e + (h - 297 * z) / 2
        near(listOf(x + 20 * z, y + 30 * z, x + 70 * z, y + 50 * z), box(b, 0, b.width / 2, k))
        val right = box(b, b.width / 2, b.width, k)!!; assertTrue("scritta della seconda pagina $right", right[3] > y + 200 * z)
        assertNull(box(preview(sheets[1], i.settings, i.source, i.placed, k), 743, 1485, k))
    }

    @Test fun aBookletIsAlwaysTwoSidedAndFourStayUpright() {
        val b = Settings(pages = (0..4).toList(), perSheet = PerSheet.BOOKLET); assertTrue(b.twoSided); assertTrue(impose(FakeSource(List(5) { A4 }), b, emptyList()).settings.run { twoSided && landscape == true && perSheet == PerSheet.ONE })
        assertFalse(b.copy(caps = Caps(duplex = false)).twoSided)
        assertEquals(false, impose(FakeSource(List(5) { A4 }), b.copy(perSheet = PerSheet.FOUR), emptyList()).settings.landscape)
        assertNull(impose(FakeSource(listOf(A4)), Settings(pages = listOf(0)), emptyList()).pages)
    }

    @Test fun presetsSurviveAndAdapt() {
        val s = Settings(paper = PAPERS[1], fit = Fit.Percent(85), copies = 3, duplex = true, contrast = 120, saveToner = true, landscape = true, perSheet = PerSheet.BOOKLET)
        val p = Preset.read(Preset.write(listOf(Preset("Bozza \"mia\"", s)))).single(); assertEquals("Bozza \"mia\"", p.name); assertEquals(s.copy(pages = listOf(4)), p.on(Settings(pages = listOf(4))))
        val other = p.on(Settings(caps = Caps(papers = listOf(PAPERS[0]), duplex = false))); assertEquals("A4", other.paper.id); assertEquals(PerSheet.ONE, other.perSheet)
        assertEquals(0, Preset.read("rotto").size)
    }

    @Test fun formLinesAndBoxes() {
        val k = 5.0; val b = Bitmap.createBitmap(1050, 1485, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(246, 246, 240)) }; val c = Canvas(b); c.scale(5f, 5f)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(40, 40, 40); textSize = 4.2f; strokeWidth = .3f }; val edge = Paint(ink).apply { style = Paint.Style.STROKE }
        for (i in 0..5) c.drawText("Il sottoscritto dichiara sotto la propria responsabilità di avere consegnato", 20f, 20f + i * 6, ink)      // testo normale: niente da compilare
        c.drawText("Nome", 20f, 70f, ink); c.drawLine(35f, 70f, 110f, 70f, ink)
        c.save(); c.rotate(.4f, 20f, 90f); c.drawText("Data", 20f, 90f, ink); c.drawLine(35f, 90f, 120f, 90f, ink); c.restore()                    // un po' storta, come dallo scanner
        c.drawText("Luogo", 20f, 110f, ink); for (i in 0..60) c.drawCircle(36f + i, 110f, .2f, ink)                                               // puntini
        c.drawText("accetto", 32f, 130f, ink); c.drawRect(25f, 126.5f, 29f, 130.5f, edge)
        c.drawRect(20f, 140f, 180f, 152f, edge); c.drawLine(100f, 140f, 100f, 152f, edge)                                                          // tabella di due caselle
        val px = IntArray(1050 * 1485); b.getPixels(px, 0, 1050, 0, 0, 1050, 1485); val z = findZones(ByteArray(px.size) { (px[it] and 255).toByte() }, 1050, 1485, k)
        val box = z.single { it.check }; assertEquals(25.0, box.x, .4); assertEquals(126.5, box.y, .4)
        fun at(x: Double, y: Double) = z.filter { !it.check && x in it.x..it.x + it.w && kotlin.math.abs(it.y + it.h - y) < 1.2 }
        for ((x, y) in listOf(70.0 to 70.0, 70.0 to 90.3, 70.0 to 110.0, 60.0 to 152.0, 140.0 to 152.0)) assertEquals("riga a $x, $y in $z", 1, at(x, y).size)
        assertTrue("testo scambiato per riga: $z", z.none { it.y < 55 }); assertTrue(at(70.0, 70.0).single().run { x > 34 && x + w < 112 && h >= 4 })
    }

    @Test fun photosFillTheSheet() {
        assertEquals(2 to 3, photoGrid(ALL_PAPERS.first { it.id == "4x6" }, PHOTO_SIZES[0])); assertEquals(5 to 6, photoGrid(PAPERS[0], PHOTO_SIZES[0]))
        for (p in ALL_PAPERS) for (z in PHOTO_SIZES) photoGrid(p, z).let { (c, r) -> if (c * r > 0) assertTrue("$p $z", c * (z.w + 2) - 2 <= p.w - 12 + .001 && r * (z.h + 2) - 2 <= p.h - 12 + .001) }
    }
}
