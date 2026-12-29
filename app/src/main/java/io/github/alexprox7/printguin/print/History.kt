// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.print

import android.content.Context
import androidx.core.content.edit
import io.github.alexprox7.printguin.doc.Placed
import io.github.alexprox7.printguin.doc.Signature
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

private const val INDEX = "stampa.json"
private const val MOST = 20
private const val MAX_BYTES = 100L * 1024 * 1024

/** Una stampa riuscita, con i suoi file e le sue impostazioni. */
class Past(val dir: File, val name: String, val files: List<File>, val placed: List<Placed>, val time: Long, private val set: Preset, private val pages: List<Int>, private val turns: Map<Int, Int>) {
    /** Le stesse impostazioni di allora, adattate alla stampante di adesso. */
    fun on(s: Settings) = set.on(s).copy(pages = pages.filter { it in s.pages }.ifEmpty { s.pages }, turns = turns)
}

/** Le ultime stampe, nella memoria privata dell'app: fuori dai backup, si eliminano da sole. */
class History(context: Context) {
    val root = File(context.filesDir, "stampe")
    private val prefs = context.getSharedPreferences("stampe", Context.MODE_PRIVATE)
    var on: Boolean get() = prefs.getBoolean("conserva", true); set(v) = prefs.edit { putBoolean("conserva", v) }
    var days: Int get() = prefs.getInt("giorni", 10).coerceIn(1, 365); set(v) = prefs.edit { putInt("giorni", v) }

    /** Lo stesso documento stampato di nuovo prende il posto di prima. */
    @Synchronized fun add(name: String, files: List<File>, s: Settings, placed: List<Placed>) {
        if (!on || files.sumOf { it.length() } > MAX_BYTES) return
        val from = files[0].path; val d = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
        try {
            val names = files.mapIndexed { i, f -> "$i.pdf".also { f.copyTo(File(d, it)) } }
            val o = JSONObject().put("name", name).put("from", from).put("files", JSONArray(names)).put("set", Preset.write(listOf(Preset("", s))))
                .put("pages", JSONArray(s.pages)).put("turns", JSONObject(s.turns.mapKeys { "${it.key}" })).put("placed", JSONArray(placed.map(::write)))
            val old = root.listFiles().orEmpty().filter { it != d && runCatching { JSONObject(File(it, INDEX).readText()).getString("from") }.getOrNull() == from }
            val t = File(d, "$INDEX.tmp"); t.writeText(o.toString()); if (!t.renameTo(File(d, INDEX))) throw java.io.IOException(INDEX)
            old.forEach { it.deleteRecursively() }
            list().drop(MOST).forEach { it.dir.deleteRecursively() }
        } catch (e: Exception) { d.deleteRecursively() }
    }

    /** I file da aprire stanno in [to]: eliminare la voce non deve togliere il documento da sotto gli occhi. */
    @Synchronized fun copy(p: Past, to: File): List<File> {
        val l = p.files.map { f -> File(to, f.name).also { f.copyTo(it, true) } }; val i = File(p.dir, INDEX)
        val o = JSONObject(i.readText()).put("from", l[0].path); i.writeText(o.toString()); i.setLastModified(p.time); return l
    }

    fun list(): List<Past> = root.listFiles().orEmpty().mapNotNull { d -> runCatching {
        val i = File(d, INDEX); val o = JSONObject(i.readText()); val f = o.getJSONArray("files").let { a -> List(a.length()) { File(d, File(a.getString(it)).name) } }
        if (f.isEmpty() || !f.all { it.exists() }) return@runCatching null
        val pages = o.getJSONArray("pages").let { a -> List(a.length()) { a.getInt(it) } }; val turns = o.getJSONObject("turns").let { t -> t.keys().asSequence().associate { it.toInt() to t.getInt(it) } }
        Past(d, o.getString("name"), f, o.getJSONArray("placed").let { a -> List(a.length()) { read(a.getJSONObject(it)) } }, i.lastModified(), Preset.read(o.getString("set")).first(), pages, turns)
    }.getOrNull() }.sortedByDescending { it.time }

    fun left(p: Past, now: Long = System.currentTimeMillis()) = (days - TimeUnit.MILLISECONDS.toDays(now - p.time)).toInt().coerceIn(0, days)

    @Synchronized fun purge(now: Long = System.currentTimeMillis()) {
        root.listFiles().orEmpty().filter { d -> File(d, INDEX).let { if (it.exists()) it.lastModified() < now - TimeUnit.DAYS.toMillis(days.toLong()) else true } }.forEach { it.deleteRecursively() }
    }

    private fun write(p: Placed) = JSONObject().put("page", p.page).put("turns", p.turns).put("x", p.x).put("y", p.y).put("width", p.width)
        .put("id", p.signature.id).put("height", p.signature.height.toDouble()).put("text", p.signature.text ?: JSONObject.NULL).put("strokes", p.signature.strokes.joinToString("\n") { it.joinToString(" ") })
    private fun read(o: JSONObject) = Placed(Signature(o.getString("id"), o.getString("strokes").lines().filter { it.isNotEmpty() }.map { l -> l.split(' ').map(String::toFloat) }, o.getDouble("height").toFloat(), if (o.isNull("text")) null else o.getString("text")),
        o.getInt("page"), o.getInt("turns"), o.getDouble("x"), o.getDouble("y"), o.getDouble("width"))
}
