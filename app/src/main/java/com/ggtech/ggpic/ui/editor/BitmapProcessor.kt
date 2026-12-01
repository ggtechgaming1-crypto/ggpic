package com.ggtech.ggpic.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.ui.graphics.toArgb
import androidx.exifinterface.media.ExifInterface
import kotlin.math.roundToInt

/**
 * Stateless bitmap pipeline shared by the preview renderer and the exporter.
 *
 * Order of operations: decode (+sample) -> EXIF rotate -> user rotate ->
 * crop -> color matrix (adjustments + filter) -> text overlays.
 */
object BitmapProcessor {

    private val SEPIA_MATRIX = ColorMatrix(
        floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    )

    /** Decodes a bitmap from [uri], downsampled so neither side exceeds [maxDimension]. */
    fun decodeBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? = runCatching {
        val resolver = context.contentResolver

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDimension ||
            bounds.outHeight / sampleSize > maxDimension
        ) {
            sampleSize *= 2
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)
            ?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: return@runCatching null

        val orientation = resolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        applyExifOrientation(decoded, orientation)
    }.getOrNull()

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    /** Size of the image after [degrees] rotation (multiples of 90). */
    fun rotatedSize(width: Int, height: Int, degrees: Int): Pair<Int, Int> {
        val normalized = normalize(degrees)
        return if (normalized == 90 || normalized == 270) height to width else width to height
    }

    fun rotate(bitmap: Bitmap, degrees: Int): Bitmap {
        val normalized = normalize(degrees)
        if (normalized == 0) return bitmap
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    /** Crops using a normalized (0..1) rect relative to [bitmap]. */
    fun crop(bitmap: Bitmap, rect: RectF): Bitmap {
        val left = (rect.left.coerceIn(0f, 1f) * bitmap.width).roundToInt()
        val top = (rect.top.coerceIn(0f, 1f) * bitmap.height).roundToInt()
        val right = (rect.right.coerceIn(0f, 1f) * bitmap.width).roundToInt()
        val bottom = (rect.bottom.coerceIn(0f, 1f) * bitmap.height).roundToInt()

        val width = (right - left).coerceAtMost(bitmap.width - left)
        val height = (bottom - top).coerceAtMost(bitmap.height - top)
        if (width <= 0 || height <= 0) return bitmap

        return runCatching {
            Bitmap.createBitmap(bitmap, left, top, width, height)
        }.getOrDefault(bitmap)
    }

    /** Combined matrix for the three sliders plus the selected filter preset. */
    fun buildColorMatrix(adjustments: Adjustments, filter: FilterPreset): ColorMatrix {
        val saturation = (filter.saturation + adjustments.saturation / 100f * 1.5f)
            .coerceIn(0f, 3f)
        val contrast = (filter.contrast * (1f + adjustments.contrast / 100f))
            .coerceIn(0.1f, 3f)
        val brightness = filter.brightness + adjustments.brightness / 100f * 0.5f
        val offset = 128f * (1f - contrast) + brightness * 255f

        val result = ColorMatrix()
        result.setSaturation(saturation)

        result.postConcat(
            ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, offset,
                    0f, contrast, 0f, 0f, offset,
                    0f, 0f, contrast, 0f, offset,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )

        if (filter.redScale != 1f || filter.blueScale != 1f) {
            result.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        filter.redScale, 0f, 0f, 0f, 0f,
                        0f, 1f, 0f, 0f, 0f,
                        0f, 0f, filter.blueScale, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }

        if (filter.sepia) result.postConcat(SEPIA_MATRIX)
        return result
    }

    fun applyColorMatrix(bitmap: Bitmap, matrix: ColorMatrix): Bitmap {
        val output = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        return output
    }

    /** Bakes the text stickers into the bitmap using the same metrics as the preview. */
    fun drawOverlays(bitmap: Bitmap, overlays: List<TextOverlayItem>): Bitmap {
        if (overlays.isEmpty()) return bitmap
        val output = runCatching {
            bitmap.copy(Bitmap.Config.ARGB_8888, true)
        }.getOrNull() ?: return bitmap

        val canvas = Canvas(output)
        val padding = output.width * 0.01f
        overlays.forEach { item ->
            if (item.text.isBlank()) return@forEach
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = item.color.toArgb()
                textSize = item.sizeFraction * output.width
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(padding, padding * 0.35f, padding * 0.35f, 0x66000000)
            }
            canvas.drawText(
                item.text,
                item.xFraction * output.width,
                item.yFraction * output.height,
                paint
            )
        }
        return output
    }

    private fun normalize(degrees: Int): Int = ((degrees % 360) + 360) % 360
}