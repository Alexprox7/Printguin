// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.scan

import io.github.alexprox7.printguin.Printers
import io.github.alexprox7.printguin.net.Address
import io.github.alexprox7.printguin.net.text
import io.github.alexprox7.printguin.usb.PrinterState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Gli scanner raggiungibili: le stampanti già note che sanno anche acquisire e chi si annuncia come scanner. */
class Scanners(private val printers: Printers) {
    private val _found = MutableStateFlow<List<Scanner>>(emptyList())
    val found: StateFlow<List<Scanner>> = _found

    /** Lo stesso apparecchio può rispondere in due modi: vince lo standard. */
    private fun add(s: Scanner) = _found.update { l -> if (l.any { it.id == s.id && it is EsclScanner }) l else (l.filter { it.id != s.id } + s).sortedBy { it.name } }

    /** Cerca finché non viene annullata. */
    suspend fun look(): Unit = coroutineScope {
        val net = printers.net; val seen = mutableSetOf<String>()
        for (type in listOf("_uscan._tcp", "_uscans._tcp")) net.discovery.listen(type) { i ->
            EsclScanner.find(Address(i.host.hostAddress!!, i.port, i.text("rs") ?: "eSCL", type == "_uscans._tcp"), net.dial)?.let(::add)
        }
        launch { printers.usb.state.collect { u -> if ((u as? PrinterState.Ready)?.caps?.stream != null) withContext(Dispatchers.IO) { EsclScanner.find(Address("localhost", 80, "eSCL"), printers.usb.dial)?.let(::add) } } }
        net.devices.collect { list -> for (d in list) if (seen.add(d.at.host)) launch(Dispatchers.IO) {
            val s = EsclScanner.find(Address(d.at.host, 80, "eSCL"), net.dial) ?: if (BrotherScanner.answers(d.at.host, net.dial)) BrotherScanner(d.at.host, d.name, net.dial) else null
            if (s != null) add(s) else seen -= d.at.host
        } }
    }
}
