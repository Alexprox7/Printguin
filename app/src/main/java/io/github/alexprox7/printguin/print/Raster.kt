// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.print

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Grigi → punti neri raggruppati (retino a 45°, celle di 8 punti). I punti isolati di Floyd-Steinberg sulla Brother
 * sparivano sotto il 10% e diventavano nero pieno già al 40%: confronto stampato il 29 dicembre 2026.
 */
class Halftone(private val width: Int, contrast: Int) {
    private val dark = IntArray(256) { ((255 - it) * contrast / 100).coerceIn(0, 255) }
    private var line = 0                                // la trama prosegue da una striscia alla successiva
    val stride = (width + 7) / 8

    /** [grey]: un byte per punto, 0 nero. Restituisce un bit per punto, 1 nero; il riempimento a fine riga resta 0. */
    fun band(grey: ByteArray, rows: Int): ByteArray {
        val out = ByteArray(stride * rows)
        for (y in 0 until rows) {
            val cell = (line++ and 7) * 8
            for (x in 0 until width) {
                if (dark[grey[y * width + x].toInt() and 255] * 128 > (2 * ORDER[cell + (x and 7)] + 1) * 255) {
                    val at = y * stride + (x shr 3)
                    out[at] = (out[at].toInt() or (0x80 shr (x and 7))).toByte()
                }
            }
        }
        return out
    }

    private companion object {
        /** In che ordine si anneriscono i punti della cella, dal centro delle due macchie verso l'esterno. */
        val ORDER = intArrayOf(
         7, 23, 55, 63, 62, 52, 21,  6,
        22, 31, 39, 53, 51, 37, 29, 17,
        54, 38, 30, 20, 18, 28, 36, 47,
        61, 50, 19,  5,  4, 15, 46, 59,
        60, 49, 16,  3,  2, 12, 45, 58,
        48, 35, 27, 13, 11, 25, 33, 41,
        14, 26, 34, 44, 42, 32, 24,  9,
         1, 10, 43, 57, 56, 40,  8,  0
        )
    }
}

/** Pagine nel formato CUPS raster v3 letto da native/raster/raster.cc. */
class RasterWriter(private val out: OutputStream) {
    private var started = false

    fun page(width: Int, height: Int, paperId: String, duplex: Boolean, saveToner: Boolean, copies: Int = 1) {
        if (!started) { out.write("3SaR".toByteArray()); started = true }
        val h = ByteBuffer.allocate(1796).order(ByteOrder.LITTLE_ENDIAN)
        fun text(at: Int, s: String) { h.position(at); h.put(s.toByteArray()) }
        fun int(at: Int, vararg v: Int) { h.position(at); v.forEach(h::putInt) }
        text(128, "PLAIN")
        int(272, if (duplex) 1 else 0, DPI, DPI)
        int(340, copies)
        int(372, width, height)
        int(384, 1, 1, (width + 7) / 8, 0, 3)          // 1 bit, 1 = nero
        int(420, 1)
        int(452 + 40, if (saveToner) 1 else 0, 100)    // risparmio toner, densità neutra
        text(1732, paperId)
        out.write(h.array())
    }

    fun rows(bits: ByteArray) = out.write(bits)
}
