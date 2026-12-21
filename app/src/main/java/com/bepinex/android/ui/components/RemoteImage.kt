package com.bepinex.android.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

private const val MAX_BYTES = 8 * 1024 * 1024
private val images = object : LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}
private val downloads = Semaphore(3)
private val locks = Array(64) { Mutex() }

@Composable
internal fun rememberRemoteImage(url: String?, maxEdge: Int): ImageBitmap? {
    if (url.isNullOrBlank()) return null
    val key = "$maxEdge:$url"
    var bitmap by remember(key) { mutableStateOf(images.get(key)) }
    if (bitmap == null) {
        LaunchedEffect(key) {
            bitmap = withContext(Dispatchers.IO) {
                locks[key.hashCode() and (locks.size - 1)].withLock {
                    images.get(key) ?: downloads.withPermit {
                        downloadImage(url, maxEdge)?.also { images.put(key, it) }
                    }
                }
            }
        }
    }
    return bitmap
}

internal fun imageSampleSize(width: Int, height: Int, maxEdge: Int): Int {
    var sample = 1
    val edge = maxOf(width, height)
    while (edge / sample / 2 >= maxEdge || (width.toLong() / sample) * (height / sample) > 3_000_000L) {
        sample *= 2
    }
    return sample
}

private fun downloadImage(url: String, maxEdge: Int): ImageBitmap? {
    var conn: HttpURLConnection? = null
    return try {
        conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "PVZRH-Launcher/1.0")
        }
        if (conn.responseCode !in 200..299 || conn.contentLength > MAX_BYTES) return null
        val bytes = conn.inputStream.use { stream ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            val output = ByteArrayOutputStream()
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                if (output.size() + count > MAX_BYTES) return null
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = imageSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
    } catch (_: Exception) {
        null
    } finally {
        conn?.disconnect()
    }
}
