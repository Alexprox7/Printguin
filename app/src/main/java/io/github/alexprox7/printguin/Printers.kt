// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin

import android.content.Context
import io.github.alexprox7.printguin.net.Address
import io.github.alexprox7.printguin.net.IppLink
import io.github.alexprox7.printguin.net.NetPrinter
import io.github.alexprox7.printguin.print.PrinterLink
import io.github.alexprox7.printguin.print.Settings
import io.github.alexprox7.printguin.usb.PrinterState
import io.github.alexprox7.printguin.usb.USB
import io.github.alexprox7.printguin.usb.UsbPrinter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.*

/** Il cavo ha la precedenza: chi lo collega vuole usare quello. */
fun choose(usb: PrinterState, net: PrinterState) = if (usb is PrinterState.Ready || usb is PrinterState.NeedsPermission || net is PrinterState.Missing) usb else if (usb is PrinterState.Unsupported && net !is PrinterState.Ready) usb else net

class Printers(context: Context, scope: CoroutineScope) {
    val usb = UsbPrinter(context)
    val net = NetPrinter(context)
    val state: StateFlow<PrinterState> = combine(usb.state, net.state, ::choose).stateIn(scope, SharingStarted.Eagerly, now())
    /** Come [state], ma già aggiornato subito dopo un cambiamento. */
    fun now() = choose(usb.state.value, net.state.value)
    fun refresh() { usb.refresh(); net.refresh() }
    /** Il collegamento si sceglie una volta per documento: a metà stampa non si passa a un'altra stampante. */
    fun link(id: String, s: Settings): PrinterLink? = if (id == USB) { if (s.caps.stream == null) usb.link(s.caps) else IppLink(Address("localhost"), s, usb.dial) } else net.link(id, s)
}
