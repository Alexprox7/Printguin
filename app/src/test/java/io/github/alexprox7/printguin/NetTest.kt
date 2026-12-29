package io.github.alexprox7.printguin

import io.github.alexprox7.printguin.net.*
import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.usb.*
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val ID = "MFG:Brother;CMD:PJL,HBP,URF;MDL:MFC-L2700DW series;CLS:PRINTER;CID:Brother Laser Type1;"

@RunWith(RobolectricTestRunner::class)
class NetTest {
    private val local = InetAddress.getLoopbackAddress()
    private val ipp = ServerSocket(0, 5, local); private val raw = ServerSocket(0, 5, local)
    private val received = LinkedBlockingQueue<String>()
    private val dial: Dial = { _, port -> Socket(local, if (port == 631) ipp.localPort else raw.localPort) }
    private val file = File.createTempFile("foglio", "").apply { writeText("\u001b%-12345X@PJL\n@PJL JOB NAME=\"1/$JOB_NAME\"\n" + "x".repeat(50_000) + "FINE") }
    @After fun clean() { ipp.close(); raw.close(); file.delete() }

    private fun identity(id: String) = thread { runCatching { while (true) ipp.accept().use { answer(it) { _, _ -> ippReply(0, Attr(0x41, "printer-device-id", id)) } } } }

    /** Finta stampante: dopo [sheets] fogli manda [reply], con il codice del lavoro al posto di TAG. */
    private fun printer(sheets: Int, reply: String?) = thread { runCatching { raw.accept().use { s ->
        val all = StringBuilder(); val b = ByteArray(8192)
        while (all.split("FINE").size <= sheets) { val n = s.getInputStream().read(b); if (n < 0) break; all.append(String(b, 0, n)) }
        received += all.toString()
        if (reply != null) { s.getOutputStream().write(reply.replace("TAG", Regex("NAME=\"1/(\\d{9})\"").findAll(all).last().groupValues[1]).toByteArray()); s.getInputStream().read(b) }
    } } }

    @Test fun printsOnOneConnectionWarnsAndConfirms() = runBlocking {
        identity(ID); printer(2, "@PJL USTATUS DEVICE\r\nCODE=41213\r\nDISPLAY=\"Mancanza carta\"\r\nONLINE=FALSE\r\n\u000c@PJL USTATUS JOB\r\nEND\r\nNAME=\"1/TAG\"\r\nPAGES=2\r\nRESULT=OK\r\n\u000c")
        val seen = mutableListOf<String?>(); val l = NetLink("x", dial)
        assertFalse(l.send(file, false) { seen += it }); assertTrue(l.send(file, true) { seen += it })
        assertEquals(PAPER_OUT, seen.first())
        val got = received.poll(5, TimeUnit.SECONDS)!!
        assertEquals(100_000, got.count { it == 'x' }); assertFalse(got.contains(JOB_NAME))
    }

    @Test fun anotherDeviceAtThatAddressReceivesNothing() {
        identity("MFG:HP;MDL:LaserJet;CMD:PCL;"); printer(1, null)
        assertEquals(Reason.UNSUPPORTED, assertThrows(LinkException::class.java) { runBlocking { NetLink("x", dial).send(file, true) {} } }.reason)
        assertNull(received.poll(300, TimeUnit.MILLISECONDS))
    }

    @Test fun switchedOffPrinterIsANetworkError() {
        ipp.close()
        assertEquals(Reason.NETWORK, assertThrows(LinkException::class.java) { runBlocking { NetLink("x", dial).send(file, true) {} } }.reason)
    }

    @Test fun closingBeforeConfirmingIsOnlySent() = runBlocking {
        identity(ID); printer(1, null); assertFalse(NetLink("x", dial).send(file, true) {})
    }

    @Test fun cableWinsOverWifi() {
        val wifi = PrinterState.Ready("a", wifi = true); val cable = PrinterState.Ready("b")
        assertEquals(cable, choose(cable, wifi)); assertEquals(wifi, choose(PrinterState.Missing, wifi)); assertEquals(wifi, choose(PrinterState.Unsupported("c"), wifi))
        assertEquals(PrinterState.Missing, choose(PrinterState.Missing, PrinterState.Missing))
    }

    @Test fun statusLinesBecomeWarnings() {
        assertNull(statusWarning("@PJL USTATUS DEVICE\r\nCODE=10003\r\nDISPLAY=\"Attendere prego\"\r\nONLINE=TRUE\r\n"))
        assertEquals("La stampante segnala: Coperchio aperto.", statusWarning("@PJL USTATUS DEVICE\r\nCODE=40021\r\nDISPLAY=\"Coperchio aperto\"\r\nONLINE=FALSE\r\n"))
    }
}
