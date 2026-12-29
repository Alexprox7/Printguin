// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.ui

import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.plural
import io.github.alexprox7.printguin.str
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.alexprox7.printguin.doc.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import io.github.alexprox7.printguin.net.NetDevice
import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.service.reasonText
import io.github.alexprox7.printguin.service.sentText
import io.github.alexprox7.printguin.usb.PrinterState
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalUriHandler

/** Tutto ciò che una schermata mostra e può chiedere: così si prova senza telefono. */
class PrepareState(
    val name: String, val source: PageSource, val settings: Settings, val placed: List<Placed>, val page: Int,
    val printer: PrinterState, val job: JobState?, val labels: Labels? = null, val fields: Int = 0, val note: String? = null, val busy: Boolean = false, val noLabels: Boolean = false,
)

private fun paperPreview(st: PrepareState, page: Int): Pair<Sheet, Settings> {
    val one = st.settings.copy(pages = listOf(page), duplex = false)
    if (one.fit != Fit.Tiles) return layout(st.source.sizes, one).first() to one
    return wholePage(st.source, one, page)
}

/** La pagina da sola, su un foglio grande quanto lei. */
private fun wholePage(src: PageSource, s: Settings, page: Int): Pair<Sheet, Settings> {
    val c = Settings(pages = listOf(page), turns = s.turns, fit = Fit.Actual, landscape = false).let { layout(src.sizes, it).first().content }
    return Sheet(page, c, (s.turns[page] ?: 0).mod(4), false, false, 1.0, 0.0, 0.0) to s.copy(paper = Paper("doc", "", c.w, c.h), fit = Fit.Actual, landscape = false)
}

/** Come esce dalla stampante: grigi, contrasto e, con il risparmio toner, più chiaro. */
private fun printFilter(s: Settings): ColorFilter {
    val k = s.contrast / 100f * if (s.eco) .6f else 1f; val o = 255 * (1 - k)
    if (s.inColour) return ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(k, 0f, 0f, 0f, o, 0f, k, 0f, 0f, o, 0f, 0f, k, 0f, o, 0f, 0f, 0f, 1f, 0f)))
    val r = .3f * k; val g = .59f * k; val b = .11f * k
    return ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(r, g, b, 0f, o, r, g, b, 0f, o, r, g, b, 0f, o, 0f, 0f, 0f, 1f, 0f)))
}

@Composable
private fun rendered(sheet: Sheet, s: Settings, src: PageSource, placed: List<Placed>, side: Int): ImageBitmap? {
    val v = viewSize(s.paper, sheet.landscape)
    return produceState<ImageBitmap?>(null, sheet, s.paper, src, placed, side) {
        value = withContext(Dispatchers.Default) { runCatching { preview(sheet, s, src, placed, side / max(v.w, v.h)).asImageBitmap() }.getOrNull() }
    }.value
}

/** Il telefono è su una rete locale? Senza, il riquadro della stampante spiega perché è vuoto. */
val LocalOnLan = staticCompositionLocalOf { true }

@Composable
fun PrinterTag(p: PrinterState, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ok = p is PrinterState.Ready
    val (title, note) = when (p) {
        is PrinterState.Ready -> p.name to if (p.wifi) str(R.string.on_wifi) else str(R.string.on_cable)
        is PrinterState.NeedsPermission -> p.name to str(R.string.tap_allow)
        is PrinterState.Unsupported -> p.name to str(R.string.model_unsupported)
        PrinterState.Missing -> str(R.string.no_printer) to str(if (LocalOnLan.current) R.string.tap_connect else R.string.no_wifi)
    }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(Color.White).clickable(role = Role.Button, onClick = onClick).padding(4.dp)
            .border(1.5.dp, Red).background(if (ok) Color.White else Alert).padding(12.dp, 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(Icons.PRINTER, tint = Ink)
        Column { Text(title, color = Ink, style = Title.copy(fontSize = 20.sp, lineHeight = 23.sp)); Text(note, color = if (ok) Ink else AlertInk, fontSize = 15.sp, fontWeight = if (ok) FontWeight.Normal else FontWeight.Bold) }
    }
}

