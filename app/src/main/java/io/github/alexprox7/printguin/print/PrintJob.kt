// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.print

import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runInterruptible

enum class Reason { CABLE, NETWORK, REFUSED, PERMISSION, UNSUPPORTED, DOCUMENT, DRIVER }

/** Il collegamento è caduto o la stampante ha rifiutato i dati. */
class LinkException(val reason: Reason, message: String? = null) : IOException(message)

interface PrinterLink {
    /** Prima del primo foglio: quanti ne seguiranno. */
    fun begin(sheets: Int) {}
    /**
     * Invia tutto il file o lancia [LinkException]. [onWait] riceve un avviso (carta finita…) mentre la stampante è ferma, null quando riparte.
     * Con [last] aspetta che il foglio sia uscito: true solo se la stampante lo conferma.
     */
    suspend fun send(data: File, last: Boolean, onWait: (String?) -> Unit): Boolean
    /** Fine del lavoro, riuscito o no. */
    fun close() {}
}

sealed interface JobState {
    data class Running(val sheet: Int, val of: Int, val waiting: String? = null) : JobState
    /** La stampante ha tutti i dati, ma non ha confermato di aver finito. */
    data object Sent : JobState
    data object Printed : JobState
    /** Fermo prima del foglio [sheet] (da 0): non riparte da solo, decide la persona. */
    data class Stopped(val reason: Reason, val sheet: Int, val of: Int) : JobState
}

/**
 * Un documento da stampare, un foglio di carta alla volta. Ogni foglio diventa un file completo prima
 * di partire, così si sa sempre da dove riprendere.
 */
class PrintJob(
    private val units: List<List<Sheet>>,
    private val copies: Int,
    private val work: File,
    private val make: (List<Sheet>, File) -> Unit,
    private val link: PrinterLink,
    /** Dalla facciata alla prima pagina del documento che contiene. */
    private val firstPage: (Int) -> Int = { it },
) {
    private val total = units.size * copies
    private val busy = AtomicBoolean()
    private val _state = MutableStateFlow<JobState>(JobState.Running(0, total))
    val state: StateFlow<JobState> = _state

    /** Prima pagina del documento (da 0) contenuta nel foglio [sheet]. */
    fun pageOf(sheet: Int) = firstPage(units[sheet % units.size].first().page)

    /** Chiamarlo mentre il lavoro è in corso non ha effetto: niente doppie stampe. */
    suspend fun run(from: Int = 0) {
        if (!busy.compareAndSet(false, true)) return
        work.mkdirs()
        var at = from
        var printed = false
        link.begin(total - from)
        try {
            while (at < total) {
                val u = at % units.size
                val file = File(work, "$u.prn")
                _state.value = JobState.Running(at, total)
                if (!file.exists()) runInterruptible(Dispatchers.IO) { make(units[u], file) }
                printed = link.send(file, at == total - 1) { _state.value = JobState.Running(at, total, it) }
                if (at / units.size == copies - 1) file.delete()
                at++
            }
            _state.value = if (printed) JobState.Printed else JobState.Sent
        } catch (e: CancellationException) {
            throw e
        } catch (e: LinkException) {
            _state.value = JobState.Stopped(e.reason, at, total)
        } catch (e: DriverException) {
            _state.value = JobState.Stopped(Reason.DRIVER, at, total)
        } catch (e: Exception) {
            _state.value = JobState.Stopped(Reason.DOCUMENT, at, total)
        } finally {
            link.close()
            work.deleteRecursively()
            busy.set(false)
        }
    }
}
