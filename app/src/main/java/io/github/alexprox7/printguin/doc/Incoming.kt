// SPDX-License-Identifier: AGPL-3.0-or-later
// Ricezione dei file dalle altre app: adattata da DroidPDF (stesso autore, AGPL-3.0).
package io.github.alexprox7.printguin.doc

import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.str
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.IntentCompat
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.runBlocking

private const val MAX_BYTES = 200L * 1024 * 1024

/** [simplified]: convertito da Word, l'impaginazione può essere diversa. [keep]: può finire tra le ultime stampe. */
class Document(val name: String, val files: List<File>, val simplified: Boolean = false, val keep: Boolean = true)

fun safeName(name: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim().trimStart('.').ifEmpty { "file" }.take(120)

fun incomingUris(intent: Intent?): List<Uri> = when (intent?.action) {
    Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
    Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
    Intent.ACTION_VIEW -> listOfNotNull(intent.data)
    else -> emptyList()
}

fun incomingText(intent: Intent?): String? =
    intent?.takeIf { it.action == Intent.ACTION_SEND && !it.hasExtra(Intent.EXTRA_STREAM) }?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }

fun docsDir(context: Context) = File(context.cacheDir, "documenti")

/** I documenti servono solo per la sessione: alla riapertura si cancellano quelli di oltre un giorno fa. */
fun cleanOldDocuments(context: Context) {
    val limit = System.currentTimeMillis() - 24 * 3600_000L
    docsDir(context).listFiles()?.filter { it.lastModified() < limit }?.forEach { it.deleteRecursively() }
}

fun newFolder(context: Context) = File(docsDir(context), UUID.randomUUID().toString()).apply { mkdirs() }

/** Copia con un limite: il mittente potrebbe dichiarare una dimensione falsa. */
fun copyLimited(input: InputStream, to: File, max: Long = MAX_BYTES) = to.outputStream().use { out ->
    val b = ByteArray(1 shl 16); var total = 0L
    while (true) {
        val n = input.read(b); if (n < 0) break
        total += n
        if (total > max) throw DocumentException(str(R.string.file_too_big, max / 1024 / 1024))
        out.write(b, 0, n)
    }
}

/** Copia i file nella cartella privata e li trasforma in PDF. */
fun load(context: Context, uris: List<Uri>): Document {
    val dir = newFolder(context)
    try {
        val names = mutableListOf<String>(); var word = false
        val pdfs = uris.mapIndexed { i, uri ->
            val name = safeName(displayName(context, uri) ?: "file-${i + 1}").also(names::add)
            val raw = File(dir, "$i-$name")
            val input = try { context.contentResolver.openInputStream(uri) } catch (e: Exception) { null }
                ?: throw DocumentException(str(R.string.cannot_open_shared))
            input.use { copyLimited(it, raw) }
            if (mime(context, uri, name) == DOCX) { word = true; runBlocking { wordToPdf(context, raw, File(dir, "$i.pdf")) } }
            else toPdf(raw, mime(context, uri, name), File(dir, "$i.pdf"))
        }
        return Document(if (names.size == 1) names[0] else "${names.size} file", pdfs, word)
    } catch (e: Throwable) { dir.deleteRecursively(); throw e }
}

fun loadPhoto(context: Context, uri: Uri): android.graphics.Bitmap {
    val f = File(newFolder(context), "foto")
    (runCatching { context.contentResolver.openInputStream(uri) }.getOrNull() ?: throw DocumentException(str(R.string.cannot_open_shared))).use { copyLimited(it, f) }
    return loadImage(f)
}

fun loadText(context: Context, text: String): Document {
    val out = File(newFolder(context), "testo.pdf"); textToPdf(text, out)
    return Document(str(R.string.shared_text), listOf(out))
}

private fun displayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
}.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

private fun mime(context: Context, uri: Uri, name: String): String =
    runCatching { context.contentResolver.getType(uri) }.getOrNull()?.takeIf { it != "application/octet-stream" && '*' !in it }
        ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()).orEmpty()
