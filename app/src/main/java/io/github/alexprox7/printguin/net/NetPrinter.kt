// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.NetworkCapabilities.*
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import io.github.alexprox7.printguin.print.Caps
import io.github.alexprox7.printguin.print.PrinterLink
import io.github.alexprox7.printguin.print.Settings
import io.github.alexprox7.printguin.usb.PrinterState
import io.github.alexprox7.printguin.usb.printerName
import io.github.alexprox7.printguin.usb.rawCaps
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** La Brother in risparmio energetico ci ha messo più di quattro secondi a rispondere alla prima connessione. */
private const val WAKE_MS = 8000

/** Una stampante che ha risposto. [caps] è null se non la sappiamo usare. */
data class NetDevice(val at: Address, val id: String, val name: String, val caps: Caps?)

/** La stampante scelta resta quella anche da spenta: in ufficio non si finisce sulla prima che capita. */
fun netState(found: List<NetDevice>, chosen: String?): PrinterState {
    val d = found.firstOrNull { it.id == chosen } ?: if (chosen != null) null else found.firstOrNull { it.caps != null } ?: found.firstOrNull()
    return if (d == null) PrinterState.Missing else if (d.caps == null) PrinterState.Unsupported(d.name, wifi = true) else PrinterState.Ready(d.name, wifi = true, d.id, d.caps)
}

/** Le stampanti della rete locale: quelle che si annunciano e quelle aggiunte per indirizzo. */
class NetPrinter(context: Context) {
    val discovery = Discovery(context)
    private val networks = context.getSystemService(ConnectivityManager::class.java)
    private val prefs = context.getSharedPreferences("rete", Context.MODE_PRIVATE)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val _devices = MutableStateFlow<List<NetDevice>>(emptyList())
    val devices: StateFlow<List<NetDevice>> = _devices
    private val _state = MutableStateFlow<PrinterState>(PrinterState.Missing)
    val state: StateFlow<PrinterState> = _state
    @Volatile private var chosen: String? = prefs.getString("scelta", null)
    private val _onLan = MutableStateFlow(local().isNotEmpty())
    /** Falso con la sola rete mobile: da lì la stampante di casa non si vede. */
    val onLan: StateFlow<Boolean> = _onLan

    init {
        Tls.pins = context.getSharedPreferences("certificati", Context.MODE_PRIVATE)
        val watch = object : ConnectivityManager.NetworkCallback() {
            // Il Wi-Fi è tornato: si cerca da soli, senza che la persona debba riaprire l'app.
            override fun onAvailable(n: Network) { _onLan.value = true; refresh() }
            override fun onLost(n: Network) { if (local().none { it != n }) { _onLan.value = false; worker.execute { _devices.value = emptyList(); publish() } } }
        }
        // Senza questo, le reti senza Internet (stampante su un router isolato) verrebbero ignorate.
        val lan = NetworkRequest.Builder().removeCapability(NET_CAPABILITY_INTERNET).addTransportType(TRANSPORT_WIFI).addTransportType(TRANSPORT_ETHERNET).build()
        networks?.registerNetworkCallback(lan, watch, main)
    }

    @Suppress("DEPRECATION")
    private fun local(): List<Network> = networks?.allNetworks.orEmpty().filter { n -> networks!!.getNetworkCapabilities(n)?.let { c: NetworkCapabilities -> !c.hasTransport(TRANSPORT_VPN) && (c.hasTransport(TRANSPORT_WIFI) || c.hasTransport(TRANSPORT_ETHERNET)) } == true }

    /** Dal Wi-Fi o dal cavo di rete, non dalla VPN: alcune (Tailscale) dirottano altrove gli indirizzi di casa. */
    val dial: Dial = { h, port ->
        var failure = IOException("nessuna rete locale")
        local().firstNotNullOfOrNull { n ->
            var s: Socket? = null
            try { s = n.socketFactory.createSocket(); s.connect(InetSocketAddress(n.getByName(h), port), WAKE_MS); s } catch (e: IOException) { s?.close(); failure = e; null }
        } ?: throw failure
    }

