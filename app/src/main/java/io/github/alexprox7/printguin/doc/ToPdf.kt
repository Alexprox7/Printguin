// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.doc

import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.str
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import kotlin.math.max
import kotlin.math.min

private const val A4_W = 595
private const val A4_H = 842

fun toPdf(file: File, mime: String, out: File): File = when {
    mime == "application/pdf" || file.startsWith("%PDF-") -> file
    mime.startsWith("image/") -> out.also { imageToPdf(file, it) }
    mime.startsWith("text/") -> out.also { textToPdf(file.readText(), it) }
    else -> throw DocumentException(str(R.string.wrong_type))
}

private fun File.startsWith(s: String) = inputStream().use { i -> ByteArray(s.length).let { i.read(it) == s.length && String(it, Charsets.ISO_8859_1) == s } }

private fun PdfDocument.save(out: File) = try { out.outputStream().use(::writeTo) } finally { close() }

/** L'immagine dritta, come la mostra la galleria. */
fun loadImage(file: File): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    // Il lato lungo di un A4 a 300 dpi: oltre non si vede e si consuma solo memoria.
    val sample = max(1, Integer.highestOneBit(max(1, max(bounds.outWidth, bounds.outHeight) / 3508)))
    val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: throw DocumentException(str(R.string.bad_image))
    val orientation = runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
    val turn = Matrix().apply {
        when (orientation) {
            2 -> setScale(-1f, 1f); 3 -> setRotate(180f); 4 -> setScale(1f, -1f)
            5 -> { setRotate(90f); postScale(-1f, 1f) }; 6 -> setRotate(90f)
            7 -> { setRotate(-90f); postScale(-1f, 1f) }; 8 -> setRotate(-90f)
        }
    }
    return if (turn.isIdentity) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, turn, true)
}

/** Un'immagine riempie un A4, in orizzontale se è più larga che alta. */
fun imageToPdf(file: File, out: File) {
    val image = loadImage(file)
    val wide = image.width > image.height
    val w = if (wide) A4_H else A4_W; val h = if (wide) A4_W else A4_H
    val k = min(w / image.width.toFloat(), h / image.height.toFloat())
    PdfDocument().apply {
        val page = startPage(PdfDocument.PageInfo.Builder(w, h, 1).create())
        val m = Matrix().apply { setScale(k, k); postTranslate((w - image.width * k) / 2, (h - image.height * k) / 2) }
        page.canvas.drawBitmap(image, m, Paint(Paint.FILTER_BITMAP_FLAG))
        finishPage(page)
    }.save(out)
}

fun textToPdf(text: String, out: File) {
    val margin = 57                                        // 2 cm
    val layout = StaticLayout.Builder.obtain(text, 0, text.length, TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f }, A4_W - 2 * margin)
        .setLineSpacing(2f, 1f).build()
    val room = A4_H - 2 * margin
    PdfDocument().apply {
        var line = 0; var n = 1
        do {
            if (n > MAX_PAGES) { close(); throw DocumentException(str(R.string.text_too_long, MAX_PAGES)) }
            val top = if (layout.lineCount == 0) 0 else layout.getLineTop(line)
            var last = line
            while (last < layout.lineCount && layout.getLineBottom(last) - top <= room) last++
            if (last == line) last++
            val page = startPage(PdfDocument.PageInfo.Builder(A4_W, A4_H, n++).create())
            page.canvas.translate(margin.toFloat(), (margin - top).toFloat())
            page.canvas.clipRect(0, top, A4_W, if (last >= layout.lineCount) layout.height else layout.getLineTop(last))
            layout.draw(page.canvas)
            finishPage(page); line = last
        } while (line < layout.lineCount)
    }.save(out)
}
