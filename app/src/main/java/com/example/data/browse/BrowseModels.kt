package com.example.data.browse

import androidx.annotation.StringRes

enum class BookProvider(
    val id: String,
    val displayName: String,
    val shortBadge: String
) {
    INTERNET_ARCHIVE(
        id = "ia",
        displayName = "Internet Archive",
        shortBadge = "Archive"
    ),
    OPEN_LIBRARY(
        id = "openlibrary",
        displayName = "Open Library",
        shortBadge = "OpenLibrary"
    ),
    OPEN_PRESS(
        id = "openalex",
        displayName = "University Open Press",
        shortBadge = "Open Press"
    )
}

enum class BrowseCategory(
    val id: String,
    val label: String,
    val subtitle: String,
    val iaQuery: String,
    val openLibrarySubject: String,
    val openAlexQuery: String,
    val sortMode: BrowseSortMode = BrowseSortMode.POPULAR
) {
    ALL_TIME_POPULAR(
        id = "popular",
        label = "All-Time Popular",
        subtitle = "Timeless classics & world-famous editions",
        iaQuery = "(subject:classics OR subject:literature OR subject:philosophy OR subject:fiction) AND language:(eng OR English)",
        openLibrarySubject = "accessible_book",
        openAlexQuery = "foundations classics science philosophy",
        sortMode = BrowseSortMode.POPULAR
    ),
    MOST_VIEWED(
        id = "most_viewed",
        label = "Most Viewed",
        subtitle = "Highest downloaded & most read titles",
        iaQuery = "language:(eng OR English) AND (subject:classic OR subject:history OR subject:science OR subject:fiction)",
        openLibrarySubject = "bestsellers",
        openAlexQuery = "introduction handbook monograph",
        sortMode = BrowseSortMode.MOST_VIEWED
    ),
    SELF_HELP(
        id = "self_help",
        label = "Self-Help",
        subtitle = "Mindset, habits, stoicism & personal growth",
        iaQuery = "(subject:\"self-help\" OR subject:\"personal growth\" OR subject:\"success\" OR subject:stoicism OR \"think and grow rich\" OR \"meditations\") AND language:(eng OR English)",
        openLibrarySubject = "self-help",
        openAlexQuery = "behavioral psychology motivation habit formation",
        sortMode = BrowseSortMode.POPULAR
    ),
    LATEST(
        id = "latest",
        label = "Latest",
        subtitle = "Recent open-access press & newly digitized editions",
        iaQuery = "language:(eng OR English) AND publicdate:[2022-01-01 TO 2027-12-31]",
        openLibrarySubject = "science",
        openAlexQuery = "modern computing economics psychology",
        sortMode = BrowseSortMode.LATEST
    ),
    KNOWLEDGE(
        id = "knowledge",
        label = "Knowledge",
        subtitle = "Science, philosophy, history & deep inquiry",
        iaQuery = "(subject:science OR subject:philosophy OR subject:history OR subject:mathematics OR subject:physics) AND language:(eng OR English)",
        openLibrarySubject = "philosophy",
        openAlexQuery = "history philosophy physics cognitive science",
        sortMode = BrowseSortMode.POPULAR
    ),
    TECHNOLOGY(
        id = "technology",
        label = "Technology",
        subtitle = "Computer science, AI, algorithms & engineering",
        iaQuery = "(subject:\"computer science\" OR subject:programming OR subject:algorithms OR subject:engineering OR subject:mathematics) AND language:(eng OR English)",
        openLibrarySubject = "computer_science",
        openAlexQuery = "machine learning algorithms computer systems",
        sortMode = BrowseSortMode.POPULAR
    ),
    BUSINESS(
        id = "business",
        label = "Business & Strategy",
        subtitle = "Economics, strategy, leadership & finance",
        iaQuery = "(subject:economics OR subject:business OR subject:finance OR subject:strategy OR subject:management) AND language:(eng OR English)",
        openLibrarySubject = "business",
        openAlexQuery = "economics strategy finance entrepreneurship",
        sortMode = BrowseSortMode.POPULAR
    ),
    STORYLINE(
        id = "storyline",
        label = "Storyline",
        subtitle = "Sweeping novels, epics & literary masterpieces",
        iaQuery = "(subject:fiction OR subject:novel OR subject:literature) AND language:(eng OR English)",
        openLibrarySubject = "classic_literature",
        openAlexQuery = "narrative literature world classics",
        sortMode = BrowseSortMode.POPULAR
    ),
    FUN(
        id = "fun",
        label = "Pretty Fun",
        subtitle = "Wit, humor, fantasy & lighthearted adventures",
        iaQuery = "(subject:humor OR subject:comedy OR subject:adventure OR subject:fantasy OR subject:satire) AND language:(eng OR English)",
        openLibrarySubject = "humor",
        openAlexQuery = "satire humor folklore adventure",
        sortMode = BrowseSortMode.POPULAR
    ),
    THRILL(
        id = "thrill",
        label = "Thrill & Mystery",
        subtitle = "Detective fiction, gothic suspense & mysteries",
        iaQuery = "(subject:mystery OR subject:detective OR subject:horror OR subject:thriller OR subject:suspense) AND language:(eng OR English)",
        openLibrarySubject = "mystery_and_detective_stories",
        openAlexQuery = "detective fiction gothic mystery",
        sortMode = BrowseSortMode.POPULAR
    )
}

enum class BrowseSortMode {
    POPULAR,
    MOST_VIEWED,
    LATEST
}

data class OnlineBookItem(
    val id: String,
    val title: String,
    val author: String,
    val provider: BookProvider,
    val categories: List<BrowseCategory>,
    val description: String,
    val coverUrl: String?,
    val iaIdentifier: String? = null,
    val directPdfUrl: String? = null,
    val fallbackPdfUrls: List<String> = emptyList(),
    val year: Int? = null,
    val popularityScore: Long = 0L,
    val pageEstimate: Int? = null,
    val subjects: List<String> = emptyList(),
    val retailValueHint: String? = null,
    val isFeatured: Boolean = false
)

sealed interface BookDownloadState {
    data object Idle : BookDownloadState
    data object Resolving : BookDownloadState
    data class Downloading(
        val progress: Float,
        val bytesRead: Long,
        val totalBytes: Long
    ) : BookDownloadState
    data class Downloaded(
        val localDocumentId: String,
        val localFilePath: String,
        val exportedToPublicDownloads: Boolean,
        val sizeBytes: Long
    ) : BookDownloadState
    data class Error(val message: String) : BookDownloadState
}
