// SPDX-License-Identifier: AGPL-3.0-or-later
package android.print

import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.webkit.WebView
import java.io.File

/** Fa scrivere a una pagina web il proprio PDF. Sta in questo pacchetto perché Android riserva qui i costruttori delle risposte. */
fun writePdf(web: WebView, a: PrintAttributes, out: File, done: (Boolean) -> Unit) {
    val adapter = web.createPrintDocumentAdapter("documento")
    adapter.onLayout(null, a, CancellationSignal(), object : PrintDocumentAdapter.LayoutResultCallback() {
        override fun onLayoutFailed(error: CharSequence?) = done(false)
        override fun onLayoutFinished(info: PrintDocumentInfo?, changed: Boolean) {
            val fd = ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE)
            adapter.onWrite(arrayOf(PageRange.ALL_PAGES), fd, CancellationSignal(), object : PrintDocumentAdapter.WriteResultCallback() {
                override fun onWriteFinished(pages: Array<out PageRange>?) { fd.close(); done(true) }
                override fun onWriteFailed(error: CharSequence?) { fd.close(); done(false) }
            })
        }
    }, null)
}
