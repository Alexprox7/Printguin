// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import io.github.alexprox7.printguin.net.*
import io.github.alexprox7.printguin.scan.*
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val CAPS = """<?xml version="1.0"?><scan:ScannerCapabilities xmlns:scan="http://schemas.hp.com/imaging/escl/2011/05/03" xmlns:pwg="http://www.pwg.org/schemas/2010/12/sm"><pwg:Version>2.63</pwg:Version><pwg:MakeAndModel>HP ENVY 6000</pwg:MakeAndModel>
<scan:Platen><scan:PlatenInputCaps><scan:MinWidth>8</scan:MinWidth><scan:MaxWidth>2550</scan:MaxWidth><scan:MaxHeight>3300</scan:MaxHeight><scan:SettingProfiles><scan:SettingProfile><scan:ColorModes><scan:ColorMode>Grayscale8</scan:ColorMode><scan:ColorMode>RGB24</scan:ColorMode></scan:ColorModes><scan:SupportedResolutions><scan:DiscreteResolutions><scan:DiscreteResolution><scan:XResolution>200</scan:XResolution><scan:YResolution>200</scan:YResolution></scan:DiscreteResolution><scan:DiscreteResolution><scan:XResolution>300</scan:XResolution><scan:YResolution>300</scan:YResolution></scan:DiscreteResolution></scan:DiscreteResolutions></scan:SupportedResolutions></scan:SettingProfile></scan:SettingProfiles></scan:PlatenInputCaps></scan:Platen>
<scan:Adf><scan:AdfSimplexInputCaps><scan:MaxWidth>2550</scan:MaxWidth><scan:MaxHeight>6000</scan:MaxHeight><scan:SettingProfiles><scan:SettingProfile><scan:ColorModes><scan:ColorMode>RGB24</scan:ColorMode></scan:ColorModes><scan:SupportedResolutions><scan:ResolutionRange><scan:XResolutionRange><scan:Min>75</scan:Min><scan:Max>600</scan:Max></scan:XResolutionRange></scan:ResolutionRange></scan:SupportedResolutions></scan:SettingProfile></scan:SettingProfiles></scan:AdfSimplexInputCaps></scan:Adf></scan:ScannerCapabilities>"""

@RunWith(RobolectricTestRunner::class)
class ScanTest {
    private val server = ServerSocket(0, 20, InetAddress.getLoopbackAddress())
    private val dial: Dial = { _, _ -> Socket(server.inetAddress, server.localPort) }
    private val dir = File.createTempFile("scan", "").apply { delete(); mkdirs() }
    private val asked = CopyOnWriteArrayList<String>()
    @After fun clean() { server.close(); dir.deleteRecursively() }

