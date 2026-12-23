package com.example.data.browse

import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class BrowseFeedResult(
    val items: List<OnlineBookItem>,
    val providerErrors: List<String> = emptyList(),
    val isFromCacheOnly: Boolean = false
)

class OnlineBookRepository(
    private val httpClient: OkHttpClient
) {
    private val cacheLock = Any()
    private val feedCache = LinkedHashMap<String, BrowseFeedResult>(24, 0.75f, true)

    suspend fun loadCatalog(
        category: BrowseCategory,
        query: String,
        providerFilter: BookProvider? = null,
        forceRefresh: Boolean = false
    ): BrowseFeedResult = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        val cacheKey = "${category.id}|${cleanQuery.lowercase(Locale.ROOT)}|${providerFilter?.id ?: "all"}"
        if (!forceRefresh) {
            synchronized(cacheLock) {
                feedCache[cacheKey]?.let { return@withContext it }
            }
        }

        val showcaseMatches = filterCuratedShowcase(category, cleanQuery, providerFilter)

        val result = coroutineScope {
            val iaDeferred = async {
                if (providerFilter == null || providerFilter == BookProvider.INTERNET_ARCHIVE) {
                    runCatching { fetchInternetArchive(category, cleanQuery) }
                } else {
                    Result.success(emptyList())
                }
            }
            val olDeferred = async {
                if (providerFilter == null || providerFilter == BookProvider.OPEN_LIBRARY) {
                    runCatching { fetchOpenLibrary(category, cleanQuery) }
                } else {
                    Result.success(emptyList())
                }
            }
            val oaDeferred = async {
                if (providerFilter == null || providerFilter == BookProvider.OPEN_PRESS) {
                    runCatching { fetchOpenAlexBooks(category, cleanQuery) }
                } else {
                    Result.success(emptyList())
                }
            }

            val errors = mutableListOf<String>()
            val iaItems = iaDeferred.await().getOrElse {
                errors.add("Internet Archive")
                emptyList()
            }
            val olItems = olDeferred.await().getOrElse {
                errors.add("Open Library")
                emptyList()
            }
            val oaItems = oaDeferred.await().getOrElse {
                errors.add("Open Press")
                emptyList()
            }

            val combined = mergeAndDeduplicatePerProvider(
                curated = showcaseMatches,
                liveItems = iaItems + oaItems + olItems,
                sortMode = category.sortMode
            )

            BrowseFeedResult(
                items = combined,
                providerErrors = errors,
                isFromCacheOnly = combined.isNotEmpty() && iaItems.isEmpty() && olItems.isEmpty() && oaItems.isEmpty()
            )
        }

        if (result.items.isNotEmpty()) {
            synchronized(cacheLock) {
                feedCache[cacheKey] = result
                while (feedCache.size > 20) {
                    val eldest = feedCache.entries.firstOrNull()?.key ?: break
                    feedCache.remove(eldest)
                }
            }
        }
        result
    }

    private fun filterCuratedShowcase(
        category: BrowseCategory,
        query: String,
        providerFilter: BookProvider?
    ): List<OnlineBookItem> {
        val pool = if (query.isBlank()) {
            CuratedBookShowcase.forCategory(category)
        } else {
            CuratedBookShowcase.featuredTitles.filter { book ->
                book.title.contains(query, ignoreCase = true) ||
                    book.author.contains(query, ignoreCase = true) ||
                    book.subjects.any { it.contains(query, ignoreCase = true) } ||
                    book.description.contains(query, ignoreCase = true)
            }
        }
        return if (providerFilter != null) {
            pool.filter { it.provider == providerFilter }
        } else {
            pool
        }
    }

    private fun fetchInternetArchive(category: BrowseCategory, query: String): List<OnlineBookItem> {
        val rawQ = if (query.isBlank()) {
            "mediatype:texts AND format:\"Text PDF\" AND -access-restricted-item:true AND ${category.iaQuery}"
        } else {
            val sanitized = query.replace("\"", "").replace("(", "").replace(")", "")
            "mediatype:texts AND format:\"Text PDF\" AND -access-restricted-item:true AND title:(\"$sanitized\")"
        }
        val sortField = when (category.sortMode) {
            BrowseSortMode.MOST_VIEWED, BrowseSortMode.POPULAR -> "downloads desc"
            BrowseSortMode.LATEST -> "publicdate desc"
        }
        val url = buildString {
            append("https://archive.org/advancedsearch.php?q=")
            append(encode(rawQ))
            append("&fl[]=identifier,title,creator,downloads,subject,publicdate,description")
            append("&sort[]=").append(encode(sortField))
            append("&rows=24&output=json")
        }

        val jsonText = executeGet(url) ?: return emptyList()
        val docs = JSONObject(jsonText)
            .optJSONObject("response")
            ?.optJSONArray("docs")
            ?: return emptyList()

        val out = mutableListOf<OnlineBookItem>()
        for (i in 0 until docs.length()) {
            val doc = docs.optJSONObject(i) ?: continue
            val identifier = doc.optString("identifier").trim()
            val title = readStringOrFirst(doc.opt("title")).trim()
            if (identifier.isBlank() || title.isBlank()) continue
            if (isLowQualityArchiveTitle(title)) continue

            val author = readAuthor(doc.opt("creator")).ifBlank { "Classic Edition" }
            val downloads = doc.optLong("downloads", 0L)
            val year = parseYear(doc.optString("publicdate"))
            val desc = cleanHtmlText(readStringOrFirst(doc.opt("description")))
                .ifBlank { "Public-access Text PDF edition curated via Internet Archive." }
                .take(260)
            val subjects = readStringList(doc.opt("subject")).take(3)

            out.add(
                OnlineBookItem(
                    id = "ia:$identifier",
                    title = cleanBookTitle(title),
                    author = author,
                    provider = BookProvider.INTERNET_ARCHIVE,
                    categories = listOf(category),
                    description = desc,
                    coverUrl = "https://archive.org/services/img/$identifier",
                    iaIdentifier = identifier,
                    directPdfUrl = null, // Resolved via /metadata/{identifier}/files on demand
                    year = year,
                    popularityScore = downloads,
                    subjects = subjects,
                    retailValueHint = if (downloads >= 10_000L) "Popular Archive Edition" else "Archive Text PDF"
                )
            )
        }
        return out
    }

    private fun fetchOpenLibrary(category: BrowseCategory, query: String): List<OnlineBookItem> {
        val url = if (query.isBlank()) {
            "https://openlibrary.org/subjects/${encode(category.openLibrarySubject)}.json?ebooks=true&limit=24"
        } else {
            "https://openlibrary.org/search.json?q=${encode(query)}&has_fulltext=true&ebook_access=public&limit=24"
        }

        val jsonText = executeGet(url) ?: return emptyList()
        val root = JSONObject(jsonText)
        val out = mutableListOf<OnlineBookItem>()

        if (query.isBlank()) {
            val works = root.optJSONArray("works") ?: return emptyList()
            for (i in 0 until works.length()) {
                val w = works.optJSONObject(i) ?: continue
                val availability = w.optJSONObject("availability")
                val status = availability?.optString("status").orEmpty()
                val iaId = availability?.optString("identifier")?.takeIf { it.isNotBlank() }
                    ?: readFirstNonEmptyString(w.optJSONArray("ia"))
                    ?: continue

                // Only include genuinely public/open items so every Download button succeeds
                if (status.isNotBlank() && status != "open" && status != "public") continue

                val title = w.optString("title").trim()
                if (title.isBlank()) continue
                val authorsArr = w.optJSONArray("authors")
                val author = buildString {
                    if (authorsArr != null && authorsArr.length() > 0) {
                        for (a in 0 until minOf(2, authorsArr.length())) {
                            val name = authorsArr.optJSONObject(a)?.optString("name").orEmpty().trim()
                            if (name.isNotBlank()) {
                                if (isNotEmpty()) append(", ")
                                append(name)
                            }
                        }
                    }
                }.ifBlank { "Open Library Author" }

                val coverId = w.optLong("cover_id", -1L)
                val coverUrl = if (coverId > 0L) {
                    "https://covers.openlibrary.org/b/id/$coverId-M.jpg"
                } else {
                    "https://archive.org/services/img/$iaId"
                }
                val year = w.optInt("first_publish_year", 0).takeIf { it > 0 }
                val subjects = readStringList(w.opt("subject")).take(3)

                out.add(
                    OnlineBookItem(
                        id = "ol:$iaId",
                        title = cleanBookTitle(title),
                        author = author,
                        provider = BookProvider.OPEN_LIBRARY,
                        categories = listOf(category),
                        description = "Verified public-domain ebook edition indexed by Open Library.",
                        coverUrl = coverUrl,
                        iaIdentifier = iaId,
                        year = year,
                        popularityScore = w.optLong("edition_count", 1L) * 1000L,
                        subjects = subjects,
                        retailValueHint = "Open Library Public Ebook"
                    )
                )
            }
        } else {
            val docs = root.optJSONArray("docs") ?: return emptyList()
            for (i in 0 until docs.length()) {
                val doc = docs.optJSONObject(i) ?: continue
                val ebookAccess = doc.optString("ebook_access")
                if (ebookAccess.isNotBlank() && ebookAccess != "public") continue
                val iaId = readFirstNonEmptyString(doc.optJSONArray("ia")) ?: continue
                val title = doc.optString("title").trim()
                if (title.isBlank()) continue

                val author = readStringList(doc.opt("author_name")).take(2).joinToString(", ")
                    .ifBlank { "Open Library Author" }
                val coverId = doc.optLong("cover_i", -1L)
                val coverUrl = if (coverId > 0L) {
                    "https://covers.openlibrary.org/b/id/$coverId-M.jpg"
                } else {
                    "https://archive.org/services/img/$iaId"
                }
                val year = doc.optInt("first_publish_year", 0).takeIf { it > 0 }
                val editions = doc.optLong("edition_count", 1L)

                out.add(
                    OnlineBookItem(
                        id = "ol:$iaId",
                        title = cleanBookTitle(title),
                        author = author,
                        provider = BookProvider.OPEN_LIBRARY,
                        categories = listOf(category),
                        description = "Public-access book matched on Open Library with downloadable PDF text.",
                        coverUrl = coverUrl,
                        iaIdentifier = iaId,
                        year = year,
                        popularityScore = editions * 1200L,
                        subjects = readStringList(doc.opt("subject")).take(3),
                        retailValueHint = "Open Library Public Ebook"
                    )
                )
            }
        }
        return out
    }

    private fun fetchOpenAlexBooks(category: BrowseCategory, query: String): List<OnlineBookItem> {
        val searchTerm = if (query.isBlank()) category.openAlexQuery else query
        val sortParam = when (category.sortMode) {
            BrowseSortMode.LATEST -> "publication_year:desc"
            BrowseSortMode.MOST_VIEWED, BrowseSortMode.POPULAR -> "cited_by_count:desc"
        }
        val filterParam = buildString {
            append("type:book,open_access.is_oa:true,has_oa_accepted_or_published_version:true")
            if (category == BrowseCategory.LATEST && query.isBlank()) {
                append(",publication_year:>2019")
            }
        }
        val url = buildString {
            append("https://api.openalex.org/works?filter=").append(encode(filterParam))
            append("&search=").append(encode(searchTerm))
            append("&sort=").append(sortParam)
            append("&per-page=30")
            append("&select=id,title,publication_year,cited_by_count,authorships,primary_location,best_oa_location,topics")
        }

        val jsonText = executeGet(url) ?: return emptyList()
        val results = JSONObject(jsonText).optJSONArray("results") ?: return emptyList()
        val out = mutableListOf<OnlineBookItem>()

        for (i in 0 until results.length()) {
            val w = results.optJSONObject(i) ?: continue
            val rawId = w.optString("id").substringAfterLast('/')
            val title = w.optString("title").trim()
            if (rawId.isBlank() || title.isBlank()) continue

            val bestLoc = w.optJSONObject("best_oa_location")
            val primaryLoc = w.optJSONObject("primary_location")
            val pdfUrl = listOfNotNull(
                bestLoc?.optString("pdf_url")?.takeIf { it.startsWith("http") },
                primaryLoc?.optString("pdf_url")?.takeIf { it.startsWith("http") }
            ).firstOrNull { isFullBookPdfCandidate(it) } ?: continue

            val sourceName = bestLoc?.optJSONObject("source")?.optString("display_name")
                ?.takeIf { it.isNotBlank() }
                ?: primaryLoc?.optJSONObject("source")?.optString("display_name")
                    ?.takeIf { it.isNotBlank() }
                ?: "University Press"

            val authorsArr = w.optJSONArray("authorships")
            val authors = buildString {
                if (authorsArr != null) {
                    for (a in 0 until minOf(2, authorsArr.length())) {
                        val name = authorsArr.optJSONObject(a)
                            ?.optJSONObject("author")
                            ?.optString("display_name")
                            .orEmpty()
                            .trim()
                        if (name.isNotBlank()) {
                            if (isNotEmpty()) append(", ")
                            append(name)
                        }
                    }
                }
            }.ifBlank { sourceName }

            val topics = mutableListOf<String>()
            val topicsArr = w.optJSONArray("topics")
            if (topicsArr != null) {
                for (t in 0 until minOf(3, topicsArr.length())) {
                    topicsArr.optJSONObject(t)?.optString("display_name")?.takeIf { it.isNotBlank() }
                        ?.let { topics.add(it) }
                }
            }

            val citations = w.optLong("cited_by_count", 0L)
            val year = w.optInt("publication_year", 0).takeIf { it > 1400 }

            out.add(
                OnlineBookItem(
                    id = "oa:$rawId",
                    title = cleanBookTitle(title),
                    author = authors,
                    provider = BookProvider.OPEN_PRESS,
                    categories = listOf(category),
                    description = "Open-access academic monograph published via $sourceName (${citations.formatCompact()} citations).",
                    coverUrl = null,
                    directPdfUrl = pdfUrl,
                    year = year,
                    popularityScore = citations,
                    subjects = topics,
                    retailValueHint = "$sourceName • Open Access"
                )
            )
        }
        return out
    }

    /**
     * Ensures no book appears more than once from the SAME provider, deduplicating by:
     * 1) provider + item id
     * 2) provider + normalized(title + primary author surname)
     * 3) provider + Archive identifier or PDF URL
     */
    private fun mergeAndDeduplicatePerProvider(
        curated: List<OnlineBookItem>,
        liveItems: List<OnlineBookItem>,
        sortMode: BrowseSortMode
    ): List<OnlineBookItem> {
        val seenIdsByProvider = HashMap<BookProvider, MutableSet<String>>()
        val seenWorkKeysByProvider = HashMap<BookProvider, MutableSet<String>>()
        val seenSourceKeysByProvider = HashMap<BookProvider, MutableSet<String>>()

        val merged = mutableListOf<OnlineBookItem>()

        fun tryAdd(book: OnlineBookItem) {
            val idSet = seenIdsByProvider.getOrPut(book.provider) { HashSet() }
            val workSet = seenWorkKeysByProvider.getOrPut(book.provider) { HashSet() }
            val srcSet = seenSourceKeysByProvider.getOrPut(book.provider) { HashSet() }

            if (!idSet.add(book.id)) return

            val workKey = normalizedWorkKey(book.title, book.author)
            if (!workSet.add(workKey)) return

            val sourceKey = (book.iaIdentifier?.lowercase(Locale.ROOT)
                ?: book.directPdfUrl?.lowercase(Locale.ROOT))
            if (sourceKey != null && !srcSet.add(sourceKey)) return

            merged.add(book)
        }

        curated.forEach { tryAdd(it) }

        val sortedLive = when (sortMode) {
            BrowseSortMode.MOST_VIEWED, BrowseSortMode.POPULAR ->
                liveItems.sortedByDescending { it.popularityScore }
            BrowseSortMode.LATEST ->
                liveItems.sortedWith(
                    compareByDescending<OnlineBookItem> { it.year ?: 0 }
                        .thenByDescending { it.popularityScore }
                )
        }

        // Interleave providers cleanly after curated books so user sees multi-provider diversity
        val buckets = BookProvider.entries.associateWith { provider ->
            sortedLive.filter { it.provider == provider }
        }
        val maxLen = buckets.values.maxOfOrNull { it.size } ?: 0
        for (idx in 0 until maxLen) {
            for (provider in BookProvider.entries) {
                buckets[provider]?.getOrNull(idx)?.let { tryAdd(it) }
            }
        }
        return merged
    }

    private fun isFullBookPdfCandidate(pdfUrl: String): Boolean {
        val lower = pdfUrl.lowercase(Locale.ROOT)
        if (lower.contains("frontmatter") || lower.contains("backmatter")) return false
        if (lower.contains("_pre_") || lower.contains("preface")) return false
        if (lower.contains("cbo.pdf/introduction")) return false
        if (lower.contains("cbo.pdf/chapter")) return false
        // Skip single-chapter Cambridge Core excerpts while keeping full books (Springer, Stanford, MIT, BHL, university repositories)
        if (lower.contains("cambridge.org/core/services") && lower.contains("cbo.pdf/")) return false
        return true
    }

    private fun isLowQualityArchiveTitle(title: String): Boolean {
        val lower = title.lowercase(Locale.ROOT)
        return lower.contains("catalog of") ||
            lower.contains("catalogue of") ||
            lower.contains("annual report") ||
            lower.contains("proceedings of the")
    }

    private fun cleanBookTitle(raw: String): String {
        return raw.replace(Regex("\\s+"), " ")
            .trim()
            .removeSuffix("/")
            .removeSuffix(":")
            .trim()
    }

    private fun normalizedWorkKey(title: String, author: String): String {
        val cleanTitle = title.lowercase(Locale.ROOT)
            .substringBefore(':')
            .substringBefore('(')
            .substringBefore(" - ")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\b(the|a|an|edition|volume|vol|part)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val authorTokens = author.lowercase(Locale.ROOT)
            .substringBefore(',')
            .substringBefore('&')
            .replace(Regex("[^a-z0-9 ]"), " ")
            .trim()
            .split(' ')
            .filter { it.length > 2 }
        val surname = authorTokens.lastOrNull().orEmpty()
        return "$cleanTitle|$surname"
    }

    private fun executeGet(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            resp.body?.string()
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun readStringOrFirst(value: Any?): String = when (value) {
        is String -> value
        is JSONArray -> (0 until value.length()).firstNotNullOfOrNull { idx ->
            value.optString(idx).takeIf { it.isNotBlank() }
        }.orEmpty()
        else -> ""
    }

    private fun readFirstNonEmptyString(array: JSONArray?): String? {
        if (array == null) return null
        for (i in 0 until array.length()) {
            val s = array.optString(i).trim()
            if (s.isNotBlank()) return s
        }
        return null
    }

    private fun readAuthor(value: Any?): String = when (value) {
        is String -> value.trim()
        is JSONArray -> buildList {
            for (i in 0 until minOf(2, value.length())) {
                val s = value.optString(i).trim()
                if (s.isNotBlank()) add(s)
            }
        }.joinToString(", ")
        else -> ""
    }

    private fun readStringList(value: Any?): List<String> = when (value) {
        is String -> listOf(value.trim()).filter { it.isNotBlank() }
        is JSONArray -> buildList {
            for (i in 0 until value.length()) {
                val s = value.optString(i).trim()
                if (s.isNotBlank()) add(s)
            }
        }
        else -> emptyList()
    }

    private fun parseYear(dateString: String): Int? {
        val match = Regex("\\b(1[4-9]\\d{2}|20[0-2]\\d)\\b").find(dateString)
        return match?.value?.toIntOrNull()
    }

    private fun cleanHtmlText(raw: String): String {
        return raw.replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun Long.formatCompact(): String = when {
        this >= 1_000_000L -> String.format(Locale.US, "%.1fM", this / 1_000_000f)
        this >= 1_000L -> String.format(Locale.US, "%.1fK", this / 1_000f)
        else -> toString()
    }

    companion object {
        private const val USER_AGENT = "FolioReader/1.0 (Android; Legal Open Library Client)"
    }
}
