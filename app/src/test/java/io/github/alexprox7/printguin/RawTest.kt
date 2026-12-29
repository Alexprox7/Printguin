// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin

import io.github.alexprox7.printguin.doc.*
import io.github.alexprox7.printguin.net.*
import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.usb.parseDeviceId
import io.github.alexprox7.printguin.usb.printerName
import io.github.alexprox7.printguin.usb.rawCaps
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Legge il PCL come farebbe una stampante: facciate di righe di bit, più i comandi incontrati. */
private class PclReader(d: ByteArray) {
    val commands = mutableListOf<String>(); val faces = mutableListOf<MutableList<ByteArray>>()
    init {
        var i = 0; var width = 0
        while (i < d.size) {
            if (d[i].toInt() == 12) { commands += "FF"; i++; continue }
            if (d[i].toInt() != 27) { i++; continue }                            // testo PJL
            if (d[i + 1].toInt().toChar() == 'E') { commands += "E"; i += 2; continue }
            var e = i + 2; while (d[e].toInt().toChar() !in '@'..'Z') e++
            val c = String(d, i + 1, e - i, Charsets.ISO_8859_1); i = e + 1; val n = Regex("-?\\d+").find(c)?.value?.toInt() ?: 0
            when {
                c == "*r1A" -> faces += mutableListOf<ByteArray>()
                c.startsWith("*r") && c.endsWith("S") -> width = n
                c.startsWith("*b") && c.endsWith("Y") -> repeat(n) { faces.last() += ByteArray((width + 7) / 8) }
                c.startsWith("*b") && c.endsWith("W") -> {
                    val row = ByteArrayOutputStream(); val end = i + n
                    while (i < end) { val k = d[i++].toInt(); if (k >= 0) { row.write(d, i, k + 1); i += k + 1 } else { repeat(1 - k) { row.write(d[i].toInt()) }; i++ } }
                    assertEquals((width + 7) / 8, row.size()); faces.last() += row.toByteArray()
                }
                else -> commands += c
            }
        }
    }
    /** Riquadro nero in mm dal bordo del foglio A4. */
    fun box(f: Int): List<Double> {
        var l = Int.MAX_VALUE; var r = -1; var t = -1; var b = -1
        faces[f].forEachIndexed { y, row -> for (x in 0 until row.size * 8) if (row[x / 8].toInt() shr (7 - x % 8) and 1 == 1) { l = minOf(l, x); r = maxOf(r, x); if (t < 0) t = y; b = y } }
        val k = 25.4 / 600; return listOf(6.35 + l * k, 4.23 + t * k, 6.35 + (r + 1) * k, 4.23 + (b + 1) * k)
    }
}

@RunWith(RobolectricTestRunner::class)
class RawTest {
    private fun near(e: List<Double>, g: List<Double>) = assertTrue("atteso $e, trovato $g", e.zip(g).all { (a, b) -> kotlin.math.abs(a - b) < .5 })

    @Test fun pclPutsThePageWhereItShould() {
        val s = Settings(pages = listOf(0, 1), duplex = true, caps = pclCaps(true)); val o = ByteArrayOutputStream()
        pclSheets(layout(listOf(A4, A4), s), s, FakeSource(listOf(A4, A4)), emptyList(), o); val r = PclReader(o.toByteArray())
        assertEquals(2, r.faces.size); for (i in 0..1) near(listOf(20.0, 30.0, 70.0, 50.0), r.box(i))
        assertTrue(listOf("&l26A", "&l1S", "*t600R", "*p4x50Y").all { it in r.commands }); assertTrue("@PJL JOB NAME=\"1/$JOB_NAME\"" in o.toString("ISO-8859-1"))
        val plain = ByteArrayOutputStream(); val one = s.copy(caps = pclCaps(false), duplex = false, pages = listOf(0)); pclSheets(layout(listOf(A4), one), one, FakeSource(listOf(A4)), emptyList(), plain)
        assertFalse("PJL" in plain.toString("ISO-8859-1"))
    }

    @Test fun languagesDecideWhatWeSend() {
        fun caps(id: String) = rawCaps(parseDeviceId(id))
        assertNull(caps("MFG:Brother;CMD:PJL,HBP;MDL:MFC-L2700DW;")!!.pcl); assertEquals(Pcl(true), caps("MFG:HP;CMD:PJL,PML,PCLXL,PCL,POSTSCRIPT;MDL:LaserJet P2055;")!!.pcl)
        assertEquals(Pcl(false), caps("MFG:Ricoh;CMD:PCL5e;MDL:X;")!!.pcl)
        for (no in listOf("MFG:HP;CMD:PCL3GUI,PJL;MDL:DeskJet;", "MFG:HP;CMD:PCLXL;MDL:X;", "MFG:EPSON;CMD:ESCPL2,BDC;MDL:X;", "")) assertNull(no, caps(no))
    }

    @Test fun identityFromSnmp() = assertEquals("HP LaserJet 4", printerName(idInside("0\u0082\u0001\u0004\u0006publicMFG:HP;CMD:PCL;MDL:LaserJet 4;\u0000")))

    @Test fun lpdSendsControlAndData() {
        val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress()); val got = ByteArrayOutputStream(); var first = ""
        val t = thread { server.accept().use { s ->
            val d = DataInputStream(s.getInputStream()); fun line(): String { val b = StringBuilder(); while (true) { val c = d.read(); if (c < 0 || c == 10) return b.toString(); b.append(c.toChar()) } }
            fun ok() = s.getOutputStream().write(0)
            first = line(); ok(); repeat(2) { val n = line().drop(1).substringBefore(' ').toInt(); ok(); val b = ByteArray(n).also(d::readFully); assertEquals(0, d.read()); if (it == 1) got.write(b); ok() }
        } }
        val f = File.createTempFile("lpd", "").apply { writeBytes(ByteArray(70000) { it.toByte() }) }
        lpd("x", { _, _ -> Socket(server.inetAddress, server.localPort) }, f); t.join(3000); server.close()
        assertEquals("\u0002lp", first); assertArrayEquals(f.readBytes(), got.toByteArray())
    }

    @Test fun writtenTextIsDrawnWhereItIsPut() {
        val g = written("Mario Rossi"); val blank = object : PageSource { override val sizes = listOf(A4); override fun draw(page: Int, bitmap: android.graphics.Bitmap, m: Affine) {}; override fun close() {} }
        val s = Settings(pages = listOf(0)); val b = preview(layout(listOf(A4), s).first(), s, blank, listOf(Placed(g, 0, 0, 50.0, 100.0, 30.0)), 5.0)
        var l = 9999; var r = 0; var t = 9999; var d = 0
        for (y in 0 until b.height) for (x in 0 until b.width) if (b.getPixel(x, y) and 255 < 128) { l = minOf(l, x); r = maxOf(r, x); t = minOf(t, y); d = maxOf(d, y) }
        assertTrue("$l $r $t $d", l >= 249 && r <= 401 && r - l > 120 && t >= 499 && d <= 501 + 30 * 5 * g.height); assertTrue(g.naturalWidth() in 12.0..35.0)
    }

    /** Chiede alla stampante vera chi è, senza stampare. */
    @Test fun realPrinterTellsItsNameOverSnmp() {
        val host = System.getenv("PRINTGUIN_PRINTER_SNMP"); assumeTrue(host != null); val id = snmpId(host!!, emptyList()); println("SNMP $id"); assertTrue(id.isNotEmpty())
    }
}
