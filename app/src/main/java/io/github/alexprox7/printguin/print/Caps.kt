// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.print

/** Come la stampante vuole il retro nel fronte/retro sul lato lungo (PWG 5102.4, sheet-back). */
enum class Back { NORMAL, FLIPPED, ROTATED }

/** Pagine nel formato standard: PWG Raster (IPP Everywhere, Mopria) o URF (AirPrint). [media]: nome IPP di ogni carta. */
data class Stream(val urf: Boolean, val dpi: Int, val back: Back, val grey: Boolean, val media: Map<String, String>)

/** Ciò che una stampante sa fare. Senza [stream] né [pcl] si usa il driver Brother incluso. */
data class Caps(
    val papers: List<Paper> = PAPERS, val margins: Margins = BROTHER_MARGINS, val colour: Boolean = false,
    val duplex: Boolean = true, val draft: Boolean = true, val stream: Stream? = null, val pcl: Pcl? = null,
) {
    val defaultPaper get() = papers.firstOrNull { it.id == "A4" } ?: papers.first()
}

/** Le stesse scelte su un'altra stampante; se le manca la carta, se ne prende una che ha. */
fun Settings.on(c: Caps, page: Size): Settings =
    if (paper in c.papers) copy(caps = c) else copy(caps = c, paper = suggestPaper(page, c.papers) ?: c.defaultPaper, fit = if (fit == Fit.Tiles) fit else Fit.Page)
