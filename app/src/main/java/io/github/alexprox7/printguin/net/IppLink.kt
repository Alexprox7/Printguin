// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.net

import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.str
import io.github.alexprox7.printguin.usb.PAPER_OUT
import java.io.File
import java.io.IOException
import java.net.Socket
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Avviso per la persona, o null se la stampante lavora. */
fun ippWarning(r: IppReply): String? {
    val stopped = 5 in r.ints("printer-state")
    val why = r.texts("printer-state-reasons").filterNot { it.endsWith("-report") || it.endsWith("-warning") && !stopped }.map { it.removeSuffix("-error").removeSuffix("-warning") }
    return when {
        "media-empty" in why || "media-needed" in why -> PAPER_OUT
        "media-jam" in why -> str(R.string.paper_jam)
        "cover-open" in why || "door-open" in why -> str(R.string.cover_open)
        "toner-empty" in why || "marker-supply-empty" in why -> str(R.string.ink_empty)
        stopped -> str(R.string.printer_problem)
        else -> null
    }
}

/** Un documento verso una stampante standard: un solo lavoro IPP, a cui i fogli si aggiungono man mano che sono pronti. */
class IppLink(private val at: Address, private val s: Settings, private val dial: Dial, private val poll: Long = 2000) : PrinterLink {
    private val stream = s.caps.stream!!
    private var faces = 0
    private var socket: Socket? = null
    @Volatile private var jobId: Int? = null
    private var ended = false

    override fun begin(sheets: Int) { faces = sheets * if (s.twoSided) 2 else 1; jobId = null; ended = false }

    private fun start(): Socket {
        val job = listOfNotNull(
            Attr(TEXT_KEYWORD, "media", stream.media.getValue(s.paper.id)), Attr(TEXT_KEYWORD, "sides", if (s.twoSided) "two-sided-long-edge" else "one-sided"),
            if (s.caps.colour) Attr(TEXT_KEYWORD, "print-color-mode", if (s.inColour) "color" else "monochrome") else null,
            if (s.eco) Attr(TEXT_ENUM, "print-quality", 3) else null,
        )
        // Il nome del documento resta sul telefono: nella coda della stampante lo vedrebbero tutti.
        val ask = ippRequest(PRINT_JOB, at, listOf(Attr(0x42, "requesting-user-name", "android"), Attr(0x42, "job-name", JOB_NAME), Attr(0x49, "document-format", if (stream.urf) "image/urf" else "image/pwg-raster")), job)
        return at.open(dial).also { socket = it; it.soTimeout = 60_000; it.getOutputStream().write(httpHead(at, "Transfer-Encoding: chunked")); chunk(it, ask + fileStart(stream.urf, faces)) }
    }

    private fun chunk(to: Socket, b: ByteArray, n: Int = b.size) { to.getOutputStream().run { write((n.toString(16) + "\r\n").toByteArray() + b.copyOf(n) + "\r\n".toByteArray()) } }

    private class Progress { @Volatile var bytes = 0L; @Volatile var done = false; @Volatile var reply: IppReply? = null; @Volatile var error: Exception? = null }

    override suspend fun send(data: File, last: Boolean, onWait: (String?) -> Unit): Boolean = withContext(Dispatchers.IO) {
        try {
            val to = socket ?: start(); val p = Progress()
            // Scrive a parte: a stampante ferma la scrittura si blocca, e intanto bisogna chiedere perché.
            thread {
                try {
                    data.inputStream().use { i -> val b = ByteArray(32768); while (true) { val n = i.read(b); if (n < 0) break; chunk(to, b, n); p.bytes += n } }
                    if (last) to.getOutputStream().write("0\r\n\r\n".toByteArray())
                    p.done = true
                    if (last) p.reply = parseIpp(readHttp(to.getInputStream()))
                } catch (e: Exception) {
                    // Chi rifiuta il lavoro spesso risponde e chiude prima di aver letto tutto.
                    p.reply = runCatching { parseIpp(readHttp(to.getInputStream())) }.getOrNull(); if (p.reply == null) p.error = e
                }
            }
            var shown: String? = null; var seen = -1L; var lost = 0; var next = System.nanoTime() + poll * 1_000_000; var quiet = System.nanoTime()
            fun warn(w: String?) { if (w != shown) { onWait(w); shown = w } }
            while (true) {
                p.reply?.let { r -> if (!r.ok) throw LinkException(Reason.REFUSED, "IPP ${r.status}"); jobId = r.ints("job-id").firstOrNull() ?: run { ended = true; return@withContext false } }
                p.error?.let { throw it }
                if (p.done && !last) break
                delay(100)
                if (p.bytes != seen) { seen = p.bytes; lost = 0; quiet = System.nanoTime() }
                if (System.nanoTime() < next) continue
                val state = runCatching { ask(at, dial, GET_PRINTER, listOf(Attr(TEXT_KEYWORD, "requested-attributes", "printer-state", "printer-state-reasons"))) }.getOrNull()
                if (state != null) { lost = 0; warn(ippWarning(state)) } else if (++lost >= 15) throw LinkException(Reason.NETWORK)       // mezzo minuto senza risposta né dati
                jobId?.let { id ->
                    val j = runCatching { ask(at, dial, GET_JOB, listOf(Attr(0x21, "job-id", id), Attr(TEXT_KEYWORD, "requested-attributes", "job-state", "job-state-reasons"))) }.getOrNull()
                    when (j?.ints("job-state")?.firstOrNull()) { 9 -> { ended = true; return@withContext true }; 7, 8 -> { ended = true; throw LinkException(Reason.REFUSED, j.texts("job-state-reasons").joinToString()) }; null -> {}; else -> quiet = System.nanoTime() }
                    if (j != null && !j.ok) { ended = true; return@withContext false }                                                    // l'ha già dimenticato: non si può confermare
                }
                if (shown != null) quiet = System.nanoTime()
                if (p.done && jobId != null && System.nanoTime() - quiet > 120_000_000_000) { ended = true; return@withContext false }
                next = System.nanoTime() + poll * 1_000_000
            }
            warn(null)
            false
        } catch (e: IOException) { throw if (e is LinkException) e else LinkException(Reason.NETWORK, e.message) }
    }

    /** Se il lavoro non è finito (annullato dalla persona) lo toglie anche dalla stampante. */
    override fun close() {
        runCatching { socket?.close() }; socket = null
        val id = jobId; if (id != null && !ended) { ended = true; thread { runCatching { ask(at, dial, CANCEL_JOB, listOf(Attr(0x21, "job-id", id), Attr(0x42, "requesting-user-name", "android"))) } } }
    }
}
