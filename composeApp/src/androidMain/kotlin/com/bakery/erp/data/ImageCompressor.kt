package com.bakery.erp.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * Achica una foto antes de subirla a Storage.
 *
 * Las fotos se subían tal cual salían de la cámara: 206 fotos de productos sumaban 386 MB
 * (promedio 1.9 MB, la mayor 21 MB) para dibujarse en fichas de ~120 dp. Cada tablet las bajaba
 * enteras y, como no cabían en el caché de disco (256 MB), las volvía a bajar. A [maxSidePx] y
 * JPEG [quality] una foto de producto queda en ~60–120 KB sin diferencia visible en la ficha.
 *
 * Respeta la orientación EXIF (la cámara guarda "de lado" y anota el giro): al re-codificar se
 * perdería y la foto quedaría acostada. Si los bytes no son una imagen (un PDF) o ya son chicos,
 * devuelve lo original: achicar nunca puede impedir guardar.
 */
object ImageCompressor {
    /** Fotos que se ven en fichas o listas (productos, recetas, activos). */
    const val PHOTO_SIDE_PX = 1024
    /** Comprobantes que alguien tiene que poder leer (boletas, facturas). */
    const val DOCUMENT_SIDE_PX = 1800

    suspend fun compress(bytes: ByteArray, maxSidePx: Int = PHOTO_SIDE_PX, quality: Int = 80): ByteArray =
        withContext(Dispatchers.Default) { runCatching { compressBlocking(bytes, maxSidePx, quality) }.getOrNull() ?: bytes }

    private fun compressBlocking(bytes: ByteArray, maxSidePx: Int, quality: Int): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null // no es imagen
        val rotation = exifRotation(bytes)
        // Ya chica y derecha: no se toca (re-codificar solo la empeora).
        if (maxOf(w, h) <= maxSidePx && bytes.size <= 250 * 1024 && rotation == 0) return null

        // Decodificar ya submuestreado: una foto de 12 MP a tamaño completo son ~48 MB de memoria.
        var sample = 1
        while (maxOf(w, h) / (sample * 2) >= maxSidePx) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null

        val scale = minOf(1f, maxSidePx.toFloat() / maxOf(decoded.width, decoded.height))
        val matrix = Matrix().apply {
            if (scale < 1f) postScale(scale, scale)
            if (rotation != 0) postRotate(rotation.toFloat())
        }
        val output = if (scale < 1f || rotation != 0)
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        else decoded
        val out = ByteArrayOutputStream()
        // PNG sin fondo: JPEG no tiene transparencia y lo transparente sale NEGRO. WebP la
        // conserva y pesa igual de poco (Coil y los navegadores la leen por contenido).
        val format = when {
            !output.hasAlpha() -> Bitmap.CompressFormat.JPEG
            android.os.Build.VERSION.SDK_INT >= 30 -> Bitmap.CompressFormat.WEBP_LOSSY
            else -> @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        }
        output.compress(format, quality, out)
        if (output !== decoded) output.recycle()
        decoded.recycle()
        val result = out.toByteArray()
        // Si por algún motivo salió más pesada (ya venía muy comprimida), queda la original.
        return result.takeIf { it.size < bytes.size || rotation != 0 }
    }

    private fun exifRotation(bytes: ByteArray): Int = runCatching {
        when (ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
        )) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)
}
