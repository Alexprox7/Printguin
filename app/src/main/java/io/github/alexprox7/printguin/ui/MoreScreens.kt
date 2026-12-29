// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.doc.*
import io.github.alexprox7.printguin.plural
import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.print.Size
import io.github.alexprox7.printguin.scan.*
import io.github.alexprox7.printguin.str
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ScanUi(
    val scanners: List<Scanner>, val chosen: String?, val looking: Boolean, val quality: Quality, val from: Source, val pages: List<ScanPage>,
    val busy: Boolean, val cancelling: Boolean, val error: String?, val crop: Boolean = true, val kept: Boolean = true, val clean: Boolean = true, val backs: Boolean = false,
) { val scanner get() = scanners.firstOrNull { it.id == chosen } ?: scanners.firstOrNull() }

@Composable
fun ScanScreen(
    st: ScanUi, onScanner: (String) -> Unit, onQuality: (Quality) -> Unit, onFrom: (Source) -> Unit, onScan: () -> Unit, onCancel: () -> Unit, onTurn: (ScanPage) -> Unit, onRemove: (ScanPage) -> Unit,
    onSave: () -> Unit, onShare: () -> Unit, onPrint: () -> Unit, onBack: () -> Unit, onImages: () -> Unit = {},
    onCrop: (Boolean) -> Unit = {}, onUndo: (ScanPage) -> Unit = {}, onMerge: () -> Unit = {}, onFresh: () -> Unit = {}, onArchive: () -> Unit = {}, onClean: (Boolean) -> Unit = {}, onBacks: () -> Unit = {},
) = Page(str(R.string.scan), onBack, {
    val s = st.scanner
    if (st.busy) ScanProgressFoot(st, onCancel)
    else if (st.pages.isEmpty()) MainButton(str(R.string.scan_start), s != null, onClick = onScan)
    else {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { SoftButton(str(R.string.scan_more), Modifier.weight(1f), onScan); SoftButton(str(R.string.print), Modifier.weight(1f), onPrint) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { SoftButton(plural(R.plurals.save_images, st.pages.size), Modifier.weight(1f), onImages); SoftButton(str(R.string.share), Modifier.weight(1f), onShare) }
        MainButton(str(R.string.save_pdf), onClick = onSave)
    }
}) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        val s = st.scanner; var sure by remember { mutableStateOf(false) }; var turning by remember { mutableStateOf(false) }
        ScanStatus(st)
        if (st.pages.isNotEmpty() && !st.busy) TextButton({ if (st.kept) onFresh() else sure = true }, Modifier.padding(top = 6.dp)) { Text(str(R.string.scan_new)) }
        if (st.backs && !st.busy) TextButton({ turning = true }) { Text(str(R.string.scan_backs)) }
        if (turning) AlertDialog({ turning = false }, title = { Text(str(R.string.scan_backs)) }, text = { Text(str(R.string.scan_backs_how)) }, confirmButton = { TextButton({ turning = false; onBacks() }) { Text(str(R.string.scan_start)) } }, dismissButton = { TextButton({ turning = false }) { Text(str(R.string.cancel)) } })
        // Senza archivio le pagine non salvate si perdono: si chiede.
        if (sure) AlertDialog({ sure = false }, text = { Text(str(R.string.scan_new_sure)) }, confirmButton = { TextButton({ sure = false; onFresh() }) { Text(str(R.string.scan_new)) } }, dismissButton = { TextButton({ sure = false }) { Text(str(R.string.cancel)) } })
        if (st.pages.isNotEmpty()) Row(Modifier.padding(vertical = 14.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
            st.pages.forEachIndexed { i, p -> Column(Modifier.width(170.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val name = str(R.string.page, i + 1)
                val image by produceState<ImageBitmap?>(null, p.jpeg) { value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(p.jpeg.path, BitmapFactory.Options().apply { inSampleSize = (p.dpi / 60).coerceAtLeast(1).takeHighestOneBit() })?.asImageBitmap() }.getOrNull() } }
                Box(Modifier.size(170.dp, 220.dp).background(Pale).border(1.dp, Line), Alignment.Center) { image?.let { Image(it, name, Modifier.fillMaxSize().padding(6.dp).rotate(p.turns * 90f), contentScale = ContentScale.Fit) } }
                Text(name, Modifier.padding(top = 6.dp), fontWeight = FontWeight.SemiBold)
                if (p.before.isNotEmpty() && !st.busy) TextButton({ onUndo(p) }) { Text(str(if (p.before.size > 1) R.string.split_pages else if (remember(p) { p.isCleaned() }) R.string.undo_clean else R.string.undo_crop)) }
                Row {
                    TextButton({ onTurn(p) }) { Text(str(R.string.rotate)) }
                    TextButton({ onRemove(p) }) { Text(str(R.string.remove)) }
                }
            } }
        }
        val small = remember(st.pages) { st.pages.size in 2..8 && st.pages.all { it.mm().let { (w, h) -> w > 0 && w * h < 210 * 297 / 2 } } }
        if (small && !st.busy) SoftButton(str(R.string.merge_pages), Modifier.fillMaxWidth(), onMerge)
        if (!st.busy) {
            LinkLine(str(R.string.archive), onClick = onArchive)
            ScannerChoice(st, onScanner)
            SwitchLine(str(R.string.auto_crop), st.crop, onChange = onCrop); Hint(str(R.string.auto_crop_note))
            SwitchLine(str(R.string.clean_scan), st.clean, onChange = onClean); Hint(str(R.string.clean_scan_note))
            Column(Modifier.padding(top = 10.dp).selectableGroup()) {
                RadioLine(str(R.string.q_grey), str(R.string.q_grey_note), st.quality == Quality.GREY) { onQuality(Quality.GREY) }
                RadioLine(str(R.string.q_colour), str(R.string.q_colour_note), st.quality == Quality.COLOUR) { onQuality(Quality.COLOUR) }
                RadioLine(str(R.string.q_photo), str(R.string.q_photo_note), st.quality == Quality.PHOTO) { onQuality(Quality.PHOTO) }
                RadioLine(str(R.string.q_fast), str(R.string.q_fast_note), st.quality == Quality.FAST) { onQuality(Quality.FAST) }
            }
            SourceChoice(st, onFrom)
        }
    }
}

