package de.danil.zenchat.td

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Pictures and titles of YouTube videos straight from YouTube (no key needed), for links Telegram gives no preview
 * for. Kept in the cache folder; a video that isn't there is asked for again only after a while.
 */
object YouTube {
    class Info(val title: String, val author: String)

    private const val RETRY_MS = 5 * 60_000L
    private val failed = ConcurrentHashMap<String, Long>()
    private val infos = ConcurrentHashMap<String, Info>()

    fun dir(context: Context) = File(context.cacheDir, "youtube")

    private fun file(context: Context, name: String) = File(dir(context).apply { mkdirs() }, name)

    /** Deletes pictures older than a month, or all of them. */
    fun clean(context: Context, everything: Boolean) {
        val old = System.currentTimeMillis() - 30L * 24 * 3600_000
        dir(context).listFiles()?.filter { everything || it.lastModified() < old }?.forEach { it.delete() }
    }

    /** Whether asking for this video has just failed (then its card doesn't take up space while trying). */
    fun failedLately(id: String) = failed["$id.jpg"]?.let { System.currentTimeMillis() - it < RETRY_MS } ?: false

    /** The user asks for the preview: try again, even if it has just failed. */
    fun retry(id: String) {
        failed -= "$id.jpg"
        failed -= "$id.json"
    }

    /** Path of the video's picture, or null. Old videos have no 720p one: then 480 × 360, the frame in the middle. */
    suspend fun thumbnail(context: Context, id: String): String? =
        load(context, "$id.jpg", "https://i.ytimg.com/vi/$id/hq720.jpg", "https://i.ytimg.com/vi/$id/hqdefault.jpg")?.path

    suspend fun info(context: Context, id: String): Info? {
        infos[id]?.let { return it }
        val watch = URLEncoder.encode("https://www.youtube.com/watch?v=$id", "UTF-8")
        val file = load(context, "$id.json", "https://www.youtube.com/oembed?format=json&url=$watch") ?: return null
        return withContext(Dispatchers.IO) {
            runCatching { JSONObject(file.readText()).run { Info(optString("title"), optString("author_name")) } }.getOrNull()
        }?.also { infos[id] = it }
    }

    /** The first of [urls] that is there, kept as [name]. */
    private suspend fun load(context: Context, name: String, vararg urls: String): File? = withContext(Dispatchers.IO) {
        val file = file(context, name)
        if (file.length() > 0) return@withContext file
        if (failed[name]?.let { System.currentTimeMillis() - it < RETRY_MS } == true) return@withContext null
        val bytes = try {
            urls.firstNotNullOfOrNull(::get)
        } catch (e: IOException) {
            null
        }
        if (bytes == null || bytes.isEmpty()) {
            failed[name] = System.currentTimeMillis()
            return@withContext null
        }
        failed -= name
        // Written aside first, so another bubble with the same video never reads half a file.
        val part = File.createTempFile("part", null, file.parentFile)
        part.writeBytes(bytes)
        if (part.renameTo(file)) file else null
    }

    private fun get(url: String): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        return try {
            if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null
        } finally {
            c.disconnect()
        }
    }
}
