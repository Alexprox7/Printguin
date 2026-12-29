package io.github.alexprox7.printguin

import android.graphics.Color
import io.github.alexprox7.printguin.doc.*
import io.github.alexprox7.printguin.print.*
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RenderTest {
    private fun raster(s: Settings, sizes: List<Size> = listOf(A4), placed: List<Placed> = emptyList()): Pair<ByteArray, List<Sheet>> {
        val sheets = layout(sizes, s); val out = ByteArrayOutputStream()
        writeSheets(sheets, s, FakeSource(sizes), placed, RasterWriter(out))
        return out.toByteArray() to sheets
    }

    /** Riquadro nero della facciata [n], in mm dal bordo del foglio come esce dalla stampante. */
    private fun box(data: ByteArray, s: Settings, n: Int = 0): List<Double> {
        val (w, h) = rasterSize(s.paper, BROTHER_MARGINS); val stride = (w + 7) / 8
        val at = 4 + n * (1796 + stride * h) + 1796
        var l = w; var r = -1; var t = h; var b = -1
        for (y in 0 until h) for (x in 0 until w) if (data[at + y * stride + x / 8].toInt() shr (7 - x % 8) and 1 == 1) { l = minOf(l, x); r = maxOf(r, x); t = minOf(t, y); b = maxOf(b, y) }
        val k = 25.4 / DPI; val m = BROTHER_MARGINS
        return listOf(l * k + m.left, t * k + m.top, (r + 1) * k + m.left, (b + 1) * k + m.top)
    }

    private fun near(expected: List<Double>, got: List<Double>) = expected.zip(got).forEach { (e, g) -> assertTrue("atteso $expected, trovato $got", abs(e - g) < .1) }

    @Test fun `misure esatte sul fronte e sul retro`() {
        val s = Settings(pages = listOf(0, 1), duplex = true)
        val (data, _) = raster(s, listOf(A4, A4))
        near(listOf(20.0, 30.0, 70.0, 50.0), box(data, s, 0))
        near(listOf(140.0, 247.0, 190.0, 267.0), box(data, s, 1))      // retro capovolto sul foglio intero
        File("build/e2e").mkdirs(); File("build/e2e/fronte-retro.ras").writeBytes(data)
    }

    @Test fun `una pagina orizzontale gira di un quarto`() {
        val s = Settings(pages = listOf(0))
        near(listOf(160.0, 20.0, 180.0, 70.0), box(raster(s, listOf(Size(297.0, 210.0))).first, s))
    }

    @Test fun `retro bianco se le pagine sono dispari`() {
        val s = Settings(pages = listOf(0), duplex = true); val (w, h) = rasterSize(s.paper, BROTHER_MARGINS)
        assertEquals(4 + 2 * (1796 + (w + 7) / 8 * h), raster(s).first.size)
    }

    @Test fun `la firma segue la pagina girata`() {
        val dot = Signature("x", listOf(listOf(0f, 0f, 1f, 0f)), 0f)
        for (turn in 0..3) {
            val s = Settings(pages = listOf(0), turns = mapOf(0 to turn), fit = Fit.Actual)
            val sheet = layout(listOf(A4), s)[0]
            // Messa a 40, 60 mm con la pagina dritta: deve finire nello stesso punto della pagina.
            val m = contentToView(sheet, 0); val q = Affine.scale(72 / 25.4).then(toView(sheet)).map(40.0, 60.0)
            assertEquals(q.first, m.map(40.0, 60.0).first, .001); assertEquals(q.second, m.map(40.0, 60.0).second, .001)
            val img = preview(sheet, s, FakeSource(listOf(A4)), listOf(Placed(dot, 0, 0, 40.0, 60.0, 30.0)), 4.0)
            val p = m.map(55.0, 60.0)
            assertTrue("giro $turn", Color.red(img.getPixel((p.first * 4).toInt(), (p.second * 4).toInt())) < 128)
        }
    }

    @Test fun `un A0 diviso copre tutto il documento`() {
        val s = Settings(pages = listOf(0), fit = Fit.Tiles); val a0 = Size(841.0, 1189.0); val sheets = layout(listOf(a0), s)
        assertEquals(18, sheets.size)
        for ((x, y) in listOf(0.5 to 0.5, 840.5 to 1188.5, 420.0 to 600.0)) assertTrue(sheets.any { h ->
            val (vx, vy) = contentToView(h, 0).map(x, y); val v = viewSize(s.paper, h.landscape); val g = viewMargins(BROTHER_MARGINS, h.landscape, false)
            vx >= g.left - .01 && vy >= g.top - .01 && vx <= v.w - g.right + .01 && vy <= v.h - g.bottom + .01
        })
    }

    @Test fun `firme salvate e rilette`() {
        val dir = File.createTempFile("firme", "").let { it.delete(); it }; val s = Signatures(dir)
        s.save(SIGN); assertEquals(listOf(SIGN), s.list()); s.delete(SIGN); assertTrue(s.list().isEmpty()); assertNull(normalize(emptyList())); dir.deleteRecursively()
    }
}
