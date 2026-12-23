package com.example.data.dictionary

import android.content.Context
import android.util.LruCache
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.net.URLEncoder
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

class EnglishDictionaryRepository(
    context: Context,
    private val httpClient: OkHttpClient
) {
    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.cacheDir, "dict_cache")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val assetMutex = Mutex()
    private val bucketCache = object : LruCache<Char, Map<String, String>>(6) {}
    private val entryCache = object : LruCache<String, DictionaryEntry>(180) {}

    @Volatile
    private var cachedPhrasesMap: Map<String, String>? = null

    private val _recentWords = MutableStateFlow<List<String>>(emptyList())
    val recentWords: StateFlow<List<String>> = _recentWords.asStateFlow()

    val sentenceAnalyzer = OfflineSentenceContextAnalyzer(
        lookupDownloadedPhrase = { phrase -> findBuiltInPhrase(phrase) }
    )

    companion object {
        private const val ASSET_DICT_DIR = "dict"
        private const val FREE_DICT_URL = "https://api.dictionaryapi.dev/api/v2/entries/en/"
        private const val DATAMUSE_SUG_URL = "https://api.datamuse.com/sug?max=6&s="
        private const val DATAMUSE_SP_URL = "https://api.datamuse.com/words?max=6&sp="
    }

    init {
        // Reclaim disk space from any earlier external dictionary download folder
        scope.launch {
            runCatching {
                val legacyPackDir = File(appContext.filesDir, "dictionary_pack")
                if (legacyPackDir.exists()) {
                    legacyPackDir.deleteRecursively()
                }
            }
        }
    }

    suspend fun lookup(rawQuery: String): DictionaryLookupResult = withContext(Dispatchers.IO) {
        val rawTrimmed = rawQuery.trim().lowercase(Locale.ROOT)
        if (rawTrimmed.contains(' ')) {
            findPhraseEntryDirect(rawTrimmed)?.let { phraseEntry ->
                recordHistory(phraseEntry.word)
                return@withContext DictionaryLookupResult.Found(rawTrimmed, phraseEntry)
            }
        }

        val cleaned = EnglishLemmatizer.cleanToken(rawQuery)
        if (cleaned.isBlank()) {
            return@withContext DictionaryLookupResult.NotFound(rawQuery.trim(), emptyList())
        }

        // 1. Core closed-class English grammar/function words
        EssentialEnglishWords.lookup(cleaned)?.let { core ->
            recordHistory(core.word)
            return@withContext DictionaryLookupResult.Found(cleaned, core)
        }

        val lemmas = EnglishLemmatizer.candidateLemmas(cleaned)

        // 2. Fast Memory + Disk Cache
        readCachedOrMem(cleaned)?.let { cached ->
            recordHistory(cached.word)
            return@withContext DictionaryLookupResult.Found(
                cleaned,
                cached.copy(matchedQuery = cleaned, isInflectedMatch = false)
            )
        }
        for (lemma in lemmas) {
            readCachedOrMem(lemma)?.let { cached ->
                recordHistory(cached.word)
                return@withContext DictionaryLookupResult.Found(
                    cleaned,
                    cached.copy(
                        matchedQuery = cleaned,
                        isInflectedMatch = !cached.word.equals(cleaned, ignoreCase = true)
                    )
                )
            }
        }

        // 3. Permanent Pre-Built Dictionary Assets (170,000+ English words)
        findInBuiltInAsset(cleaned)?.let { builtInEntry ->
            entryCache.put(cleaned, builtInEntry)
            recordHistory(builtInEntry.word)
            return@withContext DictionaryLookupResult.Found(cleaned, builtInEntry)
        }
        for (lemma in lemmas) {
            findInBuiltInAsset(lemma)?.let { builtInEntry ->
                val adjusted = builtInEntry.copy(
                    matchedQuery = cleaned,
                    isInflectedMatch = !builtInEntry.word.equals(cleaned, ignoreCase = true)
                )
                entryCache.put(lemma, builtInEntry)
                recordHistory(adjusted.word)
                return@withContext DictionaryLookupResult.Found(cleaned, adjusted)
            }
        }

        // 4. Optional silent online fallback for brand-new slang/neologisms when connected
        var hadNetworkError = false
        val candidates = (listOf(cleaned) + lemmas.take(4)).distinct()
        var bestEntry: DictionaryEntry? = null

        for ((index, candidate) in candidates.withIndex()) {
            when (val online = fetchFromFreeDictionaryApi(candidate)) {
                is OnlineFetchResult.Success -> {
                    val isInflected = index > 0 && !online.entry.word.equals(cleaned, ignoreCase = true)
                    val entry = online.entry.copy(
                        matchedQuery = cleaned,
                        isInflectedMatch = isInflected
                    )
                    saveToCache(online.entry)
                    bestEntry = entry
                    break
                }
                OnlineFetchResult.NetworkFailure -> {
                    hadNetworkError = true
                    break
                }
                OnlineFetchResult.NotFound -> continue
            }
        }

        if (bestEntry != null) {
            recordHistory(bestEntry.word)
            return@withContext DictionaryLookupResult.Found(cleaned, bestEntry)
        }

        val suggestions = fetchSuggestions(cleaned)
        if (hadNetworkError && suggestions.isEmpty()) {
            return@withContext DictionaryLookupResult.NetworkUnavailable(cleaned)
        }
        DictionaryLookupResult.NotFound(cleaned, suggestions)
    }

    private suspend fun findPhraseEntryDirect(phraseLower: String): DictionaryEntry? {
        EnglishPhraseLexicon.matchPhrase(phraseLower.split(Regex("\\s+")))?.let { spec ->
            return DictionaryEntry(
                word = spec.phrase,
                matchedQuery = spec.phrase,
                isInflectedMatch = false,
                meanings = listOf(
                    DictionaryMeaning(
                        partOfSpeech = spec.categoryLabel.lowercase(Locale.ROOT),
                        definition = spec.meaning,
                        example = spec.example
                    )
                )
            )
        }
        return findBuiltInPhrase(phraseLower)
    }

    suspend fun findBuiltInPhrase(phraseLower: String): DictionaryEntry? {
        val phrases = loadPhrasesMap()
        val rawJson = phrases[phraseLower.lowercase(Locale.ROOT).trim()] ?: return null
        return parseStoredEntryJson(rawJson, matchedQuery = phraseLower, isInflectedMatch = false)
    }

    suspend fun suggestPrefixes(rawPrefix: String, limit: Int = 8): List<String> = withContext(Dispatchers.IO) {
        val cleaned = EnglishLemmatizer.cleanToken(rawPrefix)
        if (cleaned.length < 2) return@withContext emptyList()

        val out = linkedSetOf<String>()
        EssentialEnglishWords.prefixMatches(cleaned, limit).forEach { out.add(it) }

        val first = cleaned.firstOrNull()?.lowercaseChar()
        if (first != null && first in 'a'..'z' && out.size < limit) {
            loadAssetBucket(first).keys
                .asSequence()
                .filter { it.startsWith(cleaned) && !it.contains(' ') }
                .take(limit - out.size)
                .forEach { out.add(it) }
        }

        if (out.size < limit) {
            fetchOnlineSuggestions("$DATAMUSE_SUG_URL${urlEncode(cleaned)}").forEach { out.add(it) }
        }
        out.take(limit)
    }

    private suspend fun findInBuiltInAsset(word: String): DictionaryEntry? {
        val first = word.firstOrNull()?.lowercaseChar() ?: return null
        if (first !in 'a'..'z') return null
        val key = word.lowercase(Locale.ROOT)
        val bucket = loadAssetBucket(first)
        val rawJson = bucket[key] ?: return null
        return parseStoredEntryJson(rawJson, matchedQuery = word, isInflectedMatch = false)
    }

    private suspend fun loadAssetBucket(letter: Char): Map<String, String> {
        bucketCache.get(letter)?.let { return it }
        return assetMutex.withLock {
            bucketCache.get(letter)?.let { return@withLock it }
            val loaded = readGzipTsvAsset("$ASSET_DICT_DIR/$letter.tsv.gz", initialCapacity = 8192)
            if (loaded.isNotEmpty()) {
                bucketCache.put(letter, loaded)
            }
            loaded
        }
    }

    private suspend fun loadPhrasesMap(): Map<String, String> {
        cachedPhrasesMap?.let { return it }
        return assetMutex.withLock {
            cachedPhrasesMap?.let { return@withLock it }
            val loaded = readGzipTsvAsset("$ASSET_DICT_DIR/phrases.tsv.gz", initialCapacity = 1600)
            cachedPhrasesMap = loaded
            loaded
        }
    }

    private fun readGzipTsvAsset(assetPath: String, initialCapacity: Int): Map<String, String> {
        return runCatching {
            val map = LinkedHashMap<String, String>(initialCapacity)
            appContext.assets.open(assetPath).use { rawStream ->
                GZIPInputStream(rawStream, 32 * 1024).use { gzStream ->
                    BufferedReader(InputStreamReader(gzStream, Charsets.UTF_8)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            val tab = line.indexOf('\t')
                            if (tab <= 0) continue
                            map[line.substring(0, tab)] = line.substring(tab + 1)
                        }
                    }
                }
            }
            map
        }.getOrElse { emptyMap() }
    }

    private sealed interface OnlineFetchResult {
        data class Success(val entry: DictionaryEntry) : OnlineFetchResult
        data object NotFound : OnlineFetchResult
        data object NetworkFailure : OnlineFetchResult
    }

    private fun fetchFromFreeDictionaryApi(word: String): OnlineFetchResult {
        val url = "$FREE_DICT_URL${urlEncode(word)}"
        val request = Request.Builder().url(url).header("Accept", "application/json").get().build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (response.code == 404) return OnlineFetchResult.NotFound
                if (!response.isSuccessful) return OnlineFetchResult.NetworkFailure
                val raw = response.body?.string().orEmpty()
                if (raw.isBlank()) return OnlineFetchResult.NotFound
                val parsed = parseFreeDictionaryJson(raw, word)
                if (parsed != null && parsed.meanings.isNotEmpty()) {
                    OnlineFetchResult.Success(parsed)
                } else {
                    OnlineFetchResult.NotFound
                }
            }
        } catch (_: IOException) {
            OnlineFetchResult.NetworkFailure
        } catch (_: Exception) {
            OnlineFetchResult.NotFound
        }
    }

    private fun parseFreeDictionaryJson(rawJson: String, queryWord: String): DictionaryEntry? {
        val rootArray = JSONArray(rawJson)
        if (rootArray.length() == 0) return null

        var headword = queryWord
        var phonetic: String? = null
        val collectedMeanings = mutableListOf<DictionaryMeaning>()
        val collectedRelated = linkedSetOf<String>()
        val seenDefs = HashSet<String>()

        for (itemIdx in 0 until rootArray.length()) {
            val obj = rootArray.optJSONObject(itemIdx) ?: continue
            if (itemIdx == 0) {
                headword = obj.optString("word").takeIf { it.isNotBlank() } ?: queryWord
                phonetic = obj.optString("phonetic").takeIf { it.isNotBlank() }
                if (phonetic.isNullOrBlank()) {
                    val phoneticsArr = obj.optJSONArray("phonetics")
                    if (phoneticsArr != null) {
                        for (p in 0 until phoneticsArr.length()) {
                            val txt = phoneticsArr.optJSONObject(p)?.optString("text").orEmpty()
                            if (txt.isNotBlank()) {
                                phonetic = txt
                                break
                            }
                        }
                    }
                }
            }

            val meaningsArr = obj.optJSONArray("meanings") ?: continue
            for (mIdx in 0 until meaningsArr.length()) {
                val mObj = meaningsArr.optJSONObject(mIdx) ?: continue
                val pos = mObj.optString("partOfSpeech").trim()
                val topSyns = readStringArray(mObj.optJSONArray("synonyms"))
                topSyns.forEach { collectedRelated.add(it) }

                val defsArr = mObj.optJSONArray("definitions") ?: continue
                for (dIdx in 0 until defsArr.length()) {
                    val dObj = defsArr.optJSONObject(dIdx) ?: continue
                    val def = dObj.optString("definition").trim()
                    if (def.isBlank()) continue
                    val dedupeKey = "${pos.lowercase(Locale.ROOT)}:${def.lowercase(Locale.ROOT)}"
                    if (!seenDefs.add(dedupeKey)) continue

                    val example = dObj.optString("example").trim().takeIf { it.isNotBlank() }
                    val defSyns = readStringArray(dObj.optJSONArray("synonyms"))
                    defSyns.forEach { collectedRelated.add(it) }

                    collectedMeanings.add(
                        DictionaryMeaning(
                            partOfSpeech = pos,
                            definition = def,
                            example = example,
                            synonyms = defSyns.ifEmpty { topSyns.take(4) }
                        )
                    )
                }
            }
        }

        if (collectedMeanings.isEmpty()) return null
        return DictionaryEntry(
            word = headword,
            phonetic = phonetic,
            matchedQuery = queryWord,
            isInflectedMatch = false,
            meanings = collectedMeanings,
            relatedWords = collectedRelated.take(12)
        )
    }

    private suspend fun fetchSuggestions(cleaned: String): List<String> {
        val local = mutableListOf<String>()
        val first = cleaned.firstOrNull()?.lowercaseChar()
        if (first != null && first in 'a'..'z') {
            val bucket = loadAssetBucket(first)
            val targetLen = cleaned.length
            val fuzzy = mutableListOf<Pair<Int, String>>()
            for (key in bucket.keys) {
                if (key.contains(' ')) continue
                if (key.startsWith(cleaned)) {
                    local.add(key)
                    if (local.size >= 5) break
                } else if (abs(key.length - targetLen) <= 2) {
                    val dist = boundedLevenshtein(cleaned, key, 2)
                    if (dist in 1..2) fuzzy.add(dist to key)
                }
            }
            if (local.size < 5) {
                fuzzy.sortedBy { it.first }.take(5 - local.size).forEach { local.add(it.second) }
            }
        }
        if (local.isNotEmpty()) return local.distinct().take(6)
        return fetchOnlineSuggestions("$DATAMUSE_SP_URL${urlEncode(cleaned + "*")}")
            .ifEmpty { fetchOnlineSuggestions("$DATAMUSE_SUG_URL${urlEncode(cleaned.take(3))}") }
    }

    private fun fetchOnlineSuggestions(url: String): List<String> {
        return runCatching {
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val arr = JSONArray(resp.body?.string().orEmpty())
                buildList {
                    for (i in 0 until min(arr.length(), 6)) {
                        val w = arr.optJSONObject(i)?.optString("word").orEmpty().trim()
                        if (w.isNotBlank()) add(w)
                    }
                }
            }
        }.getOrElse { emptyList() }
    }

    private fun readCachedOrMem(word: String): DictionaryEntry? {
        val key = word.lowercase(Locale.ROOT)
        entryCache.get(key)?.let { return it }
        val file = cacheFileFor(key)
        if (!file.exists()) return null
        return runCatching {
            val parsed = parseStoredEntryJson(
                file.readText(Charsets.UTF_8),
                matchedQuery = key,
                isInflectedMatch = false
            )
            if (parsed != null) entryCache.put(key, parsed)
            parsed
        }.getOrNull()
    }

    private fun saveToCache(entry: DictionaryEntry) {
        val key = entry.word.lowercase(Locale.ROOT)
        entryCache.put(key, entry)
        runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            cacheFileFor(key).writeText(serializeEntryJson(entry), Charsets.UTF_8)
        }
    }

    private fun cacheFileFor(key: String): File {
        val safe = key.replace(Regex("[^a-z0-9_-]"), "_")
        return File(cacheDir, "$safe.json")
    }

    private fun serializeEntryJson(entry: DictionaryEntry): String {
        val meaningsArr = JSONArray()
        entry.meanings.forEach { m ->
            meaningsArr.put(
                JSONObject().apply {
                    put("pos", m.partOfSpeech)
                    put("def", m.definition)
                    if (!m.example.isNullOrBlank()) put("ex", m.example)
                    if (m.synonyms.isNotEmpty()) put("syns", JSONArray(m.synonyms))
                }
            )
        }
        return JSONObject().apply {
            put("word", entry.word)
            if (!entry.phonetic.isNullOrBlank()) put("phonetic", entry.phonetic)
            put("meanings", meaningsArr)
            if (entry.relatedWords.isNotEmpty()) put("related", JSONArray(entry.relatedWords))
        }.toString()
    }

    private fun parseStoredEntryJson(
        rawJson: String,
        matchedQuery: String,
        isInflectedMatch: Boolean
    ): DictionaryEntry? {
        return runCatching {
            val root = JSONObject(rawJson)
            val word = root.optString("word").takeIf { it.isNotBlank() } ?: return null
            val phonetic = root.optString("phonetic").takeIf { it.isNotBlank() }
            val related = readStringArray(root.optJSONArray("related"))
            val meaningsArr = root.optJSONArray("meanings") ?: return null
            val meanings = buildList {
                for (i in 0 until meaningsArr.length()) {
                    val m = meaningsArr.optJSONObject(i) ?: continue
                    val def = m.optString("def").trim()
                    if (def.isBlank()) continue
                    add(
                        DictionaryMeaning(
                            partOfSpeech = m.optString("pos").trim(),
                            definition = def,
                            example = m.optString("ex").trim().takeIf { it.isNotBlank() },
                            synonyms = readStringArray(m.optJSONArray("syns"))
                        )
                    )
                }
            }
            if (meanings.isEmpty()) return null
            DictionaryEntry(
                word = word,
                phonetic = phonetic,
                matchedQuery = matchedQuery,
                isInflectedMatch = isInflectedMatch,
                meanings = meanings,
                relatedWords = related
            )
        }.getOrNull()
    }

    private fun readStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotBlank()) add(s)
            }
        }
    }

    private fun boundedLevenshtein(a: String, b: String, maxDist: Int): Int {
        val m = a.length
        val n = b.length
        if (abs(m - n) > maxDist) return maxDist + 1
        var prev = IntArray(n + 1) { it }
        var curr = IntArray(n + 1)
        for (i in 1..m) {
            curr[0] = i
            var rowMin = curr[0]
            for (j in 1..n) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
                if (curr[j] < rowMin) rowMin = curr[j]
            }
            if (rowMin > maxDist) return maxDist + 1
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[n]
    }

    private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun recordHistory(word: String) {
        val norm = word.trim()
        if (norm.isBlank()) return
        _recentWords.update { current ->
            val filtered = current.filterNot { it.equals(norm, ignoreCase = true) }
            (listOf(norm) + filtered).take(12)
        }
    }
}
