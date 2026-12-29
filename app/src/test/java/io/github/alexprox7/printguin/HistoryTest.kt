// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin

import android.content.Intent
import android.content.pm.ShortcutManager
import io.github.alexprox7.printguin.doc.*
import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.scan.ScanPage
import io.github.alexprox7.printguin.ui.*
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class HistoryTest {
    private val app = RuntimeEnvironment.getApplication(); private val dir = File.createTempFile("stampe", "").apply { delete(); mkdirs() }
    private val h = History(app).apply { root.deleteRecursively() }
    @After fun clean() { dir.deleteRecursively(); h.root.deleteRecursively() }
    private fun pdf(n: String) = File(dir, n).apply { writeText("contenuto $n") }

    @Test fun aPrintComesBackAsItWas() {
        val sign = normalize(listOf(listOf(0f, 0f, 10f, 5f, 20f, 0f), listOf(3f, 3f)))!!
        val s = Settings(paper = PAPERS[1], fit = Fit.Percent(85), copies = 3, duplex = true, contrast = 120, saveToner = true, pages = listOf(0, 2), turns = mapOf(2 to 1), landscape = true)
        val placed = listOf(Placed(sign, 2, 1, 10.5, 20.25, 40.0), Placed(written("Anna, \"sì\""), 0, 0, 1.0, 2.0, 30.0))
        h.add("Modulo.pdf", listOf(pdf("a.pdf"), pdf("b.pdf")), s, placed); val p = h.list().single()
        assertEquals("Modulo.pdf", p.name); assertEquals(listOf("contenuto a.pdf", "contenuto b.pdf"), p.files.map { it.readText() }); assertEquals(placed, p.placed)
        assertEquals(s, p.on(Settings(pages = listOf(0, 1, 2)))); assertEquals("pagine che non ci sono più", listOf(0), p.on(Settings(pages = listOf(0))).pages)
        // Riaperta e ristampata resta una voce sola, con le impostazioni nuove.
        val again = h.copy(p, File(dir, "x").apply { mkdirs() }); h.add("Modulo.pdf", again, s.copy(copies = 1), placed); assertEquals(1, h.list().single().on(Settings(pages = listOf(0, 1, 2))).copies)
        assertTrue("la copia aperta non dipende dall'elenco", h.list().single().dir.deleteRecursively() && again.all { it.exists() })
    }

    @Test fun expiresStaysSmallAndTurnsOff() {
        val f = pdf("a.pdf"); h.add("a", listOf(f), Settings(pages = listOf(0)), emptyList()); val now = System.currentTimeMillis(); val day = 86_400_000L
        h.purge(now + 9 * day); assertEquals(1, h.list().size); h.purge(now + 11 * day); assertEquals(0, h.list().size)
        repeat(23) { h.add("n$it", listOf(pdf("$it.pdf")), Settings(pages = listOf(0)), emptyList()) }; assertEquals(20, h.root.listFiles()!!.size)
        h.on = false; h.add("no", listOf(f), Settings(pages = listOf(0)), emptyList()); assertFalse(h.list().any { it.name == "no" }); h.on = true
        h.add("rotto", listOf(File(dir, "manca.pdf")), Settings(), emptyList()); assertFalse(h.list().any { it.name == "rotto" })
    }

    @Test fun backsGoAfterTheirFronts() {
        fun p(n: String) = ScanPage(File(n), 300)
        val old = p("vecchia"); val f = listOf("f1", "f2a", "f2b", "f3").map(::p); val b = listOf("r3", "r2", "r1").map { listOf(p(it)) }
        val groups = listOf(listOf(f[0]), listOf(f[1], f[2]), listOf(f[3])).map { l -> l.map { it.jpeg } }
        val all = listOf(old, f[0].copy(turns = 2)) + f.drop(1) + b.flatten()
        assertEquals(listOf("vecchia", "f1", "r1", "f2a", "f2b", "r2", "f3", "r3"), interleave(all, groups, b)!!.map { it.jpeg.name })
        assertNull(interleave(all, groups, b.drop(1))); assertNull(interleave(all, emptyList(), emptyList()))
    }

    @Test fun iconShortcuts() {
        shortcuts(app); val l = app.getSystemService(ShortcutManager::class.java).dynamicShortcuts.sortedBy { it.rank }
        assertEquals(listOf(GO_COPY, GO_SCAN, GO_LABELS), l.map { it.intent!!.action })
        val m = PrintModel(app); m.open(Intent(GO_COPY)); assertEquals(Screen.COPY, m.screen); m.open(Intent(GO_SCAN)); assertEquals(Screen.SCAN, m.screen); m.open(Intent(GO_LABELS)); assertTrue(m.askLabels && m.screen == Screen.HOME)
    }
}
