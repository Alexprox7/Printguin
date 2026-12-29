// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.doc

import android.graphics.*
import android.graphics.pdf.PdfDocument
import io.github.alexprox7.printguin.print.Paper
import io.github.alexprox7.printguin.print.Size
import java.io.File

/** Le misure delle foto per documenti, in mm. */
val PHOTO_SIZES = listOf(Size(35.0, 45.0), Size(51.0, 51.0), Size(40.0, 60.0), Size(25.0, 30.0))

private const val EDGE = 6.0; private const val SPACE = 2.0

/** Quante ne stanno in larghezza e in altezza. */
fun photoGrid(p: Paper, s: Size) = ((p.w - 2 * EDGE + SPACE) / (s.w + SPACE)).toInt() to ((p.h - 2 * EDGE + SPACE) / (s.h + SPACE)).toInt()

/** [count] copie del ritaglio [crop] (punti dell'immagine) a misura esatta, con un filo grigio da seguire con le forbici. */
fun photoSheet(image: Bitmap, crop: RectF, s: Size, p: Paper, count: Int, out: File) {
    val k = 72 / 25.4; fun pt(mm: Double) = (mm * k).toFloat()
    val (cols, _) = photoGrid(p, s)
    // A 600 punti per pollice: oltre non si vede.
    val one = Bitmap.createBitmap((s.w / 25.4 * 600).toInt(), (s.h / 25.4 * 600).toInt(), Bitmap.Config.ARGB_8888)
    Canvas(one).run { drawColor(Color.WHITE); drawBitmap(image, Matrix().apply { setRectToRect(crop, RectF(0f, 0f, one.width.toFloat(), one.height.toFloat()), Matrix.ScaleToFit.FILL) }, Paint(Paint.FILTER_BITMAP_FLAG)) }
    val doc = PdfDocument()
    try {
        val page = doc.startPage(PdfDocument.PageInfo.Builder(pt(p.w).toInt(), pt(p.h).toInt(), 1).create())
        val line = Paint().apply { style = Paint.Style.STROKE; strokeWidth = .3f; color = 0xFFAAAAAA.toInt() }
        for (i in 0 until count) {
            val x = pt(EDGE + i % cols * (s.w + SPACE)); val y = pt(EDGE + i / cols * (s.h + SPACE)); val r = RectF(x, y, x + pt(s.w), y + pt(s.h))
            page.canvas.drawBitmap(one, null, r, Paint(Paint.FILTER_BITMAP_FLAG)); page.canvas.drawRect(r, line)
        }
        doc.finishPage(page); out.outputStream().use(doc::writeTo)
    } finally { doc.close(); one.recycle() }
}
