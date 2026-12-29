// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.scan

import android.content.Context
import androidx.core.content.edit
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

private const val INDEX = "pagine.json"

class Kept(val dir: File, val pages: List<ScanPage>, val time: Long)

/** Le scansioni conservate nella memoria privata dell'app: fuori dalla galleria e dai backup. */
class Archive(context: Context) {
    val root = File(context.filesDir, "scansioni")
    private val prefs = context.getSharedPreferences("scansioni", Context.MODE_PRIVATE)
    var on: Boolean get() = prefs.getBoolean("conserva", true); set(v) = prefs.edit { putBoolean("conserva", v) }
    var days: Int get() = prefs.getInt("giorni", 10).coerceIn(1, 365); set(v) = prefs.edit { putInt("giorni", v) }
    var crop: Boolean get() = prefs.getBoolean("ritaglio", true); set(v) = prefs.edit { putBoolean("ritaglio", v) }
    var clean: Boolean get() = prefs.getBoolean("pulizia", true); set(v) = prefs.edit { putBoolean("pulizia", v) }
    var cleanCopies: Boolean get() = prefs.getBoolean("pulizia-copie", true); set(v) = prefs.edit { putBoolean("pulizia-copie", v) }

    fun newDir() = File(root, UUID.randomUUID().toString()).apply { mkdirs() }

    /** Scrive l'elenco delle pagine e toglie i file che nessuna usa più. Senza pagine sparisce tutto. */
    fun save(dir: File, pages: List<ScanPage>) {
        if (dir.parentFile != root) return
        if (pages.isEmpty()) { dir.deleteRecursively(); return }
        val t = File(dir, "$INDEX.tmp"); t.writeText(write(pages)); if (!t.renameTo(File(dir, INDEX))) return
        fun all(l: List<ScanPage>): List<String> = l.flatMap { all(it.before) + it.jpeg.name }
        val used = all(pages).toSet() + INDEX; dir.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
    }

    fun list(): List<Kept> = root.listFiles().orEmpty().mapNotNull { d ->
        val i = File(d, INDEX); val p = runCatching { read(d, JSONArray(i.readText())) }.getOrNull()?.filter { it.jpeg.exists() }
        if (p.isNullOrEmpty()) null else Kept(d, p, i.lastModified())
    }.sortedByDescending { it.time }

    /** I giorni che restano, contati dall'ultima modifica. */
    fun left(k: Kept, now: Long = System.currentTimeMillis()) = (days - TimeUnit.MILLISECONDS.toDays(now - k.time)).toInt().coerceIn(0, days)

    /** Elimina le scansioni scadute, tranne quella aperta. */
    fun purge(open: File? = null, now: Long = System.currentTimeMillis()) {
        val limit = now - TimeUnit.DAYS.toMillis(days.toLong())
        root.listFiles().orEmpty().filter { d -> d != open && File(d, INDEX).let { if (it.exists()) it.lastModified() < limit else d.lastModified() < now - TimeUnit.DAYS.toMillis(1) } }.forEach { it.deleteRecursively() }
    }

    private fun write(l: List<ScanPage>): String = array(l).toString()
    private fun array(l: List<ScanPage>): JSONArray = JSONArray(l.map { JSONObject().put("file", it.jpeg.name).put("dpi", it.dpi).put("turns", it.turns).put("before", array(it.before)) })
    private fun read(d: File, a: JSONArray): List<ScanPage> = List(a.length()) { i -> a.getJSONObject(i).run { ScanPage(File(d, File(getString("file")).name), getInt("dpi"), getInt("turns"), read(d, getJSONArray("before"))) } }
}
