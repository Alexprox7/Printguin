// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.net

import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.usb.isSupported
import io.github.alexprox7.printguin.usb.parseDeviceId
import io.github.alexprox7.printguin.usb.rawCaps
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToInt

/** Dove risponde una stampante IPP. */
data class Address(val host: String, val port: Int = 631, val path: String = "ipp/print", val tls: Boolean = false) {
    val inUrl get() = if (':' in host) "[${host.substringBefore('%')}]" else host
    val uri get() = "${if (tls) "ipps" else "ipp"}://$inUrl:$port/$path"
    fun open(dial: Dial) = dial(host, port).let { if (tls) Tls.wrap(it, host, port) else it }
}

/** Da ciò che una persona scrive: `192.168.1.50`, `stampante.local:631`, `ipp://…/ipp/print`. Null se non è un indirizzo. */
fun parseAddress(text: String): Address? =
    Regex("(?:(ipps?|https?)://)?([A-Za-z0-9][A-Za-z0-9._-]*)(?::(\\d{1,5}))?(?:/(\\S*))?", RegexOption.IGNORE_CASE).matchEntire(text.trim())?.destructured?.let { (kind, h, p, r) ->
        val port = if (p.isEmpty()) (if (kind.equals("https", true)) 443 else 631) else p.toInt()
        if (port !in 1..65535) null else Address(h, port, r.trim('/').ifEmpty { "ipp/print" }, kind.endsWith("s", true))
    }

const val PRINT_JOB = 0x02; const val CANCEL_JOB = 0x08; const val GET_JOB = 0x09; const val GET_PRINTER = 0x0B
const val TEXT_KEYWORD = 0x44; const val TEXT_ENUM = 0x23

/** Un attributo da inviare: etichetta IPP, nome, valori (testo o numeri). */
class Attr(val tag: Int, val name: String, vararg val values: Any)

class IppReply(val status: Int, private val all: Map<String, List<Any>>) {
    val ok get() = status < 0x100
    fun texts(name: String) = all[name].orEmpty().filterIsInstance<String>()
    fun ints(name: String) = all[name].orEmpty().filterIsInstance<Int>()
    fun yes(name: String) = all[name]?.firstOrNull() == true
    fun without(name: String) = all - name
}

fun ippRequest(op: Int, at: Address, operation: List<Attr>, job: List<Attr> = emptyList()): ByteArray = ByteArrayOutputStream().also { b ->
    DataOutputStream(b).run {
        fun put(a: Attr) = a.values.forEachIndexed { i, v ->
            val name = if (i == 0) a.name.toByteArray() else ByteArray(0)
            writeByte(a.tag); writeShort(name.size); write(name)
            if (v is Int) { writeShort(4); writeInt(v) } else { val t = v.toString().toByteArray(); writeShort(t.size); write(t) }
        }
        write(byteArrayOf(1, 1)); writeShort(op); writeInt(1); writeByte(1)
        put(Attr(0x47, "attributes-charset", "utf-8")); put(Attr(0x48, "attributes-natural-language", "en")); put(Attr(0x45, "printer-uri", at.uri))
        operation.forEach(::put)
        if (job.isNotEmpty()) { writeByte(2); job.forEach(::put) }
        writeByte(3)
    }
}.toByteArray()

fun parseIpp(body: ByteArray): IppReply = try {
    val b = ByteBuffer.wrap(body); b.getShort(); val status = b.getShort().toInt() and 0xffff; b.getInt()
    val all = LinkedHashMap<String, MutableList<Any>>(); var name = ""
    fun bytes() = ByteArray(b.getShort().toInt() and 0xffff).also { b.get(it) }
    while (b.hasRemaining()) {
        val tag = b.get().toInt() and 0xff
        if (tag == 3) break
        if (tag < 0x10) continue
        bytes().let { if (it.isNotEmpty()) name = String(it) }
        val v = bytes()
        val value: Any = when (tag) {
            0x21, 0x23 -> ByteBuffer.wrap(v).getInt()
            0x22 -> v[0].toInt() != 0
            0x32 -> ByteBuffer.wrap(v).getInt().let { if (v[8].toInt() == 4) (it * 2.54).roundToInt() else it }      // risoluzione, in punti per pollice
            0x35, 0x36 -> ByteBuffer.wrap(v).let { w -> val skip = 2 + w.getShort(0); String(v, skip + 2, w.getShort(skip).toInt()) }      // testo con la lingua davanti
            in 0x40..0x4f -> String(v)
            else -> continue
        }
        all.getOrPut(name) { mutableListOf() } += value
    }
    IppReply(status, all)
} catch (e: RuntimeException) { throw IOException("risposta IPP non valida", e) }

