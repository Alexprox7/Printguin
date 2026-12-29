// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.scan

import android.graphics.*
import java.io.File
import java.io.IOException
import kotlin.math.*

/**
 * Le tabelle dei livelli per rosso, verde e blu: la carta diventa bianca e l'inchiostro più scuro.
 * Null se non è carta bianca con qualcosa sopra: una fotografia o un foglio colorato non si toccano.
 */
fun paperLevels(px: IntArray): List<IntArray>? {
    fun luma(c: Int) = (c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29 shr 8
    val n = IntArray(256); for (c in px) n[luma(c)]++
    val paper = (170..255).maxBy { n[it] }
    if ((max(0, paper - 8)..min(255, paper + 8)).sumOf { n[it] } < px.size * .4) return null
    // Molti mezzi toni: c'è una fotografia grande.
    if ((60..paper * 3 / 4).sumOf { n[it] } > px.size * .2) return null
    val sum = LongArray(3); var many = 0
    for (c in px) if (abs(luma(c) - paper) <= 8) { many++; for (i in 0..2) sum[i] += (c shr (16 - 8 * i) and 255).toLong() }
    val white = sum.map { it.toDouble() / many }; if (white.max() - white.min() > 30) return null
    // Il nero è l'inchiostro più scuro, ma non oltre 50: un foglio a matita non deve diventare a pennarello.
    var left = px.size / 1000; val black = (0 until 50).firstOrNull { left -= n[it]; left < 0 } ?: 50
    // Il 10% sotto il colore della carta è grana, ombra e il retro che traspare; la curva ridà forza ai segni chiari.
    return white.map { w -> IntArray(256) { v -> (((v - black) / (w * .9 - black)).coerceIn(0.0, 1.0).pow(1.2) * 255).roundToInt() } }
}

/** La pagina con lo sfondo bianco e il testo più netto. [p] stessa se non è un documento o se è un oggetto piccolo, come una tessera o una foto. */
// shortcut: un solo livello per tutta la pagina, l'ombra al centro di un libro aperto resta; se serve, calcolarlo a zone.
fun clean(p: ScanPage, dir: File): ScanPage = try {
    val (w, h) = p.mm()
    if (w * h < 210 * 297 / 2) p else {
        val small = BitmapFactory.decodeFile(p.jpeg.path, BitmapFactory.Options().apply { inSampleSize = max(1, Integer.highestOneBit(max(1, p.dpi / 75))) }) ?: throw IOException("JPEG")
        val few = IntArray(small.width * small.height); small.getPixels(few, 0, small.width, 0, 0, small.width, small.height); small.recycle()
        val levels = paperLevels(few)
        if (levels == null) p else {
            val (r, g, b) = levels
            val page = BitmapFactory.decodeFile(p.jpeg.path, BitmapFactory.Options().apply { inMutable = true }) ?: throw IOException("JPEG")
            val rows = 64; val px = IntArray(page.width * rows)
            for (y in 0 until page.height step rows) {
                val n = min(rows, page.height - y); page.getPixels(px, 0, page.width, 0, y, page.width, n)
                for (i in 0 until page.width * n) { val c = px[i]; px[i] = Color.rgb(r[c shr 16 and 255], g[c shr 8 and 255], b[c and 255]) }
                page.setPixels(px, 0, page.width, 0, y, page.width, n)
            }
            ScanPage(page.toJpeg(dir, 85), p.dpi, p.turns, listOf(p))
        }
    }
} catch (e: IOException) { p } catch (e: OutOfMemoryError) { p }

/** Pulita e non ritagliata: ha gli stessi punti della pagina da cui viene. */
fun ScanPage.isCleaned() = before.size == 1 && jpegInfo(jpeg)?.let { a -> jpegInfo(before[0].jpeg)?.let { b -> a.w == b.w && a.h == b.h } } == true