@Composable
fun HomeScreen(printer: PrinterState, loading: Boolean, error: String?, onTag: () -> Unit, onOpen: () -> Unit, onPrinter: () -> Unit, onLicenses: () -> Unit, onLabels: () -> Unit = {}, onScan: () -> Unit = {}, onPhoto: () -> Unit = {}, onCopy: () -> Unit = {}, onHistory: () -> Unit = {}, top: @Composable () -> Unit = {}) =
    Column(Modifier.fillMaxSize().background(Color.White).verticalScroll(rememberScrollState())) {
        Column(Modifier.background(Red).statusBarsPadding().padding(16.dp, 20.dp), Arrangement.spacedBy(16.dp)) {
            Text(str(R.string.what_to_print), Modifier.semantics { heading() }, Color.White, style = Title); PrinterTag(printer, onClick = onTag)
        }
        Column(Modifier.navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
            top()
            Row(Modifier.fillMaxWidth().heightIn(min = 92.dp).clip(RoundedCornerShape(14.dp)).background(Red).clickable(!loading, role = Role.Button, onClick = onOpen).padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                if (loading) CircularProgressIndicator(Modifier.size(34.dp), Color.White) else Icon(Icons.FILE, 34.dp, Color.White)
                Column { Text(if (loading) str(R.string.opening_document) else str(R.string.a_document), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold); Text(str(R.string.document_kinds), color = Color.White) }
            }
            HomeCard(Icons.SCAN, str(R.string.scan), str(R.string.scan_note), !loading, onScan)
            HomeCard(Icons.COPY, str(R.string.copy), str(R.string.copy_note), !loading, onCopy)
            HomeCard(Icons.LABEL, str(R.string.labels), str(R.string.labels_note), !loading, onLabels)
            HomeCard(Icons.FACE, str(R.string.id_photo), str(R.string.id_photo_note), !loading, onPhoto)
            if (error != null) Text(error, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Alert).padding(14.dp).semantics { liveRegion = LiveRegionMode.Assertive }, AlertInk, fontWeight = FontWeight.SemiBold)
            Hint(str(R.string.share_hint, str(R.string.app_name)))
            LinkLine(str(R.string.history), onClick = onHistory); LinkLine(str(R.string.printer), onClick = onPrinter); LinkLine(str(R.string.licenses), onClick = onLicenses)
        }
    }

@Composable
private fun HomeCard(icon: String, title: String, note: String, enabled: Boolean, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(14.dp)).border(2.dp, Red, RoundedCornerShape(14.dp)).clickable(enabled, role = Role.Button, onClick = onClick).padding(16.dp, 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Icon(icon, 34.dp, Red)
        Column { Text(title, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold); Text(note, color = Soft) }
    }

@Composable
fun PrepareScreen(
    st: PrepareState, onSettings: (Settings) -> Unit, onPage: (Int) -> Unit, onGo: (Screen) -> Unit, onTag: () -> Unit,
    onPrint: () -> Unit, onResume: (Int) -> Unit, onCloseJob: () -> Unit,
    onLabels: (Boolean?) -> Unit = {}, onArea: () -> Unit = {}, onPresets: () -> Unit = {}, onWait: () -> Unit = {}, pageOf: (Int) -> Int = { it },
) = Column(Modifier.fillMaxSize().background(Color.White)) {
    val s = st.settings; val total = st.source.sizes.size; val scope = rememberCoroutineScope()
    // Con più pagine per foglio si sfogliano le facciate già composte.
    val made = remember(st.source, s, st.placed) { impose(st.source, s, st.placed) }; val several = made.pages != null
    val n = if (several) made.source.sizes.size else total
    val shown = if (several) PrepareState(st.name, made.source, made.settings.copy(copies = s.copies), made.placed, 0, st.printer, st.job) else st
    val pager = key(several, s.perSheet) { rememberPagerState(if (several) made.pages.indexOfFirst { st.page in it }.coerceAtLeast(0) else st.page) { n } }
    LaunchedEffect(pager.settledPage, made) { onPage(made.first(pager.settledPage.coerceAtMost(n - 1))) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Column(Modifier.background(Red).statusBarsPadding().padding(16.dp, 14.dp, 16.dp, 6.dp), Arrangement.spacedBy(8.dp)) {
            PrinterTag(st.printer, onClick = onTag)
            Row(verticalAlignment = Alignment.CenterVertically) {
                @Composable fun arrow(icon: String, name: String, to: Int) = Box(
                    Modifier.size(48.dp).alpha(if (to in 0 until n) 1f else 0f).clickable(to in 0 until n, role = Role.Button) { scope.launch { pager.animateScrollToPage(to) } }.semantics { contentDescription = name }, Alignment.Center,
                ) { Icon(icon, tint = Color.White) }
                arrow(Icons.BACK, str(R.string.previous_page), pager.currentPage - 1)
                HorizontalPager(pager, Modifier.weight(1f).height(290.dp)) { i -> if (i < n) SheetStack(shown, i) }
                arrow(Icons.NEXT, str(R.string.next_page), pager.currentPage + 1)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                val here = pager.currentPage
                Text(if (several) str(R.string.face_of, here + 1, n) else str(if (here in s.pages) R.string.page_of else R.string.page_of_excluded, here + 1, n), color = Color.White)
                if (several) Spacer(Modifier.height(48.dp)) else Row(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { onSettings(s.copy(turns = s.turns + (here to ((s.turns[here] ?: 0) + 1) % 4))) }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Icon(Icons.TURN, 24.dp, Color.White); Text(str(R.string.rotate), color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (st.busy) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp)); Text(str(R.string.working), Modifier.padding(vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
            if (st.note != null) Text(st.note, Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFF3C4)).padding(12.dp, 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 16.sp)
            if (st.fields > 0) LinkLine(str(R.string.form), plural(R.plurals.fields, st.fields)) { onGo(Screen.FILL) }
            LinkLine(str(R.string.presets), onClick = onPresets)
            LinkLine(str(R.string.signature), if (st.placed.isEmpty()) str(R.string.add) else str(R.string.page, st.placed.map { it.page + 1 }.distinct().sorted().joinToString())) { onGo(Screen.SIGN) }
            if (st.labels == null) LinkLine(str(R.string.only_labels)) { onLabels(true) }
            if (st.labels != null || st.noLabels) LinkLine(str(R.string.label_area), onClick = onArea)
            if (st.labels != null) { SwitchLine(str(R.string.light_labels), st.labels.light) { onLabels(it) }; LinkLine(str(R.string.whole_document), plural(R.plurals.labels_found, st.labels.count)) { onLabels(null) } }
            LinkLine(str(R.string.paper_scale), "${s.paper.label}" + if (several) "" else ", ${scaleText(st)}") { onGo(Screen.PAPER) }
            Text(str(R.string.per_sheet), Modifier.padding(top = 14.dp))
            ChoiceLine("", listOfNotNull("1", "2", "4", if (s.caps.duplex && total > 1) str(R.string.booklet) else null), if (s.fit == Fit.Tiles) 0 else s.perSheet.ordinal) { onSettings(s.copy(perSheet = PerSheet.entries[it], fit = if (s.fit == Fit.Tiles) Fit.Page else s.fit)) }
            if (several && s.perSheet == PerSheet.BOOKLET) Hint(str(R.string.booklet_note))
            StepLine(str(R.string.copies), "${s.copies}", str(R.string.copy_less), str(R.string.copy_more), { onSettings(s.copy(copies = max(1, s.copies - 1))) }, { onSettings(s.copy(copies = minOf(99, s.copies + 1))) })
            LinkLine(str(R.string.pages), if (s.pages.size == total) (if (total == 1) str(R.string.one_page) else str(R.string.all_pages, total)) else str(R.string.some_pages, s.pages.size, total)) { onGo(Screen.PAGES) }
            SwitchLine(str(R.string.two_sided), s.twoSided, s.caps.duplex && s.fit != Fit.Tiles && s.perSheet != PerSheet.BOOKLET) { onSettings(s.copy(duplex = it)) }
            val sheet = paperPreview(st, pager.currentPage.coerceAtMost(total - 1)).first
            if (s.fit != Fit.Tiles && !several) ChoiceLine(str(R.string.sheet), listOf(str(R.string.portrait), str(R.string.landscape)), if (sheet.landscape) 1 else 0) { onSettings(s.copy(landscape = it == 1)) }
            ToneLines(s, onSettings)
        }
    }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 10.dp, 16.dp, 16.dp), Arrangement.spacedBy(10.dp)) {
        if (st.job != null) JobPanel(st.job, onResume, onCloseJob, pageOf, onWait)
        else when (st.printer) {
            is PrinterState.Ready, is PrinterState.NeedsPermission -> MainButton(if (s.pages.isEmpty()) str(R.string.choose_page) else str(R.string.print), s.pages.isNotEmpty() && !st.busy, onClick = onPrint)
            else -> MainButton(str(R.string.connect_printer), onClick = onPrint)
        }
    }
}

