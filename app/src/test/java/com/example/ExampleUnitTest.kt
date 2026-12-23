package com.example

import com.example.data.dictionary.DictionaryEntry
import com.example.data.dictionary.DictionaryMeaning
import com.example.data.dictionary.EnglishLemmatizer
import com.example.data.dictionary.EssentialEnglishWords
import com.example.data.dictionary.OfflineSentenceContextAnalyzer
import com.example.data.dictionary.PdfSentenceExtractor
import com.example.data.model.PdfLine
import com.example.data.model.PdfPageTextData
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun essentialWordsResolveCleanly() {
        for (word in listOf("are", "their", "with", "because", "although")) {
            val entry = EssentialEnglishWords.lookup(word)
            assertNotNull("Expected essential entry for '$word'", entry)
            assertTrue("Expected meanings for '$word'", entry!!.meanings.isNotEmpty())
            assertTrue("Expected usage examples for '$word'", entry.allExamples.isNotEmpty())
        }
    }

    @Test
    fun lemmatizerNormalizesInflections() {
        assertEquals("habits", EnglishLemmatizer.cleanToken("“Habits,”"))
        assertEquals("don't", EnglishLemmatizer.cleanToken("don’t"))
        assertTrue(EnglishLemmatizer.candidateLemmas("habits").contains("habit"))
        assertTrue(EnglishLemmatizer.candidateLemmas("handled").contains("handle"))
        assertTrue(EnglishLemmatizer.candidateLemmas("handles").contains("handle"))
        assertTrue(EnglishLemmatizer.candidateLemmas("studying").contains("study"))
    }

    @Test
    fun pdfSentenceExtractorAssemblesFullMultiLineSentenceWithoutLineCutoff() {
        val line0Text = "Habits do not restrict freedom. They create it. In fact, the people who don’t"
        val line1Text = "have their habits handled are often the ones with the least amount of freedom."
        val line2Text = "Without good financial habits, you will always be struggling for the next dollar."

        val lines = listOf(
            PdfLine(
                pageIndex = 41,
                lineIndex = 0,
                text = line0Text,
                speechText = line0Text,
                leftFraction = 0.1f,
                topFraction = 0.70f,
                rightFraction = 0.90f,
                bottomFraction = 0.72f
            ),
            PdfLine(
                pageIndex = 41,
                lineIndex = 1,
                text = line1Text,
                speechText = line1Text,
                leftFraction = 0.1f,
                topFraction = 0.725f,
                rightFraction = 0.90f,
                bottomFraction = 0.745f
            ),
            PdfLine(
                pageIndex = 41,
                lineIndex = 2,
                text = line2Text,
                speechText = line2Text,
                leftFraction = 0.1f,
                topFraction = 0.75f,
                rightFraction = 0.90f,
                bottomFraction = 0.77f
            )
        )
        val pageMap = mapOf(
            41 to PdfPageTextData(pageIndex = 41, aspectRatio = 0.75f, lines = lines)
        )

        val handledStart = line1Text.indexOf("handled")
        val handledRange = handledStart until (handledStart + "handled".length)

        val extracted = PdfSentenceExtractor.extractSentenceAtLine(
            pageIndex = 41,
            targetLineIndex = 1,
            wordCharRangeInLine = handledRange,
            pageTextMap = pageMap
        )

        assertNotNull(extracted)
        assertEquals(
            "In fact, the people who don’t have their habits handled are often the ones with the least amount of freedom.",
            extracted!!.sentenceText
        )
        assertEquals(
            "handled",
            extracted.sentenceText.substring(
                extracted.wordRangeInSentence.first,
                extracted.wordRangeInSentence.last + 1
            )
        )
        assertTrue(extracted.sentenceWords.contains("fact"))
        assertTrue(extracted.sentenceWords.contains("freedom"))
    }

    @Test
    fun pdfSentenceExtractorPreservesAbbreviationsAndCrossPageSentences() {
        val page0Line = PdfLine(
            pageIndex = 0,
            lineIndex = 0,
            text = "Dr. Smith noted that e.g. small routines compound",
            speechText = "Dr. Smith noted that e.g. small routines compound",
            leftFraction = 0.12f,
            topFraction = 0.88f,
            rightFraction = 0.88f,
            bottomFraction = 0.90f
        )
        val page1Line = PdfLine(
            pageIndex = 1,
            lineIndex = 0,
            text = "rapidly when practiced consistently.",
            speechText = "rapidly when practiced consistently.",
            leftFraction = 0.12f,
            topFraction = 0.10f,
            rightFraction = 0.65f,
            bottomFraction = 0.12f
        )
        val pageMap = mapOf(
            0 to PdfPageTextData(pageIndex = 0, aspectRatio = 0.75f, lines = listOf(page0Line)),
            1 to PdfPageTextData(pageIndex = 1, aspectRatio = 0.75f, lines = listOf(page1Line))
        )

        val compoundStart = page0Line.text.indexOf("compound")
        val extracted = PdfSentenceExtractor.extractSentenceAtLine(
            pageIndex = 0,
            targetLineIndex = 0,
            wordCharRangeInLine = compoundStart until (compoundStart + "compound".length),
            pageTextMap = pageMap
        )

        assertNotNull(extracted)
        assertEquals(
            "Dr. Smith noted that e.g. small routines compound rapidly when practiced consistently.",
            extracted!!.sentenceText
        )
    }

    @Test
    fun offlineSentenceContextAnalyzerExplainsPhrasesAndStructures() = runBlocking {
        val analyzer = OfflineSentenceContextAnalyzer()

        val sentence = "In fact, the people who don’t have their habits handled are often the ones with the least amount of freedom."

        // 1. Expression match: "In fact"
        val factStart = sentence.indexOf("fact")
        val factAnalysis = analyzer.analyze(
            sentence = sentence,
            targetWord = "fact",
            wordRangeInSentence = factStart until (factStart + "fact".length),
            entry = DictionaryEntry(
                word = "fact",
                matchedQuery = "fact",
                isInflectedMatch = false,
                meanings = listOf(
                    DictionaryMeaning("noun", "A thing that is known or proved to be true.")
                )
            )
        )
        assertNotNull(factAnalysis)
        assertTrue(factAnalysis!!.isPhraseMatch)
        assertEquals("In fact", factAnalysis.highlightedPhrase)
        assertTrue(factAnalysis.mainMeaningInContext.contains("Actually or in reality", ignoreCase = true))

        // 2. Causative negation structure: "don’t have their habits handled"
        val handledStart = sentence.indexOf("handled")
        val handledAnalysis = analyzer.analyze(
            sentence = sentence,
            targetWord = "handled",
            wordRangeInSentence = handledStart until (handledStart + "handled".length),
            entry = DictionaryEntry(
                word = "handle",
                matchedQuery = "handled",
                isInflectedMatch = true,
                meanings = listOf(
                    DictionaryMeaning("noun", "The part by which a thing is held or carried."),
                    DictionaryMeaning("verb", "Manage or deal with a situation or responsibility.")
                )
            )
        )
        assertNotNull(handledAnalysis)
        assertTrue(handledAnalysis!!.isPhraseMatch)
        assertEquals("don’t have their habits handled", handledAnalysis.highlightedPhrase)
        assertEquals("verb", handledAnalysis.matchedMeaning?.partOfSpeech)

        // 3. Superlative quantifier structure: "the least amount of freedom"
        val leastStart = sentence.indexOf("least")
        val leastAnalysis = analyzer.analyze(
            sentence = sentence,
            targetWord = "least",
            wordRangeInSentence = leastStart until (leastStart + "least".length),
            entry = DictionaryEntry(
                word = "least",
                matchedQuery = "least",
                isInflectedMatch = false,
                meanings = listOf(
                    DictionaryMeaning("adjective", "Smallest in amount, extent, or significance.")
                )
            )
        )
        assertNotNull(leastAnalysis)
        assertTrue(leastAnalysis!!.isPhraseMatch)
        assertEquals("the least amount of freedom", leastAnalysis.highlightedPhrase)

        // 4. Inflected phrasal verb match: "pawning off" -> "pawn off"
        val pawnSentence = "Whenever possible, the conscious mind likes pawning off tasks to the nonconscious mind."
        val pawnStart = pawnSentence.indexOf("pawning")
        val pawnAnalysis = analyzer.analyze(
            sentence = pawnSentence,
            targetWord = "pawning",
            wordRangeInSentence = pawnStart until (pawnStart + "pawning".length),
            entry = DictionaryEntry(
                word = "pawn",
                matchedQuery = "pawning",
                isInflectedMatch = true,
                meanings = listOf(
                    DictionaryMeaning("noun", "A chess piece of the smallest size and value."),
                    DictionaryMeaning("verb", "Leave a valuable item as security or pass a burden away.")
                )
            )
        )
        assertNotNull(pawnAnalysis)
        assertTrue(pawnAnalysis!!.isPhraseMatch)
        assertEquals("pawning off", pawnAnalysis.highlightedPhrase)
        assertTrue(pawnAnalysis.mainMeaningInContext.contains("shift or pass", ignoreCase = true))
    }

    @Test
    fun neuralComputePlannerScalesThreadsAndProvidersSafely() {
        val balanced8 = com.example.tts.NeuralComputePlanner.resolve(
            mode = com.example.data.model.NeuralComputeMode.BALANCED,
            provider = com.example.data.model.NeuralAccelProvider.CPU,
            availableCores = 8
        )
        assertEquals(4, balanced8.numThreads)
        assertEquals(listOf("cpu"), balanced8.providerCandidates)

        val fast8 = com.example.tts.NeuralComputePlanner.resolve(
            mode = com.example.data.model.NeuralComputeMode.FAST,
            provider = com.example.data.model.NeuralAccelProvider.XNNPACK,
            availableCores = 8
        )
        assertEquals(6, fast8.numThreads)
        assertEquals(listOf("cpu"), fast8.providerCandidates)

        val turbo8 = com.example.tts.NeuralComputePlanner.resolve(
            mode = com.example.data.model.NeuralComputeMode.TURBO,
            provider = com.example.data.model.NeuralAccelProvider.NNAPI_GPU,
            availableCores = 8
        )
        assertEquals(8, turbo8.numThreads)
        assertEquals(listOf("nnapi", "cpu"), turbo8.providerCandidates)

        val fallbackLabel = com.example.tts.NeuralComputePlanner.formatReport(
            mode = com.example.data.model.NeuralComputeMode.TURBO,
            requestedProvider = com.example.data.model.NeuralAccelProvider.NNAPI_GPU,
            threads = 8,
            activeProvider = "cpu"
        )
        assertEquals("Turbo • 8 Threads • CPU (Fallback)", fallbackLabel)
    }

    @Test
    fun prebuiltDictionaryAssetsContainAllBucketsAndValidEntries() {
        val candidateDirs = listOf(
            java.io.File("src/main/assets/dict"),
            java.io.File("app/src/main/assets/dict")
        )
        val dictDir = candidateDirs.firstOrNull { it.exists() && it.isDirectory }
        assertNotNull("Expected pre-built dictionary assets directory", dictDir)

        for (ch in 'a'..'z') {
            val gzFile = java.io.File(dictDir, "$ch.tsv.gz")
            assertTrue("Missing dictionary asset $ch.tsv.gz", gzFile.exists() && gzFile.length() > 100L)
        }
        val phrasesFile = java.io.File(dictDir, "phrases.tsv.gz")
        assertTrue("Missing phrases.tsv.gz", phrasesFile.exists() && phrasesFile.length() > 100L)

        // Verify 'a.tsv.gz' decompresses cleanly and holds rich English entries
        val sampleLines = java.util.zip.GZIPInputStream(java.io.FileInputStream(java.io.File(dictDir, "a.tsv.gz")))
            .bufferedReader(Charsets.UTF_8)
            .useLines { seq -> seq.take(25).toList() }
        assertTrue(sampleLines.size >= 20)
        assertTrue(sampleLines.all { it.contains('\t') })
    }

    @Test
    fun neuralVoiceCatalogOnlyIncludesLightweightKittenNanoModels() {
        val models = com.example.tts.NeuralVoiceCatalog.models
        assertEquals(2, models.size)
        assertTrue(models.all { it.id.startsWith("kitten_nano_") })
        assertTrue(models.all { it.approxSizeMb <= 35 })
        assertTrue(models.all { it.expectedSpeakers == 8 })
        assertTrue(models.any { it.archiveName == "kitten-nano-en-v0_8-int8.tar.bz2" })
        assertTrue(models.any { it.archiveName == "kitten-nano-en-v0_2-fp16.tar.bz2" })
        assertTrue(models.none { it.archiveName.contains("piper") || it.archiveName.contains("vits-vctk") })
    }

    @Test
    fun pdfLayoutAnalyzerPreservesSingleColumnReadingOrder() {
        val atoms = listOf(
            // Centered chapter heading
            atom("Chapter One", left = 0.40f, right = 0.60f, baseline = 0.14f),
            // Justified prose lines (normal single column with word gaps <= 0.008f)
            atom("Habits", 0.12f, 0.21f, 0.20f),
            atom("compound", 0.218f, 0.34f, 0.20f),
            atom("over", 0.348f, 0.41f, 0.20f),
            atom("time", 0.418f, 0.48f, 0.20f),
            atom("much", 0.488f, 0.56f, 0.20f),
            atom("like", 0.568f, 0.63f, 0.20f),
            atom("money", 0.638f, 0.73f, 0.20f),
            atom("multiplies.", 0.738f, 0.88f, 0.20f),

            atom("The", 0.12f, 0.17f, 0.23f),
            atom("same", 0.178f, 0.25f, 0.23f),
            atom("effect", 0.258f, 0.34f, 0.23f),
            atom("shapes", 0.348f, 0.45f, 0.23f),
            atom("your", 0.458f, 0.53f, 0.23f),
            atom("daily", 0.538f, 0.61f, 0.23f),
            atom("decisions", 0.618f, 0.74f, 0.23f),
            atom("quietly.", 0.748f, 0.88f, 0.23f),

            // Short paragraph ending line
            atom("Every", 0.12f, 0.20f, 0.26f),
            atom("tiny", 0.208f, 0.26f, 0.26f),
            atom("choice", 0.268f, 0.36f, 0.26f),
            atom("counts.", 0.368f, 0.47f, 0.26f)
        )

        val orderedText = com.example.data.pdf.PdfColumnLayoutAnalyzer
            .orderSegments(atoms)
            .map { seg -> seg.atoms.joinToString(" ") { it.textPreview } }

        assertEquals(
            listOf(
                "Chapter One",
                "Habits compound over time much like money multiplies.",
                "The same effect shapes your daily decisions quietly.",
                "Every tiny choice counts."
            ),
            orderedText
        )
    }

    @Test
    fun pdfLayoutAnalyzerDetectsMixedTitleAndTwoColumnBodyWithDropCap() {
        val atoms = mutableListOf<com.example.data.pdf.LayoutAtom<String>>()

        // Full-width Title & Author block above the split columns
        atoms += atom("Visual Snow Syndrome Improves With Modulation of", 0.11f, 0.84f, 0.17f, height = 0.020f)
        atoms += atom("Resting-State Functional MRI Connectivity", 0.11f, 0.74f, 0.195f, height = 0.020f)
        atoms += atom("Sui H. Wong, MD, FRCP, Giuseppe Pontillo, PhD", 0.11f, 0.68f, 0.24f, height = 0.013f)

        // Two-column section below (gutter centered around 0.50f)
        // Left column rows 1..5
        atoms += atom("Background: Visual snow syndrome", 0.11f, 0.46f, 0.32f, height = 0.011f)
        atoms += atom("is associated with functional connectivity.", 0.11f, 0.47f, 0.34f, height = 0.011f)
        atoms += atom("Methods: An open-label feasibility", 0.11f, 0.46f, 0.36f, height = 0.011f)
        atoms += atom("study for an eight-week program.", 0.11f, 0.44f, 0.38f, height = 0.011f)
        atoms += atom("Primary outcomes at Week 9 and 20.", 0.11f, 0.45f, 0.40f, height = 0.011f)

        // Right column rows 1..5 (including drop-cap 'V' next to "isual")
        atoms += atom("compared with baseline MRI scans.", 0.52f, 0.87f, 0.32f, height = 0.011f)
        atoms += atom("Results: Twenty-one participants", 0.52f, 0.86f, 0.34f, height = 0.011f)
        atoms += atom("completed Week 9 evaluations.", 0.52f, 0.85f, 0.36f, height = 0.011f)
        // Tall drop-cap 'V' whose own baseline sits lower than the top line "isual snow"
        atoms += com.example.data.pdf.LayoutAtom(
            payload = "V",
            leftF = 0.52f,
            topF = 0.38f - 0.011f * 1.12f,
            rightF = 0.545f,
            bottomF = 0.40f + 0.011f * 0.28f,
            baselineF = 0.40f,
            heightF = 0.026f,
            charCount = 1,
            textPreview = "V"
        )
        atoms += atom("isual snow is a neurological disorder.", 0.547f, 0.87f, 0.38f, height = 0.011f)
        atoms += atom("associated with brain network changes.", 0.547f, 0.86f, 0.40f, height = 0.011f)

        val orderedSegments = com.example.data.pdf.PdfColumnLayoutAnalyzer.orderSegments(atoms)
        val lines = orderedSegments.map { seg ->
            seg.atoms.joinToString(" ") { it.textPreview }
        }

        assertEquals(
            listOf(
                "Visual Snow Syndrome Improves With Modulation of",
                "Resting-State Functional MRI Connectivity",
                "Sui H. Wong, MD, FRCP, Giuseppe Pontillo, PhD",
                "Background: Visual snow syndrome",
                "is associated with functional connectivity.",
                "Methods: An open-label feasibility",
                "study for an eight-week program.",
                "Primary outcomes at Week 9 and 20.",
                "compared with baseline MRI scans.",
                "Results: Twenty-one participants",
                "completed Week 9 evaluations.",
                "V isual snow is a neurological disorder.",
                "associated with brain network changes."
            ),
            lines
        )
    }

    private fun atom(
        text: String,
        left: Float,
        right: Float,
        baseline: Float,
        height: Float = 0.013f
    ): com.example.data.pdf.LayoutAtom<String> = com.example.data.pdf.LayoutAtom(
        payload = text,
        leftF = left,
        topF = baseline - height * 1.12f,
        rightF = right,
        bottomF = baseline + height * 0.28f,
        baselineF = baseline,
        heightF = height,
        charCount = text.length,
        textPreview = text
    )
}

