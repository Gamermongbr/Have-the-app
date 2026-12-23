package com.example

import android.content.Context
import com.example.audio.AmbientAudioEngine
import com.example.audio.FolioAudioCoordinator
import com.example.data.PdfRepository
import com.example.data.browse.BookCoverLoader
import com.example.data.browse.BookDownloadManager
import com.example.data.browse.OnlineBookRepository
import com.example.data.dictionary.EnglishDictionaryRepository
import com.example.data.local.FolioDatabase
import com.example.data.local.PreferencesRepository
import com.example.data.pdf.PdfEngine
import com.example.tts.OfflineTtsEngine
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

class FolioContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database = FolioDatabase.getInstance(appContext)
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    val preferencesRepository = PreferencesRepository(appContext)
    val pdfEngine = PdfEngine(appContext)
    val ttsEngine = OfflineTtsEngine(appContext)
    val ambientEngine = AmbientAudioEngine(appContext)
    val audioCoordinator = FolioAudioCoordinator(
        context = appContext,
        ttsEngine = ttsEngine,
        ambientEngine = ambientEngine,
        preferencesRepository = preferencesRepository
    )
    val dictionaryRepository = EnglishDictionaryRepository(appContext, httpClient)
    val pdfRepository = PdfRepository(
        context = appContext,
        database = database,
        pdfEngine = pdfEngine,
        preferencesRepository = preferencesRepository,
        ttsEngine = ttsEngine,
        ambientEngine = ambientEngine,
        audioCoordinator = audioCoordinator,
        dictionaryRepository = dictionaryRepository
    )
    val onlineBookRepository = OnlineBookRepository(httpClient)
    val bookCoverLoader = BookCoverLoader(appContext, httpClient)
    val bookDownloadManager = BookDownloadManager(
        context = appContext,
        httpClient = httpClient,
        pdfRepository = pdfRepository
    )

    companion object {
        @Volatile
        private var instance: FolioContainer? = null

        fun getInstance(context: Context): FolioContainer {
            return instance ?: synchronized(this) {
                instance ?: FolioContainer(context).also { instance = it }
            }
        }
    }
}
