// OfflineCovers.kt

package com.mochyy.mochymusic.playback

import android.content.Context
import coil3.SingletonImageLoader
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import com.mochyy.mochymusic.ui.utils.resize
import com.mochyy.mochymusic.utils.AppProxy
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

// covers of downloaded songs, kept apart from the image cache so neither "clear cache" nor the cache size limit removes them
object OfflineCovers {
    private fun folder(context: Context) = File(context.noBackupFilesDir, "offline_covers").apply { mkdirs() }

    // every size of one picture shares a key
    fun key(url: String): String = when {
        url.contains("googleusercontent.com") || url.contains("ggpht.com") -> url.substringBefore("=")
        url.contains("i.ytimg.com") -> url.substringBeforeLast('/')
        else -> url
    }

    private fun file(context: Context, url: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key(url).toByteArray())
        return File(folder(context), hash.joinToString("") { "%02x".format(it) })
    }

    /** blocking: call off the main thread */
    fun save(context: Context, url: String) {
        if (!url.startsWith("http")) return
        val target = file(context, url)
        if (target.length() > 0) return
        val temp = File(target.path + ".tmp")
        val large = url.resize(1200, 1200)
        runCatching {
            // a cover already in the image cache is copied, so this works offline too
            val cache = SingletonImageLoader.get(context).diskCache
            val cached = listOf(large, url).firstNotNullOfOrNull { cache?.openSnapshot(it) }
            if (cached != null) {
                cached.use { it.data.toFile().copyTo(temp, overwrite = true) }
            } else {
                // not every video has the largest picture, so the original address is the second try
                for (address in listOf(large, url).distinct()) {
                    val saved = AppProxy.sharedClient.newCall(Request.Builder().url(address).build()).execute().use { response ->
                        if (response.isSuccessful) temp.outputStream().use { response.body!!.byteStream().copyTo(it) }
                        response.isSuccessful
                    }
                    if (saved) break
                }
            }
            if (temp.length() > 0) temp.renameTo(target)
        }
        temp.delete()
    }

    fun delete(context: Context, url: String) {
        file(context, url).delete()
    }

    // any request for a saved cover reads the file instead of the network
    fun interceptor(context: Context) = object : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val url = chain.request.data.toString()
            if (!url.startsWith("http")) return chain.proceed()
            val saved = file(context.applicationContext, url)
            if (saved.length() == 0L) return chain.proceed()
            return chain.withRequest(chain.request.newBuilder().data(saved).build()).proceed()
        }
    }
}
