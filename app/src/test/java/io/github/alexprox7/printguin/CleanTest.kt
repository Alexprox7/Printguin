// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin

import android.graphics.*
import io.github.alexprox7.printguin.scan.*
import java.io.File
import java.util.Random
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CleanTest {
    private val dir = File.createTempFile("pulizia", "").apply { delete(); mkdirs() }
    @After fun clean() { dir.deleteRecursively() }

    /** Un foglio a 150 dpi, in mm, con la grana di uno scanner. */
    private fun page(paper: Int, w: Int = 210, h: Int = 297, draw: Canvas.() -> Unit = {}): ScanPage {
        val k = 150 / 25.4f; val b = Bitmap.createBitmap((w * k).toInt(), (h * k).toInt(), Bitmap.Config.ARGB_8888).apply { eraseColor(paper) }
        Canvas(b).apply { scale(k, k); draw() }
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); val r = Random(1)
        fun noisy(v: Int, d: Int) = ((v and 255) + d).coerceIn(0, 255)
        for (i in px.indices) { val d = (r.nextGaussian() * 4).toInt(); px[i] = Color.rgb(noisy(px[i] shr 16, d), noisy(px[i] shr 8, d), noisy(px[i], d)) }
        b.setPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val f = pageFile(dir); f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }; b.recycle(); return ScanPage(f, 150)
    }
    private fun Canvas.box(x: Float, y: Float, w: Float, h: Float, c: Int) = drawRect(x, y, x + w, y + h, Paint().apply { color = c })
    private fun Canvas.text() { for (i in 0 until 40) drawText("Riga di testo numero $i di un normale documento", 20f, 25f + i * 6, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 4f; color = Color.rgb(60, 60, 60) }) }
    private fun ScanPage.at(x: Int, y: Int): Int { val b = BitmapFactory.decodeFile(jpeg.path); return b.getPixel((x * 150 / 25.4).toInt(), (y * 150 / 25.4).toInt()) }

    @Test fun greyPaperTurnsWhiteAndMarksStay() {
        val p = page(Color.rgb(228, 224, 216)) { text(); box(10f, 270f, 20f, 10f, Color.rgb(60, 60, 60)); box(40f, 270f, 20f, 10f, Color.rgb(170, 168, 165)); box(70f, 270f, 20f, 10f, Color.rgb(200, 40, 40)); box(100f, 270f, 20f, 10f, Color.rgb(214, 211, 203)) }.copy(turns = 1)
        val c = clean(p, dir); assertEquals(listOf(p), c.before); assertEquals(1, c.turns); assertTrue(c.isCleaned()); assertEquals(p.mm(), c.mm())
        for (y in listOf(5, 150, 290)) assertTrue("carta", Color.red(c.at(5, y)) >= 253 && Color.blue(c.at(5, y)) >= 253)
        assertTrue("inchiostro", Color.red(c.at(20, 275)) < 45); assertTrue("matita leggibile: ${Color.red(c.at(50, 275))}", Color.red(c.at(50, 275)) in 120..205)
        c.at(80, 275).let { assertTrue("rosso", Color.red(it) > 180 && Color.green(it) < 50) }; assertTrue("retro che traspare", Color.red(c.at(110, 275)) >= 245)
        assertTrue("${p.jpeg.length()} -> ${c.jpeg.length()}", c.jpeg.length() < p.jpeg.length() * .7)
        println("PESO ${p.jpeg.length()} -> ${c.jpeg.length()}")
    }

    @Test fun photosCardsAndColouredSheetsStay() {
        val photo = page(Color.WHITE) { for (y in 0 until 297) box(0f, y.toFloat(), 210f, 1f, Color.rgb(40 + y * 200 / 297, 60 + y / 2, 200 - y / 2)) }; assertSame(photo, clean(photo, dir))
        val half = page(Color.WHITE) { text(); box(20f, 20f, 170f, 120f, Color.rgb(140, 130, 110)) }; assertSame("foto grande nel documento", half, clean(half, dir))
        val yellow = page(Color.rgb(250, 235, 150)) { text() }; assertSame(yellow, clean(yellow, dir))
        val card = page(Color.rgb(225, 225, 225), 86, 54); assertSame(card, clean(card, dir))
        val broken = ScanPage(File(dir, "x.jpg").apply { writeText("no") }, 300); assertSame(broken, clean(broken, dir))
    }

    @Test fun aPencilSheetIsNotBurnt() {
        val c = clean(page(Color.rgb(240, 240, 240)) { box(20f, 20f, 60f, 3f, Color.rgb(150, 150, 150)) }, dir); assertTrue("${Color.red(c.at(50, 21))}", Color.red(c.at(50, 21)) in 90..170)
    }
}
