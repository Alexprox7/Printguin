// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.doc

import android.content.Context
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import java.io.File
import java.util.UUID

/** Tratti di una firma: x, y alternati, larghezza totale 1. [height] è l'altezza in proporzione. Con [text] è una scritta, da riempire e non da tracciare. */
data class Signature(val id: String, val strokes: List<List<Float>>, val height: Float, val text: String? = null) {
    fun path(width: Float) = Path().apply {
        if (text != null) { val b = textBox(text); textPaint.getTextPath(text, 0, text.length, 0f, -textPaint.ascent(), this); transform(Matrix().apply { setScale(width / b, width / b) }) }
        for (s in strokes) {
            moveTo(s[0] * width, s[1] * width)
            if (s.size == 2) lineTo(s[0] * width + .01f, s[1] * width)
            for (i in 2 until s.size step 2) lineTo(s[i] * width, s[i + 1] * width)
        }
    }
}

private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 100f }
private fun textBox(t: String) = textPaint.measureText(t).coerceAtLeast(1f)

/** Una scritta da mettere sulla pagina, su una riga. */
fun written(t: String) = Signature("", emptyList(), (textPaint.descent() - textPaint.ascent()) / textBox(t), t)
/** Larghezza in mm di una scritta alta come un testo normale (corpo 11). */
fun Signature.naturalWidth() = 11 * 25.4 / 72 * 1.17 / height

/** Una firma su una pagina: mm dall'angolo della pagina, vista girata di [turns] quarti. */
data class Placed(val signature: Signature, val page: Int, val turns: Int, val x: Double, val y: Double, val width: Double)

/** Ritaglia i tratti disegnati e li porta a larghezza 1. Null se non c'è nulla. */
fun normalize(strokes: List<List<Float>>): Signature? {
    val s = strokes.filter { it.size >= 2 }.ifEmpty { return null }
    val xs = s.flatMap { it.filterIndexed { i, _ -> i % 2 == 0 } }; val ys = s.flatMap { it.filterIndexed { i, _ -> i % 2 == 1 } }
    val w = maxOf(xs.max() - xs.min(), (ys.max() - ys.min()) / 2, 1f)
    return Signature(UUID.randomUUID().toString(), s.map { l -> l.mapIndexed { i, v -> (v - if (i % 2 == 0) xs.min() else ys.min()) / w } }, (ys.max() - ys.min()) / w)
}

/** Le firme restano nella memoria privata dell'app e sono escluse dai backup (vedi res/xml). */
class Signatures(private val dir: File) {
    constructor(context: Context) : this(File(context.noBackupFilesDir, "firme"))

    fun list(): List<Signature> = dir.listFiles { f -> f.extension == "txt" }.orEmpty().sortedBy { it.lastModified() }.mapNotNull { f ->
        runCatching {
            val lines = f.readLines()
            Signature(f.nameWithoutExtension, lines.drop(1).map { l -> l.split(' ').map(String::toFloat) }, lines[0].toFloat())
        }.getOrNull()
    }

    fun save(s: Signature) { dir.mkdirs(); File(dir, "${s.id}.txt").writeText((listOf("${s.height}") + s.strokes.map { it.joinToString(" ") }).joinToString("\n")) }
    fun delete(s: Signature) { File(dir, "${s.id}.txt").delete() }
}
