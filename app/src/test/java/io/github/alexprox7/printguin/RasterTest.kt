package io.github.alexprox7.printguin

import io.github.alexprox7.printguin.print.*
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RasterTest {
    private fun count(b: ByteArray) = b.sumOf { Integer.bitCount(it.toInt() and 255) }

    @Test fun bandsLeaveNoSeams() {
        val w = 301; val h = 128; val grey = Random(1).nextBytes(w * h)
        val whole = Halftone(w, 100).band(grey, h)
        val split = Halftone(w, 100).let { t -> (0 until h step 32).map { t.band(grey.copyOfRange(it * w, (it + 32) * w), 32) }.reduce(ByteArray::plus) }
        assertArrayEquals(whole, split)
    }

    @Test fun whiteBlackAndPadding() {
        assertEquals(0, count(Halftone(4825, 160).band(ByteArray(4825 * 8) { -1 }, 8)))
        val black = Halftone(4825, 100).band(ByteArray(4825 * 8), 8)
        assertEquals(4825 * 8, count(black))
        assertEquals("i 7 bit di riempimento restano bianchi", 0x80, black[603].toInt() and 255)
    }

    @Test fun greysKeepTheirDensityAndContrastChangesIt() {
        fun density(g: Int, c: Int) = count(Halftone(800, c).band(ByteArray(800 * 400) { g.toByte() }, 400)) / 320000.0
        for (g in listOf(25, 77, 128, 204, 240)) assertEquals(1 - g / 255.0, density(g, 100), 0.01)
        assertEquals(0.5 * 1.6, density(128, 160), 0.01)
        assertEquals(0.5 * 0.6, density(128, 60), 0.01)
    }

    @Test fun lightGreysHaveNoIsolatedDots() {
        val w = 64; val b = Halftone(w, 100).band(ByteArray(w * w) { 230.toByte() }, w)
        fun on(x: Int, y: Int) = x in 0 until w && y in 0 until w && b[y * 8 + x / 8].toInt() and (0x80 shr (x and 7)) != 0
        val dots = (8 until 56).flatMap { y -> (8 until 56).map { it to y } }.filter { (x, y) -> on(x, y) }
        assertTrue(dots.isNotEmpty())
        assertTrue(dots.all { (x, y) -> on(x - 1, y) || on(x + 1, y) || on(x, y - 1) || on(x, y + 1) })
    }

    @Test fun headerIsTheOneTestedWithTheDriver() {
        val out = ByteArrayOutputStream()
        RasterWriter(out).page(4825, 6816, "Legal", duplex = true, saveToner = true, copies = 3)
        assertArrayEquals(javaClass.getResource("/legal-duplex-eco.header")!!.readBytes(), out.toByteArray())
    }
}
