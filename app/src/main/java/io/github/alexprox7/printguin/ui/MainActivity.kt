// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings.ACTION_PRINT_SETTINGS
import android.provider.Settings.ACTION_SETTINGS
import android.provider.MediaStore
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.str
import io.github.alexprox7.printguin.doc.DOCX
import java.io.File
import java.io.IOException
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.alexprox7.printguin.print.JobState
import io.github.alexprox7.printguin.usb.PrinterState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val model: PrintModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.light(0, 0))
        if (savedInstanceState == null) model.open(intent)
        setContent { AppTheme { val lan by model.onLan.collectAsStateWithLifecycle(); CompositionLocalProvider(LocalOnLan provides lan) { Root(model) } } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); model.refreshPrinter(); model.open(intent) }
}

const val GO_COPY = "io.github.alexprox7.printguin.COPY"
const val GO_SCAN = "io.github.alexprox7.printguin.SCAN"
const val GO_LABELS = "io.github.alexprox7.printguin.LABELS"

/** Tenendo premuta l'icona. Si riscrivono a ogni avvio, così seguono la lingua del telefono. */
fun shortcuts(c: Context) = ShortcutManagerCompat.setDynamicShortcuts(c, listOf(Triple(GO_COPY, R.string.copy, R.drawable.ic_go_copy), Triple(GO_SCAN, R.string.scan, R.drawable.ic_go_scan), Triple(GO_LABELS, R.string.labels, R.drawable.ic_go_labels)).mapIndexed { i, (go, name, icon) ->
    ShortcutInfoCompat.Builder(c, go).setShortLabel(str(name)).setIcon(IconCompat.createWithResource(c, icon)).setRank(i).setIntent(Intent(c, MainActivity::class.java).setAction(go)).build()
})

/** In Immagini/Printguin. Se la copia si interrompe non resta un'immagine a metà. */
@RequiresApi(29)
private fun Activity.toGallery(f: File) {
    val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, f.name); put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg"); put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Printguin"); put(MediaStore.MediaColumns.IS_PENDING, 1) }
    val to = contentResolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: throw IOException()
    try {
        contentResolver.openOutputStream(to)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
        contentResolver.update(to, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) { contentResolver.delete(to, null, null); throw e }
}

/** Prova le azioni in ordine: non tutti i telefoni hanno la ricerca nelle impostazioni. */
private fun Activity.openFirst(vararg actions: String) = actions.any { runCatching { startActivity(Intent(it)) }.isSuccess }

