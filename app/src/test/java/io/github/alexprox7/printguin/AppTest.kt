package io.github.alexprox7.printguin

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import io.github.alexprox7.printguin.service.UsbPrintService
import io.github.alexprox7.printguin.ui.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** L'app vera, senza stampante collegata. */
@RunWith(RobolectricTestRunner::class)
class AppTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun `senza stampante spiega come collegarla`() {
        ui.onNodeWithText("Nessuna stampante").performClick()
        ui.onNodeWithText("Collega la stampante").assertExists(); ui.onNodeWithText("Chiudi").performClick()
        ui.onNodeWithText("Licenze e privacy").performScrollTo().performClick(); ui.onNodeWithText("brlaser").assertExists()
    }

    @Test fun `un intent con un percorso estraneo viene ignorato`() {
        ui.activityRule.scenario.onActivity {
            val m = MainActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java); m.isAccessible = true
            m.invoke(it, Intent(UsbPrintService.ACTION_REVIEW).putExtra(UsbPrintService.EXTRA_FOLDER, "../../shared_prefs"))
        }
        ui.onNodeWithText("Cosa vuoi stampare?").assertExists()
    }
}
