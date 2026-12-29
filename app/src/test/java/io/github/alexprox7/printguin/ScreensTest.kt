package io.github.alexprox7.printguin

import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.alexprox7.printguin.doc.*
import io.github.alexprox7.printguin.net.Address
import io.github.alexprox7.printguin.net.NetDevice
import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.ui.*
import io.github.alexprox7.printguin.usb.PrinterState
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Prova le schermate e ne salva le immagini in build/schermate. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "it-w393dp-h851dp-xhdpi")
class ScreensTest {
    @get:Rule val ui = createComposeRule()
    private val ready = PrinterState.Ready("Brother MFC-L2700DW")
    private val doc = FakeSource(List(3) { A4 }, true)

    private fun state(s: Settings = Settings(pages = listOf(0, 1, 2)), printer: PrinterState = ready, job: JobState? = null, src: PageSource = doc, placed: List<Placed> = emptyList()) =
        PrepareState("Verbale.pdf", src, s, placed, 0, printer, job)

    private fun shot(name: String, wait: Boolean = true) {
        if (wait) repeat(12) { Thread.sleep(100); ui.waitForIdle() }
        // captureToImage aspetta un fotogramma dello schermo, che qui non arriva: si disegna la vista direttamente.
        val view = (ui.onAllNodes(isRoot()).fetchSemanticsNodes().last().root as ViewRootForTest).view.rootView
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888); ui.runOnUiThread { view.draw(android.graphics.Canvas(image)) }
        File("build/schermate").mkdirs(); File("build/schermate/$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun home() {
        var opened = 0
        ui.setContent { AppTheme { HomeScreen(PrinterState.Missing, false, null, {}, { opened++ }, {}, {}) } }
        ui.onNodeWithText("Un documento").performClick(); assertEquals(1, opened); shot("1-home", false)
    }

