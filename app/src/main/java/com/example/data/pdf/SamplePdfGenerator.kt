package com.example.data.pdf

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream

object SamplePdfGenerator {
    data class SampleSpec(
        val id: String,
        val fileName: String,
        val title: String,
        val pages: List<SamplePage>
    )

    data class SamplePage(
        val kicker: String,
        val heading: String,
        val paragraphs: List<String>
    )

    private val samples = listOf(
        SampleSpec(
            id = "sample_folio_guide",
            fileName = "the_art_of_deep_reading.pdf",
            title = "The Art of Deep Reading",
            pages = listOf(
                SamplePage(
                    kicker = "FOLIO EDITION • CHAPTER I",
                    heading = "Reading Without Friction",
                    paragraphs = listOf(
                        "Great reading tools disappear into the background. When you open a document, your attention should belong entirely to the ideas on the page—never to cluttered menus or harsh glare.",
                        "With Folio, you can switch effortlessly between a continuous vertical scroll for rapid scanning and a calm page-by-page layout when you want the rhythm of a printed book.",
                        "When evening arrives, enable Dark Ink mode from the top toolbar. Bright white paper gently transforms into deep obsidian charcoal while text shifts to warm ivory, preserving diagrams and natural contrast."
                    )
                ),
                SamplePage(
                    kicker = "FOLIO EDITION • CHAPTER II",
                    heading = "Following the Luminous Liner",
                    paragraphs = listOf(
                        "Listening to a book or research paper should feel as clear as reading along with a trusted narrator. Press Play at the bottom of your screen to begin offline line-by-line narration.",
                        "As each line is spoken, the luminous reading liner glides smoothly underneath the active sentence so your eyes never lose their place—even across dense multi-paragraph pages.",
                        "Tap any line directly on the page at any time to jump narration straight to that thought, or turn on the subtle live caption bar for effortless glancing."
                    )
                ),
                SamplePage(
                    kicker = "FOLIO EDITION • CHAPTER III",
                    heading = "Voices Built for Focus",
                    paragraphs = listOf(
                        "Open the Voice Studio to choose between calming British and American narrators tuned for long-form listening. Everything runs locally on your device with zero internet required.",
                        "Adjust reading pace from unhurried reflection at zero-point-eight speed to brisk review at one-point-five, and soften vocal warmth to match the mood of your room."
                    )
                )
            )
        ),
        SampleSpec(
            id = "sample_meditations",
            fileName = "meditations_on_clarity.pdf",
            title = "Meditations on Clarity & Calm",
            pages = listOf(
                SamplePage(
                    kicker = "ESSAYS ON STILLNESS • PART I",
                    heading = "Morning Attention",
                    paragraphs = listOf(
                        "Before the day gathers speed, give a single quiet quarter-hour to unhurried thought. Attention is shaped not by what we glance at, but by what we stay with long enough to understand.",
                        "A calm voice reading steady prose helps the mind settle into a deeper cadence. Notice how each sentence carries its own weight when heard aloud line by line."
                    )
                ),
                SamplePage(
                    kicker = "ESSAYS ON STILLNESS • PART II",
                    heading = "The Architecture of Quiet",
                    paragraphs = listOf(
                        "Clarity rarely arrives through noise. It emerges when unnecessary details are gently set aside until only the essential structure remains visible.",
                        "Whether you read in bright daylight paper or dark obsidian ink at midnight, treat every page as a deliberate conversation across time."
                    )
                )
            )
        )
    )

    fun generateMissingSamples(context: Context): List<Pair<SampleSpec, File>> {
        val dir = File(context.filesDir, "samples").apply { mkdirs() }
        val results = mutableListOf<Pair<SampleSpec, File>>()

        for (spec in samples) {
            val file = File(dir, spec.fileName)
            if (!file.exists() || file.length() == 0L) {
                writePdf(file, spec)
            }
            results.add(spec to file)
        }
        return results
    }

    private fun writePdf(file: File, spec: SampleSpec) {
        val pdfDocument = PdfDocument()
        val pageWidth = 612 // US Letter points
        val pageHeight = 792
        val marginLeft = 64f
        val marginRight = 64f
        val contentWidth = pageWidth - marginLeft - marginRight

        val kickerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(35, 75, 142)
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(24, 24, 27)
            textSize = 24f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(38, 38, 42)
            textSize = 13.5f
            typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(212, 206, 194)
            strokeWidth = 1f
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(120, 118, 114)
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }

        spec.pages.forEachIndexed { index, pageContent ->
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
            val page = pdfDocument.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            var y = 84f
            canvas.drawText(pageContent.kicker, marginLeft, y, kickerPaint)
            y += 32f

            val headingLines = wrapText(pageContent.heading, headingPaint, contentWidth)
            for (line in headingLines) {
                canvas.drawText(line, marginLeft, y, headingPaint)
                y += 30f
            }

            y += 6f
            canvas.drawLine(marginLeft, y, pageWidth - marginRight, y, dividerPaint)
            y += 34f

            for (paragraph in pageContent.paragraphs) {
                val lines = wrapText(paragraph, bodyPaint, contentWidth)
                for (line in lines) {
                    canvas.drawText(line, marginLeft, y, bodyPaint)
                    y += 22f
                }
                y += 14f
            }

            val footerText = "${spec.title}   •   Page ${index + 1} of ${spec.pages.size}"
            canvas.drawText(footerText, marginLeft, pageHeight - 44f, footerPaint)
            pdfDocument.finishPage(page)
        }

        FileOutputStream(file).use { out ->
            pdfDocument.writeTo(out)
        }
        pdfDocument.close()
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val lines = mutableListOf<String>()
        var current = StringBuilder()

        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) {
                    lines.add(current.toString())
                }
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) {
            lines.add(current.toString())
        }
        return lines
    }
}
