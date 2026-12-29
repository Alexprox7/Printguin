// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin

import android.app.Activity
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.*

/** adb shell am start -n io.github.alexprox7.printguin/.PrintMenuActivity */
class PrintMenuActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) getSystemService(PrintManager::class.java).print("Prova dal menu Stampa", object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, done: LayoutResultCallback, extras: Bundle?) =
                done.onLayoutFinished(PrintDocumentInfo.Builder("prova.pdf").setPageCount(1).build(), true)
            override fun onWrite(pages: Array<out PageRange>?, to: ParcelFileDescriptor, cancel: CancellationSignal?, done: WriteResultCallback) {
                val pdf = PdfDocument(); val p = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
                p.canvas.drawText("Prova dal menu Stampa di Android", 72f, 100f, Paint().apply { textSize = 24f }); pdf.finishPage(p)
                ParcelFileDescriptor.AutoCloseOutputStream(to).use(pdf::writeTo); pdf.close(); done.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            }
            // Senza, dopo il menu resterebbe una schermata bianca che sembra bloccata.
            override fun onFinish() = finish()
        }, null)
    }
}
