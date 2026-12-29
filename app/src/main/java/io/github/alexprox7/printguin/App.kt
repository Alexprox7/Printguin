// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin

import android.app.Application
import android.content.Intent
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import io.github.alexprox7.printguin.doc.PdfSource
import io.github.alexprox7.printguin.doc.Placed
import io.github.alexprox7.printguin.doc.cleanOldDocuments
import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.scan.Archive
import io.github.alexprox7.printguin.service.JobService
import io.github.alexprox7.printguin.service.announce
import io.github.alexprox7.printguin.ui.shortcuts
import io.github.alexprox7.printguin.usb.PrinterState
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private lateinit var app: App

/** Testo nella lingua del telefono, anche fuori dalle schermate. */
fun str(@StringRes id: Int, vararg args: Any): String = if (args.isEmpty()) app.getString(id) else app.getString(id, *args)
/** Come [str]; il numero [n] è il primo argomento. */
fun plural(@PluralsRes id: Int, n: Int, vararg args: Any): String = app.resources.getQuantityString(id, n, n, *args)

/** Un documento che partirà appena la stampante si fa viva. */
class Waiting(val name: String, val files: List<File>, val settings: Settings, val placed: List<Placed>, val keep: Boolean = true)

/** Un lavoro avviato dall'app: vive qui e non nella schermata, che Android può ricreare in ogni momento. */
class ActiveJob(val print: PrintJob, val source: PdfSource, val name: String = "", val remember: () -> Unit = {}) { var running: Job? = null }

class App : Application() {
    lateinit var printers: Printers private set
    val archive by lazy { Archive(this) }
    val history by lazy { History(this) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val driver by lazy { BrotherDriver(File(applicationInfo.nativeLibraryDir)) }
    /** Un documento alla volta: app e menu Stampa non mescolano i loro fogli. */
    val printing = Mutex()
    private val _job = MutableStateFlow<ActiveJob?>(null)
    val job: StateFlow<ActiveJob?> = _job

    override fun onCreate() {
        super.onCreate()
        app = this
        printers = Printers(this, scope)
        scope.launch(Dispatchers.IO) { cleanOldDocuments(this@App); archive.purge(); history.purge(); runCatching { shortcuts(this@App) }; File(cacheDir, "stampa").deleteRecursively() }
        scope.launch { combine(printers.state, _queue, _job) { p, q, j -> if (p is PrinterState.Ready && j == null) q.firstOrNull() else null }.collect { it?.let { w -> fromQueue(w) } } }
    }

    // shortcut: la coda vive in memoria, si perde se Android chiude l'app a forza; salvarla su disco se succede davvero
    private val _queue = MutableStateFlow<List<Waiting>>(emptyList())
    val queue: StateFlow<List<Waiting>> = _queue
    fun enqueue(w: Waiting) { _queue.update { it + w }; startService() }
    fun dequeue(w: Waiting) = _queue.update { it - w }

    /** Stampa un documento in attesa. Se la stampante sparisce prima del primo foglio torna in coda; dopo, decide la persona. */
    private suspend fun fromQueue(w: Waiting) {
        val ready = printers.now() as? PrinterState.Ready ?: return
        try {
            val page = withContext(Dispatchers.IO) { PdfSource(w.files).use { it.sizes[w.settings.pages.first()] } }
            if (w !in _queue.value) return
            print(w.files, w.settings.on(ready.caps, page), w.placed, w.name, w.keep)
        } catch (e: Exception) { if (e is CancellationException) throw e; dequeue(w); announce(this, str(R.string.queue_failed, w.name)); return }
        val j = _job.value ?: return
        dequeue(w)
        when (val end = j.print.state.first { it !is JobState.Running }) {
            is JobState.Stopped -> if (end.sheet == 0 && (end.reason == Reason.NETWORK || end.reason == Reason.CABLE)) { delay(20_000); if (_job.value === j) { closeJob(); enqueue(w) } } else announce(this, str(R.string.queue_stopped, w.name))
            else -> { if (_job.value === j) closeJob(); announce(this, str(if (end == JobState.Printed) R.string.queue_printed else R.string.queue_sent, w.name)) }
        }
    }

    fun workDir() = File(cacheDir, "stampa/${UUID.randomUUID()}")

    fun print(files: List<File>, s: Settings, placed: List<Placed>, name: String = "", keep: Boolean = false) {
        if (_job.value != null) return
        val p = printers.now() as? PrinterState.Ready ?: return
        // Le misure arrivano dalla schermata; se la stampante è cambiata nel frattempo si riparte da lì, non si stampa alla cieca.
        if (s.caps != p.caps) return
        val link = printers.link(p.id, s.copy(duplex = s.twoSided)) ?: return
        val source = PdfSource(files)
        _job.value = ActiveJob(printJob(s, source, placed, driver, link, workDir()), source, name) { if (keep) history.add(name, files, s, placed) }
        run(0)
    }

    fun run(from: Int) {
        val j = _job.value ?: return
        if (j.running?.isActive == true) return
        j.running = scope.launch { printing.withLock { j.print.run(from) }; if (j.print.state.value !is JobState.Stopped) scope.launch(Dispatchers.IO) { j.remember() } }
        startService()
    }

    /** Se Android rifiuta il servizio la stampa prosegue finché l'app resta aperta. */
    private fun startService() { runCatching { ContextCompat.startForegroundService(this, Intent(this, JobService::class.java)) } }

    /** Annulla se è in corso, poi dimentica il lavoro. */
    fun closeJob() {
        val j = _job.value ?: return
        _job.value = null
        scope.launch { j.running?.cancelAndJoin(); j.source.close() }
    }
}