/** Ritaglio per i documenti: la foto si sposta e si ingrandisce sotto una cornice ferma. */
@Composable
fun PhotoScreen(image: Bitmap, papers: List<Paper>, onDone: (RectF, Size, Paper, Int) -> Unit, onBack: () -> Unit) {
    var size by remember { mutableIntStateOf(0) }; val fit = papers.filter { p -> photoGrid(p, PHOTO_SIZES[size]).let { it.first * it.second > 0 } }
    var paper by remember { mutableStateOf(papers.firstOrNull { it.id == "A4" } ?: papers.first()) }
    val s = PHOTO_SIZES[size]; val most = photoGrid(paper, s).let { it.first * it.second }.coerceAtLeast(1)
    var count by remember(paper, size) { mutableIntStateOf(minOf(most, 8)) }
    // Riquadro del ritaglio nei punti della foto: centro e larghezza.
    val ratio = (s.h / s.w).toFloat(); val widest = minOf(image.width.toFloat(), image.height / ratio)
    var c by remember(size) { mutableStateOf(Triple(image.width / 2f, minOf(image.height / 2f, widest * ratio / 2 + image.height * .02f).coerceIn(widest * ratio / 2, image.height - widest * ratio / 2), widest)) }
    val crop = RectF(c.first - c.third / 2, c.second - c.third * ratio / 2, c.first + c.third / 2, c.second + c.third * ratio / 2)
    val shown = remember(image) { image.asImageBitmap() }
    Page(str(R.string.id_photo), onBack, { MainButton(str(R.string.photo_use), onClick = { onDone(crop, s, paper, count) }) }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            BoxWithConstraints(Modifier.fillMaxWidth().background(Red).padding(16.dp), Alignment.Center) {
                val w = minOf(300.dp / ratio, maxWidth)
                Canvas(Modifier.size(w, w * ratio).clip(RoundedCornerShape(2.dp)).semantics { contentDescription = str(R.string.photo_hint) }.pointerInput(size) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val width = (c.third / zoom).coerceIn(widest / 8, widest); val k = width / this.size.width; val hw = width / 2; val hh = hw * ratio
                        c = Triple((c.first - pan.x * k).coerceIn(hw, image.width - hw), (c.second - pan.y * k).coerceIn(hh, image.height - hh), width)
                    }
                }) {
                    drawImage(shown, IntOffset(crop.left.roundToInt(), crop.top.roundToInt()), IntSize(crop.width().roundToInt().coerceAtLeast(1), crop.height().roundToInt().coerceAtLeast(1)), dstSize = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt()))
                    // Il viso occupa circa tre quarti dell'altezza: l'ovale aiuta a centrarlo.
                    val h = this.size.height * .75f; val ow = h * .72f
                    drawOval(Color.White.copy(alpha = .85f), Offset((this.size.width - ow) / 2, this.size.height * .1f), androidx.compose.ui.geometry.Size(ow, h), style = Stroke(5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 14f))))
                }
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                Hint(str(R.string.photo_hint))
                Column(Modifier.selectableGroup()) { PHOTO_SIZES.forEachIndexed { i, p -> RadioLine("${p.w.roundToInt()} × ${p.h.roundToInt()} mm", str(when (i) { 0 -> R.string.photo_eu; 1 -> R.string.photo_us; 2 -> R.string.photo_big; else -> R.string.photo_small }), i == size) { size = i } } }
                val shownPapers = fit.filter { it.id in setOf("4x6", "A6", "A5", "A4", "Letter") }
                if (shownPapers.size > 1) ChoiceLine(str(R.string.paper), shownPapers.map { it.label.substringBefore(" cm") }, shownPapers.indexOf(paper)) { paper = shownPapers[it] }
                StepLine(str(R.string.photo_count), "$count", str(R.string.copy_less), str(R.string.copy_more), { count = maxOf(1, count - 1) }, { count = minOf(most, count + 1) })
            }
        }
    }
}

