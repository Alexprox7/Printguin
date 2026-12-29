// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.scan

import android.graphics.*
import io.github.alexprox7.printguin.print.Paper
import java.io.File
import java.io.IOException
import kotlin.math.*

/** Un oggetto posato sul vetro: centro, misure (in punti) e inclinazione in gradi, positiva in senso orario. */
class Found(val x: Double, val y: Double, val w: Double, val h: Double, val angle: Double)

private const val LEAST_MM = 18.0

/**
 * Tessere, foto e scontrini dal bordo riconoscibile. Vuoto se non ce ne sono o se nella pagina c'è altro:
 * un foglio bianco sul coperchio bianco non ha contorni, e tagliarlo attorno al testo gli toglierebbe i margini.
 */
fun findObjects(grey: ByteArray, w: Int, h: Int, perMm: Double): List<Found> {
    val glass = glass(grey, w, h)
    for (step in intArrayOf(20, 12, 40)) objects(grey, w, h, perMm, glass, step).let { if (it.isNotEmpty()) return it }
    return emptyList()
}

/** Tutto ciò che non è vetro vuoto, con 2 mm attorno: per le tessere chiare, che non hanno un bordo visibile. */
fun findInk(grey: ByteArray, w: Int, h: Int, perMm: Double): Found? {
    val glass = glass(grey, w, h); val rows = IntArray(h); val cols = IntArray(w)
    for (y in 0 until h) for (x in 0 until w) if (abs((grey[y * w + x].toInt() and 255) - glass) > 20) { rows[y]++; cols[x]++ }
    // Qualche punto isolato è polvere.
    val least = max(2.0, perMm).toInt(); val y0 = rows.indexOfFirst { it >= least }; val x0 = cols.indexOfFirst { it >= least }; if (y0 < 0 || x0 < 0) return null
    val m = 2 * perMm; val l = max(0.0, x0 - m); val t = max(0.0, y0 - m); val r = min(w.toDouble(), cols.indexOfLast { it >= least } + 1 + m); val b = min(h.toDouble(), rows.indexOfLast { it >= least } + 1 + m)
    return Found((l + r) / 2, (t + b) / 2, r - l, b - t, 0.0)
}

/** Il colore del coperchio, bianco o nero: quello più comune lungo i bordi destro e basso, lontani dall'angolo dove si appoggia il foglio. */
private fun glass(g: ByteArray, w: Int, h: Int): Int {
    val n = IntArray(256); val b = max(2, w / 50)
    for (y in 0 until h) for (x in w - b until w) n[g[y * w + x].toInt() and 255]++
    for (y in h - b until h) for (x in 0 until w) n[g[y * w + x].toInt() and 255]++
    return n.indices.maxBy { n[it] }
}

private fun objects(g: ByteArray, w: Int, h: Int, perMm: Double, glass: Int, step: Int): List<Found> {
    val ink = BooleanArray(w * h) { abs((g[it].toInt() and 255) - glass) > step }
    fun around(i: Int, a: BooleanArray, v: Boolean): Boolean { val x = i % w; val y = i / w; for (b in max(0, y - 1)..min(h - 1, y + 1)) for (c in max(0, x - 1)..min(w - 1, x + 1)) if (a[b * w + c] == v) return true; return false }
    // Un punto in più attorno chiude le piccole interruzioni dei bordi; dopo il riempimento si toglie.
    val wide = BooleanArray(w * h) { around(it, ink, true) }
    val out = BooleanArray(w * h); val stack = IntArray(w * h); var n = 0
    fun reach(i: Int) { if (!wide[i] && !out[i]) { out[i] = true; stack[n++] = i } }
    for (y in 0 until h) reach(y * w + w - 1); for (x in 0 until w) reach((h - 1) * w + x)
    while (n > 0) { val i = stack[--n]; val x = i % w; if (x > 0) reach(i - 1); if (x < w - 1) reach(i + 1); if (i >= w) reach(i - w); if (i < w * (h - 1)) reach(i + w) }
    val full = BooleanArray(w * h) { !around(it, out, true) }
    val found = mutableListOf<Found>(); var inside = 0; var loose = 0; val seen = BooleanArray(w * h)
    for (first in full.indices) if (full[first] && !seen[first]) {
        val left = HashMap<Int, IntArray>(); var count = 0
        fun visit(i: Int) { if (full[i] && !seen[i]) { seen[i] = true; stack[n++] = i } }
        visit(first)
        while (n > 0) {
            val i = stack[--n]; val x = i % w; val y = i / w; count++
            left.getOrPut(y) { intArrayOf(x, x) }.let { it[0] = min(it[0], x); it[1] = max(it[1], x) }
            if (x > 0) visit(i - 1); if (x < w - 1) visit(i + 1); if (y > 0) visit(i - w); if (y < h - 1) visit(i + w)
        }
        val r = if (count < LEAST_MM * LEAST_MM * perMm * perMm * .8) null else smallest(left.flatMap { (y, e) -> listOf(e[0] to y, e[0] to y + 1, e[1] + 1 to y, e[1] + 1 to y + 1) })
        if (r != null && min(r.w, r.h) >= LEAST_MM * perMm && count >= .88 * r.w * r.h) { found += r; inside += count } else loose += count
    }
    return if (loose > .04 * inside || inside > .9 * w * h) emptyList() else found.sortedWith(compareBy({ it.y }, { it.x }))
}

