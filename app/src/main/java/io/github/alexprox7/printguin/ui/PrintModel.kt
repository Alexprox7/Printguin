// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.ui

import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.str
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.alexprox7.printguin.App
import io.github.alexprox7.printguin.Waiting
import io.github.alexprox7.printguin.doc.*
import io.github.alexprox7.printguin.net.parseAddress
import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.scan.*
import io.github.alexprox7.printguin.service.UsbPrintService
import io.github.alexprox7.printguin.usb.PrinterState
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Il documento mostrato è fatto delle sole etichette trovate in [from]. */
class Labels(val from: Document, val count: Int, val light: Boolean, val areas: List<Rect?>, val byHand: Boolean)

enum class Screen { HOME, HISTORY, SCAN, ARCHIVE, COPY, PHOTO, AREA, PREPARE, FILL, PAGES, PAPER, SIGN, PRINTER, LICENSES }

/** Come si stampa un documento appena aperto: la carta del documento a misura esatta, altrimenti adattato. */
fun initialSettings(sizes: List<Size>, saved: Settings): Settings {
    val papers = saved.caps.papers; val paper = suggestPaper(sizes.first(), papers)
    val same = paper != null && sizes.all { suggestPaper(it, papers) == paper }
    return saved.copy(paper = paper ?: saved.caps.defaultPaper, fit = if (same) Fit.Actual else Fit.Page, pages = sizes.indices.toList())
}

class PrintModel(app: Application) : AndroidViewModel(app) {
    private val hub = app as App
    private val prefs = app.getSharedPreferences("stampa", Context.MODE_PRIVATE)
    val signatures = Signatures(app)
    val printer = hub.printers.state
    val phoneHasUsbHost get() = hub.printers.usb.phoneHasUsbHost
    val job = hub.job

