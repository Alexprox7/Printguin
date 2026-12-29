// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.plural
import io.github.alexprox7.printguin.print.*
import io.github.alexprox7.printguin.scan.*
import io.github.alexprox7.printguin.str

/** [flip]: il fronte della tessera è acquisito, manca il retro. */
class CopyUi(val settings: Settings, val card: Boolean, val flip: Boolean, val look: Boolean, val job: JobState?, val clean: Boolean = true)

@Composable
fun CopyScreen(
    st: ScanUi, c: CopyUi, onScanner: (String) -> Unit, onFrom: (Source) -> Unit, onSettings: (Settings) -> Unit, onCard: (Boolean) -> Unit, onLook: (Boolean) -> Unit,
    onStart: () -> Unit, onFrontOnly: () -> Unit, onStop: () -> Unit, onCancelScan: () -> Unit, onResume: (Int) -> Unit, onCloseJob: () -> Unit, onBack: () -> Unit, onClean: (Boolean) -> Unit = {},
) = Page(str(R.string.copy), onBack, {
    if (st.busy) ScanProgressFoot(st, onCancelScan)
    else if (c.job != null) JobPanel(c.job, onResume, onCloseJob, { it })
    else if (c.flip) {
        SoftButton(str(R.string.card_front_only), Modifier.fillMaxWidth(), onFrontOnly); SoftButton(str(R.string.cancel), Modifier.fillMaxWidth(), onStop)
        MainButton(str(R.string.card_scan_back), st.scanner != null, onClick = onStart)
    } else MainButton(str(if (c.card) R.string.card_scan_front else R.string.copy), st.scanner != null, onClick = onStart)
}) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        val s = c.settings
        ScanStatus(st)
        if (c.flip && !st.busy) Text(str(R.string.card_flip), Modifier.padding(vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }, fontWeight = FontWeight.Bold)
        if (c.flip || st.busy) return@Column
        ScannerChoice(st, onScanner)
        Column(Modifier.padding(top = 10.dp).selectableGroup()) {
            RadioLine(str(R.string.copy_sheet), str(R.string.copy_sheet_note), !c.card) { onCard(false) }
            RadioLine(str(R.string.card), str(R.string.card_note), c.card) { onCard(true) }
        }
        StepLine(str(R.string.copies), "${s.copies}", str(R.string.copy_less), str(R.string.copy_more), { onSettings(s.copy(copies = maxOf(1, s.copies - 1))) }, { onSettings(s.copy(copies = minOf(99, s.copies + 1))) })
        if (!c.card) {
            val percent = (s.fit as? Fit.Percent)?.value ?: 100
            ChoiceLine(str(R.string.copy_size), listOf(str(R.string.copy_actual), str(R.string.copy_fit), "%"), when (s.fit) { Fit.Actual -> 0; is Fit.Percent -> 2; else -> 1 }) { onSettings(s.copy(fit = when (it) { 0 -> Fit.Actual; 1 -> Fit.Page; else -> Fit.Percent(percent) })) }
            if (s.fit is Fit.Percent) StepLine(str(R.string.percent), "$percent%", str(R.string.smaller), str(R.string.bigger), { onSettings(s.copy(fit = Fit.Percent((percent - 5).coerceAtLeast(25)))) }, { onSettings(s.copy(fit = Fit.Percent((percent + 5).coerceAtMost(400)))) })
            ChoiceLine(str(R.string.per_sheet), listOf("1", "2", "4"), s.perSheet.ordinal.coerceAtMost(2)) { onSettings(s.copy(perSheet = PerSheet.entries[it])) }
            if (s.caps.duplex) SwitchLine(str(R.string.two_sided), s.duplex) { onSettings(s.copy(duplex = it)) }
        }
        if (!c.card) SwitchLine(str(R.string.clean_scan), c.clean, onChange = onClean)
        ToneLines(s, onSettings)
        SwitchLine(str(R.string.copy_look), c.look, onChange = onLook)
        SourceChoice(st, onFrom)
    }
}

