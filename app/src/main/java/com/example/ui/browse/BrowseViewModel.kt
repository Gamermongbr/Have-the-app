package com.example.ui.browse

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.BackgroundAudioSummary
import com.example.data.PdfRepository
import com.example.data.browse.BookCoverLoader
import com.example.data.browse.BookDownloadManager
import com.example.data.browse.BookDownloadState
import com.example.data.browse.BookProvider
import com.example.data.browse.BrowseCategory
import com.example.data.browse.CuratedBookShowcase
import com.example.data.browse.OnlineBookItem
import com.example.data.browse.OnlineBookRepository
import com.example.data.model.AmbientSoundSpec
import com.example.data.model.AmbientUiState
import com.example.data.model.AppThemeMode
import com.example.data.model.ReaderPreferences
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BrowseUiState(
    val selectedCategory: BrowseCategory = BrowseCategory.ALL_TIME_POPULAR,
    val selectedProvider: BookProvider? = null,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val books: List<OnlineBookItem> = CuratedBookShowcase.forCategory(BrowseCategory.ALL_TIME_POPULAR),
    val featuredBooks: List<OnlineBookItem> = CuratedBookShowcase.featuredTitles,
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
    val coverBitmaps: Map<String, Bitmap> = emptyMap(),
    val downloadStates: Map<String, BookDownloadState> = emptyMap(),
    val selectedBookDetail: OnlineBookItem? = null,
    val preferences: ReaderPreferences = ReaderPreferences(),
    val ambientState: AmbientUiState = AmbientUiState(),
    val audioSummary: BackgroundAudioSummary = BackgroundAudioSummary(),
    val isAmbientSheetOpen: Boolean = false
)

