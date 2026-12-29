package io.github.alexprox7.printguin

import android.hardware.usb.*
import androidx.test.core.app.ApplicationProvider
import io.github.alexprox7.printguin.print.LinkException
import io.github.alexprox7.printguin.print.Reason
import io.github.alexprox7.printguin.usb.*
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UsbStateTest {
    @Test fun `senza stampante non parte nulla`() {
        val usb = UsbPrinter(ApplicationProvider.getApplicationContext()); val f = File.createTempFile("foglio", "")
        val e = assertThrows(LinkException::class.java) { runBlocking { usb.link(io.github.alexprox7.printguin.print.Caps()).send(f, true) {} } }
        assertEquals(Reason.CABLE, e.reason); assertEquals(PrinterState.Missing, usb.state.value); f.delete()
    }
}