@Composable
fun ArchiveScreen(kept: List<Kept>, on: Boolean, days: Int, left: (Kept) -> Int, onOpen: (Kept) -> Unit, onDelete: (List<Kept>) -> Unit, onOn: (Boolean) -> Unit, onDays: (Int) -> Unit, onBack: () -> Unit) =
    KeptScreen(KeptTexts(R.string.archive, R.string.archive_on, R.string.archive_note, R.string.archive_empty, R.string.archive_delete, R.string.archive_off), kept, { null to it.time }, { plural(R.plurals.archive_pages, it.pages.size) }, on, days, left, onOpen, onDelete, onOn, onDays, onBack)

@Composable
fun HistoryScreen(past: List<Past>, on: Boolean, days: Int, left: (Past) -> Int, onOpen: (Past) -> Unit, onDelete: (List<Past>) -> Unit, onOn: (Boolean) -> Unit, onDays: (Int) -> Unit, onBack: () -> Unit) =
    KeptScreen(KeptTexts(R.string.history, R.string.history_on, R.string.history_note, R.string.history_empty, R.string.history_delete, R.string.history_off), past, { it.name to it.time }, { null }, on, days, left, onOpen, onDelete, onOn, onDays, onBack)

private class KeptTexts(val title: Int, val on: Int, val note: Int, val empty: Int, val delete: Int, val off: Int)

/** Un elenco che si elimina da solo. Senza nome, il titolo di una riga è la data. */
@Composable
private fun <T> KeptScreen(t: KeptTexts, items: List<T>, head: (T) -> Pair<String?, Long>, detail: @Composable (T) -> String?, on: Boolean, days: Int, left: (T) -> Int, onOpen: (T) -> Unit, onDelete: (List<T>) -> Unit, onOn: (Boolean) -> Unit, onDays: (Int) -> Unit, onBack: () -> Unit) = Page(str(t.title), onBack) {
    val context = LocalContext.current; var asking by remember { mutableStateOf<T?>(null) }; var off by remember { mutableStateOf(false) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        SwitchLine(str(t.on), on) { if (!it && items.isNotEmpty()) off = true; onOn(it) }
        if (on || items.isNotEmpty()) { val i = DAYS.indexOfLast { it <= days }.coerceAtLeast(0); StepLine(str(R.string.archive_days), plural(R.plurals.days, days), str(R.string.fewer_days), str(R.string.more_days), { onDays(DAYS[maxOf(0, i - 1)]) }, { onDays(DAYS[minOf(DAYS.size - 1, i + 1)]) }) }
        Hint(str(t.note))
        if (items.isEmpty()) Text(str(t.empty), Modifier.padding(vertical = 14.dp))
        for (k in items) Line {
            val (name, time) = head(k); val date = DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
            Column(Modifier.weight(1f).clickable(role = Role.Button) { onOpen(k) }.padding(vertical = 10.dp)) { Text(name ?: date, color = Red, fontWeight = FontWeight.Bold); Text(listOfNotNull(date.takeIf { name != null }, detail(k), plural(R.plurals.archive_left, left(k))).joinToString(" · "), color = Soft) }
            TextButton({ asking = k }, Modifier.semantics { contentDescription = str(R.string.delete_named, name ?: date) }) { Text(str(R.string.delete)) }
        }
    }
    asking?.let { k -> AlertDialog({ asking = null }, text = { Text(str(t.delete)) }, confirmButton = { TextButton({ asking = null; onDelete(listOf(k)) }) { Text(str(R.string.delete)) } }, dismissButton = { TextButton({ asking = null }) { Text(str(R.string.cancel)) } }) }
    if (off) AlertDialog({ off = false }, text = { Text(str(t.off)) }, confirmButton = { TextButton({ off = false; onDelete(items) }) { Text(str(R.string.archive_delete_all)) } }, dismissButton = { TextButton({ off = false }) { Text(str(R.string.archive_keep)) } })
}

private val DAYS = listOf(1, 3, 5, 10, 15, 30, 60, 90, 180, 365)
