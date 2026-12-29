// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.print

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.str
import io.github.alexprox7.printguin.doc.PageSource
import io.github.alexprox7.printguin.doc.Placed
import io.github.alexprox7.printguin.doc.toMatrix
import java.io.File
import java.io.OutputStream
import kotlin.math.roundToInt

/** Righe disegnate per volta: circa 20 MB invece dei 130 di una pagina intera a 600 dpi. */
private const val BAND = 1024
private const val INK_MM = 0.5f

/** Firme e scritte della pagina di [sheet]; [m] parte dai mm del foglio visto dritto. */
fun drawPlaced(canvas: Canvas, sheet: Sheet, placed: List<Placed>, m: Affine) {
    val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    for (p in placed) if (p.page == sheet.page) {
        canvas.save()
        canvas.concat(contentToView(sheet, p.turns).then(m).toMatrix())
        canvas.translate(p.x.toFloat(), p.y.toFloat())
        ink.strokeWidth = INK_MM; ink.style = if (p.signature.text != null) Paint.Style.FILL else Paint.Style.STROKE
        canvas.drawPath(p.signature.path(p.width.toFloat()), ink)
        canvas.restore()
    }
}

/** Disegna pagina, firme e segni di unione. [m] porta dai mm del foglio visto dritto ai pixel. */
private fun paint(sheet: Sheet, s: Settings, src: PageSource, placed: List<Placed>, bitmap: Bitmap, m: Affine) {
    bitmap.eraseColor(Color.WHITE)
    src.draw(sheet.page, bitmap, toView(sheet).then(m))
    val canvas = Canvas(bitmap)
    drawPlaced(canvas, sheet, placed, m)
    val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    sheet.tile?.let { t ->
        canvas.save(); canvas.concat(m.toMatrix())
        val v = viewSize(s.paper, sheet.landscape); val g = viewMargins(s.caps.margins, sheet.landscape, false)
        ink.strokeWidth = 0.15f
        val o = OVERLAP_MM
        val x = (v.w - g.right - o).toFloat(); val y = (v.h - g.bottom - o).toFloat(); val l = g.left.toFloat(); val top = g.top.toFloat()
        // La linea indica dove arriva il foglio seguente.
        if (t.col < t.cols - 1) { canvas.drawLine(x, top, x, top + 8, ink); canvas.drawLine(x, y - 8, x, y, ink) }
        if (t.row < t.rows - 1) { canvas.drawLine(l, y, l + 8, y, ink); canvas.drawLine(x - 8, y, x, y, ink) }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 3f }
        canvas.drawText(str(R.string.tile_mark, t.row + 1, t.col + 1), l + 10, (v.h - g.bottom).toFloat() - 1.2f, text)
        canvas.restore()
    }
}

/** Fogli visti dritti, per l'anteprima. */
fun preview(sheet: Sheet, s: Settings, src: PageSource, placed: List<Placed>, pxPerMm: Double): Bitmap {
    val v = viewSize(s.paper, sheet.landscape)
    return Bitmap.createBitmap((v.w * pxPerMm).roundToInt().coerceAtLeast(1), (v.h * pxPerMm).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        .also { paint(sheet, s, src, placed, it, Affine.scale(pxPerMm)) }
}

/** Disegna una facciata a strisce e consegna una riga di pixel ARGB alla volta. */
private inline fun rows(sheet: Sheet, s: Settings, src: PageSource, placed: List<Placed>, bitmap: Bitmap, h: Int, m: Affine, each: (IntArray) -> Unit) {
    val w = bitmap.width; val argb = IntArray(w)
    for (y0 in 0 until h step BAND) {
        if (Thread.interrupted()) throw InterruptedException()
        paint(sheet, s, src, placed, bitmap, m.then(Affine.move(0.0, -y0.toDouble())))
        for (y in 0 until minOf(BAND, h - y0)) { bitmap.getPixels(argb, 0, w, 0, y, w, 1); each(argb) }
    }
}

private fun luma(p: Int) = ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) shr 8