    @Test fun `scansione, foto e area dell'etichetta`() {
        val one = object : io.github.alexprox7.printguin.scan.Scanner { override val id = "192.168.1.50"; override val name = "Brother MFC-L2700DW"; override val sources = listOf(io.github.alexprox7.printguin.scan.Source.GLASS, io.github.alexprox7.printguin.scan.Source.FEEDER)
            override fun scan(q: io.github.alexprox7.printguin.scan.Quality, from: io.github.alexprox7.printguin.scan.Source, dir: File, cancelled: () -> Boolean, onPage: (io.github.alexprox7.printguin.scan.ScanPage) -> Unit) {} }
        var screen by mutableStateOf(0); var scans = 0; var crop: android.graphics.RectF? = null; var areas = emptyList<androidx.compose.ui.geometry.Rect?>()
        val face = Bitmap.createBitmap(900, 1600, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.LTGRAY) }
        ui.setContent { AppTheme { when (screen) {
            0 -> ScanScreen(ScanUi(listOf(one), null, false, io.github.alexprox7.printguin.scan.Quality.GREY, io.github.alexprox7.printguin.scan.Source.GLASS, emptyList(), false, false, null), {}, {}, {}, { scans++ }, {}, {}, {}, {}, {}, {}, {})
            1 -> PhotoScreen(face, ALL_PAPERS, { r, _, _, _ -> crop = r }, {})
            else -> AreaScreen(doc, listOf(null, androidx.compose.ui.geometry.Rect(.1f, .1f, .6f, .5f), null), { areas = it }, {})
        } } }
        shot("8-scansione"); ui.onNodeWithText("Dall'alimentatore").assertExists(); ui.onAllNodesWithText("Scansiona").onLast().performClick(); assertEquals(1, scans)
        screen = 1; shot("9-foto"); ui.onNodeWithText("Prepara il foglio").performClick(); assertEquals(45f / 35, crop!!.height() / crop!!.width(), .01f); assertTrue(crop!!.top >= 0 && crop!!.bottom <= 1600)
        screen = 2; shot("10-area"); ui.onNodeWithText("Pagina 2 di 3").assertExists(); ui.onNodeWithText("Usa quest'area").performClick(); assertEquals(1, areas.count { it != null })
    }

    @Test fun `fotocopia e scansioni conservate`() {
        val one = object : io.github.alexprox7.printguin.scan.Scanner { override val id = "192.168.1.50"; override val name = "Brother MFC-L2700DW"; override val sources = listOf(io.github.alexprox7.printguin.scan.Source.AUTO)
            override fun scan(q: io.github.alexprox7.printguin.scan.Quality, from: io.github.alexprox7.printguin.scan.Source, dir: File, cancelled: () -> Boolean, onPage: (io.github.alexprox7.printguin.scan.ScanPage) -> Unit) {} }
        val st = ScanUi(listOf(one), null, false, io.github.alexprox7.printguin.scan.Quality.GREY, io.github.alexprox7.printguin.scan.Source.AUTO, emptyList(), false, false, null)
        var s by mutableStateOf(Settings()); var card by mutableStateOf(false); var flip by mutableStateOf(false); var archive by mutableStateOf(false); var on by mutableStateOf(true); var days by mutableStateOf(10); var started = 0
        var kept by mutableStateOf(listOf(io.github.alexprox7.printguin.scan.Kept(File("a"), listOf(io.github.alexprox7.printguin.scan.ScanPage(File("a/1.jpg"), 300)), 1_767_000_000_000)))
        ui.setContent { AppTheme { if (archive) ArchiveScreen(kept, on, days, { 9 }, {}, { kept = kept - it.toSet() }, { on = it }, { days = it }, {})
            else CopyScreen(st, CopyUi(s, card, flip, false, null), {}, {}, { s = it }, { card = it }, {}, { started++; flip = card }, {}, { flip = false }, {}, {}, {}, {}) } }
        shot("12-fotocopia"); ui.onNodeWithText("%").performScrollTo().performClick(); assertEquals(Fit.Percent(100), s.fit); ui.onNodeWithContentDescription("Una copia in più").performScrollTo().performClick(); assertEquals(2, s.copies)
        ui.onNodeWithText("Tessera, fronte e retro").performScrollTo().performClick(); ui.onNodeWithText("Grandezza").assertDoesNotExist(); ui.onNodeWithText("Scansiona il fronte").performClick(); assertEquals(1, started); ui.onNodeWithText("Stampa solo il fronte").assertExists(); shot("13-tessera")
        archive = true; shot("14-archivio"); ui.onNodeWithContentDescription("Meno giorni").performClick(); assertEquals(5, days)
        ui.onNodeWithText("Conserva le scansioni").performClick(); assertFalse(on); assertEquals(1, kept.size); ui.onNodeWithText("Elimina tutte").performClick(); assertEquals(0, kept.size)
    }

    @Test fun `ultime stampe e retri`() {
        val h = History(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()); h.root.deleteRecursively()
        val f = File.createTempFile("bolletta", ".pdf"); h.add("Bolletta luce.pdf", listOf(f), Settings(pages = listOf(0)), emptyList())
        var past by mutableStateOf(h.list()); var opened = 0; var backs = 0; var scan by mutableStateOf(false); var more by mutableStateOf(false)
        val pages = List(3) { io.github.alexprox7.printguin.scan.ScanPage(File("$it.jpg"), 300) }
        ui.setContent { AppTheme { if (scan) ScanScreen(ScanUi(emptyList(), null, false, io.github.alexprox7.printguin.scan.Quality.GREY, io.github.alexprox7.printguin.scan.Source.AUTO, pages, false, false, null, backs = more), {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, onBacks = { backs++ })
            else HistoryScreen(past, true, 10, h::left, { opened++ }, { past = past - it.toSet() }, {}, {}, {}) } }
        shot("15-ultime"); ui.onNodeWithText("Bolletta luce.pdf").performClick(); assertEquals(1, opened)
        ui.onNodeWithContentDescription("Elimina", substring = true).performClick(); ui.onAllNodesWithText("Elimina").onLast().performClick(); assertEquals(0, past.size)
        scan = true; ui.onNodeWithText("Scansiona anche i retri").assertDoesNotExist(); more = true; shot("16-retri"); ui.onNodeWithText("Scansiona anche i retri").performClick(); assertEquals(0, backs)
        ui.onNodeWithText("Scansiona").let { ui.onAllNodesWithText("Scansiona").onLast().performClick() }; assertEquals(1, backs); f.delete(); h.root.deleteRecursively()
    }

    @Test fun opuscolo() {
        var s by mutableStateOf(Settings(pages = listOf(0, 1, 2)))
        ui.setContent { AppTheme { PrepareScreen(state(s), { s = it }, {}, {}, {}, {}, {}, {}) } }
        ui.onNodeWithText("Opuscolo").performScrollTo().performClick(); assertEquals(PerSheet.BOOKLET, s.perSheet); ui.onNodeWithText("Facciata 1 di 2").assertExists(); shot("11-opuscolo")
        ui.onNodeWithText("4").performScrollTo().performClick(); ui.onNodeWithText("Facciata 1 di 1").assertExists()
    }

    @Test fun `senza Wi-Fi lo dice`() {
        ui.setContent { AppTheme { CompositionLocalProvider(LocalOnLan provides false) { HomeScreen(PrinterState.Missing, false, null, {}, {}, {}, {}) } } }
        ui.onNodeWithText("Il telefono non è collegato al Wi‑Fi").assertExists()
    }

    @Test fun prepara() {
        var s by mutableStateOf(Settings(pages = listOf(0, 1, 2), copies = 3)); var printed = 0
        ui.setContent { AppTheme { PrepareScreen(state(s, placed = listOf(Placed(SIGN, 0, 0, 125.0, 236.0, 55.0))), { s = it }, {}, {}, {}, { printed++ }, {}, {}) } }
        shot("2-prepara")
        ui.onNodeWithContentDescription("Una copia in meno").performScrollTo().performClick(); assertEquals(2, s.copies)
        ui.onNodeWithText("Fronte e retro").performScrollTo().performClick(); assertTrue(s.duplex)
        ui.onNodeWithText("Risparmia toner").performScrollTo().performClick(); assertTrue(s.saveToner); shot("2b-prepara-sotto")
        ui.onNodeWithText("Stampa").performClick(); assertEquals(1, printed)
    }

    @Test fun `stampa interrotta`() {
        var from = -1
        ui.setContent { AppTheme { PrepareScreen(state(job = JobState.Stopped(Reason.CABLE, 1, 3)), {}, {}, {}, {}, {}, { from = it }, {}) } }
        ui.onNodeWithText("Riprendi da pagina 2").performClick(); assertEquals(1, from); shot("3-interrotta")
    }

    @Test fun pagine() {
        var s by mutableStateOf(Settings(pages = listOf(0, 1, 2)))
        ui.setContent { AppTheme { PagesScreen(state(s), { s = it }, {}) } }
        ui.onNodeWithText("Pagina 2").performClick(); assertEquals(listOf(0, 2), s.pages); shot("4-pagine")
    }

    @Test fun `carta e scala`() {
        var s by mutableStateOf(Settings(pages = listOf(0), fit = Fit.Page))
        ui.setContent { AppTheme { PaperScreen(state(s, src = FakeSource(listOf(Size(841.0, 1189.0)), true)), { s = it }, {}) } }
        ui.onNodeWithText("Il documento è in formato A0", substring = true).assertExists()
        ui.onNodeWithText("Dividi su più fogli").performScrollTo().performClick(); assertEquals(Fit.Tiles, s.fit); shot("5-carta")
        ui.onNodeWithContentDescription("Carta: A4").performScrollTo().performClick(); ui.onNodeWithText("Legal").assertExists()
    }

    @Test fun firma() {
        var placed by mutableStateOf(emptyList<Placed>())
        ui.setContent { AppTheme { SignScreen(state(placed = placed), listOf(SIGN), { placed = it }, {}, {}, {}) } }
        ui.onNodeWithText("Firma salvata").performClick(); assertEquals(1, placed.size); val x = placed[0].x
        ui.onNodeWithContentDescription("Pagina 1.", substring = true).performTouchInput { swipe(center, centerLeft, 300) }
        assertTrue("trascinata", placed[0].x < x - 20); shot("6-firma")
        ui.onNodeWithText("Elimina firma").performClick(); ui.onNodeWithText("Annulla").performClick(); assertEquals(1, placed.size)
        ui.onNodeWithText("Togli").performClick(); assertTrue(placed.isEmpty())
    }

    @Test fun `firma con il dito`() {
        var saved: Signature? = null
        ui.setContent { AppTheme { SignScreen(state(), emptyList(), {}, { saved = it }, {}, {}) } }
        ui.onNodeWithText("Firma adesso").performClick()
        ui.onNodeWithContentDescription("Riquadro per la firma").performTouchInput { swipe(centerLeft, bottomRight, 200); swipe(topCenter, bottomLeft, 200) }
        shot("7-firma-dito", false); ui.onNodeWithText("Usa e salva").performClick(); assertEquals(2, saved!!.strokes.size)
    }

    @Test fun `pop-up OTG`() {
        var settings = 0
        ui.setContent { AppTheme { CableDialog(PrinterState.Missing, true, { settings++ }) {} } }
        shot("8-otg", false); ui.onNodeWithText("Apri impostazioni").performClick(); assertEquals(1, settings)
    }

    @Test fun stampante() { ui.setContent { AppTheme { PrinterScreen(ready, emptyList(), {}, {}, false, false, {}, {}, {}, {}, {}) } }; shot("9-stampante", false) }

    @Test fun `piu stampanti e indirizzo`() {
        var chosen = ""
        val list = listOf(NetDevice(Address("192.168.1.50"), "a", "Brother MFC-L2700DW", Caps()), NetDevice(Address("192.168.1.60"), "b", "HP DeskJet 2700", Caps(colour = true)), NetDevice(Address("192.168.1.61"), "c", "Vecchia", null))
        ui.setContent { AppTheme { PrinterScreen(PrinterState.Ready("Brother MFC-L2700DW", true, "a"), list, { chosen = it }, {}, false, false, {}, {}, {}, {}, {}) } }
        shot("11-stampanti", false); ui.onNodeWithText("Vecchia").performClick(); assertEquals("", chosen)
        ui.onNodeWithText("HP DeskJet 2700").performClick(); assertEquals("b", chosen)
    }

    // La finestra dell'indirizzo si prova sul telefono: con Robolectric un campo di testo dentro AlertDialog non è mai "fermo", nemmeno da solo.

    @Test fun `il colore si sceglie solo se c'e`() {
        var s by mutableStateOf(Settings(pages = listOf(0), caps = Caps(colour = true, duplex = false, draft = false), duplex = true))
        ui.setContent { AppTheme { PrepareScreen(state(s), { s = it }, {}, {}, {}, {}, {}, {}) } }
        ui.onNodeWithText("Fronte e retro").performScrollTo().assertIsNotEnabled(); ui.onNodeWithText("Risparmia toner").assertDoesNotExist()
        ui.onNodeWithText("A colori").performScrollTo().performClick(); assertFalse(s.inColour)
    }

    @Test @Config(qualifiers = "it-w320dp-h568dp-xhdpi", fontScale = 1.5f)
    fun `telefono piccolo e testo grande`() {
        ui.setContent { AppTheme { PrepareScreen(state(), {}, {}, {}, {}, {}, {}, {}) } }; shot("10-piccolo")
    }
}
