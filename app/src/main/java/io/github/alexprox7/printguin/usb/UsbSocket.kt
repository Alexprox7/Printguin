// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.usb

import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbRequest
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.concurrent.TimeoutException

/** Il cavo visto come una connessione di rete, così IPP su USB usa lo stesso codice di IPP in Wi-Fi. */
class UsbSocket(private val c: UsbDeviceConnection, private val from: UsbEndpoint, private val to: UsbEndpoint, private val free: () -> Unit) : Socket() {
    @Volatile private var over = false
    private var wait = 0
    /** Lettura e scrittura avvengono su thread diversi: si libera il cavo solo quando entrambe si sono fermate. */
    private val reading = Any(); private val writing = Any()

    override fun setSoTimeout(timeout: Int) { wait = timeout }
    override fun getSoTimeout() = wait
    override fun isClosed() = over

    override fun close() {
        synchronized(this) { if (over) return; over = true }
        synchronized(writing) { synchronized(reading) { free() } }
    }

    private val input = object : InputStream() {
        private val b = ByteArray(16384); private var at = 0; private var n = 0
        override fun read(): Int { val one = ByteArray(1); return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255 }
        override fun read(d: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            val since = System.nanoTime()
            while (at == n) synchronized(reading) {
                if (over) throw IOException("chiuso")
                at = 0; n = c.bulkTransfer(from, b, b.size, 500).coerceAtLeast(0)
                if (n == 0) { if (wait > 0 && System.nanoTime() - since > wait * 1_000_000L) throw SocketTimeoutException(); Thread.sleep(20) }
            }
            return minOf(len, n - at).also { b.copyInto(d, off, at, at + it); at += it }
        }
    }

    private val output = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()))
        override fun write(b: ByteArray, off: Int, len: Int) = synchronized(writing) {
            var at = off
            while (at < off + len) {
                val r = UsbRequest(); val part = minOf(16384, off + len - at)
                val chunk = ByteBuffer.allocateDirect(part).put(b, at, part).apply { flip() }
                if (over || !r.initialize(c, to)) throw IOException("cavo")
                try {
                    if (!r.queue(chunk)) throw IOException("cavo")
                    // Resta in coda finché la stampante la prende: a carta finita non si perde nulla.
                    while (true) try { if (c.requestWait(500) == null) throw IOException("cavo"); break } catch (e: TimeoutException) { if (over) { r.cancel(); throw IOException("chiuso") } }
                    if (chunk.position() == 0) throw IOException("cavo")
                    at += chunk.position()
                } finally { r.close() }
            }
        }
    }

    override fun getInputStream(): InputStream = input
    override fun getOutputStream(): OutputStream = output
}
