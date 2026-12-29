package com.example.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IwallFormatTest {

    @Test
    fun `manifest round-trips cleanly through json`() {
        val original = IwallManifest.buildStudyDepthManifest()
        val parsed = IwallManifest.fromJsonString(original.toPrettyJson())
        assertEquals(original.format, parsed.format)
        assertEquals(original.formatVersion, parsed.formatVersion)
        assertEquals(original.id, parsed.id)
        assertEquals(original.name, parsed.name)
        assertEquals(original.layers.background, parsed.layers.background)
        assertEquals(original.interaction.bulbPosition.x, parsed.interaction.bulbPosition.x, 0.001f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `manifest rejects wrong format identifier`() {
        IwallManifest.fromJsonString(
            """{"format":"other","formatVersion":1,"name":"Bad","layers":{"background":"bg.png"}}"""
        )
    }

    @Test
    fun `pack manager rejects executable files inside zip`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = IwallPackManager(context)
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { z ->
            z.putNextEntry(ZipEntry("manifest.json"))
            z.write(IwallDocumentation.STARTER_MANIFEST_JSON.toByteArray())
            z.closeEntry()
            z.putNextEntry(ZipEntry("payload.dex"))
            z.write(byteArrayOf(1, 2, 3))
            z.closeEntry()
        }
        val result = manager.importFromStream(ByteArrayInputStream(baos.toByteArray()))
        assertTrue(result is IwallImportResult.Error)
    }

    @Test
    fun `pack manager imports valid minimal iwall archive`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = IwallPackManager(context)
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
        }
        val pngBytes = ByteArrayOutputStream().also {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        bmp.recycle()

        val manifestJson = IwallManifest(
            id = "test_minimal",
            name = "Test Minimal",
            author = "Tester",
            layers = IwallLayers(background = "bg.png"),
        ).toPrettyJson()

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { z ->
            z.putNextEntry(ZipEntry("manifest.json"))
            z.write(manifestJson.toByteArray(Charsets.UTF_8))
            z.closeEntry()
            z.putNextEntry(ZipEntry("bg.png"))
            z.write(pngBytes)
            z.closeEntry()
        }

        val result = manager.importFromStream(ByteArrayInputStream(baos.toByteArray()))
        assertTrue("Expected import success, got: $result", result is IwallImportResult.Success)
        val pack = (result as IwallImportResult.Success).pack
        assertEquals("test_minimal", pack.id)
        assertTrue(pack.backgroundFile.isFile)
        assertTrue(manager.deletePack(pack.id))
    }
}
