// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.scan

import android.util.Xml
import io.github.alexprox7.printguin.net.Address
import io.github.alexprox7.printguin.net.Dial
import io.github.alexprox7.printguin.net.http
import java.io.File
import java.io.IOException
import org.xmlpull.v1.XmlPullParser

/** Cosa sa fare una sorgente: misure massime in trecentesimi di pollice, risoluzioni, modi. */
class EsclInput(var w: Int = 2550, var h: Int = 3508) { val dpis = sortedSetOf<Int>(); val modes = mutableSetOf<String>(); var min = 0; var max = 0
    fun dpi(want: Int) = if (max > 0) want.coerceIn(min, max) else dpis.minByOrNull { kotlin.math.abs(it - want) } ?: 300
}
class EsclCaps(val name: String?, val version: String, val inputs: Map<Source, EsclInput>)

private val INPUTS = mapOf("PlatenInputCaps" to Source.GLASS, "AdfSimplexInputCaps" to Source.FEEDER, "AdfDuplexInputCaps" to Source.FEEDER_BOTH)

fun parseEscl(xml: String): EsclCaps {
    val p = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true); setInput(xml.reader()) }
    val path = ArrayDeque<String>(); var name: String? = null; var version = "2.0"; val inputs = linkedMapOf<Source, EsclInput>()
    while (true) when (p.next()) {
        XmlPullParser.END_DOCUMENT -> break
        XmlPullParser.START_TAG -> { path.addLast(p.name); INPUTS[p.name]?.let { inputs[it] = EsclInput() } }
        XmlPullParser.END_TAG -> path.removeLast()
        XmlPullParser.TEXT -> {
            val t = p.text.trim(); if (t.isEmpty()) continue
            val here = path.last(); val up = path.getOrNull(path.size - 2); val n = t.toIntOrNull() ?: 0
            if (here == "MakeAndModel") name = t else if (here == "Version" && path.size == 2) version = t
            val i = path.firstNotNullOfOrNull { INPUTS[it] }?.let(inputs::get) ?: continue
            when (here) {
                "MaxWidth" -> i.w = n; "MaxHeight" -> i.h = n; "ColorMode" -> i.modes += t
                "XResolution" -> if (up == "DiscreteResolution") i.dpis += n
                "Min" -> if (up == "XResolutionRange") i.min = n
                "Max" -> if (up == "XResolutionRange") i.max = n
            }
        }
    }
    return EsclCaps(name, version, inputs)
}

/** Il foglio più grande che si chiede: A4 o Letter, non i due metri che certi alimentatori dichiarano. */
private const val MAX_W = 2550; private const val MAX_H = 3508

fun esclSettings(c: EsclCaps, from: Source, q: Quality): String {
    val i = c.inputs.getValue(from); val dpi = i.dpi(q.dpi)
    val mode = if (q.grey && ("Grayscale8" in i.modes || "RGB24" !in i.modes)) "Grayscale8" else "RGB24"
    return """<?xml version="1.0" encoding="UTF-8"?>
<scan:ScanSettings xmlns:scan="http://schemas.hp.com/imaging/escl/2011/05/03" xmlns:pwg="http://www.pwg.org/schemas/2010/12/sm"><pwg:Version>${c.version.filter { it.isDigit() || it == '.' }}</pwg:Version><scan:Intent>${if (q == Quality.PHOTO) "Photo" else "Document"}</scan:Intent><pwg:ScanRegions><pwg:ScanRegion><pwg:ContentRegionUnits>escl:ThreeHundredthsOfInches</pwg:ContentRegionUnits><pwg:Height>${minOf(i.h, MAX_H)}</pwg:Height><pwg:Width>${minOf(i.w, MAX_W)}</pwg:Width><pwg:XOffset>0</pwg:XOffset><pwg:YOffset>0</pwg:YOffset></pwg:ScanRegion></pwg:ScanRegions><pwg:InputSource>${if (from == Source.GLASS) "Platen" else "Feeder"}</pwg:InputSource>${if (from == Source.GLASS) "" else "<scan:Duplex>${from == Source.FEEDER_BOTH}</scan:Duplex>"}<scan:ColorMode>$mode</scan:ColorMode><scan:XResolution>$dpi</scan:XResolution><scan:YResolution>$dpi</scan:YResolution><pwg:DocumentFormat>image/jpeg</pwg:DocumentFormat><scan:DocumentFormatExt>image/jpeg</scan:DocumentFormatExt></scan:ScanSettings>"""
}

/** Lo standard della scansione senza driver (AirScan, Mopria): quasi tutte le multifunzione recenti. */
class EsclScanner(private val at: Address, private val caps: EsclCaps, private val dial: Dial, private val pause: Long = 1000) : Scanner {
    override val id = at.host
    override val name = caps.name ?: at.host
    override val sources = caps.inputs.keys.toList()

    override fun scan(q: Quality, from: Source, dir: File, cancelled: () -> Boolean, onPage: (ScanPage) -> Unit) = try {
        val start = http(at, dial, "POST", "/${at.path}/ScanJobs", esclSettings(caps, from, q).toByteArray(), 30_000)
        if (start.status != 201) throw ScanException(when (start.status) { 503 -> ScanProblem.BUSY; 409 -> if (from == Source.GLASS) ScanProblem.REFUSED else ScanProblem.EMPTY; else -> ScanProblem.REFUSED }, "HTTP ${start.status}")
        // L'indirizzo del lavoro a volte nomina un altro host: conta solo il percorso, si resta sullo scanner scelto.
        val job = start.headers["location"]?.let { it.substringAfter("://").let { r -> if (r == it) it else "/" + r.substringAfter('/', "") } }?.trimEnd('/')?.takeIf { it.startsWith("/") && ' ' !in it } ?: throw ScanException(ScanProblem.REFUSED, "nessun lavoro")
        var count = 0; var waits = 0
        try {
            while (!cancelled()) {
                val f = pageFile(dir); val r = http(at, dial, "GET", "$job/NextDocument", null, 120_000, f)
                if (r.status == 503 && waits++ < 90) { Thread.sleep(pause); continue }
                if (r.status != 200) { f.delete(); if (count == 0) throw ScanException(if (from == Source.GLASS) ScanProblem.REFUSED else ScanProblem.EMPTY, "HTTP ${r.status}"); break }
                if (cancelled() || jpegInfo(f) == null) { f.delete(); if (cancelled()) break; throw ScanException(ScanProblem.REFUSED, "immagine non valida") }
                waits = 0; onPage(ScanPage(f, caps.inputs.getValue(from).dpi(q.dpi))); if (++count >= 500) break
            }
        } finally { if (cancelled() || count == 0) runCatching { http(at, dial, "DELETE", job) } }
    } catch (e: IOException) { throw if (e is ScanException) e else ScanException(ScanProblem.NETWORK, e.message) }

    companion object {
        fun find(at: Address, dial: Dial): EsclScanner? = runCatching {
            val r = http(at, dial, "GET", "/${at.path}/ScannerCapabilities"); if (r.status != 200) return null
            parseEscl(String(r.body)).takeIf { it.inputs.isNotEmpty() }?.let { EsclScanner(at, it, dial) }
        }.getOrNull()
    }
}
