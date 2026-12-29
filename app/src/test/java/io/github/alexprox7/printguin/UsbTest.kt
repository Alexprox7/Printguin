package io.github.alexprox7.printguin

import io.github.alexprox7.printguin.doc.copyLimited
import io.github.alexprox7.printguin.doc.DocumentException
import io.github.alexprox7.printguin.doc.safeName
import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.ui.initialSettings
import io.github.alexprox7.printguin.usb.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UsbTest {
    @Test fun `riconosce le Brother supportate`() {
        val id = parseDeviceId("MFG:Brother;CMD:PJL,HBP,URF;MDL:MFC-L2700DW series;CLS:PRINTER;CID:Brother Laser Type1;")
        assertEquals("MFC-L2700DW series", id["MDL"]); assertTrue(isSupported(id))
        assertFalse(isSupported(parseDeviceId("MFG:HP;CMD:PCL;MDL:LaserJet;")))
        assertFalse(isSupported(parseDeviceId("MFG:Brother;CMD:PJL,PCL;MDL:HL-5000;")))
        assertFalse(isSupported(parseDeviceId("spazzatura")))
    }

    @Test fun `conferma di fine stampa`() {
        val b = "\u001b%-12345X@PJL\n@PJL JOB NAME=\"1/documento\"\n@PJL SET".toByteArray(); val size = b.size
        assertTrue(tagJob(b, b.size, "012345678")); assertEquals(size, b.size); assertTrue(String(b).contains("NAME=\"1/012345678\""))
        assertFalse(tagJob(ByteArray(50), 50, "012345678"))
        // Risposta vera della MFC-L2700DW, con il nome cambiato.
        val real = "@PJL USTATUS PAGE\r\n2\r\n\u000c@PJL USTATUS JOB\r\nEND\r\nNAME=\"1/012345678\"\r\nPAGES=2\r\nRESULT=OK\r\n\u000c"
        assertEquals(true, jobResult(real, "012345678")); assertNull(jobResult(real, "999999999")); assertNull(jobResult(real.dropLast(12), "012345678"))
        assertEquals(false, jobResult(real.replace("=OK", "=CANCELED"), "012345678"))
    }

    @Test fun `avvisi della stampante`() {
        assertNull(portWarning(0x18)); assertEquals(PAPER_OUT, portWarning(0x38)); assertNotNull(portWarning(0x10))
    }

    @Test fun `carta proposta per il documento`() {
        val s = initialSettings(listOf(Size(148.0, 210.0)), Settings()); assertEquals("A5", s.paper.id); assertEquals(Fit.Actual, s.fit)
        val a0 = initialSettings(listOf(Size(841.0, 1189.0)), Settings()); assertEquals("A4", a0.paper.id); assertEquals(Fit.Page, a0.fit)
        assertEquals(Fit.Page, initialSettings(listOf(A4, Size(148.0, 210.0)), Settings()).fit)
        assertEquals("B5", initialSettings(listOf(Size(176.0, 250.0)), Settings()).paper.id)
    }

    @Test fun `file ricevuti`() {
        assertEquals("_.._etc_passwd", safeName("/../etc/passwd")); assertEquals("file", safeName("..."))
        val f = File.createTempFile("ricevuto", "")
        assertThrows(DocumentException::class.java) { copyLimited(ByteArray(100).inputStream(), f, 50) }; f.delete()
    }
}
