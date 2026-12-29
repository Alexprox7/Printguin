// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.doc

import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.str
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import io.github.alexprox7.printguin.print.Affine
import io.github.alexprox7.printguin.print.Size
import java.io.Closeable
import java.io.File

/** Errore da mostrare così com'è. */
class DocumentException(message: String) : Exception(message)

interface PageSource : Closeable {
    /** Misure in mm. */
    val sizes: List<Size>
    /** Disegna la pagina; [m] porta dai punti tipografici della pagina ai pixel del bitmap (ARGB_8888). */
    fun draw(page: Int, bitmap: Bitmap, m: Affine)
}

fun Affine.toMatrix() = Matrix().apply {
    setValues(floatArrayOf(a.toFloat(), c.toFloat(), e.toFloat(), b.toFloat(), d.toFloat(), f.toFloat(), 0f, 0f, 1f))
}

const val MAX_PAGES = 2000

/** Uno o più PDF stampati di seguito. PdfRenderer apre una pagina alla volta: gli accessi sono in fila. */
class PdfSource(files: List<File>) : PageSource {
    private val open = mutableListOf<PdfRenderer>()
    private val index = mutableListOf<Pair<PdfRenderer, Int>>()
    override val sizes: List<Size>
    private var closed = false

    init {
        try {
            val s = mutableListOf<Size>()
            for (f in files) {
                val fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
                val r = try { PdfRenderer(fd) } catch (e: Throwable) { fd.close(); throw e }
                open += r
                if (index.size + r.pageCount > MAX_PAGES) throw DocumentException(str(R.string.too_many_pages, MAX_PAGES))
                for (i in 0 until r.pageCount) r.openPage(i).use { p ->
                    index += r to i; s += Size(p.width * 25.4 / 72, p.height * 25.4 / 72)
                }
            }
            if (s.isEmpty() || s.any { it.w <= 0 || it.h <= 0 }) throw DocumentException(str(R.string.no_pages))
            sizes = s
        } catch (e: DocumentException) { close(); throw e
        } catch (e: SecurityException) { close(); throw DocumentException(str(R.string.pdf_password))
        } catch (e: Exception) { close(); throw DocumentException(str(R.string.pdf_damaged)) }
    }

    override fun draw(page: Int, bitmap: Bitmap, m: Affine): Unit = synchronized(this) {
        check(!closed) { "documento chiuso" }        // mai una pagina bianca al posto di quella vera
        val (r, i) = index[page]
        r.openPage(i).use { it.render(bitmap, null, m.toMatrix(), PdfRenderer.Page.RENDER_MODE_FOR_PRINT) }
    }

    override fun close() = synchronized(this) { closed = true; open.forEach { runCatching { it.close() } }; open.clear() }
}
