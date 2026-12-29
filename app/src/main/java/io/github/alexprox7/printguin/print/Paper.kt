// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.print

import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.str
import kotlin.math.abs
import kotlin.math.roundToInt

const val DPI = 600

data class Size(val w: Double, val h: Double)

/** [id] è il nome del formato per il driver (cupsPageSizeName). Misure in mm, sempre in verticale. */
data class Paper(val id: String, private val name: String, val w: Double, val h: Double) {
    val label get() = if (id.startsWith("Env")) str(R.string.envelope, name) else name
}

/** Bordi non stampabili in mm, guardando il foglio in verticale. */
data class Margins(val left: Double, val top: Double, val right: Double, val bottom: Double)

val PAPERS = listOf(
    Paper("A4", "A4", 210.0, 297.0),
    Paper("A5", "A5", 148.0, 210.0),
    Paper("A6", "A6", 105.0, 148.0),
    Paper("B5", "B5", 176.0, 250.0),              // ISO: lo dichiara la stampante via IPP (iso_b5_176x250mm)
    Paper("Letter", "Letter", 215.9, 279.4),
    Paper("Legal", "Legal", 215.9, 355.6),
    Paper("Executive", "Executive", 184.15, 266.7),
    Paper("EnvDL", "DL", 110.0, 220.0),
    Paper("EnvC5", "C5", 162.0, 229.0),
    Paper("EnvMonarch", "Monarch", 98.4, 190.5),
)

/** Le carte che l'app sa proporre, se la stampante le ha. */
val ALL_PAPERS = PAPERS + listOf(Paper("A3", "A3", 297.0, 420.0), Paper("Tabloid", "Tabloid", 279.4, 431.8), Paper("4x6", "10 × 15 cm", 101.6, 152.4), Paper("5x7", "13 × 18 cm", 127.0, 177.8))

/** Nomi delle misure comuni, per dire all'utente com'è fatto il documento anche se la stampante non lo supporta. */
private val KNOWN = ALL_PAPERS + listOf(
    Paper("A2", "A2", 420.0, 594.0),
    Paper("A1", "A1", 594.0, 841.0), Paper("A0", "A0", 841.0, 1189.0),
)

private const val PT = 25.4 / 72

/** Margini dichiarati da brlaser: 8 pt per lato, 16 in alto. Da confermare con la pagina di prova. */
val BROTHER_MARGINS = Margins(8 * PT, 16 * PT, 8 * PT, 8 * PT)

private fun matches(page: Size, p: Paper) =
    (abs(page.w - p.w) <= 2 && abs(page.h - p.h) <= 2) || (abs(page.w - p.h) <= 2 && abs(page.h - p.w) <= 2)

fun suggestPaper(page: Size, supported: List<Paper> = PAPERS): Paper? = supported.firstOrNull { matches(page, it) }

fun formatName(page: Size): String =
    KNOWN.firstOrNull { matches(page, it) }?.label ?: "${page.w.roundToInt()} × ${page.h.roundToInt()} mm"

/** Punti stampabili, calcolati come CUPS: misure in punti tipografici interi meno i margini. */
fun rasterSize(p: Paper, m: Margins): Pair<Int, Int> {
    fun px(mm: Double, margins: Double) = ((mm / PT).roundToInt() - (margins / PT).roundToInt()) * DPI / 72
    return px(p.w, m.left + m.right) to px(p.h, m.top + m.bottom)
}
