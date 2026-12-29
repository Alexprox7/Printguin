// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.doc

import android.annotation.SuppressLint
import android.content.Context
import android.print.PrintAttributes
import android.print.writePdf
import android.util.Base64
import android.webkit.*
import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.str
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.ui.geometry.Rect

private const val HOME = "https://printguin.invalid/"

/**
 * Esegue un lavoro di assets/web/engine.js in una pagina invisibile e senza rete: ogni richiesta riceve un file dell'app o niente.
 * Quello che la pagina produce finisce in [out]. [after] lavora sulla pagina prima che venga chiusa.
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
suspend fun web(context: Context, files: List<File>, job: String, args: JSONObject = JSONObject(), out: File? = null, after: suspend (WebView) -> Unit = {}): JSONObject = withContext(Dispatchers.Main) {
    val answer = CompletableDeferred<String>(); val ready = CompletableDeferred<Unit>()
    fun fail(why: String) { val e = IOException(why); ready.completeExceptionally(e); answer.completeExceptionally(e) }
    val sink: OutputStream? = out?.let { withContext(Dispatchers.IO) { it.outputStream().buffered() } }
    val view = WebView(context.applicationContext)
    try {
        view.settings.apply { javaScriptEnabled = true; allowFileAccess = false; allowContentAccess = false; cacheMode = WebSettings.LOAD_NO_CACHE }
        view.addJavascriptInterface(object {
            @JavascriptInterface fun ready() { ready.complete(Unit) }
            @JavascriptInterface fun part(b: String) { try { sink?.write(Base64.decode(b, Base64.DEFAULT)) } catch (e: IOException) { fail("scrittura") } }
            @JavascriptInterface fun done(json: String) { answer.complete(json) }
            @JavascriptInterface fun fail(why: String) { answer.completeExceptionally(IOException(why)) }
        }, "Host")
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse {
                val path = r.url.toString().removePrefix(HOME)
                val data = runCatching {
                    if (path.startsWith("doc/")) files[path.removePrefix("doc/").toInt()].inputStream()
                    else context.assets.open("web/" + path.also { require(it.matches(Regex("[a-z-]+(\\.[a-z-]+)*"))) })
                }.getOrNull()
                val type = when (path.substringAfterLast('.')) { "html" -> "text/html"; "js" -> "text/javascript"; else -> "application/octet-stream" }
                return if (data == null) WebResourceResponse("text/plain", null, 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0))) else WebResourceResponse(type, "utf-8", data)
            }
            // Un documento che esaurisce la memoria ferma solo la pagina, non l'app.
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { fail("memoria"); return true }
        }
        view.loadUrl(HOME + "engine.html")
        withTimeout(90_000) {
            ready.await()
            view.evaluateJavascript("run(${JSONObject.quote(job)}, $args)", null)
            JSONObject(answer.await()).also { after(view) }
        }
    } finally { view.destroy(); withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { sink?.close() } }
}

const val DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

/** Conversione semplificata: testo, titoli, elenchi, tabelle e immagini, non l'impaginazione originale. */
suspend fun wordToPdf(context: Context, docx: File, out: File): File {
    val a = PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).setResolution(PrintAttributes.Resolution("pdf", "pdf", 600, 600)).setMinMargins(PrintAttributes.Margins.NO_MARGINS).build()
    try {
        web(context, listOf(docx), "word") { view -> val ok = CompletableDeferred<Boolean>(); writePdf(view, a, out) { ok.complete(it) }; if (!ok.await()) throw IOException("PDF") }
    } catch (e: IOException) { throw DocumentException(str(R.string.word_failed)) }
    return out
}

/** Una casella compilabile di un PDF. [type]: text, check o choice. */
data class Field(val name: String, val label: String, val type: String, val options: List<String>, val value: String, val page: Int, val multiline: Boolean)

/** Evita di avviare il motore per i documenti che di sicuro non hanno caselle. */
fun mayHaveFields(f: File): Boolean = f.length() < 30_000_000 && f.readBytes().let { b -> String(b, Charsets.ISO_8859_1).let { "/AcroForm" in it || "/ObjStm" in it } }

suspend fun fieldsOf(context: Context, f: File): List<Field> = web(context, listOf(f), "fields").getJSONArray("fields").let { a ->
    List(a.length()) { i -> a.getJSONObject(i).run { Field(getString("name"), getString("label"), getString("type"), getJSONArray("options").let { o -> List(o.length(), o::getString) }, getString("value"), getInt("page"), getBoolean("multiline")) } }
}

suspend fun fill(context: Context, f: File, values: Map<String, String>, out: File) { web(context, listOf(f), "fill", JSONObject().put("values", JSONObject(values)), out) }

/** [areas]: per ogni pagina il riquadro usato, in quote della pagina; null se non ha etichette. */
class LabelsFound(val count: Int, val areas: List<Rect?>)

/** Solo le etichette, quante ne stanno su ogni foglio; con zero [out] resta vuoto. Con [areas] decide la persona dove sono. */
suspend fun labels(context: Context, files: List<File>, paper: String, light: Boolean, out: File, areas: List<Rect?>? = null): LabelsFound {
    val a = JSONObject().put("files", files.size).put("paper", paper).put("light", if (light) .45 else 1.0)
    if (areas != null) a.put("areas", JSONArray(areas.map { r -> if (r == null) JSONObject.NULL else JSONObject().put("x", r.left.toDouble()).put("y", r.top.toDouble()).put("w", r.width.toDouble()).put("h", r.height.toDouble()) }))
    val r = web(context, files, "labels", a, out)
    fun area(o: JSONObject): Rect { val x = o.getDouble("x").toFloat(); val y = o.getDouble("y").toFloat(); return Rect(x, y, x + o.getDouble("w").toFloat(), y + o.getDouble("h").toFloat()) }
    return LabelsFound(r.getInt("labels"), r.getJSONArray("areas").let { l -> List(l.length()) { i -> l.optJSONObject(i)?.let(::area) } })
}