@Composable
private fun Activity.Root(m: PrintModel) {
    val printer by m.printer.collectAsStateWithLifecycle(); val scope = rememberCoroutineScope()
    val devices by m.devices.collectAsStateWithLifecycle()
    val active by m.job.collectAsStateWithLifecycle()
    val none = remember { MutableStateFlow<JobState?>(null) }
    val job by (active?.print?.state ?: none).collectAsStateWithLifecycle()
    var saved by remember { mutableStateOf(m.signatures.list()) }
    var notifications by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) { m.refreshPrinter(); notifications = NotificationManagerCompat.from(this@Root).areNotificationsEnabled(); onPauseOrDispose {} }
    // Finché l'app è davanti e la stampante manca si continua a cercarla: può accendersi, o il Wi-Fi tornare, in qualsiasi momento.
    if (printer == PrinterState.Missing) LifecycleResumeEffect("cerca") { val again = scope.launch { while (true) { delay(20_000); m.refreshPrinter() } }; onPauseOrDispose { again.cancel() } }

    val pick = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) m.open(it) }
    val pickLabels = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) m.open(it, onlyLabels = true) }
    val pickPhoto = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(m::openPhoto) }
    val scanners by m.scans.found.collectAsStateWithLifecycle()
    val queue by m.queue.collectAsStateWithLifecycle()
    var presets by remember { mutableStateOf(false) }
    // Un file scritto a metà o non condiviso si dice, non si tace.
    fun withScan(todo: suspend (File) -> Unit) { val n = m.scans.name(); scope.launch { try { todo(m.scans.pdf(n)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Toast.makeText(this@Root, str(R.string.scan_not_saved), Toast.LENGTH_LONG).show() } } }
    fun saveImages() { scope.launch {
        try {
            val files = m.scans.images()
            if (Build.VERSION.SDK_INT >= 29) { withContext(Dispatchers.IO) { files.forEach(::toGallery) }; Toast.makeText(this@Root, str(R.string.saved_gallery), Toast.LENGTH_LONG).show() }
            // Prima di Android 10 la galleria vuole un permesso su tutti i file: si passa dal pannello Condividi.
            else ArrayList(files.map { FileProvider.getUriForFile(this@Root, "$packageName.file", it) }).let { l ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/jpeg").putParcelableArrayListExtra(Intent.EXTRA_STREAM, l).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri("", l[0]).apply { l.drop(1).forEach { addItem(ClipData.Item(it)) } } }, null))
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Toast.makeText(this@Root, str(R.string.scan_not_saved), Toast.LENGTH_LONG).show() }
    } }
    val saveScan = rememberLauncherForActivityResult(CreateDocument("application/pdf")) { to -> if (to != null) withScan { f ->
        withContext(Dispatchers.IO) { contentResolver.openOutputStream(to, "wt")!!.use { o -> f.inputStream().use { it.copyTo(o) } } }; Toast.makeText(this@Root, str(R.string.saved), Toast.LENGTH_SHORT).show()
    } }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        notifications = ok; if (!ok) runCatching { startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)) }
    }
    val tag = { when (printer) { is PrinterState.NeedsPermission -> m.allowPrinter(); is PrinterState.Ready -> m.screen = Screen.PRINTER; else -> if (m.screen != Screen.PRINTER && devices.any { it.caps != null }) m.screen = Screen.PRINTER else m.askCable = true } }
    LaunchedEffect(m.askLabels) { if (m.askLabels) { m.askLabels = false; pickLabels.launch(arrayOf("application/pdf", "image/*")) } }
    val back = { if (m.screen == Screen.COPY && m.front != null && !m.scans.busy) m.stopCopy(); m.screen = if (m.screen == Screen.ARCHIVE) Screen.SCAN else if (m.screen == Screen.PREPARE || m.screen == Screen.SCAN || m.screen == Screen.COPY || m.screen == Screen.HISTORY || m.screen == Screen.PHOTO || m.screen == Screen.PRINTER && m.document == null || m.screen == Screen.LICENSES) Screen.HOME else if (m.document == null) Screen.HOME else Screen.PREPARE }
    BackHandler(m.screen != Screen.HOME) { back() }
    // Il pop-up si chiude da solo appena la stampante compare.
    LaunchedEffect(printer, m.source) { (printer as? PrinterState.Ready)?.let { m.usePrinter(it.caps) } }
    LaunchedEffect(printer) { if (printer is PrinterState.Ready || printer is PrinterState.NeedsPermission) m.askCable = false }

    val doc = m.document; val source = m.source
    val st = if (doc != null && source != null) PrepareState(doc.name, source, m.settings, m.placed, m.page, printer, if (active == null) null else job, m.labels, m.fields.size, m.note, m.loading, m.noLabels) else null
    val set = { s: io.github.alexprox7.printguin.print.Settings -> m.settings = s }
    when {
        m.screen == Screen.PRINTER -> PrinterScreen(printer, devices, m::choosePrinter, { m.addError = false; m.adding = true }, notifications, m.loading, tag, m::openTestPage, { openFirst(ACTION_PRINT_SETTINGS, ACTION_SETTINGS) },
            { if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }, back)
        m.screen == Screen.LICENSES -> LicensesScreen(back)
        m.screen == Screen.SCAN -> {
            DisposableEffect(Unit) { m.scans.look(); onDispose { m.scans.leave() } }
            ScanScreen(m.scans.ui(scanners), m.scans::choose, m.scans::choose, m.scans::choose, { m.scans.start() }, m.scans::cancel, m.scans::turn, m.scans::remove, { runCatching { saveScan.launch(m.scans.name()) } },
                { withScan { f ->
                    val uri = FileProvider.getUriForFile(this, "$packageName.file", f)
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri("", uri) }, null))
                } }, m::printScans, back, ::saveImages,
                m.scans::crop, m.scans::undo, { m.scans.merge(m.copySettings.caps.defaultPaper) }, m.scans::fresh, { m.screen = Screen.ARCHIVE }, m.scans::clean, { m.scans.start(backs = true) })
        }
        m.screen == Screen.ARCHIVE -> ArchiveScreen(m.scans.kept, m.scans.keeping, m.scans.days, m.scans::left, { m.scans.open(it); m.screen = Screen.SCAN }, m.scans::delete, m.scans::keep, m.scans::keepDays, back)
        m.screen == Screen.HISTORY -> HistoryScreen(m.past, m.pastOn, m.pastDays, m::left, m::again, m::deletePast, m::keepPast, m::keepPastDays, back)
        m.screen == Screen.COPY -> {
            DisposableEffect(Unit) { m.scans.look(); onDispose { m.scans.leave() } }
            CopyScreen(m.scans.ui(scanners), CopyUi(m.copySettings, m.card, m.front != null, m.copyLook, if (active == null) null else job, m.copyClean), m.scans::choose, m.scans::choose, m::copySettings, { m.card = it }, { m.copyLook = it },
                m::copy, m::copyFrontOnly, m::stopCopy, m.scans::cancel, m::resume, m::closeJob, back, m::copyClean)
        }
        m.screen == Screen.PHOTO && m.photo != null -> PhotoScreen(m.photo!!, m.photoPapers, m::usePhoto, back)
        st == null || m.screen == Screen.HOME -> HomeScreen(printer, m.loading, m.error, tag, { pick.launch(arrayOf("application/pdf", "image/*", "text/plain", DOCX)) }, { m.screen = Screen.PRINTER }, { m.screen = Screen.LICENSES }, { pickLabels.launch(arrayOf("application/pdf", "image/*")) }, { m.screen = Screen.SCAN },
            { pickPhoto.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, { m.screen = Screen.COPY }, m::showHistory) {
            // Il lavoro in corso si vede anche da qui: può essere partito da solo dalla coda.
            job?.let { j -> if (active != null) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { if (active!!.name.isNotEmpty()) Text(active!!.name, fontWeight = FontWeight.Bold); JobPanel(j, m::resume, m::closeJob, { active?.print?.pageOf(it) ?: it }) } }
            if (queue.isNotEmpty()) QueueBox(queue.map { w -> w.name to { m.dequeue(w) } })
        }
        m.screen == Screen.AREA && m.areaSource != null -> AreaScreen(m.areaSource!!, m.labels?.areas.orEmpty(), m::useAreas, back)
        m.screen == Screen.FILL -> FillScreen(m.fields, m.values, { k, v -> m.values = m.values + (k to v) }, m::useFields, back)
        m.screen == Screen.PAGES -> PagesScreen(st, set, back)
        m.screen == Screen.PAPER -> PaperScreen(st, set, back)
        m.screen == Screen.SIGN -> SignScreen(st, saved, { m.placed = it }, { m.signatures.save(it); saved = m.signatures.list() }, { m.signatures.delete(it); saved = m.signatures.list() }, back)
        else -> key(source) { PrepareScreen(st, set, { m.page = it }, { m.screen = it }, tag, m::print, m::resume, m::closeJob, m::showLabels, m::pickArea, { presets = true }, m::printLater) { active?.print?.pageOf(it) ?: it } }
    }
    if (m.adding) AddressDialog(m.checking, m.addError, m::addPrinter) { m.adding = false }
    if (presets) PresetsDialog(m.presets, { m.settings = it.on(m.settings); presets = false }, m::savePreset, m::deletePreset) { presets = false }
    if (m.askCable) CableDialog(printer, m.phoneHasUsbHost, { openFirst("android.settings.APP_SEARCH_SETTINGS", ACTION_SETTINGS) }, if (st != null && m.screen == Screen.PREPARE && st.settings.pages.isNotEmpty()) m::printLater else null) { m.askCable = false }
}
