// SPDX-License-Identifier: AGPL-3.0-or-later
// Protocollo ricostruito dagli autori di brother-escl (Grzesiek Kolodziejczyk, MIT), riscritto in Kotlin e provato su MFC-L2700DW.
package io.github.alexprox7.printguin.scan

import android.graphics.*
import io.github.alexprox7.printguin.net.Dial
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.Socket
import java.nio.file.Files
import java.nio.file.StandardCopyOption

const val BROTHER_PORT = 54921
private const val MAX_PAGE = 128L shl 20
private const val MAX_FEED = 500

private fun DataInputStream.le16() = readUnsignedByte() or (readUnsignedByte() shl 8)
private fun DataInputStream.hello(): String { val b = StringBuilder(); while (b.length < 100) { val c = read(); if (c < 0 || c == 10) break; b.append(c.toChar()) }; return b.toString().trim() }

/** Le multifunzione Brother di prima dello standard eSCL. */
class BrotherScanner(override val id: String, override val name: String, private val dial: Dial) : Scanner {
    override val sources = listOf(Source.AUTO)

    /** Dopo molte connessioni ravvicinate rifiuta la porta per qualche secondo. */
    private fun open(): Socket { repeat(3) { try { return dial(id, BROTHER_PORT) } catch (e: IOException) { Thread.sleep(2000) } }; throw ScanException(ScanProblem.NETWORK) }

    private fun command(op: String, vararg fields: String) = byteArrayOf(27) + (listOf(op, *fields).joinToString("") { it + "\n" }).toByteArray() + 0x80.toByte()

    override fun scan(q: Quality, from: Source, dir: File, cancelled: () -> Boolean, onPage: (ScanPage) -> Unit) = try { open().use { s ->
        s.soTimeout = 90_000
        val d = DataInputStream(s.getInputStream().buffered(1 shl 16)); val o = s.getOutputStream()
        if (!d.hello().startsWith("+OK")) throw ScanException(ScanProblem.BUSY)
        o.write(command("I", "R=${q.dpi},${q.dpi}", "M=CGRAY"))
        d.readUnsignedByte().let { if (it != 0) throw ScanException(ScanProblem.REFUSED, "stato $it") }
        // Risoluzione x e y, sorgente (1 alimentatore, 2 vetro), larghezza in mm e punti, altezza in mm e punti.
        val f = String(ByteArray(d.le16()).also(d::readFully)).split(',').mapNotNull { it.trim('\u0000', ' ').toIntOrNull() }
        if (f.size < 7 || f[0] <= 0 || f[1] <= 0 || f[4] < 16) throw ScanException(ScanProblem.REFUSED, "misure")
        // Solo le colonne multiple di 16 sono immagine. Dall'alimentatore la lunghezza non si sa prima: 0 = fino alla fine del foglio.
        o.write(command("X", "R=${f[0]},${f[1]}", "M=CGRAY", "C=JPEG", "J=MID", "B=50", "N=50", "A=0,0,${f[4] / 16 * 16},${if (f[2] == 1) 0 else f[6]}", "S=NORMAL_SCAN", "P=0", "G=0", "L=128"))
        pages(d, f[0], q.grey, dir, cancelled, onPage)
    } } catch (e: IOException) { throw if (e is ScanException) e else ScanException(ScanProblem.NETWORK, e.message) }

    /** Anche se annullata si legge fino in fondo: chiudere a metà lascia lo scanner bloccato. */
    private fun pages(d: DataInputStream, dpi: Int, grey: Boolean, dir: File, cancelled: () -> Boolean, onPage: (ScanPage) -> Unit) {
        var count = 0
        while (true) {
            val file = pageFile(dir); var lines = 0; var end = false
            file.outputStream().buffered(1 shl 16).use { out ->
                var total = 0L
                while (true) when (val type = d.readUnsignedByte()) {
                    0x80 -> { end = true; break }
                    0x82 -> { d.skipFully(9); break }
                    in 0x81..0xFF -> { file.delete(); throw ScanException(if (type == 0xC2 || type == 0xC3) ScanProblem.EMPTY else ScanProblem.REFUSED, "stato $type") }
                    else -> {
                        d.skipFully(5); lines = d.le16() or (d.le16() shl 16)
                        val b = ByteArray(d.le16()).also(d::readFully); total += b.size
                        if (total > MAX_PAGE) throw ScanException(ScanProblem.REFUSED, "pagina troppo grande")
                        out.write(b)
                    }
                }
            }
            if (file.length() == 0L || cancelled()) file.delete()
            else {
                // Dall'alimentatore il JPEG dichiara un'altezza finta: quella vera sono le righe arrivate.
                val j = jpegInfo(file) ?: throw ScanException(ScanProblem.REFUSED, "immagine non valida")
                if (lines in 1..0xFFFE && lines != j.h) RandomAccessFile(file, "rw").use { it.seek(j.heightAt); it.writeShort(lines) }
                if (grey) toGrey(file)
                onPage(ScanPage(file, dpi)); if (++count > MAX_FEED) throw ScanException(ScanProblem.REFUSED, "troppe pagine")
            }
            if (end) return
        }
    }

    companion object {
        fun answers(host: String, dial: Dial) = runCatching { dial(host, BROTHER_PORT).use { it.soTimeout = 5000; DataInputStream(it.getInputStream()).hello().startsWith("+OK") } }.getOrDefault(false)
    }
}

private fun DataInputStream.skipFully(n: Int) = readFully(ByteArray(n))

/** Lo scanner manda sempre colori: per i documenti si tolgono qui. Se manca memoria la pagina resta a colori, non si perde. */
private fun toGrey(f: File) {
    try {
        val a = BitmapFactory.decodeFile(f.path) ?: return
        val b = Bitmap.createBitmap(a.width, a.height, Bitmap.Config.ARGB_8888)
        Canvas(b).drawBitmap(a, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }); a.recycle()
        val t = File(f.path + ".tmp"); val ok = t.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }; b.recycle()
        if (ok) Files.move(t.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING) else t.delete()
    } catch (e: OutOfMemoryError) {}
}