/** La persona sposta il riquadro sull'etichetta. [areas]: quote della pagina, null = pagina da saltare. */
@Composable
fun AreaScreen(source: PageSource, areas: List<Rect?>, onDone: (List<Rect?>) -> Unit, onBack: () -> Unit) {
    var all by remember(source) { mutableStateOf(List(source.sizes.size) { areas.getOrNull(it) ?: if (areas.isEmpty()) Rect(.05f, .05f, .95f, .5f) else null }) }
    var page by remember(source) { mutableIntStateOf(all.indexOfFirst { it != null }.coerceAtLeast(0)) }
    val z = source.sizes[page]; val here by rememberUpdatedState(all[page])
    fun set(r: Rect?) { all = all.toMutableList().also { it[page] = r } }
    Page(str(R.string.label_area), onBack, { MainButton(str(R.string.area_use), all.any { it != null }, onClick = { onDone(all) }) }) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(Red).padding(16.dp), Alignment.Center) {
            val k = minOf(maxWidth / z.w.toFloat(), maxHeight / z.h.toFloat())
            val image by produceState<ImageBitmap?>(null, source, page) { value = withContext(Dispatchers.Default) { runCatching { val m = Settings(pages = listOf(page), paper = Paper("doc", "", z.w, z.h), landscape = false); preview(layout(source.sizes, m).first(), m, source, emptyList(), 1100 / maxOf(z.w, z.h)).asImageBitmap() }.getOrNull() } }
            Canvas(Modifier.size(k * z.w.toFloat(), k * z.h.toFloat()).background(Color.White).semantics { contentDescription = str(R.string.area_hint) }.pointerInput(page) {
                var grip = 0
                detectDragGestures({ at ->
                    val r = here; grip = 0
                    if (r != null) {
                        val near = 40.dp.toPx(); fun by(x: Float, y: Float) = (Offset(x * size.width, y * size.height) - at).getDistance()
                        val d = listOf(by(r.left, r.top), by(r.right, r.top), by(r.left, r.bottom), by(r.right, r.bottom)); val i = d.indices.minBy { d[it] }
                        grip = if (d[i] < near) i + 1 else if (at.x / size.width in r.left..r.right && at.y / size.height in r.top..r.bottom) 5 else 0
                    }
                }) { _, by ->
                    val r = here ?: return@detectDragGestures; val dx = by.x / size.width; val dy = by.y / size.height; val least = .06f
                    when (grip) {
                        5 -> { val x = dx.coerceIn(-r.left, 1 - r.right); val y = dy.coerceIn(-r.top, 1 - r.bottom); set(r.translate(x, y)) }
                        1, 2, 3, 4 -> set(Rect(
                            if (grip % 2 == 1) (r.left + dx).coerceIn(0f, r.right - least) else r.left, if (grip <= 2) (r.top + dy).coerceIn(0f, r.bottom - least) else r.top,
                            if (grip % 2 == 0) (r.right + dx).coerceIn(r.left + least, 1f) else r.right, if (grip > 2) (r.bottom + dy).coerceIn(r.top + least, 1f) else r.bottom))
                    }
                }
            }) {
                image?.let { drawImage(it, dstSize = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt())) }
                val r = here?.let { Rect(it.left * this.size.width, it.top * this.size.height, it.right * this.size.width, it.bottom * this.size.height) }
                val shade = Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(Offset.Zero, this@Canvas.size)); if (r != null) addRect(r) }
                drawPath(shade, Color.Black.copy(alpha = .45f))
                if (r != null) { drawRect(Red, r.topLeft, r.size, style = Stroke(6f)); for (p in listOf(r.topLeft, r.topRight, r.bottomLeft, r.bottomRight)) { drawCircle(Color.White, 26f, p); drawCircle(Red, 18f, p) } }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Hint(str(R.string.area_hint))
            if (all.size > 1) StepLine(str(R.string.pages), str(R.string.page_of, page + 1, all.size), str(R.string.previous_page), str(R.string.next_page), { page = maxOf(0, page - 1) }, { page = minOf(all.size - 1, page + 1) })
            if (all.size > 1) SwitchLine(str(R.string.area_page), here != null) { set(if (it) Rect(.05f, .05f, .95f, .5f) else null) }
        }
    }
}