/** Quanto inchiostro e di che colore: uguale per documenti e fotocopie. */
@Composable
fun ToneLines(s: Settings, onSettings: (Settings) -> Unit) {
    Line { Text(str(R.string.contrast), Modifier.weight(1f)); Slider(s.contrast.toFloat(), { onSettings(s.copy(contrast = it.roundToInt())) }, Modifier.width(190.dp).semantics { contentDescription = str(R.string.contrast) }, valueRange = 60f..160f) }
    if (s.caps.colour) SwitchLine(str(R.string.colour), s.colour) { onSettings(s.copy(colour = it)) }
    if (s.caps.draft) SwitchLine(str(R.string.save_toner), s.saveToner) { onSettings(s.copy(saveToner = it)) }
}

private fun scaleText(st: PrepareState): String {
    val s = st.settings; val first = s.pages.firstOrNull() ?: 0
    return if (s.fit == Fit.Tiles) plural(R.plurals.sheets, layout(st.source.sizes, s).size)
    else "${(layout(st.source.sizes, s.copy(pages = listOf(first))).first().scale * 100).roundToInt()}%"
}

@Composable
private fun SheetStack(st: PrepareState, i: Int) = BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
    val (sheet, s) = paperPreview(st, i); val v = viewSize(s.paper, sheet.landscape)
    val k = minOf((maxWidth - 26.dp) / v.w.toFloat(), (maxHeight - 26.dp) / v.h.toFloat())
    val size = Modifier.size(k * v.w.toFloat(), k * v.h.toFloat())
    // Un foglio colorato dietro per la seconda copia e uno per la terza, come un blocco di carta da ricalco.
    Box(Modifier.padding(top = 18.dp, end = 18.dp).alpha(if (i in st.settings.pages) 1f else .4f)) {
        if (st.settings.copies > 2) Box(size.offset(16.dp, (-14).dp).background(Yellow))
        if (st.settings.copies > 1) Box(size.offset(8.dp, (-7).dp).background(Pink))
        Box(size.background(Color.White)) { rendered(sheet, s, st.source, st.placed, 1100)?.let { Image(it, str(R.string.preview_page, i + 1), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, colorFilter = printFilter(st.settings)) } }
    }
}

