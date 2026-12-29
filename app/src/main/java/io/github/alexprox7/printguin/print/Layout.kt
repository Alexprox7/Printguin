// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.print

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

sealed interface Fit {
    data object Page : Fit
    data object Actual : Fit
    data class Percent(val value: Int) : Fit
    data object Tiles : Fit
}

data class Settings(
    val paper: Paper = PAPERS.first(),
    val fit: Fit = Fit.Actual,
    /** null = segue la pagina. */
    val landscape: Boolean? = null,
    val copies: Int = 1,
    val duplex: Boolean = false,
    /** 100 = invariato. Il bianco resta sempre bianco. */
    val contrast: Int = 100,
    val saveToner: Boolean = false,
    /** Pagine da stampare, da 0. */
    val pages: List<Int> = emptyList(),
    /** Quarti di giro in senso orario per pagina. */
    val turns: Map<Int, Int> = emptyMap(),
    /** Vale solo se la stampante è a colori. */
    val colour: Boolean = true,
    val caps: Caps = Caps(),
    val perSheet: PerSheet = PerSheet.ONE,
) {
    /** Un manifesto diviso su più fogli non può avere un retro. */
    val twoSided get() = (duplex || perSheet == PerSheet.BOOKLET) && caps.duplex && fit != Fit.Tiles
    val inColour get() = colour && caps.colour
    val eco get() = saveToner && caps.draft
}

data class Tile(val row: Int, val col: Int, val rows: Int, val cols: Int)

/**
 * Una facciata. [x], [y]: angolo alto a sinistra del contenuto in mm, sul foglio visto dritto
 * (orizzontale se [landscape]).
 */
data class Sheet(
    val page: Int, val content: Size, val turns: Int, val landscape: Boolean, val back: Boolean,
    val scale: Double, val x: Double, val y: Double, val tile: Tile? = null,
) {
    /** La stampante gira il foglio sul lato corto: per leggerlo come un libro il retro verticale va capovolto. */
    val upsideDown get() = back && !landscape
}

const val OVERLAP_MM = 5.0
private const val EPS = 1e-6

private fun turned(s: Size, turns: Int) = if (turns % 2 == 0) s else Size(s.h, s.w)

fun viewSize(p: Paper, landscape: Boolean) = if (landscape) Size(p.h, p.w) else Size(p.w, p.h)

/** Margini visti da chi legge il foglio dritto. */
fun viewMargins(m: Margins, landscape: Boolean, back: Boolean): Margins = when {
    landscape -> Margins(m.top, m.right, m.bottom, m.left)
    back -> Margins(m.right, m.bottom, m.left, m.top)
    else -> m
}

private fun printable(p: Paper, m: Margins, landscape: Boolean): Size {
    val v = viewSize(p, landscape); val g = viewMargins(m, landscape, false)
    return Size(v.w - g.left - g.right, v.h - g.top - g.bottom)
}

private fun tiles(content: Double, area: Double) =
    if (content <= area + EPS) 1 else max(1, ceil((content - OVERLAP_MM) / (area - OVERLAP_MM) - EPS).toInt())

/** Pagine del documento (mm) → facciate, nell'ordine di stampa. */
fun layout(pages: List<Size>, s: Settings, m: Margins = s.caps.margins): List<Sheet> {
    val out = mutableListOf<Sheet>()
    for (n in s.pages) {
        val turns = (s.turns[n] ?: 0).mod(4)
        val c = turned(pages[n], turns)
        if (s.fit == Fit.Tiles) out += poster(n, c, turns, s, m)
        else {
            val land = s.landscape ?: (c.w > c.h)
            val back = s.twoSided && out.size % 2 == 1
            val v = viewSize(s.paper, land); val g = viewMargins(m, land, back); val a = printable(s.paper, m, land)
            val scale = when (val f = s.fit) {
                Fit.Page -> min(a.w / c.w, a.h / c.h)
                is Fit.Percent -> f.value / 100.0
                else -> 1.0
            }
            // "Adatta" si centra nell'area stampabile; le misure esatte sul foglio, così un A4 su A4 non si sposta.
            out += if (s.fit == Fit.Page) Sheet(n, c, turns, land, back, scale, g.left + (a.w - c.w * scale) / 2, g.top + (a.h - c.h * scale) / 2)
            else Sheet(n, c, turns, land, back, scale, (v.w - c.w * scale) / 2, (v.h - c.h * scale) / 2)
        }
    }
    return out
}

