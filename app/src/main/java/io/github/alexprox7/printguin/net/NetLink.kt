// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.net

import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.str
import io.github.alexprox7.printguin.print.Caps
import io.github.alexprox7.printguin.print.LinkException
import io.github.alexprox7.printguin.print.PrinterLink
import io.github.alexprox7.printguin.print.Reason
import io.github.alexprox7.printguin.usb.PAPER_OUT
import io.github.alexprox7.printguin.usb.jobResult
import io.github.alexprox7.printguin.usb.newTag
import io.github.alexprox7.printguin.usb.pjl
import io.github.alexprox7.printguin.usb.rawCaps
import io.github.alexprox7.printguin.usb.tagJob
import java.io.File
import java.io.IOException
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.concurrent.thread
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Apre una connessione verso (indirizzo, porta), già collegata. */
typealias Dial = (String, Int) -> Socket

/** L'identità 1284, la stessa che la stampante dichiara sul cavo. Vuota se non risponde. */
fun identify(host: String, dial: Dial): Map<String, String> = runCatching { deviceId(describe(Address(host), dial)) }.getOrDefault(emptyMap())

/** Avviso dagli stati PJL ricevuti finora: conta l'ultimo. Null se la stampante lavora. */
fun statusWarning(replies: String): String? {
    val m = Regex("USTATUS DEVICE\\s+CODE=(\\d+)\\s+DISPLAY=\"([^\"]*)\"\\s+ONLINE=(TRUE|FALSE)").findAll(replies).lastOrNull() ?: return null
    val (code, display, online) = m.destructured
    return if (online == "TRUE") null else if (code.startsWith("41")) PAPER_OUT else str(R.string.printer_says, display.trim())
}

/** Un documento verso la porta 9100: gli stessi dati del cavo, su una sola connessione per tutti i fogli. */
class NetLink(private val host: String, private val dial: Dial, private val expected: Caps = Caps(), private val older: (String) -> Map<String, String> = { emptyMap() }) : PrinterLink {
    private var socket: Socket? = null
    /** PJL si può parlare solo a chi lo dichiara: le altre lo stamperebbero come testo. */
    private var pjl = true
    /** Porta 9100 chiusa: si passa alla coda LPD, un lavoro per foglio e senza conferme. */
    private var queue = false
    private val replies = StringBuilder()

    private fun connect(): Socket {
        val id = who().ifEmpty { who() }
        if (id.isEmpty()) throw LinkException(Reason.NETWORK)
        // L'indirizzo può essere passato a un altro apparecchio: mai mandargli dati che non capisce.
        // Anche se è una stampante: i fogli sono già pronti nel linguaggio di quella scelta.
        if (rawCaps(id) != expected) throw LinkException(Reason.UNSUPPORTED)
        pjl = expected.pcl?.pjl != false
        return dial(host, 9100).also { socket = it; it.soTimeout = 250; replies.clear(); if (pjl) it.getOutputStream().write(pjl("USTATUS DEVICE=ON", "USTATUS JOB=ON")) }
    }

    private fun who() = identify(host, dial).ifEmpty { older(host) }

    override suspend fun send(data: File, last: Boolean, onWait: (String?) -> Unit): Boolean = withContext(Dispatchers.IO) {
        try {
            val s = socket ?: if (queue) null else try { connect() } catch (e: LinkException) { throw e } catch (e: IOException) { queue = true; null }
            if (s == null) { lpd(host, dial, data); return@withContext false }
            val bytes = data.readBytes(); val tag = newTag(); val tagged = tagJob(bytes, minOf(bytes.size, 16384), tag)
            val sent = Progress()
            // Scrive a parte: a stampante ferma la scrittura si blocca, e intanto bisogna leggere perché.
            thread { try { bytes.inputStream().use { i -> val b = ByteArray(16384); while (true) { val n = i.read(b); if (n < 0) break; s.getOutputStream().write(b, 0, n); sent.bytes += n } }; sent.done = true } catch (e: IOException) { sent.error = e } }
            var shown: String? = null; var before = -1L; var since = System.nanoTime(); var lost = 0
            val b = ByteArray(4096)
            while (true) {
                coroutineContext.ensureActive()
                sent.error?.let { throw it }
                if (sent.done && !last) break
                val n = try { s.getInputStream().read(b) } catch (e: SocketTimeoutException) { 0 }
                if (n < 0) { if (sent.done) { close(); return@withContext false }; throw LinkException(Reason.NETWORK) }
                if (n > 0) { replies.append(String(b, 0, n, Charsets.ISO_8859_1)); since = System.nanoTime() }
                val w = statusWarning(replies.toString())
                if (w != shown) { onWait(w); shown = w }
                jobResult(replies.toString(), tag)?.let { ok -> if (pjl) s.getOutputStream().write(pjl("USTATUSOFF")); close(); return@withContext ok }
                if (sent.bytes != before) { before = sent.bytes; since = System.nanoTime(); lost = 0 }
                // Dieci secondi senza novità: è ferma per un motivo noto o non c'è più?
                if (System.nanoTime() - since > 10_000_000_000) {
                    since = System.nanoTime()
                    if (who().isNotEmpty()) lost = 0 else if (++lost == 2) throw LinkException(Reason.NETWORK)
                    if (sent.done && w == null && (!tagged || ++quiet > 12)) { close(); return@withContext false }     // due minuti senza conferma: solo "inviato"
                }
            }
            if (shown != null) onWait(null)
            false
        } catch (e: Exception) {
            close()
            throw if (e is IOException && e !is LinkException) LinkException(Reason.NETWORK, e.message) else e
        }
    }

    private var quiet = 0
    private class Progress { @Volatile var bytes = 0L; @Volatile var done = false; @Volatile var error: IOException? = null }

    override fun close() { runCatching { socket?.close() }; socket = null; quiet = 0; queue = false }
}

/** Un file nella coda LPD (RFC 1179, porta 515): vecchi server di stampa e stampanti senza 9100. */
fun lpd(host: String, dial: Dial, data: File, name: String = "lp") = dial(host, 515).use { s ->
    s.soTimeout = 120_000                                        // a carta finita la stampante può tacere a lungo
    val out = s.getOutputStream().buffered(32768); val n = "%03d".format(java.util.Locale.ROOT, kotlin.random.Random.nextInt(1000))
    fun ok() { out.flush(); if (s.getInputStream().read() != 0) throw LinkException(Reason.REFUSED, "LPD") }
    val control = "Handroid\nPandroid\nldfA${n}android\nUdfA${n}android\n".toByteArray()
    out.write("\u0002$name\n".toByteArray()); ok()
    out.write("\u0002${control.size} cfA${n}android\n".toByteArray()); ok(); out.write(control); out.write(0); ok()
    out.write("\u0003${data.length()} dfA${n}android\n".toByteArray()); ok(); data.inputStream().use { it.copyTo(out) }; out.write(0); ok()
}