@Composable
fun JobPanel(j: JobState, onResume: (Int) -> Unit, onClose: () -> Unit, pageOf: (Int) -> Int, onWait: (() -> Unit)? = null) =
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        when (j) {
            is JobState.Running -> {
                Text(j.waiting ?: str(R.string.sending_sheet, j.sheet + 1, j.of), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, if (j.waiting != null) AlertInk else Ink, fontWeight = FontWeight.Bold)
                LinearProgressIndicator({ j.sheet / j.of.toFloat() }, Modifier.fillMaxWidth())
                SoftButton(str(R.string.cancel_print), Modifier.fillMaxWidth(), onClose)
            }
            JobState.Sent, JobState.Printed -> { Text(if (j == JobState.Printed) str(R.string.printed) else str(R.string.sent), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontWeight = FontWeight.Bold); MainButton(str(R.string.done), onClick = onClose) }
            is JobState.Stopped -> {
                Text(reasonText(j.reason), Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, AlertInk, fontWeight = FontWeight.Bold)
                if (j.sheet > 0) Hint(sentText(j) + " " + str(R.string.check_output))
                MainButton(if (j.sheet == 0) str(R.string.retry) else str(R.string.resume_from, pageOf(j.sheet) + 1)) { onResume(j.sheet) }
                if (j.sheet == 0 && onWait != null && (j.reason == Reason.NETWORK || j.reason == Reason.CABLE)) SoftButton(str(R.string.print_when_back), Modifier.fillMaxWidth(), onWait)
                if (j.sheet > 0) SoftButton(str(R.string.start_over), Modifier.fillMaxWidth()) { onResume(0) }
                SoftButton(str(R.string.cancel), Modifier.fillMaxWidth(), onClose)
            }
        }
    }

