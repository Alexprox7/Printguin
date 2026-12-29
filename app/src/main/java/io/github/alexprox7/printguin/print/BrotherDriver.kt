// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.print

import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlin.concurrent.thread

/** Nome del lavoro scritto dal driver: chi invia lo sostituisce con un codice della stessa lunghezza. */
const val JOB_NAME = "documento"

class DriverException(message: String) : IOException(message)

/** Avvia brlaser come programma a sé. [out] esiste solo se il lavoro è completo. */
class BrotherDriver(private val command: List<String>) {
    constructor(nativeDir: File) : this(listOf(File(nativeDir, "libbrlaser.so").path, "1", "", JOB_NAME, "1", ""))

    fun run(out: File, writePages: (OutputStream) -> Unit) {
        val process = ProcessBuilder(command).redirectOutput(out).start()
        var log = ""
        // stderr va letto mentre il driver lavora, altrimenti si riempie e lo blocca.
        val reader = thread { log = runCatching { process.errorStream.bufferedReader().readText() }.getOrDefault("") }
        var done = false
        try {
            var broken: IOException? = null
            val pipe = BufferedOutputStream(Pipe(process.outputStream) { broken = it }, 1 shl 16)
            try { pipe.use(writePages) } catch (e: IOException) { if (broken == null) throw e }
            val code = process.waitFor(); reader.join()
            if (code != 0 || broken != null) {
                throw DriverException(log.lineSequence().lastOrNull { it.startsWith("ERROR") } ?: "driver terminato con codice $code")
            }
            done = true
        } finally {
            if (!done) { process.destroy(); process.waitFor(); out.delete() }
        }
    }

    /** Distingue "il driver si è chiuso" da un errore nel leggere il documento. */
    private class Pipe(private val to: OutputStream, private val onBreak: (IOException) -> Unit) : OutputStream() {
        private inline fun guard(block: () -> Unit) = try { block() } catch (e: IOException) { onBreak(e); throw e }
        override fun write(b: Int) = guard { to.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) = guard { to.write(b, off, len) }
        override fun flush() = guard { to.flush() }
        override fun close() = guard { to.close() }
    }
}
