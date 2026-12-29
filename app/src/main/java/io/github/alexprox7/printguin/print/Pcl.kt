// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.print

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/** PCL 5: il linguaggio della maggior parte delle laser d'ufficio, vecchie e nuove. [pjl]: la stampante accetta anche i comandi PJL. */
data class Pcl(val pjl: Boolean)

/** Codici PCL delle carte. */
private val PCL_SIZE = mapOf("Executive" to 1, "Letter" to 2, "Legal" to 3, "Tabloid" to 6, "A6" to 24, "A5" to 25, "A4" to 26, "A3" to 27, "EnvMonarch" to 80, "EnvDL" to 90, "EnvC5" to 91, "B5" to 100)
private val INCH_PAPERS = setOf("Executive", "Letter", "Legal", "Tabloid", "EnvMonarch")

/** Il foglio logico parte a 6,35 mm dal bordo e l'area non stampabile in alto è 1/6 di pollice. A3 e Tabloid no: PCL non dice se la stampante li ha. */
fun pclCaps(pjl: Boolean) = Caps(ALL_PAPERS.filter { it.id in PCL_SIZE && it.id != "A3" && it.id != "Tabloid" }, Margins(6.35, 4.23, 6.35, 4.23), pcl = Pcl(pjl))

/** Compressione PackBits (metodo 2 di PCL). */
fun packBits(row: ByteArray): ByteArray {
    val out = ByteArrayOutputStream(row.size / 4 + 8); var i = 0
    while (i < row.size) {
        var n = 1
        while (i + n < row.size && n < 128 && row[i + n] == row[i]) n++
        if (n > 1) { out.write(1 - n); out.write(row[i].toInt()); i += n; continue }
        val from = i++
        while (i < row.size && i - from < 128 && !(i + 1 < row.size && row[i] == row[i + 1])) i++
        out.write(i - from - 1); out.write(row, from, i - from)
    }
    return out.toByteArray()
}

private const val ESC = "\u001b"
private const val UEL = "$ESC%-12345X"

class PclWriter(private val out: OutputStream, private val s: Settings, private val pcl: Pcl) {
    private fun put(t: String) = out.write(t.toByteArray(Charsets.ISO_8859_1))
    private var pending = 0

    fun start() {
        // Il nome segnaposto è lo stesso di brlaser: il collegamento lo usa per riconoscere la conferma.
        if (pcl.pjl) put("$UEL@PJL\r\n@PJL JOB NAME=\"1/$JOB_NAME\"\r\n@PJL ENTER LANGUAGE=PCL\r\n")
        put("${ESC}E$ESC&l${PCL_SIZE.getValue(s.paper.id)}A$ESC&l${if (s.twoSided) 1 else 0}S$ESC&l0O$ESC&l0E$ESC*t${DPI}R")
    }

    fun face(width: Int) { pending = 0; put("$ESC*p${if (s.paper.id in INCH_PAPERS) 0 else 4}x50Y$ESC*r0F$ESC*r${width}S$ESC*r1A$ESC*b2M") }

    /** 1 = nero. */
    fun row(bits: ByteArray) {
        if (bits.all { it.toInt() == 0 }) { pending++; return }
        if (pending > 0) { put("$ESC*b${pending}Y"); pending = 0 }
        packBits(bits).let { put("$ESC*b${it.size}W"); out.write(it) }
    }

    fun endFace() = put("$ESC*rB\u000c")
    fun end() { put("${ESC}E"); if (pcl.pjl) put("$UEL@PJL EOJ NAME=\"1/$JOB_NAME\"\r\n$UEL") }
}