private const val MAX_REPLY = 1 shl 20

/** Corpo di una risposta HTTP riuscita. */
fun readHttp(input: InputStream): ByteArray = readReply(input).let { if (it.status != 200) throw IOException("HTTP ${it.status}"); it.body }

class HttpReply(val status: Int, val headers: Map<String, String>, val body: ByteArray)

private const val MAX_FILE = 256 shl 20

/** Con [file] il corpo di una risposta 200 finisce lì invece che in memoria. */
fun readReply(input: InputStream, file: File? = null): HttpReply {
    val d = DataInputStream(input.buffered())
    fun line(): String { val s = StringBuilder(); while (true) { val c = d.read(); if (c < 0) throw EOFException(); if (c == 10) return s.toString().trimEnd('\r'); s.append(c.toChar()); if (s.length > 8192) throw IOException("riga troppo lunga") } }
    while (true) {
        val status = line().split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("non è HTTP")
        val headers = generateSequence { line().ifEmpty { null } }.associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        if (status == 100) continue
        // Un "fatto" senza corpo né lunghezza lascerebbe ad aspettare che l'altro chiuda.
        if (status == 201 || status == 204) return HttpReply(status, headers, ByteArray(0))
        val memory = ByteArrayOutputStream(); val out = if (status == 200 && file != null) file.outputStream().buffered(1 shl 16) else memory
        var size = 0L; val max = if (out === memory) MAX_REPLY else MAX_FILE; val b = ByteArray(1 shl 14)
        fun grow(n: Int) { size += n; if (n < 0 || size > max) throw IOException("risposta troppo grande") }
        fun take(n: Int) { grow(n); var left = n; while (left > 0) { val k = minOf(left, b.size); d.readFully(b, 0, k); out.write(b, 0, k); left -= k } }
        out.use {
        if (headers["transfer-encoding"].equals("chunked", true)) while (true) { val n = line().substringBefore(';').trim().toIntOrNull(16) ?: throw IOException("blocco non valido"); if (n == 0) break; take(n); line() }
        else headers["content-length"]?.toIntOrNull()?.let(::take) ?: run { while (true) { val n = d.read(b); if (n < 0) break; grow(n); out.write(b, 0, n) } }
        }
        return HttpReply(status, headers, memory.toByteArray())
    }
}

/** Una richiesta HTTP su una connessione propria. */
fun http(at: Address, dial: Dial, method: String, path: String, body: ByteArray? = null, timeout: Int = 8000, file: File? = null): HttpReply = at.open(dial).use { s ->
    s.soTimeout = timeout
    val length = if (body == null) "" else "Content-Type: text/xml\r\nContent-Length: ${body.size}\r\n"
    s.getOutputStream().write("$method $path HTTP/1.1\r\nHost: ${at.inUrl}:${at.port}\r\n${length}Connection: close\r\n\r\n".toByteArray() + (body ?: ByteArray(0)))
    readReply(s.getInputStream(), file)
}

fun httpHead(at: Address, length: String) = "POST /${at.path} HTTP/1.1\r\nHost: ${at.inUrl}:${at.port}\r\nContent-Type: application/ipp\r\n$length\r\nConnection: close\r\n\r\n".toByteArray()

/** Domanda e risposta su una connessione propria. */
fun ask(at: Address, dial: Dial, op: Int, operation: List<Attr>): IppReply = at.open(dial).use { s ->
    s.soTimeout = 5000
    val body = ippRequest(op, at, operation)
    s.getOutputStream().write(httpHead(at, "Content-Length: ${body.size}") + body)
    parseIpp(readHttp(s.getInputStream()))
}

