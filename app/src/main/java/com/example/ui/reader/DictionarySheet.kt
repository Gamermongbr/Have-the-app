package com.example.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.dictionary.ContextualSentenceAnalysis
import com.example.data.dictionary.DictionaryEntry
import com.example.data.dictionary.DictionaryLookupResult
import com.example.data.dictionary.DictionaryMeaning
import com.example.ui.theme.NewsreaderFontFamily
import java.util.Locale

data class DictionaryUiState(
    val isOpen: Boolean = false,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val isScanningSentence: Boolean = false,
    val result: DictionaryLookupResult? = null,
    val contextualAnalysis: ContextualSentenceAnalysis? = null,
    val autocompleteSuggestions: List<String> = emptyList(),
    val contextSentenceText: String? = null,
    val contextWords: List<String> = emptyList(),
    val recentWords: List<String> = emptyList()
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DictionarySheet(
    state: DictionaryUiState,
    tapWordForDictionary: Boolean,
    onQueryChange: (String) -> Unit,
    onLookupWord: (String) -> Unit,
    onPronounceWord: (String) -> Unit,
    onToggleTapWordMode: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 680.dp)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.english_dictionary_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = stringResource(R.string.dictionary_subtitle_clean),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("dictionary_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close dictionary"
                    )
                }
            }

            // Search Input
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dictionary_search_input"),
                placeholder = { Text("Search any word or phrase…") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    if (state.searchQuery.isNotBlank()) onLookupWord(state.searchQuery)
                }),
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.clear_search))
                        }
                    }
                }
            )

            // Instant Prefix Autocomplete Chips when typing
            if (state.autocompleteSuggestions.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(state.autocompleteSuggestions, key = { "auto_$it" }) { suggestion ->
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onLookupWord(suggestion) },
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = suggestion,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            // Main Scrollable Dictionary Content
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (state.isScanningSentence || state.isSearching) {
                    SentenceScanLoadingCard(
                        sentence = state.contextSentenceText,
                        scanningSentence = state.isScanningSentence
                    )
                } else {
                    // If sentence analysis succeeded even before full entry, always show Context Meaning FIRST at top!
                    val analysis = state.contextualAnalysis
                    when (val res = state.result) {
                        is DictionaryLookupResult.Found -> {
                            DictionaryEntryContent(
                                entry = res.entry,
                                contextualAnalysis = analysis,
                                onLookupWord = onLookupWord,
                                onPronounceWord = onPronounceWord
                            )
                        }

                        is DictionaryLookupResult.NetworkUnavailable -> {
                            if (analysis != null) {
                                SentenceMeaningTopCard(analysis = analysis)
                            }
                            NetworkUnavailableCard(
                                query = res.query,
                                onRetry = { onLookupWord(res.query) }
                            )
                        }

                        is DictionaryLookupResult.NotFound -> {
                            if (analysis != null) {
                                SentenceMeaningTopCard(analysis = analysis)
                            }
                            WordNotFoundCard(
                                query = res.query,
                                suggestions = res.suggestions,
                                onLookupWord = onLookupWord
                            )
                        }

                        null -> {
                            Text(
                                text = "Hold any word on a PDF page, tap a word in the live caption, or search above to scan the full sentence and see contextual meanings.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (state.recentWords.isNotEmpty()) {
                                RecentWordsSection(
                                    recentWords = state.recentWords,
                                    onLookupWord = onLookupWord
                                )
                            }
                        }
                    }
                }

                // Other words from the full sentence
                if (state.contextWords.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                        Text(
                            text = "Words in this sentence",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.contextWords.forEach { w ->
                                val isCurrent = state.result?.query.equals(w, ignoreCase = true) ||
                                    state.searchQuery.equals(w, ignoreCase = true)
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onLookupWord(w) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    }
                                ) {
                                    Text(
                                        text = w,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isCurrent) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

                // Word Gesture Preference Strip (Hold Word vs Tap Word)
                GesturePreferenceCard(
                    tapWordForDictionary = tapWordForDictionary,
                    onToggleTapWordMode = onToggleTapWordMode
                )
            }
        }
    }
}

