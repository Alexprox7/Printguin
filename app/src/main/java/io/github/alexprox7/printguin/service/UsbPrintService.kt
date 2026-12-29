// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.service

import io.github.alexprox7.printguin.plural
import io.github.alexprox7.printguin.str
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.print.*
import android.print.PrintAttributes.*
import android.printservice.*
import android.printservice.PrintJob
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.alexprox7.printguin.App
import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.doc.*
import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.print.PrintJob as Work
import io.github.alexprox7.printguin.ui.MainActivity
import io.github.alexprox7.printguin.usb.PrinterState
import io.github.alexprox7.printguin.usb.USB
import java.io.File
import java.io.FileInputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.withLock

private fun mils(mm: Double) = (mm / 25.4 * 1000).roundToInt()

private val MEDIA: Map<Paper, MediaSize> = ALL_PAPERS.associateWith {
    when (it.id) {
        "A4" -> MediaSize.ISO_A4; "A5" -> MediaSize.ISO_A5; "A6" -> MediaSize.ISO_A6; "B5" -> MediaSize.ISO_B5; "A3" -> MediaSize.ISO_A3
        "Letter" -> MediaSize.NA_LETTER; "Legal" -> MediaSize.NA_LEGAL
        else -> MediaSize(it.id, it.label, mils(it.w), mils(it.h))
    }
}

fun capabilities(id: PrinterId, c: Caps = Caps()): PrinterCapabilitiesInfo = PrinterCapabilitiesInfo.Builder(id).apply {
    for (p in c.papers) addMediaSize(MEDIA.getValue(p), p == c.defaultPaper)
    addResolution((c.stream?.dpi ?: DPI).let { Resolution("$it", "$it dpi", it, it) }, true)
    if (c.colour) setColorModes(COLOR_MODE_MONOCHROME or COLOR_MODE_COLOR, COLOR_MODE_COLOR) else setColorModes(COLOR_MODE_MONOCHROME, COLOR_MODE_MONOCHROME)
    setDuplexModes(if (c.duplex) DUPLEX_MODE_NONE or DUPLEX_MODE_LONG_EDGE else DUPLEX_MODE_NONE, DUPLEX_MODE_NONE)
    val m = c.margins
    setMinMargins(android.print.PrintAttributes.Margins(mils(m.left), mils(m.top), mils(m.right), mils(m.bottom)))
}.build()

/** Impostazioni scelte nel menu Stampa. Le pagine arrivano già impaginate: si stampano a misura esatta. */
fun settingsFrom(info: PrintJobInfo, pages: Int, c: Caps = Caps()): Settings {
    val media = info.attributes.mediaSize?.asPortrait()
    return Settings(
        paper = c.papers.firstOrNull { MEDIA.getValue(it).id == media?.id } ?: c.defaultPaper,
        copies = info.copies.coerceAtLeast(1),
        duplex = info.attributes.duplexMode and (DUPLEX_MODE_LONG_EDGE or DUPLEX_MODE_SHORT_EDGE) != 0,
        pages = List(pages) { it },
        colour = info.attributes.colorMode != COLOR_MODE_MONOCHROME,
        caps = c,
    )
}

/** Una stampante da proporre nel menu Stampa. */
private class Offer(val id: String, val name: String, val how: String, val caps: Caps)

class UsbPrintService : PrintService() {
    private val app get() = application as App
    private val scope = MainScope()
    private val running = mutableMapOf<PrintJobId, Job>()

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession = object : PrinterDiscoverySession() {
        private var watch: Job? = null
        override fun onStartPrinterDiscovery(priorityList: MutableList<PrinterId>) {
            app.printers.refresh()
            watch?.cancel()
            watch = scope.launch { combine(app.printers.usb.state, app.printers.net.devices) { u, n -> (if (u.name == null || u is PrinterState.Unsupported) emptyList() else listOf(Offer(USB, u.name!!, str(R.string.usb_cable), (u as? PrinterState.Ready)?.caps ?: Caps()))) + n.mapNotNull { d -> d.caps?.let { Offer(d.id, d.name, str(R.string.wifi), it) } } }.collect(::publish) }
        }
        private fun publish(all: List<Offer>) {
            // Senza notifiche non ci sarebbe modo di aprire la revisione.
            val review = NotificationManagerCompat.from(this@UsbPrintService).areNotificationsEnabled()
            val list = all.flatMap { o -> listOfNotNull(o.id to o.name, if (review) o.id + REVIEW to str(R.string.review_printer, o.name) else null).map { (id, label) ->
                val printer = generatePrinterId(id)
                PrinterInfo.Builder(printer, label, PrinterInfo.STATUS_IDLE).setDescription(o.how).setCapabilities(capabilities(printer, o.caps)).build()
            } }
            removePrinters(printers.map { it.id } - list.map { it.id }.toSet())
            addPrinters(list)
        }
        override fun onStopPrinterDiscovery() { watch?.cancel() }
        override fun onValidatePrinters(ids: MutableList<PrinterId>) {}
        override fun onStartPrinterStateTracking(id: PrinterId) {}
        override fun onStopPrinterStateTracking(id: PrinterId) {}
        override fun onDestroy() { watch?.cancel() }
    }