@Composable
fun PagesScreen(st: PrepareState, onSettings: (Settings) -> Unit, onBack: () -> Unit) {
    val s = st.settings; val n = st.source.sizes.size
    Page(str(R.string.which_pages), onBack, {
        SoftButton(if (s.pages.size == n) str(R.string.remove_all) else str(R.string.choose_all), Modifier.fillMaxWidth()) { onSettings(s.copy(pages = if (s.pages.size == n) emptyList() else List(n) { it })) }
        MainButton(when (s.pages.size) { 0 -> str(R.string.choose_page); 1 -> str(R.string.use_page); else -> str(R.string.use_pages, s.pages.size) }, s.pages.isNotEmpty(), onClick = onBack)
    }) {
        LazyVerticalGrid(GridCells.Adaptive(140.dp), Modifier.fillMaxSize().background(Red), contentPadding = PaddingValues(24.dp, 8.dp, 24.dp, 20.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(n) { i ->
                val on = i in s.pages; val (sheet, ps) = wholePage(st.source, s, i)
                Column(Modifier.toggleable(on, role = Role.Checkbox) { onSettings(s.copy(pages = if (on) s.pages - i else (s.pages + i).sorted())) }.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().aspectRatio(210f / 297), Alignment.Center) {
                        Box(Modifier.aspectRatio((ps.paper.w / ps.paper.h).toFloat(), ps.paper.w / ps.paper.h < 210 / 297.0).alpha(if (on) 1f else .32f).background(Color.White)) {
                            rendered(sheet, ps, st.source, st.placed, 420)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                        }
                    }
                    Row(Modifier.heightIn(min = 44.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Box(Modifier.size(26.dp).clip(RoundedCornerShape(6.dp)).background(if (on) Color.White else Color.Transparent).border(2.dp, Color.White, RoundedCornerShape(6.dp)), Alignment.Center) { if (on) Icon(Icons.OK, 18.dp, Red) }
                        Text(str(R.string.page, i + 1), color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaperScreen(st: PrepareState, onSettings: (Settings) -> Unit, onBack: () -> Unit) {
    val s = st.settings; val page = s.pages.firstOrNull() ?: 0; val size = st.source.sizes[page]
    fun first(f: Fit) = layout(st.source.sizes, s.copy(fit = f, pages = listOf(page), duplex = false))
    val tiles = first(Fit.Tiles); val actual = first(Fit.Actual).first(); val matched = suggestPaper(size, s.caps.papers)
    val percent = (first(s.fit).first().scale * 100).roundToInt()
    Page(str(R.string.paper_scale), onBack, { MainButton(str(R.string.use_sizes), onClick = onBack) }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            PaperDrawing(st, page)
            Column(Modifier.padding(horizontal = 16.dp)) {
                if (matched != s.paper) Text(
                    str(R.string.document_format, formatName(size)) + " " + if (matched == null) str(R.string.largest_paper, s.caps.papers.maxBy { it.w * it.h }.label) else str(R.string.chosen_paper, s.paper.label),
                    Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFF3C4)).padding(12.dp, 8.dp), fontSize = 16.sp,
                )
                var open by remember { mutableStateOf(false) }
                Line {
                    Text(str(R.string.paper), Modifier.weight(1f))
                    ExposedDropdownMenuBox(open, { open = it }) {
                        Row(Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).heightIn(min = 48.dp).border(2.dp, Red, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp).semantics { contentDescription = str(R.string.paper_is, s.paper.label) }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            Text(s.paper.label + if (s.paper == matched) str(R.string.of_document) else "", fontWeight = FontWeight.SemiBold); ExposedDropdownMenuDefaults.TrailingIcon(open)
                        }
                        ExposedDropdownMenu(open, { open = false }, matchAnchorWidth = false, containerColor = Color.White) {
                            for (p in s.caps.papers) DropdownMenuItem({ Text(p.label + if (p == matched) str(R.string.of_document) else "") }, { open = false; onSettings(s.copy(paper = p)) })
                        }
                    }
                }
                Column(Modifier.selectableGroup()) {
                    RadioLine(str(R.string.fit), str(R.string.fit_note, (first(Fit.Page).first().scale * 100).roundToInt()), s.fit == Fit.Page) { onSettings(s.copy(fit = Fit.Page)) }
                    RadioLine(str(R.string.actual), if (actual.overflows(s.paper)) str(R.string.actual_cut) else str(R.string.actual_note), s.fit == Fit.Actual) { onSettings(s.copy(fit = Fit.Actual)) }
                    RadioLine(str(R.string.tiles), if (tiles.size == 1) str(R.string.one_sheet_enough) else str(R.string.tiles_note, tiles.size, s.paper.label), s.fit == Fit.Tiles) { onSettings(s.copy(fit = Fit.Tiles)) }
                }
                StepLine(str(R.string.percent), "$percent%", str(R.string.smaller), str(R.string.bigger),
                    { onSettings(s.copy(fit = Fit.Percent(((percent - 1) / 5 * 5).coerceAtLeast(10)))) }, { onSettings(s.copy(fit = Fit.Percent((percent / 5 * 5 + 5).coerceAtMost(400)))) })
            }
        }
    }
}

/** Il documento sopra i fogli che servono per stamparlo. */
@Composable
private fun PaperDrawing(st: PrepareState, page: Int) {
    val s = st.settings; val sheets = layout(st.source.sizes, s.copy(pages = listOf(page), duplex = false))
    val (whole, ws) = wholePage(st.source, s, page); val image = rendered(whole, ws, st.source, st.placed, 900); val filter = printFilter(s)
    Canvas(Modifier.fillMaxWidth().background(Red).height(250.dp).padding(16.dp).semantics { contentDescription = plural(R.plurals.document_sheets, sheets.size) }) {
        // Coordinate in mm con l'origine nell'angolo del documento.
        val c = sheets[0].content; val k = sheets[0].scale
        val doc = Rect(0f, 0f, (c.w * k).toFloat(), (c.h * k).toFloat())
        val papers = sheets.map { val v = viewSize(s.paper, it.landscape); Rect(-it.x.toFloat(), -it.y.toFloat(), (v.w - it.x).toFloat(), (v.h - it.y).toFloat()) }
        val l = minOf(doc.left, papers.minOf { it.left }); val t = minOf(doc.top, papers.minOf { it.top })
        val r = maxOf(doc.right, papers.maxOf { it.right }); val b = maxOf(doc.bottom, papers.maxOf { it.bottom })
        val z = minOf(this.size.width / (r - l), this.size.height / (b - t))
        translate((this.size.width - (r - l) * z) / 2 - l * z, (this.size.height - (b - t) * z) / 2 - t * z) {
            fun Rect.px() = Rect(left * z, top * z, right * z, bottom * z)
            val d = doc.px(); val area = Path()
            drawRect(Color.White.copy(alpha = .28f), d.topLeft, d.size)
            papers.forEachIndexed { i, p ->
                val q = p.px(); area.addRect(q); val tile = sheets[i].tile
                drawRect(if (tile != null && (tile.row + tile.col) % 2 == 0) Color(0xFFFDF0B8) else Color.White, q.topLeft, q.size)
            }
            if (image != null) clipPath(area) { drawImage(image, dstOffset = IntOffset(0, 0), dstSize = IntSize(d.width.roundToInt().coerceAtLeast(1), d.height.roundToInt().coerceAtLeast(1)), colorFilter = filter, blendMode = BlendMode.Multiply) }
            if (papers.size > 1) for (p in papers) p.px().let { drawRect(Off, it.topLeft, it.size, style = Stroke(1f)) }
        }
    }
}

@Composable
fun SignScreen(st: PrepareState, saved: List<Signature>, onPlaced: (List<Placed>) -> Unit, onSave: (Signature) -> Unit, onDelete: (Signature) -> Unit, onBack: () -> Unit) {
    val page = st.page; val (sheet, ps) = wholePage(st.source, st.settings, page); val c = sheet.content
    val mine = st.placed.lastOrNull { it.page == page }; val others = st.placed.filter { it !== mine }
    // Il dito manda più movimenti per fotogramma: si parte sempre dall'ultima posizione, non dall'ultima disegnata.
    val live = remember { arrayOf(mine) }; SideEffect { live[0] = mine }; val rest by rememberUpdatedState(others)
    var drawing by remember { mutableStateOf(false) }
    fun place(g: Signature) {
        val w = minOf(60.0, c.w / 2)
        // Una firma sostituisce la firma, mai una scritta.
        val old = mine?.takeIf { it.signature.text == null }
        onPlaced((if (old == null) st.placed else others) + (old?.copy(signature = g) ?: Placed(g, page, sheet.turns, c.w - w - minOf(20.0, c.w / 10), c.h * .8, w)))
    }
    var deleting by remember { mutableStateOf<Signature?>(null) }
    deleting?.let { g ->
        AlertDialog({ deleting = null }, title = { Text(str(R.string.delete_signature_q)) }, text = { Text(str(R.string.delete_signature_note)) },
            confirmButton = { TextButton({ deleting = null; onDelete(g); onPlaced(st.placed.filter { it.signature.id != g.id }) }) { Text(str(R.string.delete)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(str(R.string.cancel)) } })
    }
    var writing by remember { mutableStateOf(false) }
    // Righe e quadratini trovati sulla pagina: basta toccarli.
    val zones by produceState(emptyList<Zone>(), st.source, page, sheet) { value = withContext(Dispatchers.Default) { runCatching {
        val b = preview(sheet, ps, st.source, emptyList(), 5.0); val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        findZones(ByteArray(px.size) { i -> ((px[i] shr 16 and 255) * 77 + (px[i] shr 8 and 255) * 150 + (px[i] and 255) * 29 shr 8).toByte() }, b.width, b.height, 5.0).also { b.recycle() }.takeIf { it.size <= 300 }.orEmpty()
    }.getOrDefault(emptyList()) } }
    val spots by rememberUpdatedState(zones); var line by remember { mutableStateOf<Zone?>(null) }
    fun write(t: String, z: Zone) {
        val g = written(t); val size = if (z.check) minOf(z.w, z.h) * 1.15 / g.height else minOf(g.naturalWidth(), z.w, z.h * 1.25 / g.height); val tall = size * g.height
        onPlaced(st.placed + Placed(g, page, sheet.turns, if (z.check) z.x + (z.w - size) / 2 else z.x + minOf(1.0, z.w - size), if (z.check) z.y + (z.h - tall) / 2 else z.y + z.h - tall * .82, size))
    }
    line?.let { z -> TextDialog({ line = null }) { t -> line = null; write(t, z) } }
    if (writing) TextDialog({ writing = false }) { t -> writing = false; val g = written(t); val w = minOf(g.naturalWidth(), c.w * .9); onPlaced(st.placed + Placed(g, page, sheet.turns, (c.w - w) / 2, c.h * .45, w)) }
    if (drawing) SignaturePad({ drawing = false }) { drawing = false; onSave(it); place(it) }
    Page(str(R.string.sign_page, page + 1), onBack, { MainButton(str(R.string.done), onClick = onBack) }) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(Red).padding(16.dp, 4.dp, 16.dp, 16.dp), Alignment.Center) {
            val k = minOf(maxWidth / c.w.toFloat(), maxHeight / c.h.toFloat())
            Box(Modifier.size(k * c.w.toFloat(), k * c.h.toFloat()).background(Color.White).semantics { contentDescription = str(R.string.sign_hint, page + 1) }
                .pointerInput(page, c) {
                    // Un tocco sceglie quale firma o scritta spostare.
                    detectTapGestures { at ->
                        val mm = size.width / c.w; val all = rest + listOfNotNull(live[0])
                        val hit = all.lastOrNull { it.page == page && it.turns == sheet.turns && at.x / mm in it.x - 3..it.x + it.width + 3 && at.y / mm in it.y - 3..it.y + it.width * it.signature.height + 3 }
                        if (hit != null) { live[0] = hit; onPlaced(all - hit + hit); return@detectTapGestures }
                        val x = at.x / mm; val y = at.y / mm
                        val z = spots.filter { x in it.x - 3..it.x + it.w + 3 && y in it.y - 3..it.y + it.h + 3 }.minByOrNull { kotlin.math.hypot(x - it.x - it.w / 2, (y - it.y - it.h / 2) * 4) } ?: return@detectTapGestures
                        if (z.check) write("X", z) else line = z
                    }
                }
                .pointerInput(page, c) {
                    val mm = size.width / c.w
                    detectTransformGestures { _, pan, zoom, _ ->
                        val p = live[0] ?: return@detectTransformGestures
                        val w = (p.width * zoom).coerceIn(if (p.signature.text == null) 15.0 else 2.0, c.w); val h = w * p.signature.height
                        val moved = p.copy(width = w, x = (p.x + pan.x / mm - (w - p.width) / 2).coerceIn(-w / 2, c.w - w / 2), y = (p.y + pan.y / mm - (h - p.width * p.signature.height) / 2).coerceIn(-h / 2, c.h - h / 2))
                        live[0] = moved; onPlaced(rest + moved)
                    }
                }) {
                rendered(sheet, ps, st.source, others, 1200)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                Canvas(Modifier.fillMaxSize()) { val mm = (this.size.width / c.w).toFloat(); for (z in zones) drawRect(Pink.copy(alpha = .45f), Offset(z.x.toFloat() * mm, z.y.toFloat() * mm), androidx.compose.ui.geometry.Size(z.w.toFloat() * mm, z.h.toFloat() * mm)) }
                if (mine != null) Canvas(Modifier.fillMaxSize()) {
                    val mm = (this.size.width / c.w).toFloat(); val w = mine.width.toFloat() * mm
                    translate(mine.x.toFloat() * mm, mine.y.toFloat() * mm) {
                        drawRect(Color(0x55F7DC6F), Offset(-6f, -6f), androidx.compose.ui.geometry.Size(w + 12, w * mine.signature.height + 12))
                        drawPath(mine.signature.path(w).asComposePath(), Color.Black, style = if (mine.signature.text != null) androidx.compose.ui.graphics.drawscope.Fill else Stroke(.5f * mm, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
        }
        Column(Modifier.padding(16.dp, 12.dp, 16.dp, 0.dp), Arrangement.spacedBy(10.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                for (g in saved) {
                    val on = mine?.signature?.id == g.id
                    Column(Modifier.width(150.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Pale else Color.White).border(2.dp, if (on) Red else Line, RoundedCornerShape(12.dp)).clickable(role = Role.Button) { place(g) }.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Canvas(Modifier.size(110.dp, 34.dp)) {
                            val w = minOf(size.width, size.height / g.height.coerceAtLeast(.05f))
                            translate((size.width - w) / 2, (size.height - w * g.height) / 2) { drawPath(g.path(w).asComposePath(), Ink, style = Stroke(3f, cap = StrokeCap.Round)) }
                        }
                        Text(str(R.string.saved_signature), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    }
                }
                Column(Modifier.width(150.dp).clip(RoundedCornerShape(12.dp)).border(2.dp, Line, RoundedCornerShape(12.dp)).clickable(role = Role.Button) { drawing = true }.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.height(34.dp), Alignment.Center) { Icon(Icons.PEN, tint = Ink) }; Text(str(R.string.sign_now), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
            }
            SoftButton(str(R.string.add_text), Modifier.fillMaxWidth()) { writing = true }
            if (mine == null) Hint(str(if (zones.isEmpty()) R.string.choose_signature else R.string.tap_line))
            else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftButton(str(R.string.remove), Modifier.weight(1f)) { onPlaced(others) }
                if (saved.any { it.id == mine.signature.id }) SoftButton(str(R.string.delete_signature), Modifier.weight(1f)) { deleting = mine.signature }
            }
        }
    }
}

/** Una scritta per i moduli senza caselle: testo libero, crocetta o data di oggi. */
@Composable
private fun TextDialog(onClose: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(onClose, title = { Text(str(R.string.add_text)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(text, { text = it.take(200) }, Modifier.fillMaxWidth(), label = { Text(str(R.string.text)) }, singleLine = true)
            SoftButton(str(R.string.cross), Modifier.fillMaxWidth()) { onDone("X") }
            SoftButton(str(R.string.today), Modifier.fillMaxWidth()) { onDone(java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT).format(java.util.Date())) }
        }
    }, confirmButton = { TextButton({ onDone(text.trim()) }, enabled = text.isNotBlank()) { Text(str(R.string.add)) } }, dismissButton = { TextButton(onClose) { Text(str(R.string.cancel)) } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FillScreen(fields: List<Field>, values: Map<String, String>, onValue: (String, String) -> Unit, onDone: () -> Unit, onBack: () -> Unit) =
    Page(str(R.string.form), onBack, { MainButton(str(R.string.use_form), onClick = onDone) }) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(fields, { _, f -> f.name }) { i, f ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (i == 0 || fields[i - 1].page != f.page) Text(str(R.string.page, f.page + 1), Modifier.semantics { heading() }, fontWeight = FontWeight.Bold)
                    val v = values[f.name].orEmpty()
                    when (f.type) {
                        "check" -> SwitchLine(f.label, v.isNotEmpty()) { onValue(f.name, if (it) "true" else "") }
                        "choice" -> { var open by remember { mutableStateOf(false) }
                            ExposedDropdownMenuBox(open, { open = it }) {
                                OutlinedTextField(v, {}, Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(), readOnly = true, label = { Text(f.label) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) })
                                ExposedDropdownMenu(open, { open = false }, containerColor = Color.White) { for (o in listOf("") + f.options) DropdownMenuItem({ Text(o.ifEmpty { str(R.string.nothing) }) }, { open = false; onValue(f.name, o) }) }
                            } }
                        // "Avanti" sulla tastiera porta alla casella seguente, senza toccare punti piccoli.
                        else -> OutlinedTextField(v, { onValue(f.name, it) }, Modifier.fillMaxWidth(), label = { Text(f.label) }, singleLine = !f.multiline, keyboardOptions = KeyboardOptions(imeAction = if (f.multiline) ImeAction.Default else ImeAction.Next))
                    }
                }
            }
        }
    }

@Composable
private fun SignaturePad(onClose: () -> Unit, onDone: (Signature) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Float>>() }; var current by remember { mutableStateOf(emptyList<Float>()) }
    AlertDialog(onClose, title = { Text(str(R.string.sign_finger)) }, text = {
        Canvas(Modifier.fillMaxWidth().height(170.dp).border(2.dp, Red, RoundedCornerShape(12.dp)).semantics { contentDescription = str(R.string.sign_box) }.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val p = awaitPointerEvent().changes.first(); p.consume()
                    if (p.pressed) current = current + p.position.x.coerceIn(0f, size.width.toFloat()) + p.position.y.coerceIn(0f, size.height.toFloat())
                    else if (current.isNotEmpty()) { strokes += current; current = emptyList() }
                }
            }
        }) {
            for (s in strokes + listOf(current)) if (s.size >= 2) drawPath(Signature("", listOf(s), 0f).path(1f).asComposePath(), Ink, style = Stroke(6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }, confirmButton = { TextButton({ normalize(strokes)?.let(onDone) }, enabled = strokes.isNotEmpty()) { Text(str(R.string.use_save)) } },
        dismissButton = { Row { TextButton({ strokes.clear() }) { Text(str(R.string.redo)) }; TextButton(onClose) { Text(str(R.string.cancel)) } } })
}

/** Android non lascia attivare l'OTG alle app: si spiega come fare e si aprono le impostazioni. */
@Composable
fun CableDialog(printer: PrinterState, usbHost: Boolean, onSettings: () -> Unit, onWait: (() -> Unit)? = null, onClose: () -> Unit) = AlertDialog(onClose,
    title = { Text(if (printer is PrinterState.Unsupported) str(R.string.unsupported_title) else str(R.string.connect_printer)) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            if (printer is PrinterState.Unsupported) Text(str(R.string.unsupported_text, printer.name))
            else {
                Text(str(R.string.step_on))
                Text(str(R.string.step_wifi))
                if (!LocalOnLan.current) Text(str(R.string.no_wifi), color = AlertInk, fontWeight = FontWeight.SemiBold)
                Text(str(R.string.step_cable))
                Text(str(R.string.step_otg))
                Text(str(R.string.otg_note), color = Soft, fontSize = 16.sp)
                if (onWait != null) SoftButton(str(R.string.print_when_back), Modifier.fillMaxWidth(), onWait)
                if (!usbHost) Text(str(R.string.no_usb_host), color = AlertInk, fontWeight = FontWeight.SemiBold)
            }
        }
    },
    confirmButton = { if (printer !is PrinterState.Unsupported) TextButton(onSettings) { Text(str(R.string.open_settings)) } },
    dismissButton = { TextButton(onClose) { Text(str(R.string.close)) } })

@Composable
fun AddressDialog(checking: Boolean, failed: Boolean, onAdd: (String) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(onClose, title = { Text(str(R.string.add_address)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            Text(str(R.string.address_help))
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(str(R.string.address)) }, placeholder = { Text("192.168.1.50") }, isError = failed, singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { onAdd(text) })
            if (failed) Text(str(R.string.address_failed), Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, color = AlertInk, fontWeight = FontWeight.SemiBold)
        }
    }, confirmButton = { TextButton({ onAdd(text) }, enabled = text.isNotBlank() && !checking) { Text(str(if (checking) R.string.checking else R.string.add)) } },
        dismissButton = { TextButton(onClose) { Text(str(R.string.close)) } })
}

@Composable
fun PrinterScreen(printer: PrinterState, devices: List<NetDevice>, onChoose: (String) -> Unit, onAdd: () -> Unit, reviewOn: Boolean, busy: Boolean, onTag: () -> Unit, onTest: () -> Unit, onPrintSettings: () -> Unit, onNotifications: () -> Unit, onBack: () -> Unit) = Page(str(R.string.printer), onBack) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Box(Modifier.background(Red).padding(16.dp, 4.dp, 16.dp, 16.dp)) { PrinterTag(printer, onClick = onTag) }
        Column(Modifier.padding(horizontal = 16.dp)) {
            // Con una sola stampante, già in uso, non c'è niente da scegliere.
            val current = (printer as? PrinterState.Ready)?.id
            if (devices.any { it.id != current }) Column(Modifier.selectableGroup()) {
                Text(str(R.string.network_printers), Modifier.padding(top = 14.dp).semantics { heading() }, fontWeight = FontWeight.Bold)
                for (d in devices) RadioLine(d.name, if (d.caps == null) str(R.string.model_unsupported) else d.at.host, d.id == current) { if (d.caps != null) onChoose(d.id) }
            }
            LinkLine(str(R.string.add_address), onClick = onAdd)
            LinkLine(if (busy) str(R.string.opening_test) else str(R.string.print_test), onClick = onTest)
            LinkLine(str(R.string.android_menu), onClick = onPrintSettings)
            if (!reviewOn) { LinkLine(str(R.string.allow_notifications), onClick = onNotifications); Hint(str(R.string.notifications_why)) }
            Hint(str(R.string.network_note))
        }
    }
}

@Composable
fun LicensesScreen(onBack: () -> Unit) = Page(str(R.string.licenses), onBack) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(14.dp)) {
        for ((t, d) in listOf(
            str(R.string.this_app) to str(R.string.license_app),
            "brlaser" to str(R.string.license_brlaser),
            "PDF.js" to "Copyright Mozilla Foundation. Apache License 2.0.",
            "pdf-lib" to "Copyright Andrew Dillon. MIT License.",
            "Mammoth" to "Copyright Michael Williamson. BSD 2-Clause License.",
            "brother-escl" to "Copyright Grzesiek Kolodziejczyk. MIT License.",
            "Toner Saver" to "Copyright Alexprox7. MIT License.",
            "Zilla Slab" to str(R.string.license_zilla),
            "Atkinson Hyperlegible Next" to str(R.string.license_atkinson),
            str(R.string.androidx) to str(R.string.license_androidx),
            str(R.string.kotlin) to str(R.string.license_kotlin),
        )) Column { Text(t, fontWeight = FontWeight.Bold); Text(d) }
        val browser = LocalUriHandler.current
        // Senza un browser openUri lancia un'eccezione.
        val site = "https://github.com/Alexprox7/Printguin"
        LinkLine(str(R.string.privacy)) { runCatching { browser.openUri("$site/blob/main/docs/PRIVACY.md") } }
        LinkLine(str(R.string.source_code)) { runCatching { browser.openUri(site) } }
    }
}
