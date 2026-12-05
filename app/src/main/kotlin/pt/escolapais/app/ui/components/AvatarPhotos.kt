package pt.escolapais.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Descodifica fotografias (base64) de educandos fora da thread principal, reduzidas ao tamanho do avatar,
 * com cache em memória. Nada é escrito em disco nem registado em logs. Devolve `null` se for inválida.
 */
object AvatarPhotos {
    private val cache = object : LruCache<String, ImageBitmap>(32) {}

    private fun key(b64: String, px: Int) = "${b64.length}:${b64.hashCode()}:${b64.takeLast(16).hashCode()}@$px"

    fun cached(b64: String?, px: Int): ImageBitmap? = b64?.takeIf { it.isNotBlank() }?.let { cache.get(key(it, px)) }

    suspend fun load(b64: String?, px: Int): ImageBitmap? {
        if (b64.isNullOrBlank()) return null
        cache.get(key(b64, px))?.let { return it }
        val bmp = withContext(Dispatchers.Default) { decode(b64, px) } ?: return null
        cache.put(key(b64, px), bmp)
        return bmp
    }

    private fun decode(b64: String, px: Int): ImageBitmap? = try {
        val raw = Base64.decode(b64.substringAfter("base64,"), Base64.DEFAULT)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        var sample = 1
        val target = px.coerceAtLeast(1) * 2
        while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.RGB_565 }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)?.asImageBitmap()
    } catch (e: Exception) {
        null
    }
}
