package com.example.data.browse

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class BookCoverLoader(
    context: Context,
    private val httpClient: OkHttpClient
) {
    private val cacheDir = File(context.cacheDir, "book_covers").apply { mkdirs() }
    private val inFlightMutex = Mutex()

    private val memoryCache = object : LruCache<String, Bitmap>(14 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }

    suspend fun loadCover(url: String?, targetWidthPx: Int = 320): Bitmap? = withContext(Dispatchers.IO) {
        val normalizedUrl = url?.trim()?.takeIf { it.startsWith("http") } ?: return@withContext null
        memoryCache.get(normalizedUrl)?.takeIf { !it.isRecycled }?.let { return@withContext it }

        val cacheFile = File(cacheDir, "${sha256(normalizedUrl)}.img")
        if (cacheFile.exists() && cacheFile.length() > 512L) {
            decodeBoundedBitmap(cacheFile.readBytes(), targetWidthPx)?.let { bmp ->
                memoryCache.put(normalizedUrl, bmp)
                return@withContext bmp
            }
        }

        inFlightMutex.withLock {
            memoryCache.get(normalizedUrl)?.takeIf { !it.isRecycled }?.let { return@withLock it }
            runCatching {
                val req = Request.Builder()
                    .url(normalizedUrl)
                    .header("User-Agent", USER_AGENT)
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val bodyBytes = resp.body?.bytes() ?: return@runCatching null
                    if (bodyBytes.size < 512) return@runCatching null
                    val decoded = decodeBoundedBitmap(bodyBytes, targetWidthPx) ?: return@runCatching null
                    // Ignore tiny 1x1 OpenLibrary blank tracking GIF/PNG placeholders
                    if (decoded.width < 24 || decoded.height < 24) return@runCatching null
                    runCatching { cacheFile.writeBytes(bodyBytes) }
                    memoryCache.put(normalizedUrl, decoded)
                    decoded
                }
            }.getOrNull()
        }
    }

    private fun decodeBoundedBitmap(bytes: ByteArray, targetWidthPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while ((bounds.outWidth / sampleSize) > targetWidthPx * 2) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    companion object {
        private const val USER_AGENT = "FolioReader/1.0 (Android; Legal Open Library Client)"
    }
}
