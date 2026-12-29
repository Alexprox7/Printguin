package io.github.alexprox7.printguin

import io.github.alexprox7.printguin.print.*
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.system.exitProcess
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Finto driver: copia l'ingresso in uscita oppure fallisce come quello vero. */
object FakeDriver {
    @JvmStatic fun main(a: Array<String>) {
        if (a[0] == "copy") { System.`in`.copyTo(System.out); System.out.flush(); return }
        System.out.write(ByteArray(5000)); System.out.flush()
        System.err.println("DEBUG: x\n" + "y".repeat(300_000) + "\nERROR: pagina incompleta")
        exitProcess(2)
    }
}

@RunWith(RobolectricTestRunner::class)
class JobTest {
    private val dir: File = Files.createTempDirectory("job").toFile()
    @After fun clean() { dir.deleteRecursively() }

    private fun driver(mode: String) = BrotherDriver(listOf(File(System.getProperty("java.home"), "bin/java").path,
        "-cp", System.getProperty("java.class.path"), FakeDriver::class.java.name, mode))

    @Test fun driverOutputIsKept() {
        val out = File(dir, "a"); driver("copy").run(out) { it.write(ByteArray(300_000) { 7 }) }
        assertEquals(300_000L, out.length())
    }

    @Test fun driverFailureLeavesNoOutput() {
        for (size in listOf(10, 5_000_000)) {     // anche se il driver si chiude mentre gli stiamo scrivendo
            val out = File(dir, "b")
            val e = assertThrows(DriverException::class.java) { driver("fail").run(out) { it.write(ByteArray(size)) } }
            assertEquals("ERROR: pagina incompleta", e.message); assertFalse(out.exists())
        }
    }

    @Test fun unreadableDocumentIsNotADriverError() {
        val out = File(dir, "c")
        val e = assertThrows(IOException::class.java) { driver("copy").run(out) { throw IOException("pdf") } }
        assertEquals("pdf", e.message); assertFalse(out.exists())
    }

    private class Link(val failAt: Int = -1, val gate: CompletableDeferred<Unit>? = null, val confirms: Boolean = false) : PrinterLink {
        val sent = mutableListOf<String>(); var calls = 0
        override suspend fun send(data: File, last: Boolean, onWait: (String?) -> Unit): Boolean {
            gate?.await()
            if (calls++ == failAt) throw LinkException(Reason.CABLE)
            sent += data.readText(); return last && confirms
        }
    }

    private fun job(link: PrinterLink, copies: Int = 1, make: (List<Sheet>, File) -> Unit = { u, f -> f.writeText("p${u.first().page}") }): PrintJob {
        val s = Settings(pages = listOf(0, 1, 2))
        return PrintJob(units(layout(List(3) { Size(210.0, 297.0) }, s), s), copies, File(dir, "work"), make, link)
    }

    @Test fun copiesAreCollatedAndTemporaryFilesDeleted() = runBlocking {
        val l = Link(); val j = job(l, 2); j.run()
        assertEquals(listOf("p0", "p1", "p2", "p0", "p1", "p2"), l.sent)
        assertEquals(JobState.Sent, j.state.value); assertFalse(File(dir, "work").exists())
    }

    @Test fun cableLostStopsAndResumesWhereAsked() = runBlocking {
        val l = Link(failAt = 1); val j = job(l); j.run()
        assertEquals(listOf("p0"), l.sent)
        assertEquals(JobState.Stopped(Reason.CABLE, 1, 3), j.state.value); assertEquals(1, j.pageOf(1))
        assertFalse(File(dir, "work").exists())
        j.run(1)
        assertEquals(listOf("p0", "p1", "p2"), l.sent); assertEquals(JobState.Sent, j.state.value)
    }

    @Test fun printedOnlyWhenThePrinterConfirms() = runBlocking {
        val j = job(Link(confirms = true)); j.run(); assertEquals(JobState.Printed, j.state.value)
    }

    @Test fun startingTwiceSendsOnce() = runBlocking {
        val gate = CompletableDeferred<Unit>(); val l = Link(gate = gate); val j = job(l)
        val a = launch { j.run() }; yield(); j.run(); gate.complete(Unit); a.join()
        assertEquals(listOf("p0", "p1", "p2"), l.sent)
    }

    @Test fun driverFailureSendsNothing() = runBlocking {
        val l = Link(); val j = job(l) { _, _ -> throw DriverException("x") }; j.run()
        assertEquals(0, l.calls); assertEquals(Reason.DRIVER, (j.state.value as JobState.Stopped).reason)
    }

    @Test fun cancellingDeletesTemporaryFiles() = runBlocking {
        val j = job(Link(gate = CompletableDeferred())); val a = launch(Dispatchers.IO) { j.run() }
        while (File(dir, "work").list().isNullOrEmpty()) delay(5)
        a.cancelAndJoin(); assertFalse(File(dir, "work").exists())
    }
}