    var screen by mutableStateOf(Screen.HOME)
    var document by mutableStateOf<Document?>(null); private set
    var source by mutableStateOf<PageSource?>(null); private set
    var settings by mutableStateOf(Settings())
    var placed by mutableStateOf(emptyList<Placed>())
    var page by mutableStateOf(0)
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)
    var askCable by mutableStateOf(false)
    private var opening: Job? = null

    fun open(intent: Intent?) {
        val uris = incomingUris(intent)
        val text = incomingText(intent)
        when {
            uris.isNotEmpty() -> open(uris)
            text != null -> open { loadText(getApplication(), text) }
            intent?.action == GO_COPY -> screen = Screen.COPY
            intent?.action == GO_SCAN -> screen = Screen.SCAN
            intent?.action == GO_LABELS -> { screen = Screen.HOME; askLabels = true }
            intent?.action == UsbPrintService.ACTION_REVIEW -> {
                // MainActivity è pubblica: si accetta solo il nome di una nostra cartella, mai un percorso.
                val folder = runCatching { UUID.fromString(intent.getStringExtra(UsbPrintService.EXTRA_FOLDER)).toString() }.getOrNull() ?: return
                open {
                    val f = File(docsDir(getApplication()), "$folder/0.pdf")
                    if (!f.exists()) throw DocumentException(str(R.string.review_gone))
                    Document(safeName(intent.getStringExtra(UsbPrintService.EXTRA_NAME) ?: str(R.string.document)), listOf(f))
                }
            }
        }
    }

    /** Dalla scorciatoia: la scelta del file la apre la schermata. */
    var askLabels by mutableStateOf(false)

    private val history = hub.history
    var past by mutableStateOf(emptyList<Past>()); private set
    var pastOn by mutableStateOf(history.on); private set
    var pastDays by mutableStateOf(history.days); private set
    fun showHistory() { screen = Screen.HISTORY; refreshPast() }
    private fun refreshPast() { viewModelScope.launch { past = withContext(Dispatchers.IO) { history.list() } } }
    fun keepPast(on: Boolean) { pastOn = on; history.on = on }
    fun keepPastDays(n: Int) { pastDays = n; history.days = n }
    fun left(p: Past) = history.left(p)
    fun deletePast(l: List<Past>) { past = past - l.toSet(); hub.scope.launch(Dispatchers.IO) { l.forEach { it.dir.deleteRecursively() } } }
    /** Si riapre com'era, pronto da stampare: un tocco sbagliato non deve far partire venti copie. */
    fun again(p: Past) {
        opening?.cancel(); opening = viewModelScope.launch {
            loading = true; error = null
            try { show(Document(p.name, withContext(Dispatchers.IO) { history.copy(p, newFolder(getApplication())) })); settings = p.on(settings); placed = p.placed }
            catch (e: CancellationException) { throw e } catch (e: Exception) { error = str(R.string.cannot_open); screen = Screen.HOME } finally { loading = false }
        }
    }

    fun open(uris: List<Uri>, onlyLabels: Boolean = false) = open(onlyLabels) { load(getApplication(), uris) }

    /** La stessa pagina con i righelli usata dal PC, inclusa nell'app. */
    fun openTestPage() = open {
        val f = File(newFolder(getApplication()), "prova.pdf")
        getApplication<Application>().resources.openRawResource(R.raw.test_page).use { i -> f.outputStream().use { i.copyTo(it) } }
        Document(str(R.string.test_page), listOf(f), keep = false)
    }

    private fun open(onlyLabels: Boolean = false, read: () -> Document) {
        opening?.cancel()
        opening = viewModelScope.launch {
            loading = true; error = null
            try {
                show(withContext(Dispatchers.IO) { read() })
                if (onlyLabels) makeLabels(true) else findFields()
            } catch (e: CancellationException) { throw e
            } catch (e: DocumentException) { error = e.message
            } catch (e: OutOfMemoryError) { error = str(R.string.too_heavy)
            } catch (e: Exception) { error = str(R.string.cannot_open)
            } finally { loading = false }
        }
    }

    private suspend fun show(d: Document) {
        val s = withContext(Dispatchers.IO) { PdfSource(d.files) }
        source?.close()
        document = d; source = s; placed = emptyList(); page = 0; labels = null; noLabels = false; blank = null; fields = emptyList(); note = if (d.simplified) str(R.string.word_note) else null
        settings = initialSettings(s.sizes, remembered())
        screen = Screen.PREPARE
    }

    var labels by mutableStateOf<Labels?>(null); private set
    var fields by mutableStateOf(emptyList<Field>()); private set
    var values by mutableStateOf(emptyMap<String, String>())
    /** Avviso sopra le impostazioni del documento. */
    var note by mutableStateOf<String?>(null); private set

    /** Un lavoro sul documento aperto; se fallisce il documento resta com'era. */
    private fun work(failure: Int, todo: suspend () -> Unit) {
        if (loading) return
        opening = viewModelScope.launch {
            loading = true
            try { todo() } catch (e: CancellationException) { if (e !is TimeoutCancellationException) throw e; note = str(failure) } catch (e: Exception) { note = str(failure) } finally { loading = false }
        }
    }

    /** null: torna al documento intero. */
    fun showLabels(light: Boolean?) = work(R.string.labels_failed) { if (light != null) makeLabels(light) else labels?.let { show(it.from); findFields() } }

    /** L'ultima ricerca non ha trovato etichette: si propone di indicarle a mano. */
    var noLabels by mutableStateOf(false); private set
    var areaSource by mutableStateOf<PageSource?>(null); private set

    fun pickArea() = work(R.string.cannot_open) { val d = labels?.from ?: document ?: return@work; val s = withContext(Dispatchers.IO) { PdfSource(d.files) }; areaSource?.close(); areaSource = s; screen = Screen.AREA }
    fun useAreas(a: List<Rect?>) { screen = Screen.PREPARE; work(R.string.labels_failed) { makeLabels(labels?.light ?: true, a) } }

    private suspend fun makeLabels(light: Boolean, areas: List<Rect?>? = labels?.takeIf { it.byHand }?.areas) {
        val from = labels?.from ?: document ?: return
        val papers = remembered().caps.papers.map { it.id }
        val out = File(withContext(Dispatchers.IO) { newFolder(getApplication()) }, "etichette.pdf")
        val r = try { labels(getApplication(), from.files, if ("A4" in papers) "a4" else if ("Letter" in papers) "letter" else "4x6", light, out, areas) } catch (e: IOException) { note = str(R.string.labels_failed); return }
        if (r.count == 0) { note = str(R.string.no_labels); noLabels = true; return }
        show(Document(from.name, listOf(out), keep = from.keep)); labels = Labels(from, r.count, light, r.areas, areas != null)
    }

    private suspend fun findFields() {
        val d = document ?: return
        if (d.simplified || d.files.size != 1 || !withContext(Dispatchers.IO) { mayHaveFields(d.files[0]) }) return
        // Un modulo illeggibile non deve impedire di stampare: si resta senza caselle.
        val found = runCatching { fieldsOf(getApplication(), d.files[0]) }.getOrElse { if (it is CancellationException && it !is TimeoutCancellationException) throw it; emptyList() }
        if (document === d) { fields = found; values = found.associate { it.name to it.value } }
    }

    fun useFields() = work(R.string.fill_failed) {
        val d = document ?: return@work; val keep = fields; val typed = values; val origin = blank ?: d
        val out = File(withContext(Dispatchers.IO) { newFolder(getApplication()) }, "modulo.pdf")
        screen = Screen.PREPARE
        fill(getApplication(), origin.files[0], typed, out)
        val signs = placed; val same = settings
        show(Document(d.name, listOf(out), keep = d.keep)); fields = keep; values = typed; placed = signs; settings = same; blank = origin
    }
    /** Il modulo vuoto: ogni modifica riparte da qui. */
    private var blank: Document? = null

    private fun remembered() = Settings(duplex = prefs.getBoolean("duplex", false), saveToner = prefs.getBoolean("toner", false), contrast = prefs.getInt("contrast", 100),
        colour = prefs.getBoolean("colour", true), caps = (hub.printers.now() as? PrinterState.Ready)?.caps ?: Caps())

    val scans = Scans(hub, viewModelScope)
    fun printScans() = scans.name().let { n -> opening?.cancel(); opening = viewModelScope.launch { loading = true; try { show(Document(n, listOf(scans.pdf(n)), keep = hub.archive.on)) } catch (e: CancellationException) { throw e } catch (e: Exception) { error = str(R.string.cannot_open); screen = Screen.HOME } finally { loading = false } } }

    /** Le impostazioni della fotocopia si ricordano, il numero di copie no: ripartire da 20 copie sarebbe una brutta sorpresa. */
    private var copying by mutableStateOf(Preset.read(prefs.getString("fotocopia", null)).firstOrNull()?.on(Settings())?.copy(copies = 1) ?: Settings())
    val copySettings get() = copying.copy(caps = remembered().caps)
    fun copySettings(s: Settings) { copying = s; prefs.edit { putString("fotocopia", Preset.write(listOf(Preset("", s)))) } }
    var card by mutableStateOf(false)
    var copyLook by mutableStateOf(false)
    var copyClean by mutableStateOf(hub.archive.cleanCopies); private set
    fun copyClean(on: Boolean) { copyClean = on; hub.archive.cleanCopies = on }
    /** Il fronte della tessera, in attesa del retro. */
    var front by mutableStateOf<List<ScanPage>?>(null); private set
    private var copyDir: File? = null
    fun stopCopy() { front = null; copyDir?.let { d -> hub.scope.launch(Dispatchers.IO) { d.deleteRecursively() } }; copyDir = null }

    fun copy() {
        val d = copyDir ?: newFolder(getApplication()).also { copyDir = it }; val s = copySettings; val isCard = card; val white = copyClean; val got = mutableListOf<ScanPage>()
        scans.run(if (s.inColour) Quality.COLOUR else Quality.GREY, d, { if (isCard) cut(it, d, always = true) else listOf(if (white) clean(it, d) else it) }, { got += it }) { ok ->
            if (!ok || got.isEmpty()) { if (front == null) stopCopy() }
            else if (isCard && front == null) front = got.toList()
            else makeCopy(front.orEmpty() + got, s, d, isCard)
        }
    }
    fun copyFrontOnly() { makeCopy(front ?: return, copySettings, copyDir ?: return, true) }

    /** Passa dalla coda: se la stampante è impegnata o si assenta, la fotocopia non si perde. */
    private fun makeCopy(l: List<ScanPage>, s: Settings, d: File, isCard: Boolean) {
        front = null; copyDir = null
        viewModelScope.launch {
            try {
                val name = str(R.string.copy); val paper = s.caps.defaultPaper; val out = File(d, "fotocopia.pdf")
                withContext(Dispatchers.IO) { scansToPdf(if (isCard) listOf(onOneSheet(l, paper, d)) else l, out) }
                val n = if (isCard) 1 else l.size; val base = s.copy(paper = paper, pages = List(n) { it }, turns = emptyMap())
                val ready = if (isCard) base.copy(fit = Fit.Actual, perSheet = PerSheet.ONE, duplex = false, landscape = null) else base
                if (copyLook) { show(Document(name, listOf(out), keep = false)); settings = ready } else hub.enqueue(Waiting(name, listOf(out), ready, emptyList(), keep = false))
            } catch (e: CancellationException) { throw e } catch (e: Exception) { copyFailed() } catch (e: OutOfMemoryError) { copyFailed() }
        }
    }
    private fun copyFailed() { error = str(R.string.scan_not_saved); screen = Screen.HOME }

    var photo by mutableStateOf<Bitmap?>(null); private set
    val photoPapers get() = remembered().caps.papers
    fun openPhoto(uri: Uri) {
        opening?.cancel(); opening = viewModelScope.launch {
            loading = true; error = null
            try { photo = withContext(Dispatchers.IO) { loadPhoto(getApplication(), uri) }; screen = Screen.PHOTO } catch (e: CancellationException) { throw e } catch (e: Throwable) { error = (e as? DocumentException)?.message ?: str(R.string.bad_image) } finally { loading = false }
        }
    }
    fun usePhoto(crop: RectF, size: Size, paper: Paper, count: Int) = work(R.string.cannot_open) {
        val out = File(withContext(Dispatchers.IO) { newFolder(getApplication()) }, "foto.pdf"); val image = photo ?: return@work
        withContext(Dispatchers.Default) { photoSheet(image, crop, size, paper, count, out) }
        show(Document(str(R.string.id_photo), listOf(out))); settings = settings.copy(paper = paper, fit = Fit.Actual, duplex = false)
    }

    var presets by mutableStateOf(Preset.read(prefs.getString("preferiti", null))); private set
    private fun keep(l: List<Preset>) { presets = l; prefs.edit { putString("preferiti", Preset.write(l)) } }
    fun savePreset(name: String) = keep((presets.filter { it.name != name } + Preset(name, settings)).sortedBy { it.name.lowercase() })
    fun deletePreset(p: Preset) = keep(presets - p)

    val queue = hub.queue
    /** Il documento aperto partirà appena la stampante risponde. */
    fun printLater() {
        val d = document ?: return; if (settings.pages.isEmpty()) return
        askCable = false; hub.closeJob(); hub.enqueue(Waiting(d.name, d.files, settings, placed, d.keep)); screen = Screen.HOME
    }
    fun dequeue(w: Waiting) = hub.dequeue(w)

    val devices = hub.printers.net.devices
    val onLan = hub.printers.net.onLan
    var addError by mutableStateOf(false)
    var adding by mutableStateOf(false)
    var checking by mutableStateOf(false); private set

    /** Carta, margini e colori seguono la stampante in uso. */
    fun usePrinter(caps: Caps) { source?.let { settings = settings.on(caps, it.sizes[settings.pages.firstOrNull() ?: 0]) } }

    fun choosePrinter(id: String) = hub.printers.net.choose(id)

    fun addPrinter(text: String) {
        val at = parseAddress(text) ?: run { addError = true; return }
        if (checking) return
        checking = true; addError = false
        viewModelScope.launch { try { if (hub.printers.net.add(at) == null) addError = true else adding = false } finally { checking = false } }
    }

    fun refreshPrinter() = hub.printers.refresh()

    fun allowPrinter() { viewModelScope.launch { hub.printers.usb.requestPermission() } }

    /** Se la stampante non è pronta apre la spiegazione invece di fallire. */
    fun print() {
        val d = document ?: return
        if (job.value != null || settings.pages.isEmpty()) return
        viewModelScope.launch {
            if (hub.printers.now() is PrinterState.NeedsPermission && !hub.printers.usb.requestPermission()) return@launch
            if (hub.printers.now() !is PrinterState.Ready) { askCable = true; return@launch }
            prefs.edit { putBoolean("duplex", settings.duplex); putBoolean("toner", settings.saveToner); putInt("contrast", settings.contrast); putBoolean("colour", settings.colour) }
            runCatching { withContext(Dispatchers.IO) { hub.print(d.files, settings, placed, d.name, d.keep) } }.onFailure { error = it.message }
        }
    }

    fun resume(from: Int) = hub.run(from)
    fun closeJob() = hub.closeJob()

    override fun onCleared() { source?.close(); areaSource?.close() }
}
