// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import io.github.alexprox7.printguin.doc.*
import java.io.File
import kotlinx.coroutines.launch

/** Solo sviluppo: prova il motore dei documenti sul WebView vero. File in Android/data/…/files, esito nel registro ("Motore"). */
class EngineCheckActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        lifecycleScope.launch {
            val dir = getExternalFilesDir(null)!!
            for (f in dir.listFiles().orEmpty().filter { !it.name.startsWith("out-") }.sortedBy { it.name }) {
                val t = System.currentTimeMillis(); val out = File(dir, "out-${f.nameWithoutExtension}.pdf")
                val r = runCatching {
                    if (f.extension == "docx") { wordToPdf(this@EngineCheckActivity, f, out); "pagine ${PdfSource(listOf(out)).use { it.sizes }}" }
                    else if (f.name.startsWith("modulo")) { val c = fieldsOf(this@EngineCheckActivity, f); fill(this@EngineCheckActivity, f, c.associate { it.name to when (it.type) { "check" -> "true"; "choice" -> it.options.last(); else -> "Perché così" } }, out); "caselle $c" }
                    else "etichette ${labels(this@EngineCheckActivity, listOf(f), "a4", true, out).count}, pagine ${if (out.length() > 0) PdfSource(listOf(out)).use { it.sizes.size } else 0}"
                }
                Log.i("Motore", "${f.name}: ${r.getOrElse { "ERRORE $it" }} in ${System.currentTimeMillis() - t} ms")
            }
            Log.i("Motore", "FINE"); finish()
        }
    }
}
