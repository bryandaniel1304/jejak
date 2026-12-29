package app.jejak.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Real OpenStreetMap raster tiles for the Android Auto map surface.
 * Tiles are fetched from tile.openstreetmap.org (same data as the phone map)
 * and cached in memory + an HTTP disk cache inside the app's private storage.
 */
class CarTileCache(context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .cache(Cache(File(context.cacheDir, "car_tiles"), 25L * 1024 * 1024))
        .build()
    private val memory = object : LruCache<Long, Bitmap>(96) {
        override fun sizeOf(key: Long, value: Bitmap): Int = 1
    }
    private val pending: MutableSet<Long> = Collections.synchronizedSet(HashSet())
    private val executor = Executors.newFixedThreadPool(3)
    private val userAgent = "Jejak-Android/0.1 (personal travel journal; Android Auto map)"

    private fun key(z: Int, x: Int, y: Int): Long =
        (z.toLong() shl 40) or (x.toLong() shl 20) or y.toLong()

    /** Returns the tile if cached; otherwise queues a real network fetch for it. */
    fun get(z: Int, x: Int, y: Int): Bitmap? {
        val k = key(z, x, y)
        memory.get(k)?.let { return it }
        if (!pending.add(k)) return null
        executor.execute {
            try {
                val request = Request.Builder()
                    .url("https://tile.openstreetmap.org/$z/$x/$y.png")
                    .header("User-Agent", userAgent)
                    .build()
                client.newCall(request).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val bytes = resp.body?.bytes() ?: return@use
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null) memory.put(k, bmp)
                    }
                }
            } catch (_: Throwable) {
                // Keep the placeholder tile; the next render pass retries.
            } finally {
                pending.remove(k)
            }
        }
        return null
    }
}