private fun poster(n: Int, c: Size, turns: Int, s: Settings, m: Margins): List<Sheet> {
    fun grid(land: Boolean) = printable(s.paper, m, land).let { tiles(c.w, it.w) to tiles(c.h, it.h) }
    val land = s.landscape ?: run {
        val (v, h) = grid(false) to grid(true)
        val a = v.first * v.second; val b = h.first * h.second
        if (a == b) c.w > c.h else b < a
    }
    val (cols, rows) = grid(land)
    val a = printable(s.paper, m, land); val g = viewMargins(m, land, false)
    val slackX = cols * (a.w - OVERLAP_MM) + OVERLAP_MM - c.w
    val slackY = rows * (a.h - OVERLAP_MM) + OVERLAP_MM - c.h
    return (0 until rows).flatMap { r ->
        (0 until cols).map { k ->
            Sheet(n, c, turns, land, false, 1.0, g.left + slackX / 2 - k * (a.w - OVERLAP_MM), g.top + slackY / 2 - r * (a.h - OVERLAP_MM),
                Tile(r, k, rows, cols).takeIf { rows * cols > 1 })
        }
    }
}

/** Il contenuto esce dal foglio (per avvisare prima di stampare a dimensioni effettive). */
fun Sheet.overflows(p: Paper): Boolean = viewSize(p, landscape).let { content.w * scale > it.w + 1 || content.h * scale > it.h + 1 }

/** Fogli di carta: una facciata, oppure fronte e retro. */
fun units(sheets: List<Sheet>, s: Settings): List<List<Sheet>> = sheets.chunked(if (s.twoSided) 2 else 1)

/** Trasformazione affine: x' = a·x + c·y + e, y' = b·x + d·y + f. */
data class Affine(val a: Double, val b: Double, val c: Double, val d: Double, val e: Double, val f: Double) {
    fun then(o: Affine) = Affine(
        o.a * a + o.c * b, o.b * a + o.d * b, o.a * c + o.c * d, o.b * c + o.d * d,
        o.a * e + o.c * f + o.e, o.b * e + o.d * f + o.f,
    )
    fun map(x: Double, y: Double) = a * x + c * y + e to b * x + d * y + f

    companion object {
        fun scale(k: Double) = Affine(k, 0.0, 0.0, k, 0.0, 0.0)
        fun move(x: Double, y: Double) = Affine(1.0, 0.0, 0.0, 1.0, x, y)
        /** Quarto di giro orario di un'area alta [h]. */
        fun quarter(h: Double) = Affine(0.0, 1.0, -1.0, 0.0, h, 0.0)
    }
}

/** Dai punti tipografici della pagina originale ai mm sul foglio visto dritto. */
fun toView(s: Sheet): Affine = Affine.scale(25.4 / 72).then(contentToView(s, 0))

/** Mm della pagina, girata di [from] quarti, → mm sul foglio. */
fun contentToView(s: Sheet, from: Int): Affine {
    var size = if ((s.turns - from) % 2 == 0) s.content else Size(s.content.h, s.content.w)
    var m = Affine.scale(1.0)
    repeat((s.turns - from).mod(4)) { m = m.then(Affine.quarter(size.h)); size = Size(size.h, size.w) }
    return m.then(Affine.scale(s.scale)).then(Affine.move(s.x, s.y))
}

/** Dal foglio visto dritto (mm) ai punti della stampante, che riceve sempre fogli verticali. */
fun viewToRaster(s: Sheet, p: Paper, m: Margins, dpi: Int = DPI, back: Back = Back.ROTATED): Affine {
    var t = Affine.scale(1.0)
    if (s.landscape) t = t.then(Affine.quarter(p.w))
    // Si capovolge il foglio intero, prima di togliere i margini: alto e basso sono diversi.
    val half = Affine(-1.0, 0.0, 0.0, -1.0, p.w, p.h)
    if (s.back) {
        // Un foglio orizzontale si sfoglia dal lato corto: mezzo giro in più.
        if (s.landscape) t = t.then(half)
        if (back == Back.ROTATED) t = t.then(half) else if (back == Back.FLIPPED) t = t.then(Affine(1.0, 0.0, 0.0, -1.0, 0.0, p.h))
    }
    return t.then(Affine.move(-m.left, -m.top)).then(Affine.scale(dpi / 25.4))
}
