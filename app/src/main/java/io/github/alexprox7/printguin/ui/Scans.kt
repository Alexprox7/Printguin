// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.alexprox7.printguin.App
import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.doc.newFolder
import io.github.alexprox7.printguin.print.Paper
import io.github.alexprox7.printguin.scan.*
import io.github.alexprox7.printguin.str
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.*

/** Ogni retro dopo il suo fronte. [backs] sono già in fondo a [pages], in ordine inverso. Null se i conti non tornano. */
fun interleave(pages: List<ScanPage>, fronts: List<List<File>>, backs: List<List<ScanPage>>): List<ScanPage>? {
    if (fronts.isEmpty() || fronts.size != backs.size) return null
    val late = backs.flatten().map { it.jpeg }.toSet(); val after = fronts.zip(backs.reversed()).associate { (f, b) -> f.last() to b }
    return pages.filter { it.jpeg !in late }.flatMap { listOf(it) + after[it.jpeg].orEmpty() }.takeIf { it.size == pages.size }
}

/** Lo stato della scansione: sopravvive alla rotazione dello schermo. */
class Scans(private val hub: App, private val scope: CoroutineScope) {
    private val finder = Scanners(hub.printers)
    private val archive = hub.archive
    /** La cartella della scansione aperta: nell'archivio, o tra i file di sessione se è spento. */
    private var dir: File? = null
    // Scansioni e salvataggi in fila: la pulizia dei file non deve incontrare una pagina ancora in arrivo.
    @OptIn(ExperimentalCoroutinesApi::class) private val disk = Dispatchers.IO.limitedParallelism(1)
    private var search: Job? = null
    @Volatile private var cancelled = false
    private var chosen by mutableStateOf<String?>(null)
    private var looking by mutableStateOf(false)
    private var quality by mutableStateOf(Quality.GREY)
    private var from by mutableStateOf(Source.AUTO)
    var busy by mutableStateOf(false); private set
    private var cancelling by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var crop by mutableStateOf(archive.crop)
    private var clean by mutableStateOf(archive.clean)
    var pages by mutableStateOf(emptyList<ScanPage>()); private set
    var kept by mutableStateOf(emptyList<Kept>()); private set
    var keeping by mutableStateOf(archive.on); private set
    var days by mutableStateOf(archive.days); private set
    val found = finder.found

    fun ui(l: List<Scanner>) = ScanUi(l, chosen, looking, quality, source(l), pages, busy, cancelling, error, crop, keeping || dir?.parentFile == archive.root, clean, fronts.size > 1)
    private fun scanner(l: List<Scanner>) = l.firstOrNull { it.id == chosen } ?: l.firstOrNull()
    private fun source(l: List<Scanner>) = scanner(l)?.sources.orEmpty().let { if (from in it) from else it.firstOrNull() ?: Source.AUTO }

    fun look() {
        refreshKept()
        if (search?.isActive == true) return
        hub.printers.refresh()
        search = scope.launch { looking = true; launch { delay(16_000); looking = false }; finder.look() }
    }
    fun leave() { search?.cancel(); search = null }

    fun choose(id: String) { chosen = id }
    fun choose(q: Quality) { quality = q }
    fun choose(s: Source) { from = s }
    fun crop(on: Boolean) { crop = on; archive.crop = on }
    fun clean(on: Boolean) { clean = on; archive.clean = on }
    fun turn(p: ScanPage) { pages = pages.map { if (it === p) it.copy(turns = (it.turns + 1) % 4) else it }; save() }
    fun remove(p: ScanPage) { fronts = emptyList(); pages = pages.filter { it !== p }; save() }
    /** Pulizia, ritaglio e unione si annullano un passo alla volta: tornano le pagine da cui viene [p], al posto di tutte quelle nate insieme, anche se poi pulite. */
    fun undo(p: ScanPage) {
        fronts = emptyList()
        if (p.isCleaned()) { pages = pages.map { if (it === p) p.before[0].copy(turns = p.turns) else it }; save(); return }
        if (pages.none { it === p }) return
        fun born(x: ScanPage) = x.before == p.before || x.before.any { it.before == p.before }
        val start = pages.indexOfFirst(::born); pages = pages.take(start) + p.before + pages.drop(start).filterNot(::born); save()
    }
    fun fresh() { if (!busy) { pages = emptyList(); fronts = emptyList(); dir = null; error = null } }

    private fun folder() = dir ?: (if (archive.on) archive.newDir() else newFolder(hub)).also { dir = it }
    /** Le pagine si leggono quando tocca a questo salvataggio, non quando è stato chiesto. */
    private fun save() { val d = dir ?: return; val l = pages; hub.scope.launch(disk) { runCatching { archive.save(d, if (dir == d) pages else l) }; refreshKept() } }

