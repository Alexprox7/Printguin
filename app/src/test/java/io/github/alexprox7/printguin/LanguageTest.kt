package io.github.alexprox7.printguin

import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class LanguageTest {
    private fun texts(language: String): Resources = ApplicationProvider.getApplicationContext<App>().let { it.createConfigurationContext(Configuration(it.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }).resources }
    private val slots = Regex("%\\d.s|%%")

    /** Un testo dimenticato in una lingua, o con un segnaposto diverso, si vedrebbe solo sul telefono di qualcuno. */
    @Test fun everyTextExistsInBothLanguages() {
        val en = texts("en"); val it = texts("it")
        val same = setOf("app_name", "wifi")
        for (f in R.string::class.java.fields.filter { it.name in ours }) {
            val id = f.getInt(null); val a = en.getString(id); val b = it.getString(id)
            assertEquals(f.name, slots.findAll(a).map { m -> m.value }.sorted().toList(), slots.findAll(b).map { m -> m.value }.sorted().toList())
            if (f.name !in same) assertNotEquals("${f.name} non tradotto", a, b)
        }
    }
    /** Solo i nostri: R contiene anche i testi delle librerie. */
    private val ours = java.io.File("src/main/res/values/strings.xml").readText().let { x -> Regex("<string name=\"(\\w+)\"").findAll(x).map { it.groupValues[1] }.toSet() }

    @Test fun plurals() { assertEquals("1 foglio", plural(R.plurals.sheets, 1)); assertEquals("Inviati 2 fogli su 5.", plural(R.plurals.sent_sheets, 2, 5)) }

    @Test @Config(qualifiers = "fr") fun otherLanguagesGetEnglish() { assertEquals("No printer", str(R.string.no_printer)); assertEquals("18 A4 sheets to join, scale 100%", str(R.string.tiles_note, 18, "A4")) }
}
