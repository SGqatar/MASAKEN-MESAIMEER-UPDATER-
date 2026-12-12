package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.example.ui.theme.OpsSlate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

object LocalDrawableBitmapCache {
    private val cache = ConcurrentHashMap<Int, ImageBitmap>()

    fun getOrNull(@DrawableRes resId: Int): ImageBitmap? = cache[resId]

    suspend fun preload(@DrawableRes resId: Int, appContext: Context) {
        load(resId, appContext)
    }

    suspend fun load(@DrawableRes resId: Int, appContext: Context): ImageBitmap? {
        cache[resId]?.let { return it }
        return withContext(Dispatchers.IO) {
            cache[resId]?.let { return@withContext it }
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeResource(appContext.resources, resId, bounds)
                var sampleSize = 2
                val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
                if (maxSide > 512) {
                    var half = maxSide / 2
                    while ((half / sampleSize) >= 512) {
                        sampleSize *= 2
                    }
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize.coerceAtLeast(2)
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                BitmapFactory.decodeResource(appContext.resources, resId, opts)?.asImageBitmap()
            }.getOrNull()?.also { decoded ->
                cache.putIfAbsent(resId, decoded)
            }
        }
    }
}

/**
 * Decodes local bundled hero drawable artwork off the UI thread with downsampling (inSampleSize = 4)
 * and in-memory caching, avoiding Coil/OkHttp cold-start initialization on Frame 1.
 */
@Composable
fun CachedDrawableBannerImage(
    @DrawableRes resId: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val appContext = LocalContext.current.applicationContext
    val bitmap by produceState<ImageBitmap?>(
        initialValue = LocalDrawableBitmapCache.getOrNull(resId),
        key1 = resId
    ) {
        if (value == null) {
            value = LocalDrawableBitmapCache.load(resId, appContext)
        }
    }

    val currentBitmap = bitmap
    if (currentBitmap != null) {
        Image(
            bitmap = currentBitmap,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(modifier = modifier.background(OpsSlate))
    }
}