/** Il rettangolo più piccolo, anche inclinato, che contiene i punti. */
private fun smallest(points: List<Pair<Int, Int>>): Found {
    val s = points.distinct().sortedWith(compareBy({ it.first }, { it.second }))
    fun half(l: List<Pair<Int, Int>>): List<Pair<Int, Int>> { val o = ArrayList<Pair<Int, Int>>(); for (p in l) { while (o.size > 1 && o[o.size - 2].let { a -> val b = o.last(); (b.first - a.first).toLong() * (p.second - a.second) - (b.second - a.second).toLong() * (p.first - a.first) } <= 0) o.removeAt(o.size - 1); o += p }; return o.dropLast(1) }
    val hull = half(s) + half(s.reversed()); var best: Found? = null
    for (i in hull.indices) {
        val a = hull[i]; val b = hull[(i + 1) % hull.size]; var t = Math.toDegrees(atan2((b.second - a.second).toDouble(), (b.first - a.first).toDouble()))
        while (t > 45) t -= 90; while (t <= -45) t += 90
        val c = cos(Math.toRadians(t)); val d = sin(Math.toRadians(t)); val u = hull.map { it.first * c + it.second * d }; val v = hull.map { -it.first * d + it.second * c }
        val fw = u.max() - u.min(); val fh = v.max() - v.min(); val mu = (u.max() + u.min()) / 2; val mv = (v.max() + v.min()) / 2
        if (best == null || fw * fh < best.w * best.h) best = Found(mu * c - mv * d, mu * d + mv * c, fw, fh, t)
    }
    return best!!
}

/** Una pagina per ogni oggetto trovato, raddrizzato. La pagina com'era se non se ne trovano. [always]: taglia anche senza un bordo riconoscibile. */
@Suppress("DEPRECATION")
fun cut(p: ScanPage, dir: File, always: Boolean = false): List<ScanPage> = try {
    val full = jpegInfo(p.jpeg) ?: throw IOException("JPEG")
    val small = BitmapFactory.decodeFile(p.jpeg.path, BitmapFactory.Options().apply { inSampleSize = max(1, Integer.highestOneBit(max(1, p.dpi / 75))) }) ?: throw IOException("JPEG")
    val w = small.width; val h = small.height; val px = IntArray(w * h); small.getPixels(px, 0, w, 0, 0, w, h); small.recycle()
    val grey = ByteArray(px.size) { i -> ((px[i] shr 16 and 255) * 77 + (px[i] shr 8 and 255) * 150 + (px[i] and 255) * 29 shr 8).toByte() }
    val k = full.w / w.toDouble(); val perMm = p.dpi / 25.4 / k
    val found = findObjects(grey, w, h, perMm).ifEmpty { if (always) listOfNotNull(findInk(grey, w, h, perMm)) else emptyList() }
    if (found.isEmpty()) listOf(p) else {
        val r = BitmapRegionDecoder.newInstance(p.jpeg.path, false)
        try { found.map { f ->
            val a = Math.toRadians(f.angle); val bw = (f.w * abs(cos(a)) + f.h * abs(sin(a))) * k / 2; val bh = (f.w * abs(sin(a)) + f.h * abs(cos(a))) * k / 2; val x = f.x * k; val y = f.y * k
            val box = Rect(max(0, (x - bw).toInt() - 2), max(0, (y - bh).toInt() - 2), min(full.w, (x + bw).toInt() + 3), min(full.h, (y + bh).toInt() + 3))
            val piece = r.decodeRegion(box, null) ?: throw IOException("JPEG"); val out = Bitmap.createBitmap((f.w * k).roundToInt(), (f.h * k).roundToInt(), Bitmap.Config.ARGB_8888)
            Canvas(out).run { drawColor(Color.WHITE); translate(out.width / 2f, out.height / 2f); rotate(-f.angle.toFloat()); drawBitmap(piece, (box.left - x).toFloat(), (box.top - y).toFloat(), Paint(Paint.FILTER_BITMAP_FLAG)) }
            piece.recycle(); ScanPage(out.toJpeg(dir), p.dpi, 0, listOf(p))
        } } finally { r.recycle() }
    }
} catch (e: IOException) { listOf(p) } catch (e: OutOfMemoryError) { listOf(p) }

