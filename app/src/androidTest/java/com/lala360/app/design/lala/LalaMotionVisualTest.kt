package com.lala360.app.design.lala

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class LalaMotionVisualTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun allFiveMotionStatesRenderAndProduceScreenshot() {
        composeRule.setContent {
            MaterialTheme {
                Surface {
                    LalaMotionGallery()
                }
            }
        }

        val labels = listOf("Lala breathe", "Lala listen", "Lala think", "Lala remind", "Lala warn")
        labels.forEach { label ->
            composeRule.onNodeWithContentDescription(label).fetchSemanticsNode()
        }

        composeRule.waitForIdle()
        Thread.sleep(1100)

        // Capture the Compose test root directly; UiAutomation.takeScreenshot() can
        // return null on headless GitHub Actions emulators.
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()

        // Store under the instrumentation APK package so CI can reliably use run-as
        // without depending on the target app's sandbox lifecycle.
        val context = InstrumentationRegistry.getInstrumentation().context
        val outputDir = File(context.filesDir, "lala-visual-tests")
        assertTrue("Screenshot directory could not be created", outputDir.exists() || outputDir.mkdirs())

        val screenshot = File(outputDir, "lala-motion-gallery.png")
        screenshot.outputStream().use { stream ->
            assertTrue("PNG screenshot could not be encoded", bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream))
        }
        assertTrue("Screenshot file is empty", screenshot.length() > 0L)
    }
}

@Composable
private fun LalaMotionGallery() {
    val samples = listOf(
        LalaMotionState.BREATHE to "Lala breathe",
        LalaMotionState.LISTEN to "Lala listen",
        LalaMotionState.THINK to "Lala think",
        LalaMotionState.REMIND to "Lala remind",
        LalaMotionState.WARN to "Lala warn"
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("A1.2 · Living Lala", style = MaterialTheme.typography.titleLarge)
        samples.forEach { (state, label) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LalaMark(
                    modifier = Modifier.size(76.dp),
                    state = state,
                    eventKey = 1L,
                    contentDescription = label
                )
                Text(label, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
