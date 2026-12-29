// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.doc

/** Uno spazio dove il modulo vuole che si scriva, in mm. [check]: quadratino da barrare. */
data class Zone(val x: Double, val y: Double, val w: Double, val h: Double, val check: Boolean)

private const val DARK = 150

/** Cerca righe da riempire (continue o a puntini, caselle di tabella) e quadratini in una pagina in grigi, anche scansionata. */
fun findZones(grey: ByteArray, w: Int, h: Int, perMm: Double): List<Zone> {
    fun dark(x: Int, y: Int) = (grey[y * w + x].toInt() and 255) < DARK
    fun px(mm: Double) = (mm * perMm).toInt().coerceAtLeast(1)
    val checks = mutableListOf<Zone>(); val lines = mutableListOf<IntArray>()                     // x0, x1, y, altezza libera
    val gap = px(1.4); val long = px(15.0); val small = px(2.4)..px(7.0); val room = px(4.0); val near = px(.7)

    fun solid(x0: Int, x1: Int, y: Int, part: Double) = y in 0 until h && (x0..x1).count { dark(it, y) } >= part * (x1 - x0 + 1)
    fun wall(x: Int, y0: Int, y1: Int) = (y0..y1).count { y -> dark(x, y) || x > 0 && dark(x - 1, y) || x < w - 1 && dark(x + 1, y) } >= .85 * (y1 - y0 + 1)

    fun box(x0: Int, x1: Int, y: Int) {
        val side = x1 - x0; val slack = maxOf(2, side / 7)
        val bottom = (y + side - slack..y + side + slack).lastOrNull { solid(x0 + 1, x1 - 1, it, .85) } ?: return
        if (!wall(x0, y, bottom) || !wall(x1, y, bottom)) return
        val m = maxOf(2, side / 6); var ink = 0; var all = 0
        for (yy in y + m..bottom - m) for (xx in x0 + m..x1 - m) { all++; if (dark(xx, yy)) ink++ }
        if (all == 0 || ink > all * .05) return
        val z = Zone(x0 / perMm, y / perMm, side / perMm, (bottom - y) / perMm, true)
        if (checks.none { kotlin.math.abs(it.x - z.x) < 1.2 && kotlin.math.abs(it.y - z.y) < 1.2 }) checks += z
    }

    fun add(a: Int, b: Int, y: Int) {
        var free = room; while (free < px(8.0) && y - near - free - 1 >= 0 && !(a..b).any { dark(it, y - near - free - 1) }) free++
        // La stessa riga, spessa o un po' storta, si ripete nelle righe di punti vicine.
        val same = lines.lastOrNull { y - it[2] <= px(1.5) && a <= it[1] + 2 && b >= it[0] - 2 }
        if (same != null) { same[0] = minOf(same[0], a); same[1] = maxOf(same[1], b) } else lines += intArrayOf(a, b, y, free)
    }

    /** Sopra la riga: ogni parte abbastanza lunga rimasta bianca (due caselle vicine hanno la stessa riga sotto). */
    fun line(x0: Int, x1: Int, y: Int) {
        val top = y - near - room; if (top < 0) return
        // La cima di una riga di testo prosegue verso il basso, una riga da riempire no.
        val under = px(.9)..px(1.3)
        if ((x0..x1).count { x -> under.any { y + it < h && dark(x, y + it) } } > .08 * (x1 - x0 + 1)) return
        var from = x0
        for (x in x0..x1 + 1) if (x > x1 || (top..y - near).any { dark(x, it) }) { if (x - 1 - from >= long) add(from, x - 1, y); from = x + 1 }
    }

    for (y in 0 until h) {
        var x = 0; var start = -1; var last = -1; var count = 0
        fun close() { if (start >= 0 && last - start >= long && count >= .12 * (last - start)) line(start, last, y); start = -1; count = 0 }
        while (x < w) {
            if (!dark(x, y)) { if (start >= 0 && x - last > gap) close(); x++; continue }
            var e = x; while (e + 1 < w && dark(e + 1, y)) e++
            if (e - x in small) box(x, e, y)
            if (start < 0) start = x
            count += e - x + 1; last = e; x = e + 1
        }
        close()
    }
    return checks + lines.map { (a, b, y, free) -> Zone(a / perMm, (y - near - free) / perMm, (b - a) / perMm, (free + near) / perMm, false) }
}