    fun link(id: String, s: Settings): PrinterLink? = _devices.value.firstOrNull { it.id == id }?.let { if (s.caps.stream == null) NetLink(it.at.host, dial, s.caps) { h -> snmpId(h, local()) } else IppLink(it.at, s, dial) }

    fun choose(id: String) { chosen = id; _devices.value.firstOrNull { it.id == id }?.let { remember(it.at) }; prefs.edit { putString("scelta", id) }; publish() }

    /** Aggiunge e sceglie la stampante a quell'indirizzo; null se lì non risponde nessuna. */
    suspend fun add(at: Address): NetDevice? = withContext(worker.asCoroutineDispatcher()) { Tls.forget(at.host); check(at)?.also { if (it.caps != null) choose(it.id) } }

    /** Ricontrolla le stampanti note e, per qualche secondo, ascolta chi si annuncia. */
    fun refresh() {
        for (at in (_devices.value.map { it.at } + remembered()).distinct()) if (synchronized(probing) { probing.add(at) }) probe(at, 1)
        discover()
    }

    private val probing = mutableSetOf<Address>()

    /** Mentre si sveglia una stampante può perdere le prime richieste: sparisce solo alla seconda, e per un po' si riprova. */
    private fun probe(at: Address, attempt: Int) { worker.execute {
        val ok = check(at) != null
        if (!ok && attempt == 2) { _devices.value = _devices.value.filter { it.at != at }; publish() }
        if (ok || attempt == 6 || !_onLan.value) synchronized(probing) { probing -= at } else main.postDelayed({ probe(at, attempt + 1) }, 3000)
    } }

    private fun publish() {
        _state.value = netState(_devices.value, chosen)
        if (chosen == null) (_state.value as? PrinterState.Ready)?.let { choose(it.id) }
    }

    private fun remembered() = prefs.getStringSet("indirizzi", null).orEmpty().mapNotNull(::parseAddress)
    /** Gli annunci a volte si perdono: gli ultimi indirizzi usati si riprovano sempre. */
    private fun remember(at: Address) { if (':' !in at.host) prefs.edit { putStringSet("indirizzi", (listOf(at) + remembered()).distinct().take(5).map { it.uri }.toSet()) } }

    private fun check(at: Address): NetDevice? {
        var at = at
        val r = try { describe(at, dial) } catch (e: SocketTimeoutException) { null } catch (e: Exception) {
            // Ha risposto, ma non così: forse accetta solo connessioni cifrate.
            if (at.tls) null else runCatching { describe(at.copy(tls = true), dial) }.getOrNull()?.also { at = at.copy(tls = true) }
        } ?: return if (at.tls) null else old(at)
        val id = r.texts("printer-uuid").firstOrNull() ?: at.host
        val name = printerName(deviceId(r)) ?: r.texts("printer-make-and-model").firstOrNull()?.removeSuffix(" series") ?: at.host
        return found(NetDevice(at, id, name, capsOf(r)))
    }

    /** Le stampanti di prima di IPP dicono chi sono via SNMP. */
    private fun old(at: Address): NetDevice? {
        val id = snmpId(at.host, local()); if (id.isEmpty()) return null
        return found(NetDevice(at, at.host, printerName(id) ?: at.host, rawCaps(id)))
    }

    private fun found(d: NetDevice): NetDevice {
        _devices.value = (_devices.value.filter { it.id != d.id && it.at != d.at } + d).sortedBy { it.name }
        publish()
        return d
    }

    private fun discover() {
        for (type in listOf("_ipp._tcp", "_ipps._tcp")) discovery.listen(type) { i ->
            val at = Address(i.host.hostAddress!!, i.port, i.text("rp") ?: "ipp/print", type == "_ipps._tcp")
            // Quella cifrata serve solo per chi non risponde in chiaro.
            worker.execute { if (_devices.value.none { it.at == at || at.tls && it.at.host == at.host }) check(at) }
        }
    }
}
