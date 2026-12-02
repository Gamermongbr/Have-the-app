package com.example.ui.library

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.BackgroundAudioSummary
import com.example.data.PdfRepository
import com.example.data.model.AmbientSoundSpec
import com.example.data.model.AmbientUiState
import com.example.data.model.AppThemeMode
import com.example.data.model.DevicePdfFile
import com.example.data.model.PdfDocumentEntity
import com.example.data.model.ReaderPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryUiState(
    val documents: List<PdfDocumentEntity> = emptyList(),
    val devicePdfs: List<DevicePdfFile> = emptyList(),
    val isScanningDevice: Boolean = false,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val isImporting: Boolean = false,
    val errorMessage: String? = null,
    val preferences: ReaderPreferences = ReaderPreferences(),
    val thumbnails: Map<String, Bitmap> = emptyMap(),
    val ambientState: AmbientUiState = AmbientUiState(),
    val audioSummary: BackgroundAudioSummary = BackgroundAudioSummary(),
    val isAmbientSheetOpen: Boolean = false
) {
    val filteredDocuments: List<PdfDocumentEntity>
        get() = if (searchQuery.isBlank()) {
            documents
        } else {
            documents.filter { it.title.contains(searchQuery.trim(), ignoreCase = true) }
        }

    val filteredDevicePdfs: List<DevicePdfFile>
        get() = if (searchQuery.isBlank()) {
            devicePdfs
        } else {
            devicePdfs.filter {
                it.title.contains(searchQuery.trim(), ignoreCase = true) ||
                    it.folderLabel.contains(searchQuery.trim(), ignoreCase = true)
            }
        }

    val continueReadingDoc: PdfDocumentEntity?
        get() = documents.firstOrNull { !it.isSample || it.lastPageIndex > 0 || it.lastLineIndex > 0 }
            ?: documents.firstOrNull()
}

class LibraryViewModel(
    private val repository: PdfRepository
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _isSearchActive = MutableStateFlow(false)
    private val _isImporting = MutableStateFlow(false)
    private val _isScanningDevice = MutableStateFlow(false)
    private val _devicePdfs = MutableStateFlow<List<DevicePdfFile>>(emptyList())
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _thumbnails = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    private val _isAmbientSheetOpen = MutableStateFlow(false)

    val uiState: StateFlow<LibraryUiState> = combine(
        repository.documentsFlow,
        repository.preferencesRepository.preferencesFlow,
        _searchQuery,
        _isSearchActive,
        _isImporting,
    ) { docs, prefs, query, searchActive, importing ->
        LibraryUiState(
            documents = docs,
            searchQuery = query,
            isSearchActive = searchActive,
            isImporting = importing,
            preferences = prefs
        )
    }.combine(_devicePdfs) { state, deviceFiles ->
        state.copy(devicePdfs = deviceFiles)
    }.combine(_isScanningDevice) { state, scanning ->
        state.copy(isScanningDevice = scanning)
    }.combine(_errorMessage) { state, error ->
        state.copy(errorMessage = error)
    }.combine(_thumbnails) { state, thumbs ->
        state.copy(thumbnails = thumbs)
    }.combine(repository.ambientEngine.state) { state, ambient ->
        state.copy(ambientState = ambient)
    }.combine(repository.audioCoordinator.summary) { state, summary ->
        state.copy(audioSummary = summary)
    }.combine(_isAmbientSheetOpen) { state, sheetOpen ->
        state.copy(isAmbientSheetOpen = sheetOpen)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = LibraryUiState()
    )

    init {
        viewModelScope.launch {
            repository.ensureStarterSamples()
        }
        viewModelScope.launch {
            repository.preferencesRepository.preferencesFlow
                .map { it.allowedTreeUris }
                .distinctUntilChanged()
                .collect { treeUris ->
                    scanDevicePdfs(treeUris)
                }
        }
        viewModelScope.launch {
            repository.documentsFlow.collect { docs ->
                docs.forEach { doc ->
                    if (!_thumbnails.value.containsKey(doc.id)) {
                        launch {
                            val bmp = repository.pdfEngine.renderPage(
                                documentId = doc.id,
                                uriString = doc.uriString,
                                pageIndex = 0,
                                targetWidthPx = 360
                            )
                            if (bmp != null) {
                                _thumbnails.update { it + (doc.id to bmp) }
                            }
                        }
                    }
                }
            }
        }
    }

    fun scanDevicePdfs(treeUris: Set<String> = uiState.value.preferences.allowedTreeUris) {
        viewModelScope.launch {
            _isScanningDevice.value = true
            val found = repository.scanDevicePdfs(treeUris)
            _devicePdfs.value = found
            _isScanningDevice.value = false
        }
    }

    fun onStorageFolderGranted(treeUri: Uri) {
        viewModelScope.launch {
            repository.addStorageTreeUri(treeUri.toString())
        }
    }

    fun setSearchActive(active: Boolean) {
        _isSearchActive.value = active
        if (!active) _searchQuery.value = ""
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun nextThemeMode(): AppThemeMode {
        return when (uiState.value.preferences.appThemeMode) {
            AppThemeMode.LIGHT -> AppThemeMode.DARK
            AppThemeMode.DARK -> AppThemeMode.OLED_BLACK
            AppThemeMode.OLED_BLACK -> AppThemeMode.LIGHT
        }
    }

    fun toggleDarkTheme() {
        viewModelScope.launch {
            repository.preferencesRepository.setAppThemeMode(nextThemeMode())
        }
    }

    fun importPdf(uri: Uri, onImported: (String) -> Unit) {
        viewModelScope.launch {
            _isImporting.value = true
            _errorMessage.value = null
            repository.importDocument(uri)
                .onSuccess { doc ->
                    _isImporting.value = false
                    onImported(doc.id)
                }
                .onFailure { err ->
                    _isImporting.value = false
                    _errorMessage.value = err.localizedMessage ?: "Could not open this PDF."
                }
        }
    }

    fun deleteDocument(id: String) {
        viewModelScope.launch {
            repository.deleteDocument(id)
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun openAmbientSheet(open: Boolean) {
        if (open) {
            repository.ambientEngine.refreshCachedIds()
        }
        _isAmbientSheetOpen.value = open
    }

    fun toggleAmbientTrack(spec: AmbientSoundSpec) {
        viewModelScope.launch {
            repository.preferencesRepository.setSelectedAmbientTrackId(spec.id)
        }
        repository.ambientEngine.toggleTrack(spec)
    }

    fun stopAmbient() {
        repository.audioCoordinator.stopAmbientOnly()
    }

    fun setAmbientVolume(volume: Float) {
        repository.ambientEngine.setVolume(volume)
        viewModelScope.launch {
            repository.preferencesRepository.setAmbientVolume(volume)
        }
    }

    fun deleteCachedAmbient(trackId: String) {
        repository.ambientEngine.deleteCachedTrack(trackId)
    }

    fun clearAmbientError() {
        repository.ambientEngine.clearError()
    }

    fun toggleBackgroundPlayback() {
        repository.audioCoordinator.togglePrimaryPlayback()
    }

    fun stopAllBackgroundAudio() {
        repository.audioCoordinator.stopAll()
    }

    class Factory(private val repository: PdfRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LibraryViewModel(repository) as T
        }
    }
}