internal fun Bitmap.toJpeg(dir: File, quality: Int = 92) = pageFile(dir).also { f -> val ok = f.outputStream().use { compress(Bitmap.CompressFormat.JPEG, quality, it) }; recycle(); if (!ok) throw IOException("JPEG") }

/** Larghezza e altezza in mm, come la persona vede la pagina. */
fun ScanPage.mm(): Pair<Double, Double> { val j = jpegInfo(jpeg) ?: return 0.0 to 0.0; val w = j.w * 25.4 / dpi; val h = j.h * 25.4 / dpi; return if (turns % 2 == 0) w to h else h to w }

private const val EDGE = 10.0; private const val GAP = 10.0

/** Più pagine piccole sulla stessa facciata, a grandezza reale, una sotto l'altra. Si rimpiccioliscono solo se non ci stanno. */
fun onOneSheet(pages: List<ScanPage>, paper: Paper, dir: File): ScanPage {
    val dpi = 300; val size = pages.map { it.mm() }; val room = paper.h - 2 * EDGE; val wide = paper.w - 2 * EDGE
    fun columns(n: Int) = pages.indices.chunked(ceil(pages.size / n.toDouble()).toInt())
    fun high(c: List<Int>, k: Double) = c.sumOf { size[it].second * k } + GAP * (c.size - 1)
    fun fits(n: Int, k: Double) = columns(n).let { l -> l.all { high(it, k) <= room } && l.sumOf { c -> c.maxOf { size[it].first * k } } + GAP * (l.size - 1) <= wide }
    var k = 1.0; var n: Int?
    while (true) { n = (1..3).firstOrNull { it <= pages.size && fits(it, k) }; if (n != null || k < .1) break; k *= .97 }
    val sheet = Bitmap.createBitmap((paper.w / 25.4 * dpi).roundToInt(), (paper.h / 25.4 * dpi).roundToInt(), Bitmap.Config.ARGB_8888); val c = Canvas(sheet); c.drawColor(Color.WHITE)
    val cols = columns(n ?: 1); var x = (paper.w - cols.sumOf { l -> l.maxOf { size[it].first * k } } - GAP * (cols.size - 1)) / 2
    for (l in cols) {
        val across = l.maxOf { size[it].first * k }; var y = (paper.h - high(l, k)) / 2
        for (i in l) {
            val p = pages[i]; val (w, h) = size[i]
            val b = BitmapFactory.decodeFile(p.jpeg.path, BitmapFactory.Options().apply { inSampleSize = max(1, Integer.highestOneBit(max(1, p.dpi / dpi))) }) ?: throw IOException("JPEG")
            val m = Matrix().apply { postTranslate(-b.width / 2f, -b.height / 2f); postRotate(90f * p.turns); val z = (w * k / 25.4 * dpi / (if (p.turns % 2 == 0) b.width else b.height)).toFloat(); postScale(z, z); postTranslate(((x + across / 2) / 25.4 * dpi).toFloat(), ((y + h * k / 2) / 25.4 * dpi).toFloat()) }
            c.drawBitmap(b, m, Paint(Paint.FILTER_BITMAP_FLAG)); b.recycle(); y += h * k + GAP
        }
        x += across + GAP
    }
    return ScanPage(sheet.toJpeg(dir), dpi, 0, pages)
}
