package com.example.data.dictionary

import com.example.data.model.PdfLine
import com.example.data.model.PdfPageTextData
import java.util.Locale

data class ExtractedSentenceContext(
    val sentenceText: String,
    val wordRangeInSentence: IntRange,
    val sentenceWords: List<String>
)

object PdfSentenceExtractor {

    private val abbreviations = setOf(
        "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "vs", "etc",
        "eg", "ie", "e.g", "i.e", "u.s", "u.k", "fig", "ch", "vol", "no", "pp", "inc", "ltd"
    )

    fun extractSentenceAtLine(
        pageIndex: Int,
        targetLineIndex: Int,
        wordCharRangeInLine: IntRange?,
        pageTextMap: Map<Int, PdfPageTextData>
    ): ExtractedSentenceContext? {
        val currentPage = pageTextMap[pageIndex] ?: return null
        val targetLine = currentPage.lines.getOrNull(targetLineIndex) ?: return null

        val windowLines = mutableListOf<PdfLine>()
        val prevPageLines = pageTextMap[pageIndex - 1]?.lines.orEmpty()
        if (prevPageLines.isNotEmpty()) {
            windowLines.addAll(prevPageLines.takeLast(6))
        }

        val curStart = (targetLineIndex - 10).coerceAtLeast(0)
        val curEnd = (targetLineIndex + 10).coerceAtMost(currentPage.lines.lastIndex)
        val targetIdxInWindow: Int
        for (i in curStart until targetLineIndex) {
            windowLines.add(currentPage.lines[i])
        }
        targetIdxInWindow = windowLines.size
        windowLines.add(targetLine)
        for (i in (targetLineIndex + 1)..curEnd) {
            windowLines.add(currentPage.lines[i])
        }

        val nextPageLines = pageTextMap[pageIndex + 1]?.lines.orEmpty()
        if (nextPageLines.isNotEmpty()) {
            windowLines.addAll(nextPageLines.take(6))
        }

        // Trim across obvious paragraph gaps around targetIdxInWindow so headings/other paragraphs don't bleed in
        var minLineWindowIdx = targetIdxInWindow
        while (minLineWindowIdx > 0) {
            val upper = windowLines[minLineWindowIdx - 1]
            val lower = windowLines[minLineWindowIdx]
            if (isParagraphBreak(upper, lower)) break
            minLineWindowIdx--
        }
        var maxLineWindowIdx = targetIdxInWindow
        while (maxLineWindowIdx < windowLines.lastIndex) {
            val upper = windowLines[maxLineWindowIdx]
            val lower = windowLines[maxLineWindowIdx + 1]
            if (isParagraphBreak(upper, lower)) break
            maxLineWindowIdx++
        }

        val activeSlice = windowLines.subList(minLineWindowIdx, maxLineWindowIdx + 1)
        val targetSliceIdx = targetIdxInWindow - minLineWindowIdx

        val buffer = StringBuilder()
        var targetLineStartOffset = 0
        var targetLineEndOffset = 0

        for ((idx, line) in activeSlice.withIndex()) {
            val text = line.speechText.trim()
            if (text.isEmpty()) continue
            if (idx > 0 && buffer.isNotEmpty()) {
                val prevEndedWithHyphen = buffer.last() == '-'
                if (!prevEndedWithHyphen) {
                    buffer.append(' ')
                }
            }
            val startOff = buffer.length
            buffer.append(text)
            val endOff = buffer.length
            if (idx == targetSliceIdx) {
                targetLineStartOffset = startOff
                targetLineEndOffset = endOff
            }
        }

        val fullWindow = buffer.toString()
        if (fullWindow.isBlank()) return null

        val rawLine = targetLine.speechText
        val leadingTrim = rawLine.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val wordStartInFull = if (wordCharRangeInLine != null) {
            (targetLineStartOffset + (wordCharRangeInLine.first - leadingTrim).coerceAtLeast(0))
                .coerceIn(targetLineStartOffset, targetLineEndOffset)
        } else {
            targetLineStartOffset
        }
        val wordEndInFull = if (wordCharRangeInLine != null) {
            (targetLineStartOffset + (wordCharRangeInLine.last + 1 - leadingTrim).coerceAtLeast(0))
                .coerceIn(wordStartInFull, targetLineEndOffset)
        } else {
            targetLineStartOffset
        }

        // Scan backward to start of sentence
        var sentStart = 0
        var i = (wordStartInFull - 1).coerceAtLeast(0)
        while (i > 0) {
            if (isSentenceTerminatorAt(fullWindow, i)) {
                var after = i + 1
                while (after < fullWindow.length && fullWindow[after] in charArrayOf('"', '”', '\'', '’', ')', ']', ' ')) {
                    after++
                }
                if (after <= wordStartInFull) {
                    sentStart = after
                    break
                }
            }
            i--
        }

        // Scan forward to end of sentence
        var sentEnd = fullWindow.length
        var j = wordEndInFull.coerceAtLeast(sentStart)
        while (j < fullWindow.length) {
            if (isSentenceTerminatorAt(fullWindow, j)) {
                var endPos = j + 1
                while (endPos < fullWindow.length && fullWindow[endPos] in charArrayOf('"', '”', '\'', '’', ')', ']')) {
                    endPos++
                }
                sentEnd = endPos
                break
            }
            j++
        }

        val rawSentence = fullWindow.substring(sentStart, sentEnd).trim()
        if (rawSentence.isBlank()) return null

        val leadingSentTrim = fullWindow.substring(sentStart, sentEnd).indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val relStart = (wordStartInFull - (sentStart + leadingSentTrim)).coerceIn(0, rawSentence.length)
        val relEndExclusive = (wordEndInFull - (sentStart + leadingSentTrim)).coerceIn(relStart, rawSentence.length)
        val wordRange = if (relEndExclusive > relStart) relStart until relEndExclusive else 0 until 0

        val words = extractWordsFromSentence(rawSentence)
        return ExtractedSentenceContext(
            sentenceText = rawSentence,
            wordRangeInSentence = wordRange,
            sentenceWords = words
        )
    }

