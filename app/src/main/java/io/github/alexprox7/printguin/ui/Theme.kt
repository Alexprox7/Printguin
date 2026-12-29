// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.ui

import io.github.alexprox7.printguin.str
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.alexprox7.printguin.R

val Red = Color(0xFF6E1A30); val Deep = Color(0xFF5D1427); val Ink = Color(0xFF211A1D); val Soft = Color(0xFF5E5358)
val Pink = Color(0xFFF6B9C8); val Yellow = Color(0xFFF7DC6F); val Pale = Color(0xFFF6E6EA); val Line = Color(0xFFE3D5D9)
val Alert = Color(0xFFFFD0A0); val AlertInk = Color(0xFF8F2F00); val Off = Color(0xFF756B6F)

@OptIn(ExperimentalTextApi::class)
private val Body = FontFamily(listOf(400, 600, 700).map { Font(R.font.atkinson, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
val Slab = FontFamily(Font(R.font.zilla_slab_semibold, FontWeight.SemiBold))
val Title = TextStyle(fontFamily = Slab, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 30.sp)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val base = TextStyle(fontFamily = Body, fontSize = 17.sp, lineHeight = 23.sp)
    MaterialTheme(
        lightColorScheme(primary = Red, onPrimary = Color.White, secondaryContainer = Pale, onSecondaryContainer = Red, surface = Color.White,
            onSurface = Ink, onSurfaceVariant = Soft, background = Color.White, onBackground = Ink, outline = Off, surfaceContainerHigh = Color.White),
        typography = Typography(bodyLarge = base, bodyMedium = base.copy(fontSize = 16.sp), labelLarge = base.copy(fontWeight = FontWeight.SemiBold),
            headlineSmall = Title.copy(fontSize = 24.sp)),
    ) { ProvideTextStyle(base, content) }
}

object Icons {
    const val PRINTER = "M7 9V3h10v6M7 18H4v-8h16v8h-3M7 14h10v7H7z"; const val TURN = "M20 11a8 8 0 1 0 -2 6M20 5v6h-6"
    const val BACK = "M15 5l-7 7 7 7"; const val NEXT = "M9 5l7 7-7 7"; const val FILE = "M6 3h8l4 4v14H6zM14 3v4h4"
    const val MINUS = "M5 12h14"; const val PLUS = "M5 12h14M12 5v14"; const val OK = "M5 13l5 5L19 7"; const val LABEL = "M4 5h16v14H4zM7 9v6M10 9v6M12 9v6M15 9v6M17 9v6"; const val COPY = "M8 3h12v14H8zM8 7H4v14h12v-4"; const val SCAN = "M5 8V4h14v4M3 12h18M5 16v4h14v-4"; const val FACE = "M4 3h16v18H4zM12 7a3 3 0 1 0 .01 0M7 18a5 5 0 0 1 10 0"; const val PEN = "M4 20l1-5L16 4l4 4L9 19zM13 7l4 4"
}

@Composable
fun Icon(path: String, size: Dp = 26.dp, tint: Color = LocalContentColor.current) {
    val p = androidx.compose.runtime.remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(Modifier.size(size)) { scale(this.size.width / 24f, androidx.compose.ui.geometry.Offset.Zero) { drawPath(p, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
}

@Composable
fun MainButton(text: String, enabled: Boolean = true, modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) = Button(
    onClick, modifier.heightIn(min = 58.dp), enabled, RoundedCornerShape(12.dp),
    ButtonDefaults.buttonColors(disabledContainerColor = Off, disabledContentColor = Color.White),
) { Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }

@Composable
fun SoftButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Button(
    onClick, modifier.heightIn(min = 54.dp), shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(Pale, Red),
) { Text(text, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }

/** Riga delle impostazioni: nome a sinistra, comando a destra. */
@Composable
fun Line(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) = Column {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp), Arrangement.SpaceBetween, Alignment.CenterVertically, content)
    HorizontalDivider(color = Line)
}

@Composable
fun LinkLine(label: String, value: String = "", onClick: () -> Unit) = Line(Modifier.clickable(role = Role.Button, onClick = onClick)) {
    Text(label, Modifier.weight(1f)); Row(verticalAlignment = Alignment.CenterVertically) {
        Text(value, color = Red, fontWeight = FontWeight.Bold); Icon(Icons.NEXT, 24.dp, Red)
    }
}

@Composable
fun SwitchLine(label: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
    Line(Modifier.toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange)) {
        Text(label, Modifier.weight(1f)); Switch(on, null, enabled = enabled, colors = SwitchDefaults.colors(uncheckedThumbColor = Color.White, uncheckedTrackColor = Off, uncheckedBorderColor = Off))
    }

@Composable
fun StepLine(label: String, value: String, less: String, more: String, onLess: () -> Unit, onMore: () -> Unit) = Line {
    Text(label, Modifier.weight(1f))
    @Composable fun b(icon: String, name: String, f: () -> Unit) = Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(Pale).clickable(role = Role.Button, onClick = f).semantics { contentDescription = name }, Alignment.Center,
    ) { Icon(icon, tint = Red) }
    b(Icons.MINUS, less, onLess)
    Text(value, Modifier.padding(horizontal = 8.dp).widthIn(min = 56.dp).semantics { liveRegion = LiveRegionMode.Polite }, fontWeight = FontWeight.Bold, fontSize = 20.sp, textAlign = TextAlign.Center)
    b(Icons.PLUS, more, onMore)
}

@Composable
fun ChoiceLine(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) = Line {
    if (label.isNotEmpty()) Text(label, Modifier.weight(1f))
    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(Pale).padding(2.dp).selectableGroup()) {
        options.forEachIndexed { i, o ->
            val on = i == selected
            Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).background(if (on) Red else Pale).selectable(on, role = Role.RadioButton) { onSelect(i) }.padding(horizontal = 12.dp), Alignment.Center) {
                Text(o, color = if (on) Color.White else Ink, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, fontSize = 16.sp)
            }
        }
    }
}

@Composable
fun RadioLine(title: String, note: String, on: Boolean, onClick: () -> Unit) = Line(Modifier.selectable(on, role = Role.RadioButton, onClick = onClick)) {
    RadioButton(on, null, Modifier.padding(end = 12.dp)); Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
        Text(title, fontWeight = FontWeight.Bold); Text(note, fontSize = 15.sp, color = Soft)
    }
}

/** Schermata secondaria: titolo sul rosso, contenuto, eventuale pulsante fisso in basso. */
@Composable
fun Page(title: String, onBack: () -> Unit, foot: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().background(Color.White)) {
        Row(Modifier.fillMaxWidth().background(Red).statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShapeSmall).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = str(R.string.back) }, Alignment.Center) { Icon(Icons.BACK, tint = Color.White) }
            Text(title, Modifier.padding(start = 8.dp).semantics { heading() }, Color.White, style = Title)
        }
        Column(Modifier.weight(1f).fillMaxWidth(), content = content)
        if (foot != null) Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 10.dp, 16.dp, 16.dp), Arrangement.spacedBy(10.dp), content = foot)
        else Spacer(Modifier.navigationBarsPadding())
    }

private val CircleShapeSmall = RoundedCornerShape(24.dp)

@Composable
fun Hint(text: String) = Text(text, Modifier.padding(vertical = 10.dp), fontSize = 16.sp, color = Soft)