@Composable
private fun SentenceScanLoadingCard(
    sentence: String?,
    scanningSentence: Boolean
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dictionary_sentence_scanning"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.4.dp
                )
                Text(
                    text = if (scanningSentence && !sentence.isNullOrBlank()) {
                        "Scanning whole sentence & phrase meaning…"
                    } else {
                        "Finding meaning…"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (!sentence.isNullOrBlank()) {
                Text(
                    text = "\"$sentence\"",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = NewsreaderFontFamily,
                        fontStyle = FontStyle.Italic
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SentenceMeaningTopCard(
    analysis: ContextualSentenceAnalysis
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val primaryBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
    val phraseBg = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)

    val annotatedSentence = remember(analysis, primaryColor, primaryBg, phraseBg) {
        buildAnnotatedString {
            append(analysis.fullSentence)
            val len = analysis.fullSentence.length
            if (!analysis.phraseRangeInSentence.isEmpty()) {
                val pStart = analysis.phraseRangeInSentence.first.coerceIn(0, len)
                val pEnd = (analysis.phraseRangeInSentence.last + 1).coerceIn(pStart, len)
                if (pEnd > pStart) {
                    addStyle(
                        SpanStyle(
                            background = phraseBg,
                            textDecoration = TextDecoration.Underline,
                            fontWeight = FontWeight.Medium
                        ),
                        pStart,
                        pEnd
                    )
                }
            }
            if (!analysis.wordRangeInSentence.isEmpty()) {
                val wStart = analysis.wordRangeInSentence.first.coerceIn(0, len)
                val wEnd = (analysis.wordRangeInSentence.last + 1).coerceIn(wStart, len)
                if (wEnd > wStart) {
                    addStyle(
                        SpanStyle(
                            color = primaryColor,
                            background = primaryBg,
                            fontWeight = FontWeight.Bold
                        ),
                        wStart,
                        wEnd
                    )
                }
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dictionary_sentence_meaning_card"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.38f))
    ) {
        Column(
            modifier = Modifier.padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = analysis.detectedRoleLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Main phrase/sentence meaning right at the top
            Text(
                text = analysis.mainMeaningInContext,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurface
            )

            // Full unbroken sentence
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
            ) {
                Text(
                    text = annotatedSentence,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = NewsreaderFontFamily
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DictionaryEntryContent(
    entry: DictionaryEntry,
    contextualAnalysis: ContextualSentenceAnalysis?,
    onLookupWord: (String) -> Unit,
    onPronounceWord: (String) -> Unit
) {
    // 0. Headword Banner + Pronunciation
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = entry.word,
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontFamily = NewsreaderFontFamily
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!entry.phonetic.isNullOrBlank()) {
                    Text(
                        text = entry.phonetic,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 5.dp)
                    )
                }
            }
            if (entry.isInflectedMatch && !entry.matchedQuery.equals(entry.word, ignoreCase = true)) {
                Text(
                    text = "\"${entry.matchedQuery}\" — form of ${entry.word}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        FilledTonalIconButton(
            onClick = { onPronounceWord(entry.word) },
            modifier = Modifier.testTag("dictionary_pronounce_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = "Pronounce ${entry.word}"
            )
        }
    }

    // 1. MAIN PHRASE / SENTENCE MEANING AT THE VERY TOP (when opened from a sentence)
    if (contextualAnalysis != null) {
        SentenceMeaningTopCard(analysis = contextualAnalysis)
    }

    // 2. ALL DICTIONARY MEANINGS
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = if (contextualAnalysis != null) "All Dictionary Meanings" else "Meanings",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )

        var globalIndex = 1
        val bestDef = contextualAnalysis?.matchedMeaning
        entry.groupedByPartOfSpeech.entries.forEach { (speechPart, list) ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = speechPart.replaceFirstChar { it.titlecase(Locale.US) },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                list.forEach { meaning ->
                    val isMatchedSense = bestDef != null &&
                        meaning.definition == bestDef.definition &&
                        meaning.partOfSpeech == bestDef.partOfSpeech
                    MeaningDefinitionRow(
                        number = globalIndex++,
                        meaning = meaning,
                        isMatchedInSentence = isMatchedSense
                    )
                }
            }
        }
    }

    // 3. USAGE EXAMPLES (when scrolling down)
    val exampleSentences = entry.allExamples
    if (exampleSentences.isNotEmpty()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Usage Examples",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            exampleSentences.take(6).forEach { ex ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(2.5.dp)
                            .height(22.dp)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
                    )
                    Text(
                        text = "\"$ex\"",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = NewsreaderFontFamily,
                            fontStyle = FontStyle.Italic
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    // 4. RELATED WORDS (when scrolling down)
    val related = entry.allRelatedWords
    if (related.isNotEmpty()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Related Words",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                related.forEach { rel ->
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onLookupWord(rel) },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.42f))
                    ) {
                        Text(
                            text = rel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MeaningDefinitionRow(
    number: Int,
    meaning: DictionaryMeaning,
    isMatchedInSentence: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = CircleShape,
            color = if (isMatchedInSentence) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            modifier = Modifier.size(24.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "$number",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isMatchedInSentence) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = meaning.definition.replaceFirstChar { it.titlecase(Locale.US) },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (isMatchedInSentence) {
                Text(
                    text = "Matches sentence context",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun NetworkUnavailableCard(
    query: String,
    onRetry: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.38f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.WifiOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Unable to look up \"$query\" right now",
                    style = MaterialTheme.typography.titleSmall
                )
            }
            Text(
                text = "Could not reach an online lookup for this specialized term. Try checking the root spelling or retry when connected.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FilledTonalButton(onClick = onRetry) {
                Text("Retry")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordNotFoundCard(
    query: String,
    suggestions: List<String>,
    onLookupWord: (String) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Could not find a definition for \"$query\"",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Try searching the root word or selecting one of the suggestions below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (suggestions.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    suggestions.forEach { sug ->
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onLookupWord(sug) },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = sug,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentWordsSection(
    recentWords: List<String>,
    onLookupWord: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Recent lookups",
                style = MaterialTheme.typography.labelMedium
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            recentWords.forEach { w ->
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onLookupWord(w) },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = w,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun GesturePreferenceCard(
    tapWordForDictionary: Boolean,
    onToggleTapWordMode: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Filled.TouchApp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (tapWordForDictionary) {
                        "Tap or hold word on page"
                    } else {
                        "Hold word on page to define"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GestureOptionChip(
                    label = "Hold Word",
                    selected = !tapWordForDictionary,
                    onClick = { onToggleTapWordMode(false) },
                    modifier = Modifier.testTag("dict_mode_hold")
                )
                GestureOptionChip(
                    label = "Tap Word",
                    selected = tapWordForDictionary,
                    onClick = { onToggleTapWordMode(true) },
                    modifier = Modifier.testTag("dict_mode_tap")
                )
            }
        }
    }
}

@Composable
private fun GestureOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
        )
    }
}