private val WANTED = arrayOf<Any>(
    "printer-device-id", "printer-make-and-model", "printer-uuid", "document-format-supported", "media-supported", "color-supported", "sides-supported", "print-quality-supported",
    "pwg-raster-document-resolution-supported", "pwg-raster-document-type-supported", "pwg-raster-document-sheet-back", "urf-supported",
    "media-top-margin-supported", "media-bottom-margin-supported", "media-left-margin-supported", "media-right-margin-supported",
)

fun describe(at: Address, dial: Dial): IppReply = ask(at, dial, GET_PRINTER, listOf(Attr(TEXT_KEYWORD, "requested-attributes", *WANTED))).also { if (!it.ok) throw IOException("IPP ${it.status}") }

fun deviceId(r: IppReply) = parseDeviceId(r.texts("printer-device-id").firstOrNull().orEmpty())

private val MEDIA_SIZE = Regex("_([\\d.]+)x([\\d.]+)(mm|in)$")

/** Le carte che conosciamo, con il nome che usa la stampante. */
private fun media(names: List<String>): Map<Paper, String> = buildMap {
    for (n in names) {
        if (n.startsWith("custom_m")) continue                                   // limiti dei formati liberi, non carte
        val (w, h, unit) = MEDIA_SIZE.find(n)?.destructured ?: continue
        val k = if (unit == "in") 25.4 else 1.0; val mw = (w.toDoubleOrNull() ?: continue) * k; val mh = (h.toDoubleOrNull() ?: continue) * k
        ALL_PAPERS.firstOrNull { abs(it.w - mw) < 1 && abs(it.h - mh) < 1 }?.let { if (it !in this) put(it, n) }
    }
}

/** Cosa sa fare la stampante, o null se non parla nessun linguaggio che conosciamo. */
fun capsOf(r: IppReply): Caps? {
    if (isSupported(deviceId(r))) return Caps()                                  // 600 dpi con il driver incluso, meglio dei 300 via IPP
    val formats = r.texts("document-format-supported"); val urf = r.texts("urf-supported")
    val pwg = "image/pwg-raster" in formats
    if (!pwg && ("image/urf" !in formats || urf.isEmpty())) return rawCaps(deviceId(r))
    val dpis = if (pwg) r.ints("pwg-raster-document-resolution-supported") else urf.filter { it.startsWith("RS") }.flatMap { it.drop(2).split('-') }.mapNotNull { it.toIntOrNull() }
    val types = r.texts("pwg-raster-document-type-supported")
    val colour = r.yes("color-supported") && if (pwg) "srgb_8" in types else "SRGB24" in urf
    val grey = if (pwg) "sgray_8" in types || types.isEmpty() else "W8" in urf
    if (!grey && !colour) return null
    val back = if (pwg) when (r.texts("pwg-raster-document-sheet-back").firstOrNull()) { "rotated" -> Back.ROTATED; "flipped" -> Back.FLIPPED; else -> Back.NORMAL }
        else if ("DM3" in urf) Back.ROTATED else if ("DM2" in urf) Back.FLIPPED else Back.NORMAL
    val media = media(r.texts("media-supported")); if (media.isEmpty()) return null
    // Zero vuol dire "senza bordi": vale solo per certe carte, quindi si usa il margine normale.
    val margin = listOf("top", "bottom", "left", "right").maxOf { side -> r.ints("media-$side-margin-supported").filter { it > 0 }.minOrNull() ?: 423 } / 100.0
    return Caps(
        ALL_PAPERS.filter(media::containsKey), Margins(margin, margin, margin, margin), colour, "two-sided-long-edge" in r.texts("sides-supported"), 3 in r.ints("print-quality-supported"),
        Stream(!pwg, dpis.filter { it in 1..600 }.maxOrNull() ?: dpis.minOrNull() ?: 300, back, grey, media.mapKeys { it.key.id }),
    )
}
