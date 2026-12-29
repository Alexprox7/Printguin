package io.github.alexprox7.printguin

import io.github.alexprox7.printguin.net.*
import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.usb.PAPER_OUT
import io.github.alexprox7.printguin.usb.PrinterState
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

fun ippReply(status: Int, vararg a: Attr): ByteArray = ippRequest(status, Address("x"), a.toList())

/** Legge una richiesta HTTP intera e risponde. */
fun answer(s: Socket, reply: (op: Int, body: ByteArray) -> ByteArray) {
    val d = DataInputStream(s.getInputStream())
    fun line(): String { val b = StringBuilder(); while (true) { val c = d.read(); if (c < 0 || c == 10) return b.toString().trim(); b.append(c.toChar()) } }
    val head = generateSequence { line().ifEmpty { null } }.toList(); val body = ByteArrayOutputStream()
    fun take(n: Int) = body.write(ByteArray(n).also(d::readFully))
    if (head.any { it.contains("chunked") }) while (true) { val n = line().toInt(16); if (n > 0) take(n); line(); if (n == 0) break }
    else take(head.first { it.startsWith("Content-Length") }.substringAfter(':').trim().toInt())
    val b = body.toByteArray(); val r = reply(b[3].toInt(), b)
    s.getOutputStream().write("HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n${r.size.toString(16)}\r\n".toByteArray() + r + "\r\n0\r\n\r\n".toByteArray())
}

/** Facciata decodificata: larghezza, altezza, byte per pixel, pixel. */
class Face(val w: Int, val h: Int, val depth: Int, val head: ByteBuffer, val px: ByteArray)

fun decode(data: ByteArray, urf: Boolean): List<Face> {
    val b = ByteBuffer.wrap(data); b.position(if (urf) 12 else 4); val out = mutableListOf<Face>()
    while (b.hasRemaining()) {
        val head = ByteBuffer.wrap(ByteArray(if (urf) 32 else 1796).also { b.get(it) })
        val w = head.getInt(if (urf) 12 else 372); val h = head.getInt(if (urf) 16 else 376); val depth = if (urf) head.get(0) / 8 else head.getInt(388) / 8
        val px = ByteArray(w * h * depth); var y = 0
        while (y < h) {
            val times = (b.get().toInt() and 255) + 1; val row = ByteArray(w * depth); var x = 0
            while (x < row.size) {
                val c = b.get().toInt() and 255
                if (c < 128) { val p = ByteArray(depth).also { b.get(it) }; repeat(c + 1) { p.copyInto(row, x); x += depth } } else { val n = (257 - c) * depth; b.get(row, x, n); x += n }
            }
            repeat(times) { row.copyInto(px, y++ * w * depth) }
        }
        out += Face(w, h, depth, head, px)
    }
    return out
}

@RunWith(RobolectricTestRunner::class)
class IppTest {
    private val server = ServerSocket(0, 20, InetAddress.getLoopbackAddress())
    private val dial: Dial = { _, _ -> Socket(server.inetAddress, server.localPort) }
    private val ops = CopyOnWriteArrayList<Int>(); @Volatile private var job = ByteArray(0)
    @After fun clean() = server.close()

    private fun serve(reply: (Int) -> ByteArray) = thread { runCatching { while (true) { val s = server.accept(); thread { runCatching { s.use { answer(it) { op, b -> ops += op; if (op == PRINT_JOB) job = b; reply(op) } } } } } } }

    private val inkjet = arrayOf(
        Attr(0x41, "printer-make-and-model", "HP DeskJet 2700 series"), Attr(0x49, "document-format-supported", "image/urf", "image/pwg-raster"),
        Attr(0x44, "media-supported", "iso_a4_210x297mm", "na_index-4x6_4x6in", "custom_min_89x127mm", "na_letter_8.5x11in", "strana"),
        Attr(0x44, "pwg-raster-document-type-supported", "sgray_8", "srgb_8"), Attr(0x44, "pwg-raster-document-sheet-back", "flipped"),
        Attr(0x44, "sides-supported", "one-sided", "two-sided-long-edge"), Attr(0x23, "print-quality-supported", 3, 4, 5),
        Attr(0x21, "media-top-margin-supported", 0, 300), Attr(0x21, "media-bottom-margin-supported", 1270), Attr(0x21, "media-left-margin-supported", 318), Attr(0x21, "media-right-margin-supported", 318),
    )

