package com.lala360.app.design.lala

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import android.util.Log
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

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

        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("Captured image width must be positive", bitmap.width > 0)
        assertTrue("Captured image height must be positive", bitmap.height > 0)

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val targetContext = instrumentation.targetContext
        val testContext = instrumentation.context
        Log.i(
            "LalaMotionVisualTest",
            "applicationId=${targetContext.packageName}; instrumentationPackage=${testContext.packageName}; " +
                "targetSourceDir=${targetContext.applicationInfo.sourceDir}; " +
                "testSourceDir=${testContext.applicationInfo.sourceDir}; " +
                "screenshot=${bitmap.width}x${bitmap.height}"
        )

        // MediaStore keeps the PNG outside the app-private sandbox. Gradle/Android
        // test cleanup can therefore not make it disappear before the CI host pulls it.
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "lala-motion-gallery.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Lala360Test")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = targetContext.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        assertNotNull("Could not create PNG entry in MediaStore", uri)
        val imageUri = requireNotNull(uri)
        resolver.openOutputStream(imageUri, "w").use { stream ->
            assertNotNull("Could not open MediaStore PNG output stream", stream)
            assertTrue(
                "PNG screenshot could not be encoded",
                requireNotNull(stream).use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val published = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            assertEquals(1, resolver.update(imageUri, published, null, null))
        }

        val signature = resolver.openInputStream(imageUri).use { input ->
            assertNotNull("PNG could not be reopened from MediaStore", input)
            ByteArray(8).also { bytes ->
                assertEquals("PNG signature must contain 8 bytes", 8, requireNotNull(input).read(bytes))
                assertTrue(
                    "Invalid PNG signature",
                    bytes.contentEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
                )
            }
        }
        Log.i("LalaMotionVisualTest", "PNG verified; uri=$imageUri; signatureBytes=${signature.size}")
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
