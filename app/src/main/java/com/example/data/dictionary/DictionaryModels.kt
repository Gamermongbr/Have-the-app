package com.example.data.dictionary

data class DictionaryMeaning(
    val partOfSpeech: String,
    val definition: String,
    val example: String? = null,
    val synonyms: List<String> = emptyList()
)

data class DictionaryEntry(
    val word: String,
    val phonetic: String? = null,
    val matchedQuery: String,
    val isInflectedMatch: Boolean,
    val meanings: List<DictionaryMeaning>,
    val relatedWords: List<String> = emptyList()
) {
    val groupedByPartOfSpeech: Map<String, List<DictionaryMeaning>>
        get() = meanings.groupBy { meaning ->
            meaning.partOfSpeech.ifBlank { "definition" }
        }

    val allExamples: List<String>
        get() = meanings.mapNotNull { it.example?.trim()?.takeIf(String::isNotBlank) }.distinct()

    val allRelatedWords: List<String>
        get() = (relatedWords + meanings.flatMap { it.synonyms })
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals(word, ignoreCase = true) }
            .distinct()
}

data class ContextualSentenceAnalysis(
    val fullSentence: String,
    val highlightedPhrase: String,
    val phraseRangeInSentence: IntRange,
    val wordRangeInSentence: IntRange,
    val detectedRoleLabel: String,
    val mainMeaningInContext: String,
    val matchedMeaning: DictionaryMeaning? = null,
    val isPhraseMatch: Boolean = false
)

sealed interface DictionaryLookupResult {
    val query: String

    data class Found(
        override val query: String,
        val entry: DictionaryEntry
    ) : DictionaryLookupResult

    data class NetworkUnavailable(
        override val query: String
    ) : DictionaryLookupResult

    data class NotFound(
        override val query: String,
        val suggestions: List<String>
    ) : DictionaryLookupResult
}