    override fun onPrintJobQueued(printJob: PrintJob) {
        val info = printJob.info
        val data = printJob.document.data
        if (data == null || !printJob.start()) { printJob.fail(str(R.string.document_unavailable)); return }
        val chosen = info.printerId?.localId?.removeSuffix(REVIEW)
        val review = info.printerId?.localId?.endsWith(REVIEW) == true
        running[printJob.id] = scope.launch {
            val dir = newFolder(this@UsbPrintService)
            var source: PdfSource? = null
            try {
                val file = File(dir, "0.pdf")
                withContext(Dispatchers.IO) { data.use { copyLimited(FileInputStream(it.fileDescriptor), file) } }
                if (review) { askReview(dir, info.label); printJob.complete(); return@launch }
                val src = withContext(Dispatchers.IO) { PdfSource(listOf(file)) }.also { source = it }
                val caps = if (chosen == USB) (app.printers.usb.state.value as? PrinterState.Ready)?.caps ?: Caps() else app.printers.net.devices.value.firstOrNull { it.id == chosen }?.caps ?: throw DocumentException(reasonText(Reason.NETWORK))
                val settings = settingsFrom(info, src.sizes.size, caps)
                val link = app.printers.link(chosen.orEmpty(), settings) ?: throw DocumentException(reasonText(Reason.NETWORK))
                val work: Work = printJob(settings, src, emptyList(), app.driver, link, app.workDir())
                val watch = launch {
                    work.state.collect { if (it is JobState.Running) if (it.waiting != null) printJob.block(it.waiting) else if (printJob.isBlocked) printJob.start() }
                }
                withContext(Dispatchers.Default) { app.printing.withLock { work.run() } }
                watch.cancel()
                when (val end = work.state.value) {
                    is JobState.Stopped -> printJob.fail(reasonText(end.reason) + if (end.sheet > 0) " ${sentText(end)}" else "")
                    else -> printJob.complete()
                }
            } catch (e: CancellationException) { throw e
            } catch (e: DocumentException) { printJob.fail(e.message)
            } catch (e: Exception) { printJob.fail(str(R.string.cannot_print))
            } finally { running.remove(printJob.id); source?.close(); if (!review) dir.deleteRecursively() }
        }
    }

    override fun onRequestCancelPrintJob(printJob: PrintJob) { running.remove(printJob.id)?.cancel(); printJob.cancel() }

    private fun askReview(dir: File, label: String) {
        ensureChannel(this)
        val open = Intent(this, MainActivity::class.java).setAction(ACTION_REVIEW).putExtra(EXTRA_FOLDER, dir.name).putExtra(EXTRA_NAME, label)
        getSystemService(NotificationManager::class.java).notify(dir.name.hashCode(), NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_print).setContentTitle(str(R.string.review_title)).setContentText(label).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(this, dir.name.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
    }

    companion object {
        private const val REVIEW = "-review"
        const val ACTION_REVIEW = "io.github.alexprox7.printguin.REVIEW"
        const val EXTRA_FOLDER = "folder"
        const val EXTRA_NAME = "name"
    }
}

fun sentText(s: JobState.Stopped) = plural(R.plurals.sent_sheets, s.sheet, s.of)

fun reasonText(r: Reason) = when (r) {
    Reason.CABLE -> str(R.string.reason_cable)
    Reason.NETWORK -> str(R.string.reason_network)
    Reason.REFUSED -> str(R.string.reason_refused)
    Reason.PERMISSION -> str(R.string.reason_permission)
    Reason.UNSUPPORTED -> str(R.string.reason_unsupported)
    Reason.DOCUMENT -> str(R.string.reason_document)
    Reason.DRIVER -> str(R.string.reason_driver)
}
