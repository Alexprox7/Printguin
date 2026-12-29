// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.scan

import android.media.ExifInterface
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.Locale
import java.util.UUID

enum class Quality(val dpi: Int, val grey: Boolean) { FAST(150, true), GREY(300, true), COLOUR(300, false), PHOTO(600, false) }

/** Da dove prende i fogli. AUTO: decide lo scanner, dall'alimentatore se c'è carta. */
enum class Source { AUTO, GLASS, FEEDER, FEEDER_BOTH }

enum class ScanProblem { NETWORK, BUSY, EMPTY, REFUSED }
class ScanException(val problem: ScanProblem, message: String? = null) : IOException(message)

/** Una pagina acquisita, in JPEG. [turns]: quarti di giro orari scelti dalla persona. [before]: le pagine da cui viene, se è un ritaglio o un'unione. */
data class ScanPage(val jpeg: File, val dpi: Int, val turns: Int = 0, val before: List<ScanPage> = emptyList())

interface Scanner {
    /** L'indirizzo: uno scanner per apparecchio. */
    val id: String
    val name: String
    val sources: List<Source>
    /** Blocca finché non ha finito, o lancia [ScanException]. Dopo che [cancelled] diventa vero non consegna altre pagine. */
    fun scan(q: Quality, from: Source, dir: File, cancelled: () -> Boolean, onPage: (ScanPage) -> Unit)
}

fun pageFile(dir: File) = File(dir, "${UUID.randomUUID()}.jpg")

class Jpeg(val w: Int, val h: Int, val colours: Int, val heightAt: Long)

/** Misure scritte nel JPEG, o null se non è un JPEG. */
fun jpegInfo(f: File): Jpeg? = runCatching { RandomAccessFile(f, "r").use { r ->
    if (r.readUnsignedShort() != 0xFFD8) return null
    while (true) {
        var m = r.readUnsignedShort(); while (m == 0xFFFF) m = 0xFF00 or r.readUnsignedByte()
        if (m < 0xFF00) return null
        val at = r.filePointer; val n = r.readUnsignedShort()
        if (m in 0xFFC0..0xFFC3) { r.readByte(); val h = r.readUnsignedShort(); val w = r.readUnsignedShort(); return Jpeg(w, h, r.readUnsignedByte(), at + 3) }
        r.seek(at + n)
    }
    @Suppress("UNREACHABLE_CODE") null
} }.getOrNull()

/** Copia della pagina per la galleria: stessi punti, con rotazione e misura reale scritte accanto. */
fun scanToImage(p: ScanPage, out: File) {
    p.jpeg.copyTo(out, true)
    ExifInterface(out.path).run {
        setAttribute(ExifInterface.TAG_ORIENTATION, "${listOf(1, 6, 3, 8)[p.turns.mod(4)]}")
        setAttribute(ExifInterface.TAG_X_RESOLUTION, "${p.dpi}/1"); setAttribute(ExifInterface.TAG_Y_RESOLUTION, "${p.dpi}/1"); setAttribute(ExifInterface.TAG_RESOLUTION_UNIT, "2")
        saveAttributes()
    }
}

/** Un PDF con i JPEG così come sono arrivati: nessuna perdita e file piccoli. */
fun scansToPdf(pages: List<ScanPage>, out: File) = out.outputStream().buffered(1 shl 16).use { raw ->
    var at = 0L; val marks = mutableListOf<Long>()
    val o = object : OutputStream() {
        override fun write(b: Int) { raw.write(b); at++ }
        override fun write(b: ByteArray, off: Int, len: Int) { raw.write(b, off, len); at += len }
    }
    fun put(t: String) = o.write(t.toByteArray(Charsets.ISO_8859_1))
    fun obj(body: () -> Unit) { marks += at; put("${marks.size} 0 obj\n"); body(); put("\nendobj\n") }
    put("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n")
    obj { put("<</Type/Catalog/Pages 2 0 R>>") }
    obj { put("<</Type/Pages/Count ${pages.size}/Kids[${pages.indices.joinToString(" ") { "${3 + it * 3} 0 R" }}]>>") }
    for ((i, p) in pages.withIndex()) {
        val j = jpegInfo(p.jpeg) ?: throw IOException("JPEG non valido"); val n = 3 + i * 3
        fun pt(px: Int) = "%.2f".format(Locale.ROOT, px * 72.0 / p.dpi)
        val draw = "q ${pt(j.w)} 0 0 ${pt(j.h)} 0 0 cm /I Do Q"
        obj { put("<</Type/Page/Parent 2 0 R/MediaBox[0 0 ${pt(j.w)} ${pt(j.h)}]/Rotate ${p.turns.mod(4) * 90}/Resources<</XObject<</I ${n + 2} 0 R>>>>/Contents ${n + 1} 0 R>>") }
        obj { put("<</Length ${draw.length}>>stream\n$draw\nendstream") }
        obj {
            put("<</Type/XObject/Subtype/Image/Width ${j.w}/Height ${j.h}/BitsPerComponent 8/ColorSpace/${if (j.colours == 1) "DeviceGray" else "DeviceRGB"}/Filter/DCTDecode/Length ${p.jpeg.length()}>>stream\n")
            p.jpeg.inputStream().use { it.copyTo(o, 1 shl 16) }; put("\nendstream")
        }
    }
    val table = at
    put("xref\n0 ${marks.size + 1}\n0000000000 65535 f \n"); for (m in marks) put("%010d 00000 n \n".format(Locale.ROOT, m))
    put("trailer<</Size ${marks.size + 1}/Root 1 0 R>>\nstartxref\n$table\n%%EOF\n")
}