    private fun isParagraphBreak(upper: PdfLine, lower: PdfLine): Boolean {
        if (upper.pageIndex != lower.pageIndex) {
            // Across pages: check if upper ended with terminal punctuation and lower starts on new paragraph indent
            val upperTrim = upper.speechText.trimEnd()
            val lastCh = upperTrim.lastOrNull()
            val endsSentence = lastCh == '.' || lastCh == '!' || lastCh == '?'
            val lowerStartsUpper = lower.speechText.trimStart().firstOrNull()?.isUpperCase() == true
            val deepTopGap = lower.topFraction > 0.16f && upper.bottomFraction < 0.85f
            return (endsSentence && deepTopGap) || (!endsSentence && lower.leftFraction > 0.25f && lowerStartsUpper)
        }
        val h1 = (upper.bottomFraction - upper.topFraction).coerceAtLeast(0.012f)
        val h2 = (lower.bottomFraction - lower.topFraction).coerceAtLeast(0.012f)
        val avgH = (h1 + h2) / 2f
        val gap = lower.topFraction - upper.bottomFraction
        if (gap > avgH * 1.45f) return true

        // Noticeable first-line indent on lower line when upper line didn't wrap all the way to the right
        val upperTrim = upper.speechText.trimEnd()
        val lastCh = upperTrim.lastOrNull()
        val endsPunct = lastCh == '.' || lastCh == '!' || lastCh == '?'
        val indented = (lower.leftFraction - upper.leftFraction) > 0.035f
        return endsPunct && indented && (upper.rightFraction < 0.82f)
    }

    private fun isSentenceTerminatorAt(text: String, idx: Int): Boolean {
        val ch = text[idx]
        if (ch != '.' && ch != '!' && ch != '?') return false

        if (ch == '.') {
            // Decimal number like 1.5
            if (idx > 0 && idx + 1 < text.length && text[idx - 1].isDigit() && text[idx + 1].isDigit()) {
                return false
            }
            // Ellipsis "..." -> only end on the final dot
            if (idx + 1 < text.length && text[idx + 1] == '.') {
                return false
            }
            // Look at token immediately preceding '.'
            var tokenStart = idx - 1
            while (tokenStart >= 0 && (text[tokenStart].isLetter() || text[tokenStart] == '.')) {
                tokenStart--
            }
            val token = text.substring(tokenStart + 1, idx).lowercase(Locale.ROOT)
            if (token in abbreviations) return false
            // Single capital letter initial like "J." followed by space + capitalized word
            if (token.length == 1 && token[0].isLetter() && text[idx - 1].isUpperCase()) {
                return false
            }
        }

        // Must be followed by end-of-text, whitespace, or closing quote/paren + whitespace
        var nextIdx = idx + 1
        while (nextIdx < text.length && text[nextIdx] in charArrayOf('"', '”', '\'', '’', ')', ']')) {
            nextIdx++
        }
        return nextIdx >= text.length || text[nextIdx].isWhitespace()
    }

    private fun extractWordsFromSentence(sentence: String): List<String> {
        val seen = linkedSetOf<String>()
        sentence.split(Regex("\\s+")).forEach { raw ->
            val clean = EnglishLemmatizer.cleanToken(raw)
            if (clean.length >= 2) seen.add(clean)
        }
        return seen.toList().take(24)
    }
}