    @Test fun readsWhatThePrinterCanDo() {
        val r = parseIpp(ippReply(0, *inkjet, Attr(0x44, "urf-supported", "W8", "SRGB24", "RS300-600", "DM3")))
        val c = capsOf(r)!!
        assertEquals(listOf("A4", "Letter", "4x6"), c.papers.map { it.id }); assertEquals(12.7, c.margins.top, .001); assertTrue(c.duplex && c.draft)
        assertFalse("color-supported manca", c.colour); assertEquals(Stream(false, 300, Back.FLIPPED, true, mapOf("A4" to "iso_a4_210x297mm", "4x6" to "na_index-4x6_4x6in", "Letter" to "na_letter_8.5x11in")), c.stream)
        val air = capsOf(parseIpp(ippReply(0, Attr(0x49, "document-format-supported", "image/urf"), Attr(0x44, "media-supported", "iso_a4_210x297mm"), Attr(0x44, "urf-supported", "W8", "RS300-600-1200", "DM3"))))!!
        assertEquals(600, air.stream!!.dpi); assertEquals(Back.ROTATED, air.stream!!.back); assertTrue(air.stream!!.urf); assertEquals(4.23, air.margins.left, .001)
        assertNull(capsOf(parseIpp(ippReply(0, Attr(0x49, "document-format-supported", "application/postscript")))))
        assertNull(capsOf(parseIpp(ippReply(0, Attr(0x41, "printer-device-id", "MFG:Brother;CMD:PJL,HBP;MDL:X;"))))!!.stream)
    }

    @Test fun addressesPeopleType() {
        assertEquals(Address("192.168.1.50"), parseAddress(" 192.168.1.50 ")); assertEquals(Address("stampante.local", 8631, "ipp/altro"), parseAddress("ipp://stampante.local:8631/ipp/altro"))
        assertNull(parseAddress("la mia stampante")); assertNull(parseAddress("")); assertNull(parseAddress("192.168.1.50:99999")); Address("10.0.0.2", 631, "p").let { assertEquals(it, parseAddress(it.uri)) }
    }

    @Test fun brokenRepliesAreErrorsNotCrashes() { for (n in listOf(0, 3, 9, 14, 40)) try { parseIpp(ippReply(0, *inkjet).copyOf(n)) } catch (e: java.io.IOException) { } }

    @Test fun chosenPrinterStaysChosen() {
        val a = NetDevice(Address("a"), "a", "A", Caps()); val b = NetDevice(Address("b"), "b", "B", null)
        assertEquals("A", netState(listOf(b, a), null).name); assertEquals(PrinterState.Missing, netState(listOf(a), "altra")); assertTrue(netState(listOf(b), null) is PrinterState.Unsupported)
    }

    private fun caps(back: Back = Back.NORMAL, urf: Boolean = false, dpi: Int = 75, colour: Boolean = false) = Caps(margins = Margins(4.0, 4.0, 4.0, 4.0), colour = colour, stream = Stream(urf, dpi, back, true, mapOf("A4" to "iso_a4_210x297mm")))
    private fun stream(s: Settings, sizes: List<Size>): List<Face> = ByteArrayOutputStream().let { o -> o.write(fileStart(s.caps.stream!!.urf, 2)); streamSheets(layout(sizes, s), s, FakeSource(sizes), emptyList(), o); decode(o.toByteArray(), s.caps.stream!!.urf) }
    private fun Face.box(): List<Double> {
        var l = w; var r = -1; var t = h; var b = -1
        for (y in 0 until h) for (x in 0 until w) if (px[(y * w + x) * depth].toInt() and 255 < 128) { l = minOf(l, x); r = maxOf(r, x); t = minOf(t, y); b = maxOf(b, y) }
        val k = 25.4 / head.getInt(if (head.capacity() == 32) 20 else 276); return listOf(l * k, t * k, (r + 1) * k, (b + 1) * k)
    }
    private fun near(e: List<Double>, g: List<Double>) = assertTrue("atteso $e, trovato $g", e.zip(g).all { (a, b) -> abs(a - b) < .5 })

    /** Il riquadro di prova sta a 20,30 e misura 50×20 mm. */
    @Test fun backSideFollowsThePrinter() {
        for ((back, box) in listOf(Back.NORMAL to listOf(20.0, 30.0, 70.0, 50.0), Back.ROTATED to listOf(140.0, 247.0, 190.0, 267.0), Back.FLIPPED to listOf(20.0, 247.0, 70.0, 267.0))) {
            val f = stream(Settings(pages = listOf(0, 1), duplex = true, caps = caps(back)), listOf(A4, A4))
            assertEquals(2, f.size); near(listOf(20.0, 30.0, 70.0, 50.0), f[0].box()); near(box, f[1].box()); assertEquals(1, f[1].head.getInt(272))
        }
        assertEquals("retro bianco", listOf(1, 2), listOf(false, true).map { stream(Settings(pages = listOf(0), duplex = it, caps = caps()), listOf(A4)).size })
    }

    @Test fun colourAndUrf() {
        val f = stream(Settings(pages = listOf(0), caps = caps(urf = true, colour = true)), listOf(A4)).single()
        assertEquals(3, f.depth); assertEquals(620, f.w); near(listOf(20.0, 30.0, 70.0, 50.0), f.box())
        assertEquals(1, stream(Settings(pages = listOf(0), colour = false, caps = caps(colour = true)), listOf(A4)).single().depth)
    }