class BrowseViewModel(
    private val onlineBookRepository: OnlineBookRepository,
    private val coverLoader: BookCoverLoader,
    private val downloadManager: BookDownloadManager,
    private val pdfRepository: PdfRepository
) : ViewModel() {

    private val _selectedCategory = MutableStateFlow(BrowseCategory.ALL_TIME_POPULAR)
    private val _selectedProvider = MutableStateFlow<BookProvider?>(null)
    private val _searchQuery = MutableStateFlow("")
    private val _isSearchActive = MutableStateFlow(false)
    private val _books = MutableStateFlow(CuratedBookShowcase.forCategory(BrowseCategory.ALL_TIME_POPULAR))
    private val _isLoading = MutableStateFlow(false)
    private val _statusMessage = MutableStateFlow<String?>(null)
    private val _coverBitmaps = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    private val _selectedBookDetail = MutableStateFlow<OnlineBookItem?>(null)
    private val _isAmbientSheetOpen = MutableStateFlow(false)

    private var fetchJob: Job? = null
    private var searchDebounceJob: Job? = null

    val uiState: StateFlow<BrowseUiState> = combine(
        _selectedCategory,
        _selectedProvider,
        _searchQuery,
        _isSearchActive,
        _books
    ) { category, provider, query, searchActive, books ->
        BrowseUiState(
            selectedCategory = category,
            selectedProvider = provider,
            searchQuery = query,
            isSearchActive = searchActive,
            books = books,
            featuredBooks = CuratedBookShowcase.featuredTitles
        )
    }.combine(_isLoading) { state, loading ->
        state.copy(isLoading = loading)
    }.combine(_statusMessage) { state, msg ->
        state.copy(statusMessage = msg)
    }.combine(_coverBitmaps) { state, covers ->
        state.copy(coverBitmaps = covers)
    }.combine(downloadManager.downloadStates) { state, downloads ->
        state.copy(downloadStates = downloads)
    }.combine(_selectedBookDetail) { state, detail ->
        state.copy(selectedBookDetail = detail)
    }.combine(pdfRepository.preferencesRepository.preferencesFlow) { state, prefs ->
        state.copy(preferences = prefs)
    }.combine(pdfRepository.ambientEngine.state) { state, ambient ->
        state.copy(ambientState = ambient)
    }.combine(pdfRepository.audioCoordinator.summary) { state, summary ->
        state.copy(audioSummary = summary)
    }.combine(_isAmbientSheetOpen) { state, ambientOpen ->
        state.copy(isAmbientSheetOpen = ambientOpen)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = BrowseUiState()
    )

    init {
        downloadManager.registerCatalogForSync(CuratedBookShowcase.featuredTitles)
        preloadCovers(CuratedBookShowcase.featuredTitles)
        loadCatalog(forceRefresh = false)
    }

    fun selectCategory(category: BrowseCategory) {
        if (_selectedCategory.value == category && _searchQuery.value.isBlank()) return
        _selectedCategory.value = category
        loadCatalog(forceRefresh = false)
    }

    fun selectProvider(provider: BookProvider?) {
        if (_selectedProvider.value == provider) return
        _selectedProvider.value = provider
        loadCatalog(forceRefresh = false)
    }

    fun setSearchActive(active: Boolean) {
        _isSearchActive.value = active
        if (!active && _searchQuery.value.isNotEmpty()) {
            _searchQuery.value = ""
            loadCatalog(forceRefresh = false)
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        searchDebounceJob?.cancel()
        searchDebounceJob = viewModelScope.launch {
            delay(420L)
            loadCatalog(forceRefresh = false)
        }
    }

    fun submitSearch() {
        searchDebounceJob?.cancel()
        loadCatalog(forceRefresh = false)
    }

    fun refreshCatalog() {
        loadCatalog(forceRefresh = true)
    }

    private fun loadCatalog(forceRefresh: Boolean) {
        val category = _selectedCategory.value
        val provider = _selectedProvider.value
        val query = _searchQuery.value

        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            _isLoading.value = true
            val result = onlineBookRepository.loadCatalog(
                category = category,
                query = query,
                providerFilter = provider,
                forceRefresh = forceRefresh
            )
            _books.value = result.items
            _isLoading.value = false
            downloadManager.registerCatalogForSync(result.items)
            preloadCovers(result.items.take(24))

            if (result.items.isEmpty() && result.providerErrors.isNotEmpty()) {
                _statusMessage.value = "Could not reach online sources right now. Check connection and try again."
            }
        }
    }

    fun requestCover(book: OnlineBookItem) {
        val url = book.coverUrl ?: return
        if (_coverBitmaps.value.containsKey(book.id)) return
        viewModelScope.launch {
            val bmp = coverLoader.loadCover(url)
            if (bmp != null) {
                _coverBitmaps.update { it + (book.id to bmp) }
            }
        }
    }

    private fun preloadCovers(items: List<OnlineBookItem>) {
        items.forEach { requestCover(it) }
    }

    fun downloadBook(book: OnlineBookItem) {
        downloadManager.startDownload(book)
    }

    fun cancelDownload(bookId: String) {
        downloadManager.cancelDownload(bookId)
    }

    fun openBookDetail(book: OnlineBookItem?) {
        _selectedBookDetail.value = book
    }

    fun exportCopyToPickedUri(book: OnlineBookItem, targetUri: Uri) {
        val dl = downloadManager.downloadStates.value[book.id] as? BookDownloadState.Downloaded ?: return
        viewModelScope.launch {
            val ok = downloadManager.exportCopyToUri(dl.localFilePath, targetUri)
            _statusMessage.value = if (ok) {
                "Saved copy of \"${book.title}\" to selected folder."
            } else {
                "Could not save PDF copy to selected location."
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun nextThemeMode(): AppThemeMode {
        return when (uiState.value.preferences.appThemeMode) {
            AppThemeMode.LIGHT -> AppThemeMode.DARK
            AppThemeMode.DARK -> AppThemeMode.OLED_BLACK
            AppThemeMode.OLED_BLACK -> AppThemeMode.LIGHT
        }
    }

    fun openAmbientSheet(open: Boolean) {
        if (open) {
            pdfRepository.ambientEngine.refreshCachedIds()
        }
        _isAmbientSheetOpen.value = open
    }

    fun toggleAmbientTrack(spec: AmbientSoundSpec) {
        viewModelScope.launch {
            pdfRepository.preferencesRepository.setSelectedAmbientTrackId(spec.id)
        }
        pdfRepository.ambientEngine.toggleTrack(spec)
    }

    fun stopAmbient() {
        pdfRepository.audioCoordinator.stopAmbientOnly()
    }

    fun setAmbientVolume(volume: Float) {
        pdfRepository.ambientEngine.setVolume(volume)
        viewModelScope.launch {
            pdfRepository.preferencesRepository.setAmbientVolume(volume)
        }
    }

    fun deleteCachedAmbient(trackId: String) {
        pdfRepository.ambientEngine.deleteCachedTrack(trackId)
    }

    fun clearAmbientError() {
        pdfRepository.ambientEngine.clearError()
    }

    fun toggleBackgroundPlayback() {
        pdfRepository.audioCoordinator.togglePrimaryPlayback()
    }

    fun stopAllBackgroundAudio() {
        pdfRepository.audioCoordinator.stopAll()
    }

    class Factory(
        private val onlineBookRepository: OnlineBookRepository,
        private val coverLoader: BookCoverLoader,
        private val downloadManager: BookDownloadManager,
        private val pdfRepository: PdfRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BrowseViewModel(
                onlineBookRepository = onlineBookRepository,
                coverLoader = coverLoader,
                downloadManager = downloadManager,
                pdfRepository = pdfRepository
            ) as T
        }
    }
}