@Composable
fun PresetsDialog(presets: List<Preset>, onUse: (Preset) -> Unit, onSave: (String) -> Unit, onDelete: (Preset) -> Unit, onClose: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(onClose, title = { Text(str(R.string.presets)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            for (p in presets) Line {
                Text(p.name, Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button) { onUse(p) }.wrapContentHeight(), color = Red, fontWeight = FontWeight.Bold)
                TextButton({ onDelete(p) }, Modifier.semantics { contentDescription = str(R.string.delete_named, p.name) }) { Text(str(R.string.delete)) }
            }
            if (presets.isEmpty()) Hint(str(R.string.presets_none))
            OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth().padding(top = 12.dp), label = { Text(str(R.string.preset_name)) }, singleLine = true)
        }
    }, confirmButton = { TextButton({ onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(str(R.string.preset_save)) } }, dismissButton = { TextButton(onClose) { Text(str(R.string.close)) } })
}

/** Documenti che partiranno appena la stampante si fa viva. */
@Composable
fun QueueBox(names: List<Pair<String, () -> Unit>>) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFFFF3C4)).padding(14.dp, 8.dp)) {
    Text(plural(R.plurals.queued, names.size), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontWeight = FontWeight.Bold)
    for ((n, cancel) in names) Row(verticalAlignment = Alignment.CenterVertically) { Text(n, Modifier.weight(1f)); TextButton(cancel) { Text(str(R.string.cancel)) } }
}

@Composable
fun ScanProgressFoot(st: ScanUi, onCancel: () -> Unit) = SoftButton(str(if (st.cancelling) R.string.cancelling else R.string.cancel_scan), Modifier.fillMaxWidth()) { if (!st.cancelling) onCancel() }

@Composable
fun ScanStatus(st: ScanUi) {
    if (st.error != null) Text(st.error, Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Alert).padding(14.dp).semantics { liveRegion = LiveRegionMode.Assertive }, AlertInk, fontWeight = FontWeight.SemiBold)
    if (st.busy) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp)); Text(str(R.string.scanning), Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, fontWeight = FontWeight.Bold) }
}

@Composable
fun ScannerChoice(st: ScanUi, onScanner: (String) -> Unit) {
    val s = st.scanner
    if (s == null) { if (st.looking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp)); Hint(str(if (!LocalOnLan.current) R.string.no_wifi else if (st.looking) R.string.scan_looking else R.string.scan_none)) }
    else Column(Modifier.selectableGroup()) { for (d in st.scanners) RadioLine(d.name, d.id, d.id == s.id) { onScanner(d.id) } }
}

@Composable
fun SourceChoice(st: ScanUi, onFrom: (Source) -> Unit) {
    val s = st.scanner
    if (s != null && s.sources.size > 1) Column(Modifier.padding(top = 10.dp).selectableGroup()) {
        for (f in s.sources) RadioLine(str(when (f) { Source.GLASS -> R.string.from_glass; Source.FEEDER -> R.string.from_feeder; Source.FEEDER_BOTH -> R.string.from_feeder_both; Source.AUTO -> R.string.from_auto }), "", st.from == f) { onFrom(f) }
    } else if (s?.sources?.singleOrNull() == Source.AUTO) Hint(str(R.string.from_auto_note))
}