    @Test fun linesOfEveryShapeSurvive() {
        val r = java.util.Random(7)
        for (depth in listOf(1, 3)) for (w in listOf(1, 2, 127, 128, 129, 130, 300, 700)) {
            val lines = List(600) { if (it % 7 < 5) ByteArray(w * depth) { i -> if (i / depth / 40 % 2 == 0) 9 else r.nextInt(3).toByte() } else ByteArray(w * depth) { -1 } }.toMutableList().apply { addAll(List(300) { ByteArray(w * depth) }) }
            val o = ByteArrayOutputStream(); o.write(ByteArray(12)); o.write(ByteBuffer.allocate(32).put((8 * depth).toByte()).putInt(12, w).putInt(16, lines.size).array())
            LineEncoder(o, depth).run { lines.forEach(::line); flush() }
            assertArrayEquals("$w x $depth", lines.fold(ByteArrayOutputStream()) { a, l -> a.apply { write(l) } }.toByteArray(), decode(o.toByteArray(), true).single().px)
        }
    }

    private fun print(link: IppLink, s: Settings, sizes: List<Size>, limit: Long = 20_000): Pair<JobState, List<String?>> = runBlocking {
        val seen = CopyOnWriteArrayList<String?>(); val work = File.createTempFile("ipp", "").also { it.delete() }
        val j = printJob(s, FakeSource(sizes), emptyList(), BrotherDriver(listOf("nessuno")), object : PrinterLink by link { override suspend fun send(data: File, last: Boolean, onWait: (String?) -> Unit) = link.send(data, last) { seen += it; onWait(it) } }, work)
        withTimeout(limit) { j.run() }; j.state.value to seen
    }

    @Test fun oneJobForAllSheetsWithWarningAndConfirmation() {
        var asked = 0
        serve { op -> when (op) {
            PRINT_JOB -> ippReply(0, Attr(0x21, "job-id", 42))
            GET_PRINTER -> if (asked++ == 0) ippReply(0, Attr(0x23, "printer-state", 5), Attr(0x44, "printer-state-reasons", "media-empty-error")) else ippReply(0, Attr(0x23, "printer-state", 4), Attr(0x44, "printer-state-reasons", "toner-low-warning"))
            else -> ippReply(0, Attr(0x23, "job-state", if (asked > 2) 9 else 5))
        } }
        val s = Settings(pages = listOf(0, 1, 2), copies = 2, caps = caps()); val (end, seen) = print(IppLink(Address("x"), s, dial, 50), s, List(3) { A4 })
        assertEquals(JobState.Printed, end); assertEquals(1, ops.count { it == PRINT_JOB }); assertTrue(PAPER_OUT in seen); assertFalse(CANCEL_JOB in ops)
        val at = String(job, Charsets.ISO_8859_1).indexOf("RaS2"); assertEquals(6, decode(job.copyOfRange(at, job.size), false).size)
        val request = String(job, 0, at, Charsets.ISO_8859_1); assertTrue("iso_a4_210x297mm" in request && "image/pwg-raster" in request && "one-sided" in request)
    }

    @Test fun refusedJobSaysSo() {
        serve { op -> if (op == PRINT_JOB) ippReply(0x040a) else ippReply(0) }
        val s = Settings(pages = listOf(0), caps = caps()); assertEquals(JobState.Stopped(Reason.REFUSED, 0, 1), print(IppLink(Address("x"), s, dial, 50), s, listOf(A4)).first)
    }

    @Test fun cancellingRemovesTheJobFromThePrinter() = runBlocking {
        serve { op -> if (op == PRINT_JOB) ippReply(0, Attr(0x21, "job-id", 7)) else ippReply(0, Attr(0x23, "job-state", 5), Attr(0x23, "printer-state", 4)) }
        val s = Settings(pages = listOf(0), caps = caps()); val run = launch(Dispatchers.Default) { print(IppLink(Address("x"), s, dial, 50), s, listOf(A4)) }
        withTimeout(10_000) { while (GET_JOB !in ops) delay(20) }; run.cancelAndJoin()
        withTimeout(5_000) { while (CANCEL_JOB !in ops) delay(20) }
    }

    /** Un foglio su una stampante vera, con lo standard IPP: PRINTGUIN_PRINTER=192.168.1.50 ./gradlew testDebugUnitTest --tests '*realPrinter*' */
    @Test fun realPrinter() {
        val host = System.getenv("PRINTGUIN_PRINTER"); assumeTrue(host != null)
        val real: Dial = { h, p -> Socket().apply { connect(InetSocketAddress(h, p), 8000) } }; val at = parseAddress(host!!)!!
        val said = describe(at, real); val c = capsOf(IppReply(0, said.without("printer-device-id")))!!; println("CAPACITA $c")
        val s = Settings(pages = listOf(0, 1), duplex = c.duplex, caps = c); val (end, seen) = print(IppLink(at, s, real), s, listOf(A4, A4), 120_000)
        println("ESITO $end, avvisi $seen"); assertEquals(JobState.Printed, end)
    }
}
