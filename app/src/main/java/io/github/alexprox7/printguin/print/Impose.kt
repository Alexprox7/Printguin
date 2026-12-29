// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.print

import android.graphics.Bitmap
import android.graphics.Canvas
import io.github.alexprox7.printguin.doc.PageSource
import io.github.alexprox7.printguin.doc.Placed
import kotlin.math.min

/** Pagine per facciata. BOOKLET: due, nell'ordine giusto per piegare i fogli a metà e pinzarli. */
enum class PerSheet { ONE, TWO, FOUR, BOOKLET }

/** Il documento già composto: ogni sua pagina è una facciata intera. [pages]: le pagine originali di ogni facciata, null = bianco. */
class Imposed(val source: PageSource, val settings: Settings, val placed: List<Placed>, val pages: List<List<Int?>>?) {
    /** Prima pagina originale della facciata [i]. */
    fun first(i: Int) = if (pages == null) i else pages.getOrNull(i)?.filterNotNull()?.minOrNull() ?: 0
}

/** Pagine di ogni facciata. Un opuscolo parte dall'esterno: ultima e prima, poi seconda e penultima. */
fun faces(pages: List<Int>, p: PerSheet): List<List<Int?>> = when (p) {
    PerSheet.ONE -> pages.map { listOf(it) }
    PerSheet.TWO -> pages.chunked(2)
    PerSheet.FOUR -> pages.chunked(4)
    PerSheet.BOOKLET -> {
        val n = (pages.size + 3) / 4 * 4; fun at(i: Int) = pages.getOrNull(i)
        (0 until n / 2).map { f -> if (f % 2 == 0) listOf(at(n - 1 - f), at(f)) else listOf(at(f), at(n - 1 - f)) }
    }
}

private const val GAP = 4.0

fun impose(src: PageSource, s: Settings, placed: List<Placed>): Imposed {
    if (s.perSheet == PerSheet.ONE || s.fit == Fit.Tiles || s.pages.isEmpty()) return Imposed(src, s, placed, null)
    fun size(n: Int) = src.sizes[n].let { if ((s.turns[n] ?: 0) % 2 == 0) it else Size(it.h, it.w) }
    val wide = s.pages.count { size(it).let { c -> c.w > c.h } } * 2 > s.pages.size
    val book = s.perSheet == PerSheet.BOOKLET
    val land = if (s.perSheet == PerSheet.FOUR) wide else book || !wide
    val (cols, rows) = if (s.perSheet == PerSheet.FOUR) 2 to 2 else if (land) 2 to 1 else 1 to 2
    val v = viewSize(s.paper, land); val edge = s.caps.margins.run { maxOf(maxOf(left, right), maxOf(top, bottom)) }
    val gap = if (book) 2 * edge else GAP                               // nell'opuscolo ogni pagina sta al centro della sua metà
    val cw = (v.w - 2 * edge - (cols - 1) * gap) / cols; val ch = (v.h - 2 * edge - (rows - 1) * gap) / rows
    val faces = faces(s.pages, s.perSheet)
    val cells = faces.map { f -> f.mapIndexedNotNull { i, n -> n?.let {
        val c = size(n); val k = min(cw / c.w, ch / c.h)
        Sheet(n, c, (s.turns[n] ?: 0).mod(4), land, false, k, edge + i % cols * (cw + gap) + (cw - c.w * k) / 2, edge + i / cols * (ch + gap) + (ch - c.h * k) / 2)
    } } }
    val composed = object : PageSource by src {
        override val sizes = List(faces.size) { v }
        override fun draw(page: Int, bitmap: Bitmap, m: Affine) {
            val mm = Affine.scale(72 / 25.4).then(m)
            for (c in cells[page]) { src.draw(c.page, bitmap, toView(c).then(mm)); drawPlaced(Canvas(bitmap), c, placed, mm) }
        }
    }
    return Imposed(composed, s.copy(perSheet = PerSheet.ONE, duplex = s.twoSided, fit = Fit.Actual, landscape = land, pages = faces.indices.toList(), turns = emptyMap()), emptyList(), faces)
}
