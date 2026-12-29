// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.print

import java.io.OutputStream
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Ciò che apre il file, prima delle pagine. [faces]: quante facciate seguono. */
fun fileStart(urf: Boolean, faces: Int): ByteArray =
    if (urf) ByteBuffer.allocate(12).put("UNIRAST\u0000".toByteArray()).putInt(faces).array() else "RaS2".toByteArray()

fun pixels(p: Paper, dpi: Int) = (p.w / 25.4 * dpi).roundToInt() to (p.h / 25.4 * dpi).roundToInt()

/** Intestazione di una facciata. */
fun faceHeader(s: Settings, f: Stream, colour: Boolean, back: Boolean): ByteArray {
    val (w, h) = pixels(s.paper, f.dpi); val depth = if (colour) 3 else 1; val quality = if (s.eco) 3 else 4
    if (f.urf) return ByteBuffer.allocate(32).apply {
        put((8 * depth).toByte()); put(if (colour) 1 else 0); put(if (s.twoSided) 3 else 1); put(quality.toByte())
        putInt(12, w); putInt(16, h); putInt(20, f.dpi)
    }.array()
    val b = ByteBuffer.allocate(1796)
    fun text(at: Int, t: String) { b.position(at); b.put(t.toByteArray()) }
    text(0, "PwgRaster"); text(1732, f.media[s.paper.id].orEmpty().take(63))
    fun pt(mm: Double) = (mm / 25.4 * 72).roundToInt()
    val turned = if (back) f.back else Back.NORMAL
    for ((at, v) in listOf(
        272 to (if (s.twoSided) 1 else 0), 276 to f.dpi, 280 to f.dpi, 340 to 1, 352 to pt(s.paper.w), 356 to pt(s.paper.h), 372 to w, 376 to h,
        384 to 8, 388 to 8 * depth, 392 to w * depth, 400 to (if (colour) 19 else 18), 420 to depth,
        456 to (if (turned == Back.ROTATED) -1 else 1), 460 to (if (turned == Back.NORMAL) 1 else -1), 472 to w, 476 to h, 484 to quality,
    )) b.putInt(at, v)
    return b.array()
}

/** Compressione comune a PWG Raster e URF: righe uguali contate, poi pixel ripetuti o alla lettera. */
class LineEncoder(private val out: OutputStream, private val depth: Int) {
    private var last: ByteArray? = null
    private var times = 0

    fun line(row: ByteArray) {
        if (times < 256 && last?.contentEquals(row) == true) { times++; return }
        flush(); last = row.copyOf(); times = 1
    }

    fun flush() {
        val r = last ?: return
        val n = r.size / depth
        fun same(a: Int, b: Int): Boolean { for (k in 0 until depth) if (r[a * depth + k] != r[b * depth + k]) return false; return true }
        out.write(times - 1)
        var i = 0
        while (i < n) {
            var j = i + 1
            while (j < n && j - i < 128 && same(j, i)) j++
            if (j - i > 1 || j == n) { out.write(j - i - 1); out.write(r, i * depth, depth); i = j; continue }
            while (j < n && j - i < 128 && !(j + 1 < n && same(j, j + 1))) j++
            if (j - i == 1) { out.write(0); out.write(r, i * depth, depth) } else { out.write(257 - (j - i)); out.write(r, i * depth, (j - i) * depth) }
            i = j
        }
        last = null
    }
}
