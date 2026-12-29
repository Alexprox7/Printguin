// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin

import android.graphics.*
import io.github.alexprox7.printguin.print.PAPERS
import io.github.alexprox7.printguin.scan.*
import java.io.File
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class CropTest {
    private val dir = File.createTempFile("ritaglio", "").apply { delete(); mkdirs() }
    @After fun clean() { dir.deleteRecursively() }

    /** Il vetro intero, 209 × 291 mm. */
    private fun glass(dpi: Int = 300, back: Int = Color.rgb(253, 253, 253), draw: Canvas.() -> Unit): ScanPage {
        val k = dpi / 25.4f; val b = Bitmap.createBitmap((209 * k).toInt(), (291 * k).toInt(), Bitmap.Config.ARGB_8888).apply { eraseColor(back) }
        Canvas(b).apply { scale(k, k); draw() }; val f = pageFile(dir); f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 75, it) }; b.recycle(); return ScanPage(f, dpi)
    }
    private fun Canvas.card(x: Float, y: Float, turn: Float, colour: Int, w: Float = 85.6f, h: Float = 54f) {
        save(); rotate(turn, x, y); drawRoundRect(x - w / 2, y - h / 2, x + w / 2, y + h / 2, 3f, 3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour })
        drawRect(x - w / 2 + 5, y - h / 2 + 5, x - w / 2 + 25, y + h / 2 - 10, Paint().apply { color = Color.DKGRAY }); restore()
    }
    private fun Canvas.text(n: Int = 40) { val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 4f }; for (i in 0 until n) drawText("Riga di testo numero $i di un normale documento con i suoi margini", 20f, 25f + i * 6, p) }
    private fun size(w: Double, h: Double, p: ScanPage) = p.mm().let { (a, b) -> assertTrue("atteso $w × $h, trovato $a × $b", abs(a - w) < 1 && abs(b - h) < 1) }

    @Test fun cardsAreCutAndStraightened() {
        val p = glass { card(60f, 50f, 7f, Color.rgb(190, 215, 225)); card(120f, 180f, -20f, Color.rgb(240, 200, 180)) }; val r = cut(p, dir)
        assertEquals(2, r.size); r.forEach { size(85.6, 54.0, it); assertEquals(listOf(p), it.before) }
        // Raddrizzata: la foto scura sta a sinistra con i bordi verticali, e negli angoli non c'è vetro.
        val b = BitmapFactory.decodeFile(r[0].jpeg.path); val k = 300 / 25.4
        for (y in listOf(8, 40)) { assertTrue(Color.red(b.getPixel((7 * k).toInt(), (y * k).toInt())) < 110); assertTrue(Color.red(b.getPixel((28 * k).toInt(), (y * k).toInt())) > 150) }
        for (x in listOf(20, 60)) for (y in listOf(1, 53)) assertTrue("bordo $x,$y", Color.red(b.getPixel((x * k).toInt(), (y * k).toInt())) in 150..215)
    }

    @Test fun otherResolutionsAndBlackLid() {
        size(85.6, 54.0, cut(glass(150) { card(100f, 100f, 3f, Color.rgb(200, 210, 220)) }, dir).single())
        size(148.0, 210.0, cut(glass(150, Color.BLACK) { drawRect(5f, 5f, 153f, 215f, Paint().apply { color = Color.WHITE }); text(20) }, dir).single())
    }

    @Test fun documentsKeepTheirMargins() {
        val text = glass(150) { text() }; assertSame(text, cut(text, dir).single())
        val mixed = glass(150) { text(12); card(100f, 180f, 0f, Color.rgb(120, 160, 90)) }; assertSame("documento con una foto", mixed, cut(mixed, dir).single())
        val empty = glass(150) {}; assertSame(empty, cut(empty, dir, always = true).single())
        val full = glass(150, Color.rgb(230, 225, 200)) { text() }; assertSame(full, cut(full, dir).single())
    }

    @Test fun aWhiteCardIsStillFoundWhenAsked() {
        val p = glass { drawText("REPUBBLICA ITALIANA", 20f, 20f, Paint().apply { textSize = 5f }); drawText("Firma", 60f, 55f, Paint().apply { textSize = 5f }) }
        assertSame(p, cut(p, dir).single()); val (w, h) = cut(p, dir, always = true).single().mm(); assertTrue("$w $h", w in 50.0..95.0 && h in 35.0..60.0)
    }

    @Test fun bothSidesOnOneSheetAtRealSize() {
        val sides = listOf(Color.rgb(190, 215, 225), Color.rgb(240, 200, 180)).flatMap { c -> cut(glass { card(70f, 60f, 4f, c) }, dir) }
        val sheet = onOneSheet(sides, PAPERS[0], dir); size(210.0, 297.0, sheet); assertEquals(sides, sheet.before)
        val back = cut(sheet, dir); assertEquals(2, back.size); back.forEach { size(85.6, 54.0, it) }
        val f = findObjects(BitmapFactory.decodeFile(sheet.jpeg.path, BitmapFactory.Options().apply { inSampleSize = 4 }).let { b -> ByteArray(b.width * b.height) { (Color.green(b.getPixel(it % b.width, it / b.width))).toByte() } }, 620, 877, 300 / 25.4 / 4)
        assertTrue("centrate e in ordine", f.size == 2 && f.all { abs(it.x - 310) < 4 } && f[0].y < f[1].y)
        // Troppe per una colonna: si affiancano; girate valgono per come si vedono.
        size(210.0, 297.0, onOneSheet(sides + sides + sides, PAPERS[0], dir)); assertEquals(6, cut(onOneSheet(sides + sides + sides, PAPERS[0], dir), dir).size)
        size(54.0, 85.6, cut(onOneSheet(sides.take(1).map { it.copy(turns = 1) } + sides.drop(1), PAPERS[0], dir), dir)[0])
    }

    @Test fun archiveKeepsRestoresAndExpires() {
        val a = Archive(RuntimeEnvironment.getApplication()); a.root.deleteRecursively(); assertEquals(10, a.days); assertTrue(a.on && a.crop)
        fun page(d: File) = ScanPage(pageFile(d).apply { writeText("x") }, 300)
        val d = a.newDir(); val whole = page(d); val piece = page(d).copy(turns = 3, before = listOf(whole)); val gone = page(d)
        a.save(d, listOf(piece)); assertFalse(gone.jpeg.exists()); assertTrue(whole.jpeg.exists()); assertEquals(listOf(piece), a.list().single().pages)
        val now = System.currentTimeMillis(); val day = 86_400_000L
        assertEquals(10, a.left(a.list().single(), now)); assertEquals(1, a.left(a.list().single(), now + 9 * day + day / 2))
        a.purge(null, now + 9 * day); assertEquals(1, a.list().size); a.purge(d, now + 11 * day); assertEquals("aperta", 1, a.list().size); a.purge(null, now + 11 * day); assertFalse(d.exists())
        val e = a.newDir(); a.save(e, listOf(page(e))); a.save(e, emptyList()); assertFalse(e.exists())
        a.save(dir, listOf(page(dir))); assertEquals("fuori dall'archivio non si tocca nulla", 0, a.list().size)
    }
}