    private fun refreshKept() { hub.scope.launch(Dispatchers.IO) { val l = archive.list(); withContext(Dispatchers.Main) { kept = l } } }
    fun open(k: Kept) { if (!busy) { pages = k.pages; fronts = emptyList(); dir = k.dir; error = null } }
    fun delete(l: List<Kept>) { if (busy) return; if (l.any { it.dir == dir }) fresh(); kept = kept - l.toSet(); hub.scope.launch(disk) { l.forEach { it.dir.deleteRecursively() }; refreshKept() } }
    fun keep(on: Boolean) { keeping = on; archive.on = on }
    /** Accorciare la durata non elimina nulla subito: succede alla prossima apertura dell'app. */
    fun keepDays(n: Int) { days = n; archive.days = n }
    fun left(k: Kept) = archive.left(k)

    /** I fogli letti dall'ultima passata, se erano più d'uno: solo l'alimentatore ne legge più d'uno, e solo allora si propongono i retri. */
    private var fronts by mutableStateOf(emptyList<List<File>>())

    /** [backs]: il pacco è stato rimesso dall'altra parte, i retri arrivano dall'ultimo al primo. */
    fun start(backs: Boolean = false) {
        if (busy) return
        val before = fronts; val got = mutableListOf<List<ScanPage>>(); fronts = emptyList()
        val d = folder(); val cutting = crop; val white = clean && quality != Quality.PHOTO
        run(quality, d, { p -> (if (cutting) cut(p, d) else listOf(p)).map { if (white) clean(it, d) else it } }, { got += it; pages = pages + it }) {
            if (backs) interleave(pages, before, got)?.let { pages = it } ?: run { if (got.isNotEmpty()) error = str(R.string.backs_differ, got.size, before.size) else fronts = before }
            else fronts = got.map { l -> l.map { it.jpeg } }.takeIf { it.size > 1 }.orEmpty()
            save()
        }
    }

    /** Acquisisce fuori dalla schermata: uscire non deve lasciare lo scanner a metà. [done] solo se è andata bene o se la persona ha annullato. */
    fun run(q: Quality, d: File, change: (ScanPage) -> List<ScanPage>, onPages: (List<ScanPage>) -> Unit, done: (Boolean) -> Unit) {
        val s = scanner(found.value) ?: return
        if (busy) return
        val f = source(found.value)
        busy = true; cancelled = false; cancelling = false; error = null
        hub.scope.launch(disk) {
            val failure = try { s.scan(q, f, d, { cancelled }) { p -> val l = change(p); hub.scope.launch(Dispatchers.Main) { onPages(l) } }; null } catch (e: ScanException) { e.problem } catch (e: Exception) { ScanProblem.REFUSED }
            withContext(Dispatchers.Main) {
                busy = false; cancelling = false
                if (!cancelled && failure != null) error = str(when (failure) { ScanProblem.NETWORK -> R.string.scan_network; ScanProblem.BUSY -> R.string.scan_busy; ScanProblem.EMPTY -> R.string.scan_empty; ScanProblem.REFUSED -> R.string.scan_refused })
                done(!cancelled && failure == null)
            }
        }
    }
    fun cancel() { cancelled = true; cancelling = true }

    /** Tutte le pagine su una facciata sola, a grandezza reale. */
    fun merge(paper: Paper) {
        val l = pages; val d = dir ?: return; if (busy || l.size < 2) return
        busy = true
        hub.scope.launch(disk) {
            val r = try { onOneSheet(l, paper, d) } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
            withContext(Dispatchers.Main) { busy = false; fronts = emptyList(); if (r != null) pages = listOf(r) else error = str(R.string.scan_not_saved); save() }
        }
    }

    fun name() = str(R.string.scan_name, SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.ROOT).format(Date())) + ".pdf"
    suspend fun images(): List<File> { val p = pages; val n = name().removeSuffix(".pdf"); return withContext(Dispatchers.IO) { val d = newFolder(hub); p.mapIndexed { i, x -> File(d, if (p.size == 1) "$n.jpg" else "$n - ${i + 1}.jpg").also { scanToImage(x, it) } } } }
    /** Un PDF nuovo ogni volta: chi lo riceve può averlo ancora aperto. */
    suspend fun pdf(name: String): File { val p = pages; return withContext(Dispatchers.IO) { File(newFolder(hub), name).also { scansToPdf(p, it) } } }
}
