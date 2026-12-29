package io.github.alexprox7.printguin

import android.graphics.*
import io.github.alexprox7.printguin.doc.*
import io.github.alexprox7.printguin.print.*

/** Documento finto: PdfRenderer non esiste sul PC. Il riquadro nero va da (20, 30) a (70, 50) mm. */
class FakeSource(override val sizes: List<Size>, private val text: Boolean = false) : PageSource {
    override fun draw(page: Int, bitmap: Bitmap, m: Affine) {
        val c = Canvas(bitmap); c.concat(m.toMatrix()); c.scale(72 / 25.4f, 72 / 25.4f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (!text) { c.drawRect(20f, 30f, 70f, 50f, p); return }
        val s = sizes[page]; val k = (s.w / 210).toFloat(); c.scale(k, k)
        p.textSize = 9f; p.color = Color.rgb(110, 26, 48); c.drawText("Verbale di consegna", 20f, 32f, p)
        p.textSize = 4.2f; p.color = Color.BLACK
        for (i in 0 until 16) c.drawText("Riga ${i + 1}: il materiale è stato consegnato in buono stato e controllato.", 20f, 48f + i * 8, p)
        c.drawText("Firma", 120f, 236f, p); p.strokeWidth = .3f; c.drawLine(120f, 252f, 190f, 252f, p)
    }
    override fun close() {}
}

val A4 = Size(210.0, 297.0)
val SIGN = normalize(listOf(List(120) { i -> if (i % 2 == 0) i * 3f else (60 + 40 * kotlin.math.sin(i / 7f)) }))!!