    private fun jpeg(w: Int, h: Int) = ByteArrayOutputStream().also { o -> Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.JPEG, 90, o) }.toByteArray()
    private fun DataInputStream.line(): String { val b = StringBuilder(); while (true) { val c = read(); if (c < 0 || c == 10) return b.toString().trim(); b.append(c.toChar()) } }
    private fun each(f: (Socket) -> Unit) = thread { runCatching { while (true) { val s = server.accept(); thread { runCatching { s.use(f) } } } } }

    /** Uno scanner eSCL che ha [sheets] fogli, il primo pronto solo al secondo tentativo. */
    private fun escl(sheets: Int, post: String = "201 Created\r\nLocation: http://altro-nome.local/eSCL/ScanJobs/7") { var left = sheets; var early = true
        each { s ->
            val d = DataInputStream(s.getInputStream()); val first = d.line(); val head = generateSequence { d.line().ifEmpty { null } }.toList()
            val n = head.firstOrNull { it.startsWith("Content-Length") }?.substringAfter(':')?.trim()?.toInt() ?: 0
            asked += first.removeSuffix(" HTTP/1.1") + " " + String(ByteArray(n).also(d::readFully))
            val (status, body) = when {
                "Capabilities" in first -> "200 OK" to CAPS.toByteArray()
                first.startsWith("POST") -> post to null
                first.startsWith("DELETE") -> "200 OK" to ByteArray(0)
                early -> { early = false; "503 Busy" to ByteArray(0) }
                left-- > 0 -> "200 OK" to jpeg(80, 100)
                else -> "404 Not Found" to ByteArray(0)
            }
            s.getOutputStream().run { write("HTTP/1.1 $status\r\n${if (body != null) "Content-Length: ${body.size}\r\n" else ""}\r\n".toByteArray()); if (body != null) write(body); flush() }
            if (body == null) Thread.sleep(3000)                       // chi dice "creato" non sempre chiude subito
        }
    }

    @Test fun esclReadsWhatTheScannerCanDo() {
        val c = parseEscl(CAPS); assertEquals("HP ENVY 6000", c.name); assertEquals("2.63", c.version); assertEquals(listOf(Source.GLASS, Source.FEEDER), c.inputs.keys.toList())
        assertEquals(300, c.inputs.getValue(Source.GLASS).dpi(600)); assertEquals(600, c.inputs.getValue(Source.FEEDER).dpi(600)); assertEquals(200, c.inputs.getValue(Source.GLASS).dpi(150))
        val glass = esclSettings(c, Source.GLASS, Quality.GREY); assertTrue("<scan:ColorMode>Grayscale8<" in glass && ">Platen<" in glass && "<pwg:Height>3300<" in glass && "Duplex" !in glass)
        val feed = esclSettings(c, Source.FEEDER, Quality.GREY); assertTrue("<scan:ColorMode>RGB24<" in feed && ">Feeder<" in feed && "<pwg:Height>3508<" in feed)
    }

    @Test fun esclTakesEveryPageAndWaitsForTheFirst() {
        escl(3); val s = EsclScanner.find(Address("x", 80, "eSCL"), dial)!!; val got = mutableListOf<ScanPage>(); val t = System.currentTimeMillis()
        s.scan(Quality.COLOUR, Source.FEEDER, dir, { false }, got::add)
        assertEquals(3, got.size); assertEquals(80, jpegInfo(got[0].jpeg)!!.w); assertEquals(3, dir.list()!!.size)
        assertTrue(asked.any { it.startsWith("GET /eSCL/ScanJobs/7/NextDocument") }); assertTrue("attesa inutile", System.currentTimeMillis() - t < 2900)
    }

    @Test fun esclExplainsAnEmptyFeederAndABusyScanner() {
        escl(0); val s = EsclScanner(Address("x", 80, "eSCL"), parseEscl(CAPS), dial, 10)
        assertEquals(ScanProblem.EMPTY, assertThrows(ScanException::class.java) { s.scan(Quality.GREY, Source.FEEDER, dir, { false }) {} }.problem); assertTrue(asked.last().startsWith("DELETE /eSCL/ScanJobs/7"))
        assertEquals(0, dir.list()!!.size)
    }

    @Test fun esclBusy() {
        escl(1, "503 Service Unavailable\r\nContent-Length: 0")
        assertEquals(ScanProblem.BUSY, assertThrows(ScanException::class.java) { EsclScanner(Address("x", 80, "eSCL"), parseEscl(CAPS), dial).scan(Quality.GREY, Source.GLASS, dir, { false }) {} }.problem)
    }

    /** La Brother, con [pages] fogli nell'alimentatore: il JPEG dichiara un'altezza finta. */
    private fun brother(pages: Int, hello: String = "+OK 200") = each { s ->
        val d = DataInputStream(s.getInputStream()); val o = s.getOutputStream(); o.write("$hello\r\n".toByteArray())
        fun command(): String { val b = StringBuilder(); while (true) { val c = d.read(); if (c < 0) return ""; if (c == 0x80) return b.toString(); b.append(c.toChar()) } }
        asked += command(); val info = "300,300,1,209,2480,0,0,\u0000".toByteArray(); o.write(byteArrayOf(0, info.size.toByte(), 0) + info)
        asked += command()
        repeat(pages) { p ->
            val j = jpeg(64, 90); val f = File(dir, "finta").apply { writeBytes(j) }; val at = jpegInfo(f)!!.heightAt.toInt(); f.delete(); j[at] = 0x2A; j[at + 1] = 0xF8.toByte()
            for (part in listOf(j.copyOf(200) to 40, j.copyOfRange(200, j.size) to 90)) o.write(byteArrayOf(0x64, 7, 0, (p + 1).toByte(), 0, 0x84.toByte(), part.second.toByte(), 0, 0, 0, part.first.size.toByte(), (part.first.size shr 8).toByte()) + part.first)
            o.write(byteArrayOf(0x82.toByte(), 7, 0, 1, 0, 0x84.toByte(), 0, 0, 0, 0))
        }
        o.write(0x80); o.flush(); d.read()
    }

    @Test fun brotherFeederPagesGetTheirRealHeight() {
        brother(2); assertTrue(BrotherScanner.answers("x", dial)); asked.clear(); val got = mutableListOf<ScanPage>()
        BrotherScanner("x", "MFC", dial).scan(Quality.GREY, Source.AUTO, dir, { false }, got::add)
        assertEquals(listOf(90, 90), got.map { jpegInfo(it.jpeg)!!.h }); assertTrue(asked.any { "A=0,0,2480,0\n" in it && "R=300,300" in it })
        val c = BitmapFactory.decodeFile(got[0].jpeg.path).getPixel(30, 40); assertTrue("non è grigio", Color.red(c) - Color.blue(c) in -6..6)
    }

    @Test fun brotherCancelledKeepsNothingAndBusyIsSaid() {
        brother(2); val got = mutableListOf<ScanPage>(); BrotherScanner("x", "MFC", dial).scan(Quality.COLOUR, Source.AUTO, dir, { true }, got::add); assertEquals(0, got.size); assertEquals(0, dir.list()!!.size)
    }

    @Test fun brotherBusy() {
        brother(0, "-NG 401"); assertFalse(BrotherScanner.answers("x", dial))
        assertEquals(ScanProblem.BUSY, assertThrows(ScanException::class.java) { BrotherScanner("x", "MFC", dial).scan(Quality.GREY, Source.AUTO, dir, { false }) {} }.problem)
    }

    @Test fun pdfOffsetsAreExact() {
        val pages = listOf(100 to 200, 60 to 40).map { (w, h) -> ScanPage(pageFile(dir).apply { writeBytes(jpeg(w, h)) }, 100, if (w == 60) 5 else 0) }
        val f = File(dir, "a.pdf"); scansToPdf(pages, f); val t = f.readText(Charsets.ISO_8859_1)
        val table = t.substringAfterLast("startxref\n").substringBefore('\n').toInt(); assertTrue(t.startsWith("xref\n0 9\n", table))
        Regex("(\\d{10}) 00000 n ").findAll(t.substring(table)).forEachIndexed { i, m -> assertTrue("oggetto ${i + 1}", t.startsWith("${i + 1} 0 obj", m.groupValues[1].toInt())) }
        assertTrue("/MediaBox[0 0 72.00 144.00]/Rotate 0" in t && "/MediaBox[0 0 43.20 28.80]/Rotate 90" in t); assertNull(jpegInfo(f))
        f.copyTo(File("build/scansione-prova.pdf"), true)
    }

    @Test fun savedImageKeepsPixelsAndRotation() {
        val p = ScanPage(pageFile(dir).apply { writeBytes(jpeg(100, 200)) }, 300, 5); val f = File(dir, "a.jpg"); scanToImage(p, f)
        val e = android.media.ExifInterface(f.path); assertEquals(6, e.getAttributeInt("Orientation", 0)); assertEquals(300.0, e.getAttributeDouble("XResolution", 0.0), 0.0)
        assertEquals(100, jpegInfo(f)!!.w); assertTrue(BitmapFactory.decodeFile(f.path).sameAs(BitmapFactory.decodeFile(p.jpeg.path)))
    }

    /** Certificati fatti in casa: il primo si accetta e si ricorda, uno diverso allo stesso indirizzo no. */
    @Test fun anotherCertificateIsRefused() {
        val prefs = org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("prova", 0); Tls.pins = prefs
        fun secure(name: String): javax.net.ssl.SSLServerSocket {
            val k = File(dir, "$name.p12"); val tool = File(System.getProperty("java.home"), "bin/keytool").path
            val p = ProcessBuilder(tool, "-genkeypair", "-alias", "a", "-keyalg", "RSA", "-dname", "CN=$name", "-storetype", "PKCS12", "-keystore", k.path, "-storepass", "segreta").redirectErrorStream(true).start(); p.inputStream.readBytes(); assertEquals(0, p.waitFor())
            val ks = java.security.KeyStore.getInstance("PKCS12").apply { k.inputStream().use { load(it, "segreta".toCharArray()) } }
            val km = javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, "segreta".toCharArray()) }
            val ss = javax.net.ssl.SSLContext.getInstance("TLS").apply { init(km.keyManagers, null, null) }.serverSocketFactory.createServerSocket(0, 5, InetAddress.getLoopbackAddress()) as javax.net.ssl.SSLServerSocket
            thread { runCatching { while (true) { val s = ss.accept(); thread { runCatching { s.use { answer(it) { _, _ -> ippReply(0, Attr(0x41, "printer-make-and-model", name)) } } } } } } }
            return ss
        }
        val a = secure("uno"); val b = secure("due"); var to = a; val at = Address("stampante", 631, "ipp/print", true); val d: Dial = { _, _ -> Socket(to.inetAddress, to.localPort) }
        repeat(2) { assertEquals("uno", describe(at, d).texts("printer-make-and-model").single()) }
        to = b; assertThrows(java.io.IOException::class.java) { describe(at, d) }
        Tls.forget("stampante"); assertEquals("due", describe(at, d).texts("printer-make-and-model").single()); a.close(); b.close()
    }

    @Test fun secureAddresses() {
        assertEquals(Address("p.local", 631, "ipp/print", true), parseAddress("ipps://p.local")); assertEquals(443, parseAddress("https://p.local/ipp/print")!!.port); assertFalse(parseAddress("192.168.1.50")!!.tls)
        for (u in listOf("ipps://p.local:443/ipp/x", "ipp://p.local:631/ipp/print")) assertEquals(u, parseAddress(u)!!.uri)
    }
}
