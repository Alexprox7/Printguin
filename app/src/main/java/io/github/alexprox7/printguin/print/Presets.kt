// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.print

import org.json.JSONArray
import org.json.JSONObject

/** Impostazioni salvate con un nome. Pagine e rotazioni restano quelle del documento aperto. */
class Preset(val name: String, private val o: JSONObject) {
    constructor(name: String, s: Settings) : this(name, JSONObject().apply {
        put("paper", s.paper.id); put("fit", when (val f = s.fit) { Fit.Page -> "page"; Fit.Actual -> "actual"; Fit.Tiles -> "tiles"; is Fit.Percent -> "${f.value}" })
        s.landscape?.let { put("landscape", it) }
        put("copies", s.copies); put("duplex", s.duplex); put("contrast", s.contrast); put("toner", s.saveToner); put("colour", s.colour); put("per", s.perSheet.name)
    })

    fun on(s: Settings) = s.copy(
        paper = s.caps.papers.firstOrNull { it.id == o.optString("paper") } ?: s.paper,
        fit = when (val f = o.optString("fit")) { "page" -> Fit.Page; "tiles" -> Fit.Tiles; "actual" -> Fit.Actual; else -> f.toIntOrNull()?.let { Fit.Percent(it.coerceIn(10, 400)) } ?: s.fit },
        landscape = if (o.has("landscape")) o.optBoolean("landscape") else null,
        copies = o.optInt("copies", 1).coerceIn(1, 99), duplex = o.optBoolean("duplex"), contrast = o.optInt("contrast", 100).coerceIn(60, 160),
        saveToner = o.optBoolean("toner"), colour = o.optBoolean("colour", true),
        perSheet = PerSheet.entries.firstOrNull { it.name == o.optString("per") }?.takeIf { it != PerSheet.BOOKLET || s.caps.duplex } ?: PerSheet.ONE,
    )

    companion object {
        fun read(text: String?): List<Preset> = runCatching { JSONArray(text ?: "[]").let { a -> List(a.length()) { a.getJSONObject(it).run { Preset(getString("name"), getJSONObject("set")) } } } }.getOrDefault(emptyList())
        fun write(l: List<Preset>) = JSONArray(l.map { JSONObject().put("name", it.name).put("set", it.o) }).toString()
    }
}
