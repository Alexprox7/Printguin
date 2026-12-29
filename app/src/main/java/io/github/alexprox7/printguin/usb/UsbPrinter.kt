// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.usb

import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.str
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.*
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.alexprox7.printguin.print.Caps
import io.github.alexprox7.printguin.print.JOB_NAME
import io.github.alexprox7.printguin.print.LinkException
import io.github.alexprox7.printguin.print.PrinterLink
import io.github.alexprox7.printguin.print.Reason
import io.github.alexprox7.printguin.print.pclCaps
import io.github.alexprox7.printguin.net.Address
import io.github.alexprox7.printguin.net.Dial
import io.github.alexprox7.printguin.net.capsOf
import io.github.alexprox7.printguin.net.describe
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.TimeoutException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Nome fisso della stampante sul cavo. */
const val USB = "usb"

sealed interface PrinterState {
    val name: String? get() = null
    data object Missing : PrinterState
    data class NeedsPermission(override val name: String) : PrinterState
    data class Unsupported(override val name: String, val wifi: Boolean = false) : PrinterState
    data class Ready(override val name: String, val wifi: Boolean = false, val id: String = USB, val caps: Caps = Caps()) : PrinterState
}

/** Risposta IEEE 1284: "MFG:Brother;CMD:PJL,HBP,URF;MDL:MFC-L2700DW series;…" */
fun parseDeviceId(id: String): Map<String, String> = id.split(';').mapNotNull {
    val i = it.indexOf(':'); if (i < 0) null else it.substring(0, i).trim().uppercase() to it.substring(i + 1).trim()
}.toMap()

/** Le stampanti che brlaser sa usare: Brother con linguaggio HBP o della famiglia "Laser Type1". */
fun isSupported(id: Map<String, String>): Boolean {
    val brand = id["MFG"] ?: id["MANUFACTURER"] ?: return false
    val languages = (id["CMD"] ?: id["COMMAND SET"]).orEmpty().split(',').map { it.trim() }
    return brand.equals("Brother", ignoreCase = true) && ("HBP" in languages || id["CID"] == "Brother Laser Type1")
}

private val PCL5 = Regex("PCL( ?5[CE]?)?", RegexOption.IGNORE_CASE)

/** Cosa si può mandare direttamente a questa stampante (cavo o porta 9100), o null se non conosciamo il suo linguaggio. */
fun rawCaps(id: Map<String, String>): Caps? {
    if (isSupported(id)) return Caps()
    val languages = (id["CMD"] ?: id["COMMAND SET"]).orEmpty().split(',').map { it.trim() }
    return if (languages.any(PCL5::matches)) pclCaps(languages.any { it.equals("PJL", true) }) else null
}

/** "Brother MFC-L2700DW", o null se l'identità non dice il modello. */
fun printerName(id: Map<String, String>): String? = (id["MDL"] ?: id["MODEL"])?.removeSuffix(" series")?.let { listOfNotNull(id["MFG"] ?: id["MANUFACTURER"], it).joinToString(" ") }

val PAPER_OUT get() = str(R.string.paper_out)

/** Avviso dal registro di stato USB (GET_PORT_STATUS), o null se tutto va bene. */
fun portWarning(status: Int): String? = when {
    status and 0x20 != 0 -> PAPER_OUT
    status and 0x08 == 0 -> str(R.string.printer_problem)
    else -> null
}

/** Mette [tag] al posto del nome del lavoro nel primo blocco, per riconoscere la conferma di questo foglio e non di un altro. */
fun tagJob(block: ByteArray, length: Int, tag: String): Boolean {
    require(tag.length == JOB_NAME.length)
    val at = String(block, 0, length, Charsets.ISO_8859_1).indexOf("NAME=\"1/$JOB_NAME\"")
    if (at < 0) return false
    tag.toByteArray(Charsets.ISO_8859_1).copyInto(block, at + 8)
    return true
}

/** Esito in una risposta come `@PJL USTATUS JOB END NAME="1/123456789" PAGES=2 RESULT=OK`; null se il lavoro [tag] non è finito. */
fun jobResult(replies: String, tag: String): Boolean? =
    Regex("USTATUS JOB\\s+END\\s+NAME=\"1/$tag\"([^\\f]*)\\f").find(replies)?.let { Regex("RESULT=OK\\b").containsMatchIn(it.groupValues[1]) }

