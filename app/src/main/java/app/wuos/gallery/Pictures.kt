package app.wuos.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

/**
 * Pictures for the gallery: small ones for the grid (kept in memory, an eighth of
 * what the app may use), and the big one shown alone, sized to the screen.
 */
object Pictures {
    private val cache = object : LruCache<Long, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: Long, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(4)

    private fun key(item: Item) = if (item.video) -item.id else item.id

    fun cached(item: Item): ImageBitmap? = cache.get(key(item))

    suspend fun thumb(context: Context, item: Item, px: Int): ImageBitmap? = cached(item) ?: withContext(io) {
        val bmp: Bitmap? = runCatching {
            if (Build.VERSION.SDK_INT >= 29) context.contentResolver.loadThumbnail(item.uri, Size(px, px), null)
            else @Suppress("DEPRECATION") if (item.video) MediaStore.Video.Thumbnails.getThumbnail(context.contentResolver, item.id, MediaStore.Video.Thumbnails.MINI_KIND, null)
            else MediaStore.Images.Thumbnails.getThumbnail(context.contentResolver, item.id, MediaStore.Images.Thumbnails.MINI_KIND, null)
        }.getOrNull()
        bmp?.asImageBitmap()?.also { cache.put(key(item), it) }
    }

    /** The photo at the size of [maxPx] (its longest side), turned the right way. */
    suspend fun full(context: Context, item: Item, maxPx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        if (item.video) return@withContext thumb(context, item, 1024)
        runCatching {
            if (Build.VERSION.SDK_INT >= 28) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, item.uri)) { d, info, _ ->
                    val w = info.size.width; val h = info.size.height
                    val scale = maxPx.toFloat() / maxOf(w, h)
                    if (scale < 1f) d.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
                context.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            }
        }.getOrNull()?.asImageBitmap()
    }
}

@Composable
fun rememberThumb(item: Item, px: Int = 320): ImageBitmap? {
    val context = LocalContext.current
    val image by produceState(Pictures.cached(item), item.id, item.video) { if (value == null) value = Pictures.thumb(context, item, px) }
    return image
}
