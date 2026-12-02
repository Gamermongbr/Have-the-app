package com.example

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import com.example.data.pdf.SamplePdfGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Folio", appName)
    }

    @Test
    fun `starter sample pdfs generate cleanly offline`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val samples = SamplePdfGenerator.generateMissingSamples(context)
        assertTrue(samples.isNotEmpty())
        samples.forEach { (spec, file) ->
            assertTrue(file.exists() && file.length() > 0L)
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    assertEquals(spec.pages.size, renderer.pageCount)
                }
            }
        }
    }
}