/** Scrive un foglio di carta (fronte ed eventuale retro) nel formato del driver Brother. */
fun writeSheets(unit: List<Sheet>, s: Settings, src: PageSource, placed: List<Placed>, out: RasterWriter, m: Margins = s.caps.margins) {
    val (w, h) = rasterSize(s.paper, m)
    val bitmap = Bitmap.createBitmap(w, BAND, Bitmap.Config.ARGB_8888); val grey = ByteArray(w)
    try {
        for (sheet in unit) {
            val tone = Halftone(w, s.contrast)
            out.page(w, h, s.paper.id, s.twoSided, s.eco)
            rows(sheet, s, src, placed, bitmap, h, viewToRaster(sheet, s.paper, m)) { argb -> for (x in 0 until w) grey[x] = luma(argb[x]).toByte(); out.rows(tone.band(grey, 1)) }
        }
        // Numero dispari di pagine: il retro dell'ultimo foglio è bianco, così le copie non si mescolano.
        if (s.twoSided && unit.size == 1) { out.page(w, h, s.paper.id, true, s.eco); val blank = ByteArray((w + 7) / 8); repeat(h) { out.rows(blank) } }
    } finally { bitmap.recycle() }
}

/** Come [writeSheets], per le stampanti standard: facciate intere, in grigi o a colori. */
fun streamSheets(unit: List<Sheet>, s: Settings, src: PageSource, placed: List<Placed>, out: OutputStream) {
    val f = s.caps.stream!!; val colour = s.inColour || !f.grey; val depth = if (colour) 3 else 1
    val (w, h) = pixels(s.paper, f.dpi)
    val bitmap = Bitmap.createBitmap(w, BAND, Bitmap.Config.ARGB_8888); val row = ByteArray(w * depth)
    val tone = ByteArray(256) { (255 - (255 - it) * s.contrast / 100).coerceIn(0, 255).toByte() }
    try {
        for (sheet in unit) {
            out.write(faceHeader(s, f, colour, sheet.back)); val lines = LineEncoder(out, depth)
            rows(sheet, s, src, placed, bitmap, h, viewToRaster(sheet, s.paper, Margins(0.0, 0.0, 0.0, 0.0), f.dpi, f.back)) { argb ->
                for (x in 0 until w) {
                    val p = argb[x]
                    if (s.inColour) { row[x * 3] = tone[p shr 16 and 255]; row[x * 3 + 1] = tone[p shr 8 and 255]; row[x * 3 + 2] = tone[p and 255] }
                    else { val g = tone[luma(p)]; for (k in 0 until depth) row[x * depth + k] = g }
                }
                lines.line(row)
            }
            lines.flush()
        }
        if (s.twoSided && unit.size == 1) { out.write(faceHeader(s, f, colour, true)); val lines = LineEncoder(out, depth); row.fill(-1); repeat(h) { lines.line(row) }; lines.flush() }
    } finally { bitmap.recycle() }
}

/** Come [writeSheets], in PCL. Il retro lo gira da sé la stampante. */
fun pclSheets(unit: List<Sheet>, s: Settings, src: PageSource, placed: List<Placed>, out: OutputStream, m: Margins = s.caps.margins) {
    val (w, h) = rasterSize(s.paper, m); val pcl = PclWriter(out, s, s.caps.pcl!!)
    val bitmap = Bitmap.createBitmap(w, BAND, Bitmap.Config.ARGB_8888); val grey = ByteArray(w)
    try {
        pcl.start()
        for (sheet in unit) {
            val tone = Halftone(w, s.contrast); pcl.face(w)
            rows(sheet, s, src, placed, bitmap, h, viewToRaster(sheet, s.paper, m, back = Back.NORMAL)) { argb -> for (x in 0 until w) grey[x] = luma(argb[x]).toByte(); pcl.row(tone.band(grey, 1)) }
            pcl.endFace()
        }
        pcl.end()                                                // azzerandosi la stampante espelle il foglio: l'ultimo retro resta bianco
    } finally { bitmap.recycle() }
}

fun printJob(s: Settings, src: PageSource, placed: List<Placed>, driver: BrotherDriver, link: PrinterLink, work: File): PrintJob {
    val i = impose(src, s, placed); return composedJob(i.settings, i.source, i.placed, driver, link, work, i::first)
}

private fun composedJob(s: Settings, src: PageSource, placed: List<Placed>, driver: BrotherDriver, link: PrinterLink, work: File, first: (Int) -> Int) =
    PrintJob(units(layout(src.sizes, s), s), s.copies, work, { unit, file ->
        if (s.caps.pcl != null) file.outputStream().buffered(1 shl 16).use { pclSheets(unit, s, src, placed, it) }
        else if (s.caps.stream == null) driver.run(file) { writeSheets(unit, s, src, placed, RasterWriter(it)) }
        else file.outputStream().buffered(1 shl 16).use { streamSheets(unit, s, src, placed, it) }
    }, link, first)