private const val UEL = "\u001b%-12345X"

fun pjl(vararg commands: String) = (UEL + "@PJL\r\n" + commands.joinToString("") { "@PJL $it\r\n" } + UEL).toByteArray()

/** Codice casuale lungo quanto [JOB_NAME]. */
fun newTag() = "%09d".format(java.util.Locale.ROOT, Random.nextInt(1_000_000_000))

class UsbPrinter(private val context: Context) {
    private val usb = context.getSystemService(UsbManager::class.java)
    private val _state = MutableStateFlow<PrinterState>(PrinterState.Missing)
    val state: StateFlow<PrinterState> = _state
    val phoneHasUsbHost = context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
    private var answer: CompletableDeferred<Boolean>? = null
    /** Le domande alla stampante si fanno una volta per collegamento, mai durante una stampa. */
    @Volatile private var known: Pair<String, PrinterState>? = null
    /** Una sola conversazione alla volta con la stampante. */
    private val lock = ReentrantLock()

    init {
        val permission = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { answer?.complete(device()?.let(usb::hasPermission) == true); refresh() }
        }
        val cable = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { if (i.action == UsbManager.ACTION_USB_DEVICE_DETACHED) { known = null; if (device() == null) answer?.complete(false) }; refresh() }
        }
        ContextCompat.registerReceiver(context, permission, IntentFilter(PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED)
        ContextCompat.registerReceiver(context, cable, IntentFilter(UsbManager.ACTION_USB_DEVICE_ATTACHED).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }, ContextCompat.RECEIVER_EXPORTED)
        refresh()
    }

    private fun UsbDevice.printerInterface(): UsbInterface? = (0 until interfaceCount).map(::getInterface)
        .filter { it.interfaceClass == UsbConstants.USB_CLASS_PRINTER && it.interfaceSubclass == 1 && it.interfaceProtocol in 1..2 && it.out() != null }
        .maxByOrNull { it.interfaceProtocol }                     // 2 = bidirezionale

    private fun UsbInterface.bulk(direction: Int): UsbEndpoint? = (0 until endpointCount).map(::getEndpoint)
        .firstOrNull { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == direction }
    private fun UsbInterface.out() = bulk(UsbConstants.USB_DIR_OUT)

    /** Interfacce IPP su USB (class 7/1/4): la stampante si comporta sul cavo come in rete. */
    private fun UsbDevice.ippInterfaces() = (0 until interfaceCount).map(::getInterface).filter { it.interfaceClass == UsbConstants.USB_CLASS_PRINTER && it.interfaceSubclass == 1 && it.interfaceProtocol == 4 && it.out() != null && it.bulk(UsbConstants.USB_DIR_IN) != null }.distinctBy { it.id }

    private val taken = mutableSetOf<Int>()

    /** Una "connessione" IPP sul cavo. Ogni interfaccia ne regge una alla volta. */
    val dial: Dial = { _, _ ->
        val d = device() ?: throw LinkException(Reason.CABLE)
        if (!usb!!.hasPermission(d)) throw LinkException(Reason.PERMISSION)
        val i = synchronized(taken) { d.ippInterfaces().firstOrNull { it.id !in taken }?.also { taken += it.id } } ?: throw IOException("interfacce occupate")
        fun free() { synchronized(taken) { taken -= i.id } }
        val c = usb.openDevice(d)
        if (c == null || !c.claimInterface(i, true) || (i.alternateSetting != 0 && !c.setInterface(i))) { c?.close(); free(); throw LinkException(Reason.CABLE) }
        UsbSocket(c, i.bulk(UsbConstants.USB_DIR_IN)!!, i.out()!!) { c.releaseInterface(i); c.close(); free() }
    }

    private fun device(): UsbDevice? = usb?.deviceList?.values?.firstOrNull { it.printerInterface() != null || it.ippInterfaces().isNotEmpty() }

    /** Interroga la stampante in sottofondo: può metterci un paio di secondi. */
    fun refresh() { thread { lock.withLock(::check) } }

    private fun check() {
        val d = device()
        if (d == null) { known = null; _state.value = PrinterState.Missing; return }
        val fallback = listOfNotNull(d.manufacturerName, d.productName).joinToString(" ").ifBlank { str(R.string.usb_printer) }
        if (!usb.hasPermission(d)) { _state.value = PrinterState.NeedsPermission(fallback); return }
        known?.takeIf { it.first == d.deviceName }?.let { _state.value = it.second; return }
        // Una stampante che si sta svegliando può non rispondere subito: non va scambiata per un modello sconosciuto.
        var id = emptyMap<String, String>()
        if (d.printerInterface() != null) for (attempt in 0 until 3) { id = runCatching { open(d) { c, i -> deviceId(c, i) } }.getOrDefault(emptyMap()); if (id.isNotEmpty()) break; Thread.sleep(500) }
        var name = printerName(id) ?: fallback
        // Prima il driver incluso, poi lo standard IPP sul cavo, infine PCL come farebbe un computer.
        val ipp = if (isSupported(id) || d.ippInterfaces().isEmpty()) null else runCatching { describe(Address("localhost"), dial) }.getOrNull()
        if (id.isEmpty()) ipp?.texts("printer-make-and-model")?.firstOrNull()?.let { name = it }
        val caps = ipp?.let(::capsOf)?.takeIf { it.stream != null } ?: rawCaps(id)
        val s = if (caps != null) PrinterState.Ready(name, caps = caps) else PrinterState.Unsupported(name)
        if (id.isNotEmpty() || caps != null) known = d.deviceName to s
        _state.value = s
    }

    suspend fun requestPermission(): Boolean {
        val d = device() ?: return false
        if (usb.hasPermission(d)) return true
        answer?.complete(false)
        val wait = CompletableDeferred<Boolean>(); answer = wait
        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0   // il sistema aggiunge l'esito
        usb.requestPermission(d, PendingIntent.getBroadcast(context, 0, Intent(PERMISSION).setPackage(context.packageName), mutable))
        val ok = wait.await()
        withContext(Dispatchers.IO) { lock.withLock(::check) }      // chi stampa subito dopo deve già sapere se è supportata
        return ok
    }

    private inline fun <T> open(d: UsbDevice, block: (UsbDeviceConnection, UsbInterface) -> T): T {
        val i = d.printerInterface() ?: throw LinkException(Reason.CABLE)
        val c = usb.openDevice(d) ?: throw LinkException(Reason.CABLE)
        try {
            if (!c.claimInterface(i, true)) throw LinkException(Reason.CABLE, "interfaccia occupata")
            if (i.alternateSetting != 0) c.setInterface(i)
            return block(c, i)
        } finally { c.releaseInterface(i); c.close() }
    }

    private fun deviceId(c: UsbDeviceConnection, i: UsbInterface): Map<String, String> {
        val b = ByteArray(1024)
        val n = c.controlTransfer(0xA1, 0, 0, (i.id shl 8) or i.alternateSetting, b, b.size, 2000)
        return if (n <= 2) emptyMap() else parseDeviceId(String(b, 2, n - 2, Charsets.ISO_8859_1))
    }

    /** Per fogli preparati con [caps]: se nel frattempo al cavo c'è un'altra stampante, non riceve nulla. */
    fun link(caps: Caps) = object : PrinterLink { override suspend fun send(data: File, last: Boolean, onWait: (String?) -> Unit) = send(caps, data, last, onWait) }

    private suspend fun send(caps: Caps, data: File, last: Boolean, onWait: (String?) -> Unit): Boolean = withContext(Dispatchers.IO) {
        val d = device() ?: throw LinkException(Reason.CABLE)
        if (!requestPermission()) throw LinkException(Reason.PERMISSION)
        lock.withLock {
            check()
            when (val now = _state.value) { is PrinterState.Ready -> if (now.caps != caps) throw LinkException(Reason.UNSUPPORTED); is PrinterState.Unsupported -> throw LinkException(Reason.UNSUPPORTED); else -> throw LinkException(Reason.CABLE) }
            open(d) { c, i ->
            val request = UsbRequest()
            if (!request.initialize(c, i.out())) throw LinkException(Reason.CABLE)
            var pending = false
            val tag = newTag()
            var tagged: Boolean? = null
            try {
                data.inputStream().use { input ->
                    val bytes = ByteArray(16384)                 // il massimo per richiesta prima di Android 9
                    while (true) {
                        val n = input.read(bytes); if (n < 0) break
                        if (tagged == null) tagged = tagJob(bytes, n, tag)
                        var at = 0
                        while (at < n) {
                            val chunk = ByteBuffer.allocateDirect(n - at).put(bytes, at, n - at).apply { flip() }
                            if (!request.queue(chunk)) throw LinkException(Reason.CABLE)
                            pending = true
                            var warned = false
                            // La richiesta resta in coda mentre si aspetta: a carta finita non si perde né si ripete nulla.
                            while (pending) {
                                coroutineContext.ensureActive()
                                try {
                                    if (c.requestWait(1000) == null) throw LinkException(Reason.CABLE)
                                    pending = false
                                } catch (e: TimeoutException) {
                                    if (d.deviceName !in usb.deviceList) throw LinkException(Reason.CABLE)
                                    val w = warning(c, i); onWait(w); warned = w != null
                                }
                            }
                            if (warned) onWait(null)
                            if (chunk.position() == 0) throw LinkException(Reason.CABLE)
                            at += chunk.position()
                        }
                    }
                }
            } finally { if (pending) request.cancel(); request.close() }
            last && tagged == true && awaitPrinted(coroutineContext, d, c, i, tag, onWait)
        } }
    }

    private fun warning(c: UsbDeviceConnection, i: UsbInterface): String? {
        val s = ByteArray(1)
        return if (c.controlTransfer(0xA1, 1, 0, i.id, s, 1, 1000) == 1) portWarning(s[0].toInt()) else null
    }

    /**
     * La Brother accetta un foglio intero in un decimo di secondo e segnala la carta finita solo dopo quasi due:
     * finito l'invio bisogna restare in ascolto. "Pronto" non basta, lo dice anche mentre stampa.
     */
    private fun awaitPrinted(job: CoroutineContext, d: UsbDevice, c: UsbDeviceConnection, i: UsbInterface, tag: String, onWait: (String?) -> Unit): Boolean {
        val input = i.bulk(UsbConstants.USB_DIR_IN) ?: return false
        fun ask(command: String) = pjl(command).let { c.bulkTransfer(i.out(), it, it.size, 3000) == it.size }
        if (!ask("USTATUS JOB=ON")) return false
        val request = UsbRequest()
        if (!request.initialize(c, input)) return false
        var queued = false; val replies = StringBuilder(); var quiet = 0; var shown: String? = null
        try {
            while (quiet < 120) {                            // due minuti senza avvisi né conferma: si dice solo "inviato"
                job.ensureActive()
                val buffer = ByteBuffer.allocateDirect(4096)
                if (!request.queue(buffer)) return false
                queued = true
                while (queued && quiet < 120) {
                    job.ensureActive()
                    try {
                        if (c.requestWait(1000) == null) throw LinkException(Reason.CABLE)
                        queued = false
                    } catch (e: TimeoutException) {
                        if (d.deviceName !in usb.deviceList) throw LinkException(Reason.CABLE)
                        val w = warning(c, i)
                        if (w != shown) { onWait(w); shown = w }
                        quiet = if (w == null) quiet + 1 else 0
                    }
                }
                if (queued) return false
                buffer.flip()
                if (!buffer.hasRemaining()) { Thread.sleep(200); quiet++ }        // niente delay: il blocco appartiene a questo thread. Risposta vuota: alcune stampanti ne mandano di continuo
                replies.append(ByteArray(buffer.remaining()).also(buffer::get).toString(Charsets.ISO_8859_1))
                jobResult(replies.toString(), tag)?.let { return it }
                if (replies.length > 8192) replies.delete(0, replies.length - 4096)
            }
            return false
        } finally {
            if (queued) request.cancel()
            request.close(); if (shown != null) onWait(null); ask("USTATUSOFF")
        }
    }

    private companion object { const val PERMISSION = "io.github.alexprox7.printguin.USB_PERMISSION" }
}
