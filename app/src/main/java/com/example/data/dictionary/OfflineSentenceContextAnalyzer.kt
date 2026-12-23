package com.example.data.dictionary

import java.util.Locale

class OfflineSentenceContextAnalyzer(
    private val lookupDownloadedPhrase: suspend (String) -> DictionaryEntry? = { null }
) {
    private data class SentenceToken(
        val raw: String,
        val clean: String,
        val start: Int,
        val end: Int
    )

    private val stopwords = setOf(
        "the", "a", "an", "is", "are", "was", "were", "am", "be", "been", "being",
        "to", "of", "in", "on", "at", "by", "for", "from", "with", "into", "that",
        "this", "these", "those", "it", "its", "they", "them", "their", "we", "our",
        "you", "your", "he", "him", "his", "she", "her", "and", "or", "but", "as",
        "if", "so", "yet", "do", "does", "did", "not", "no", "who", "which", "what"
    )

    private val determiners = setOf(
        "the", "a", "an", "my", "your", "his", "her", "its", "our", "their",
        "this", "that", "these", "those", "some", "any", "every", "each", "no", "such"
    )

    private val modalsAndDo = setOf(
        "can", "could", "will", "would", "shall", "should", "may", "might", "must",
        "do", "does", "did", "don't", "doesn't", "didn't", "dont", "doesnt", "didnt",
        "to"
    )

    private val auxBe = setOf("am", "is", "are", "was", "were", "be", "been", "being")
    private val auxHave = setOf("have", "has", "had", "having")
    private val prepositions = setOf(
        "in", "on", "at", "by", "for", "from", "with", "about", "into", "onto",
        "upon", "through", "between", "among", "without", "within", "during",
        "before", "after", "under", "over", "against", "despite", "of", "to"
    )

    suspend fun analyze(
        sentence: String,
        targetWord: String,
        wordRangeInSentence: IntRange,
        entry: DictionaryEntry?
    ): ContextualSentenceAnalysis? {
        val cleanSentence = sentence.trim()
        if (cleanSentence.isBlank()) return null

        val tokens = tokenize(cleanSentence)
        if (tokens.isEmpty()) return null

        val cleanTarget = EnglishLemmatizer.cleanToken(targetWord)
        val targetIdx = resolveTargetTokenIndex(tokens, cleanTarget, wordRangeInSentence)
        val targetTok = tokens.getOrNull(targetIdx) ?: return null
        val exactWordRange = targetTok.start until targetTok.end

        // 1. Scan sliding multi-word window around targetTok for exact or lemmatized phrases/idioms
        val phraseHit = findMatchingPhrase(tokens, targetIdx)
        if (phraseHit != null) {
            val (spec, rangeTokens) = phraseHit
            val phraseStart = rangeTokens.first().start
            val phraseEnd = rangeTokens.last().end
            val highlightedPhrase = cleanSentence.substring(phraseStart, phraseEnd)
            val bestMeaning = selectBestMeaning(tokens, targetIdx, entry)

            val explanation = buildString {
                append("In this sentence, \"")
                append(highlightedPhrase)
                append("\" means: ")
                append(spec.meaning.replaceFirstChar { it.lowercase(Locale.ROOT) }.removeSuffix("."))
                append('.')
                if (bestMeaning != null && !spec.meaning.contains(bestMeaning.definition.take(18), ignoreCase = true)) {
                    append(" (Here \"")
                    append(targetTok.clean)
                    append("\" carries the sense of: ")
                    append(bestMeaning.definition.trim().removeSuffix("."))
                    append(".)")
                }
            }

            return ContextualSentenceAnalysis(
                fullSentence = cleanSentence,
                highlightedPhrase = highlightedPhrase,
                phraseRangeInSentence = phraseStart until phraseEnd,
                wordRangeInSentence = exactWordRange,
                detectedRoleLabel = "${spec.categoryLabel} • \"$highlightedPhrase\"",
                mainMeaningInContext = explanation,
                matchedMeaning = bestMeaning,
                isPhraseMatch = true
            )
        }

        // 2. Detect grammatical/causative/comparative structures (e.g., "don't have their habits handled", "the least amount of freedom")
        val structural = detectStructuralPhrase(tokens, targetIdx, cleanSentence, entry)
        if (structural != null) return structural

        // 3. Fallback: Syntactic POS inference + Extended-Lesk sense disambiguation + local phrase extraction
        val inferredPos = inferPosInSentence(tokens, targetIdx)
        val bestMeaning = selectBestMeaning(tokens, targetIdx, entry, inferredPos)
        val localChunk = extractLocalSyntacticPhrase(tokens, targetIdx)
        val chunkStart = localChunk.first().start
        val chunkEnd = localChunk.last().end
        val chunkText = cleanSentence.substring(chunkStart, chunkEnd)

        val roleLabel = when {
            !bestMeaning?.partOfSpeech.isNullOrBlank() ->
                "${bestMeaning.partOfSpeech.replaceFirstChar { it.titlecase(Locale.US) }} in this sentence"
            inferredPos != null ->
                "${inferredPos.replaceFirstChar { it.titlecase(Locale.US) }} in this sentence"
            else -> "Meaning in this sentence"
        }

        val contextSummary = if (bestMeaning != null) {
            buildContextualSummary(
                targetWord = targetTok.clean,
                chunkText = chunkText,
                sentence = cleanSentence,
                bestMeaning = bestMeaning
            )
        } else {
            "In \"$chunkText\", \"${targetTok.clean}\" acts as a ${inferredPos ?: "word"} within this sentence."
        }

        return ContextualSentenceAnalysis(
            fullSentence = cleanSentence,
            highlightedPhrase = chunkText,
            phraseRangeInSentence = chunkStart until chunkEnd,
            wordRangeInSentence = exactWordRange,
            detectedRoleLabel = roleLabel,
            mainMeaningInContext = contextSummary,
            matchedMeaning = bestMeaning,
            isPhraseMatch = false
        )
    }

    private suspend fun findMatchingPhrase(
        tokens: List<SentenceToken>,
        targetIdx: Int
    ): Pair<PhraseSpec, List<SentenceToken>>? {
        val maxLen = EnglishPhraseLexicon.maxWords()
        for (len in maxLen downTo 2) {
            val minStart = (targetIdx - len + 1).coerceAtLeast(0)
            val maxStart = targetIdx.coerceAtMost(tokens.size - len)
            for (start in minStart..maxStart) {
                val slice = tokens.subList(start, start + len)
                // Skip window if punctuation splits inside the phrase cleanly (like sentence comma)
                val spanText = tokens[start].let { s ->
                    slice.zipWithNext().any { (a, b) -> b.start - a.end > 2 }
                }
                if (spanText) continue

                val candidateLists = buildCandidateTokenForms(slice)
                for (cand in candidateLists) {
                    EnglishPhraseLexicon.matchPhrase(cand)?.let { spec ->
                        return spec to slice
                    }
                    if (len in 2..3) {
                        val downloaded = lookupDownloadedPhrase(cand.joinToString(" "))
                        val firstDef = downloaded?.meanings?.firstOrNull()
                        if (firstDef != null) {
                            return PhraseSpec(
                                phrase = downloaded.word,
                                meaning = firstDef.definition,
                                categoryLabel = "Phrasal Verb"
                            ) to slice
                        }
                    }
                }
            }
        }
        return null
    }

    private fun buildCandidateTokenForms(slice: List<SentenceToken>): List<List<String>> {
        val base = slice.map { it.clean }
        val results = mutableListOf(base)
        // Generate lemmatized variants for each token position (helpful for "sets up" -> "set up", "pawning off" -> "pawn off")
        for (idx in slice.indices) {
            val lemmas = EnglishLemmatizer.candidateLemmas(base[idx]).take(2)
            for (lemma in lemmas) {
                val modified = base.toMutableList()
                modified[idx] = lemma
                results.add(modified)
            }
        }
        return results
    }

    private fun detectStructuralPhrase(
        tokens: List<SentenceToken>,
        targetIdx: Int,
        sentence: String,
        entry: DictionaryEntry?
    ): ContextualSentenceAnalysis? {
        val w = tokens[targetIdx].clean
        val prev1 = tokens.getOrNull(targetIdx - 1)?.clean
        val prev2 = tokens.getOrNull(targetIdx - 2)?.clean
        val prev3 = tokens.getOrNull(targetIdx - 3)?.clean
        val prev4 = tokens.getOrNull(targetIdx - 4)?.clean
        val next1 = tokens.getOrNull(targetIdx + 1)?.clean

        // Causative: "(don't / do / not) have/get <det/pron> <noun> <past-participle>" e.g. "don't have their habits handled"
        if (w.endsWith("ed") && prev1 != null && prev2 in determiners && (prev3 in auxHave || prev3 == "get")) {
            val startIdx = if (prev4 in setOf("don't", "dont", "not", "never", "didn't", "doesn't")) {
                targetIdx - 4
            } else {
                targetIdx - 3
            }.coerceAtLeast(0)
            val slice = tokens.subList(startIdx, targetIdx + 1)
            val phraseStr = sentence.substring(slice.first().start, slice.last().end)
            val bestMeaning = selectBestMeaning(tokens, targetIdx, entry, preferredPosOverride = "verb")
            val verbMeaning = bestMeaning?.definition?.trim()?.removeSuffix(".") ?: "managed or dealt with"
            val negated = startIdx == targetIdx - 4
            val explanation = if (negated) {
                "In this phrase, \"$phraseStr\" means failing to keep their $prev1 properly ${verbMeaning.replaceFirstChar { it.lowercase(Locale.ROOT) }} or under control."
            } else {
                "In this phrase, \"$phraseStr\" means having their $prev1 properly ${verbMeaning.replaceFirstChar { it.lowercase(Locale.ROOT) }}."
            }
            return ContextualSentenceAnalysis(
                fullSentence = sentence,
                highlightedPhrase = phraseStr,
                phraseRangeInSentence = slice.first().start until slice.last().end,
                wordRangeInSentence = tokens[targetIdx].start until tokens[targetIdx].end,
                detectedRoleLabel = "Phrase in this sentence",
                mainMeaningInContext = explanation,
                matchedMeaning = bestMeaning,
                isPhraseMatch = true
            )
        }

        // Comparative / superlative quantifier: "(the) least / most / more / less <noun> of <noun>"
        if ((w == "least" || w == "most") && prev1 == "the" && next1 != null) {
            val endIdx = if (tokens.getOrNull(targetIdx + 2)?.clean == "of" && tokens.getOrNull(targetIdx + 3) != null) {
                targetIdx + 3
            } else {
                targetIdx + 1
            }
            val slice = tokens.subList(targetIdx - 1, endIdx + 1)
            val phraseStr = sentence.substring(slice.first().start, slice.last().end)
            val bestMeaning = selectBestMeaning(tokens, targetIdx, entry, preferredPosOverride = "adjective")
            val coreWord = bestMeaning?.definition?.trim()?.removeSuffix(".") ?: if (w == "least") "smallest possible amount or degree" else "greatest amount or degree"
            return ContextualSentenceAnalysis(
                fullSentence = sentence,
                highlightedPhrase = phraseStr,
                phraseRangeInSentence = slice.first().start until slice.last().end,
                wordRangeInSentence = tokens[targetIdx].start until tokens[targetIdx].end,
                detectedRoleLabel = "Phrase in this sentence",
                mainMeaningInContext = "In \"$phraseStr\", \"$w\" means the ${coreWord.replaceFirstChar { it.lowercase(Locale.ROOT) }} — pointing to a minimal level of what follows.",
                matchedMeaning = bestMeaning,
                isPhraseMatch = true
            )
        }

        // Negation around verb/modal: "do/does/did/don't/not + <verb>"
        if (prev1 in setOf("not", "never", "don't", "doesn't", "didn't", "cannot", "can't", "won't")) {
            val bestMeaning = selectBestMeaning(tokens, targetIdx, entry, preferredPosOverride = "verb")
            val slice = tokens.subList(targetIdx - 1, (targetIdx + 2).coerceAtMost(tokens.size))
            val phraseStr = sentence.substring(slice.first().start, slice.last().end)
            if (bestMeaning != null) {
                return ContextualSentenceAnalysis(
                    fullSentence = sentence,
                    highlightedPhrase = phraseStr,
                    phraseRangeInSentence = slice.first().start until slice.last().end,
                    wordRangeInSentence = tokens[targetIdx].start until tokens[targetIdx].end,
                    detectedRoleLabel = "Verb phrase in this sentence",
                    mainMeaningInContext = "In \"$phraseStr\", \"$w\" means to ${bestMeaning.definition.trim().removeSuffix(".").replaceFirstChar { it.lowercase(Locale.ROOT) }} (negated here by \"$prev1\").",
                    matchedMeaning = bestMeaning,
                    isPhraseMatch = true
                )
            }
        }

        return null
    }

    private fun inferPosInSentence(tokens: List<SentenceToken>, targetIdx: Int): String? {
        val w = tokens[targetIdx].clean
        val prev1 = tokens.getOrNull(targetIdx - 1)?.clean
        val prev2 = tokens.getOrNull(targetIdx - 2)?.clean
        val next1 = tokens.getOrNull(targetIdx + 1)?.clean

        return when {
            w.endsWith("ly") && w.length > 4 -> "adverb"
            prev1 in modalsAndDo -> "verb"
            prev1 in auxBe && (w.endsWith("ed") || w.endsWith("ing") || w.endsWith("en")) -> "verb"
            prev1 in auxHave && (w.endsWith("ed") || w.endsWith("en")) -> "verb"
            prev1 in determiners && (next1 == null || next1 in prepositions || next1 in auxBe || next1 in modalsAndDo) -> "noun"
            prev1 in determiners && next1 != null && next1 !in stopwords -> "adjective"
            prev1 in prepositions && (next1 == null || next1 in prepositions || next1 in auxBe) -> "noun"
            prev2 in determiners && prev1 != null && prev1 !in prepositions -> "noun"
            w in auxBe || w in auxHave -> "verb"
            w in prepositions -> "preposition"
            else -> null
        }
    }

    private fun selectBestMeaning(
        tokens: List<SentenceToken>,
        targetIdx: Int,
        entry: DictionaryEntry?,
        preferredPosOverride: String? = null
    ): DictionaryMeaning? {
        if (entry == null || entry.meanings.isEmpty()) return null
        if (entry.meanings.size == 1) return entry.meanings.first()

        val inferredPos = preferredPosOverride ?: inferPosInSentence(tokens, targetIdx)
        val sentenceStems = tokens
            .map { it.clean }
            .filter { it.length >= 3 && it !in stopwords && it != tokens[targetIdx].clean }
            .flatMap { word -> listOf(word) + EnglishLemmatizer.candidateLemmas(word).take(2) }
            .toSet()

        var best: DictionaryMeaning = entry.meanings.first()
        var bestScore = Int.MIN_VALUE

        entry.meanings.forEachIndexed { idx, meaning ->
            var score = (20 - idx).coerceAtLeast(0) // subtle tie-breaker toward primary everyday senses
            val mPos = meaning.partOfSpeech.lowercase(Locale.ROOT)
            if (inferredPos != null && mPos.contains(inferredPos)) {
                score += 45
            }

            val defTokens = (meaning.definition + " " + (meaning.example.orEmpty()) + " " + meaning.synonyms.joinToString(" "))
                .lowercase(Locale.ROOT)
                .split(Regex("[^a-z]+"))
                .filter { it.length >= 3 && it !in stopwords }
                .flatMap { listOf(it) + EnglishLemmatizer.candidateLemmas(it).take(1) }
                .toSet()

            val overlap = defTokens.count { it in sentenceStems }
            score += overlap * 18

            // Penalize rare/domain-tagged definitions if sentence has no technical/archaic clue
            val defLower = meaning.definition.lowercase(Locale.ROOT)
            if (
                defLower.contains("archaic") ||
                defLower.contains("obsolete") ||
                defLower.contains("deprecated") ||
                defLower.contains("monk") ||
                defLower.contains("nun")
            ) {
                if (overlap == 0) score -= 25
            }

            if (score > bestScore) {
                bestScore = score
                best = meaning
            }
        }
        return best
    }

    private fun extractLocalSyntacticPhrase(
        tokens: List<SentenceToken>,
        targetIdx: Int
    ): List<SentenceToken> {
        var left = targetIdx
        var right = targetIdx

        // Expand left up to 2 tokens to include determiner/preposition/auxiliary
        if (left > 0 && (tokens[left - 1].clean in determiners || tokens[left - 1].clean in modalsAndDo || tokens[left - 1].clean in auxBe || tokens[left - 1].clean in prepositions)) {
            left--
            if (left > 0 && tokens[left - 1].clean in prepositions && tokens[left].clean in determiners) {
                left--
            }
        }
        // Expand right up to 2 tokens if noun/prepositional complement follows
        if (right + 1 < tokens.size && (tokens[right].clean in determiners || tokens[right].clean in prepositions || tokens[right].clean in auxBe)) {
            right++
            if (right + 1 < tokens.size && tokens[right].clean in determiners) {
                right++
            }
        } else if (right + 1 < tokens.size && tokens[right + 1].clean in prepositions && right + 2 < tokens.size) {
            right += 2
        }

        return tokens.subList(left, right + 1)
    }

    private fun buildContextualSummary(
        targetWord: String,
        chunkText: String,
        sentence: String,
        bestMeaning: DictionaryMeaning
    ): String {
        val cleanDef = bestMeaning.definition.trim().removeSuffix(".")
        val pos = bestMeaning.partOfSpeech.lowercase(Locale.ROOT)
        val sameText = chunkText.equals(targetWord, ignoreCase = true) || chunkText.equals(sentence, ignoreCase = true)
        return if (sameText) {
            "Here, \"$targetWord\" means: ${cleanDef.replaceFirstChar { it.lowercase(Locale.ROOT) }}."
        } else if (pos.contains("verb")) {
            "In \"$chunkText\", \"$targetWord\" is used as a verb meaning ${cleanDef.replaceFirstChar { it.lowercase(Locale.ROOT) }}."
        } else if (pos.contains("noun")) {
            "In \"$chunkText\", \"$targetWord\" refers to ${cleanDef.replaceFirstChar { it.lowercase(Locale.ROOT) }}."
        } else {
            "In \"$chunkText\", \"$targetWord\" means ${cleanDef.replaceFirstChar { it.lowercase(Locale.ROOT) }}."
        }
    }

    private fun resolveTargetTokenIndex(
        tokens: List<SentenceToken>,
        cleanTarget: String,
        wordRangeInSentence: IntRange
    ): Int {
        if (!wordRangeInSentence.isEmpty()) {
            val bySpan = tokens.indexOfFirst { tok ->
                tok.start <= wordRangeInSentence.last && tok.end > wordRangeInSentence.first
            }
            if (bySpan >= 0) return bySpan
        }
        val byExact = tokens.indexOfFirst { it.clean.equals(cleanTarget, ignoreCase = true) }
        return if (byExact >= 0) byExact else 0
    }

    private fun tokenize(sentence: String): List<SentenceToken> {
        val out = mutableListOf<SentenceToken>()
        var i = 0
        while (i < sentence.length) {
            while (i < sentence.length && sentence[i].isWhitespace()) i++
            if (i >= sentence.length) break
            val rawStart = i
            while (i < sentence.length && !sentence[i].isWhitespace()) i++
            val rawEnd = i
            val raw = sentence.substring(rawStart, rawEnd)
            val clean = EnglishLemmatizer.cleanToken(raw)
            if (clean.isNotEmpty()) {
                var tokStart = rawStart
                var tokEnd = rawEnd
                while (tokStart < tokEnd && !sentence[tokStart].isLetter()) tokStart++
                while (tokEnd > tokStart && !sentence[tokEnd - 1].isLetter()) tokEnd--
                if (tokStart < tokEnd) {
                    out.add(SentenceToken(raw = raw, clean = clean, start = tokStart, end = tokEnd))
                }
            }
        }
        return out
    }
}
