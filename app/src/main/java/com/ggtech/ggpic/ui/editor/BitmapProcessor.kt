package com.ggtech.ggpic.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.ui.graphics.toArgb
import androidx.exifinterface.media.ExifInterface
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Stateless bitmap pipeline shared by the preview renderer and the exporter.
 *
 * Full order of operations:
 * decode (+sample) -> EXIF rotate -> user rotate -> crop ->
 * color matrix (basic adjustments + filter) ->
 * tone map (exposure / warmth / highlights / shadows) ->
 * sharpness (unsharp kernel) -> radial vignette ->
 * brush layer (normal / neon / eraser) -> stickers -> text overlays.
 *
 * Every stage is allocation-aware: pixel work is done row-by-row so a 4096 px
 * export never materialises a full IntArray of the image.
 *
 * No stage ever mutates the bitmap it was handed — the preview base can be
 * re-rendered from `EditorViewModel` safely after every slider move.
 */
object BitmapProcessor {

    // --------------------------------------------------------------- brush model

    /** How a freehand stroke is composited onto the brush layer. */
    enum class BrushMode {
        /** Plain opaque stroke. */
        NORMAL,

        /** Multi-pass stroke with a blurred additive glow around a bright core. */
        NEON,

        /** Clears previously drawn brush pixels (never the photo itself). */
        ERASER
    }

    /** Single freehand sample in normalized (0..1) image space. */
    data class BrushPoint(val x: Float, val y: Float)

    /**
     * A freehand path. [widthFraction] / [glow] are relative to the image width so
     * preview and full-resolution export look identical.
     */
    data class BrushStroke(
        val points: List<BrushPoint>,
        val color: Int = 0xFFFF3B30.toInt(),
        val widthFraction: Float = 0.02f,
        val mode: BrushMode = BrushMode.NORMAL,
        val glow: Float = 1f,
        val alpha: Float = 1f
    ) {
        /** Alpha is applied separately, so a fully transparent RGB color becomes opaque. */
        val strokeColor: Int get() = opaque(color)
    }

    /** Emoji / glyph sticker floated over the photo. */
    data class Sticker(
        val text: String,
        val xFraction: Float = 0.5f,
        val yFraction: Float = 0.5f,
        val sizeFraction: Float = 0.2f,
        val rotationDegrees: Float = 0f,
        val alpha: Float = 1f
    )

    /**
     * Non-linear, per-pixel grade applied after the color matrix.
     * All ranges are normalized; callers are expected to clamp before passing.
     */
    data class ToneMap(
        /** -1..1, mapped to ±2 EV. */
        val exposure: Float = 0f,
        /** -1 (cool) .. 1 (warm). */
        val warmth: Float = 0f,
        /** -1 (recover) .. 1 (brighten). */
        val highlights: Float = 0f,
        /** -1 (crush) .. 1 (lift). */
        val shadows: Float = 0f,
        /** 0..1 unsharp amount. */
        val sharpness: Float = 0f,
        /** 0..1 vignette strength. */
        val vignette: Float = 0f,
        /** 0..1 normalized radius that stays untouched. */
        val vignetteRadius: Float = 0.45f,
        /** 0..1 rolloff width from [vignetteRadius] to the frame edge. */
        val vignetteSoftness: Float = 0.65f,
        /** Color the corners fade toward. */
        val vignetteColor: Int = 0xFF000000.toInt()
    ) {
        val hasTone: Boolean
            get() = exposure != 0f || warmth != 0f || highlights != 0f || shadows != 0f
        val hasSharpness: Boolean get() = sharpness > 0.001f
        val hasVignette: Boolean get() = vignette > 0.001f
        val isEmpty: Boolean get() = !hasTone && !hasSharpness && !hasVignette
    }

    // ----------------------------------------------------------------- matrices

    private val SEPIA_MATRIX = ColorMatrix(
        floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    )

    // ------------------------------------------------------------------- decode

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

    // ----------------------------------------------------------------- geometry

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

    // -------------------------------------------------------------- color matrix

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

    // ------------------------------------------------------------------ tone map

    /** Exposure / warmth / highlights / shadows only. */
    fun applyTone(bitmap: Bitmap, tone: ToneMap): Bitmap =
        processPixels(bitmap, if (tone.hasTone) buildToneLuts(tone) else null, null)

    /** Radial vignette only. */
    fun applyVignette(bitmap: Bitmap, tone: ToneMap): Bitmap =
        processPixels(bitmap, null, if (tone.hasVignette) vignetteSpec(tone) else null)

    /** Single fused pass for tone + vignette (used when no sharpening is needed). */
    fun applyToneAndVignette(bitmap: Bitmap, tone: ToneMap): Bitmap {
        if (!tone.hasTone && !tone.hasVignette) return bitmap
        return processPixels(
            bitmap,
            if (tone.hasTone) buildToneLuts(tone) else null,
            if (tone.hasVignette) vignetteSpec(tone) else null
        )
    }

    /**
     * Unsharp mask with a 3x3 4-neighbour kernel. `out = center + k * (center - blur)`.
     * Row-streamed: only three IntArray rows live at a time.
     */
    fun applySharpness(bitmap: Bitmap, amount: Float): Bitmap {
        val strength = amount.coerceIn(0f, 1f)
        if (strength < 0.01f) return bitmap

        val width = bitmap.width
        val height = bitmap.height
        if (width < 3 || height < 3) return bitmap

        val k = strength * 1.4f
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        var rowAbove = IntArray(width)
        var rowCurrent = IntArray(width)
        var rowBelow = IntArray(width)
        val outRow = IntArray(width)

        bitmap.getPixels(rowCurrent, 0, width, 0, 0, width, 1)
        System.arraycopy(rowCurrent, 0, rowAbove, 0, width)

        for (y in 0 until height) {
            if (y + 1 < height) {
                bitmap.getPixels(rowBelow, 0, width, 0, y + 1, width, 1)
            } else {
                System.arraycopy(rowCurrent, 0, rowBelow, 0, width)
            }

            for (x in 0 until width) {
                val center = rowCurrent[x]
                val left = rowCurrent[if (x > 0) x - 1 else 0]
                val right = rowCurrent[if (x < width - 1) x + 1 else width - 1]
                val up = rowAbove[x]
                val down = rowBelow[x]

                val alpha = (center ushr 24) and 0xFF
                val r = sharpenChannel(
                    (center shr 16) and 0xFF, (left shr 16) and 0xFF,
                    (right shr 16) and 0xFF, (up shr 16) and 0xFF, (down shr 16) and 0xFF, k
                )
                val g = sharpenChannel(
                    (center shr 8) and 0xFF, (left shr 8) and 0xFF,
                    (right shr 8) and 0xFF, (up shr 8) and 0xFF, (down shr 8) and 0xFF, k
                )
                val b = sharpenChannel(
                    center and 0xFF, left and 0xFF, right and 0xFF, up and 0xFF, down and 0xFF, k
                )

                outRow[x] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
            }

            output.setPixels(outRow, 0, width, 0, y, width, 1)

            // Rotate the three row buffers so we never allocate inside the loop.
            val recycled = rowAbove
            rowAbove = rowCurrent
            rowCurrent = rowBelow
            rowBelow = recycled
        }
        return output
    }

    private fun sharpenChannel(
        center: Int,
        left: Int,
        right: Int,
        up: Int,
        down: Int,
        k: Float
    ): Int {
        val blur = (left + right + up + down) * 0.25f
        return (center + (center - blur) * k).roundToInt().coerceIn(0, 255)
    }

    private class ToneLuts(val r: IntArray, val g: IntArray, val b: IntArray)

    /** Builds three 256-entry channel LUTs (exposure, shadows/highlights, warmth). */
    private fun buildToneLuts(tone: ToneMap): ToneLuts {
        val exposureScale = 2f.pow(tone.exposure.coerceIn(-1f, 1f) * 2f)
        val warmth = tone.warmth.coerceIn(-1f, 1f)
        val highlights = tone.highlights.coerceIn(-1f, 1f)
        val shadows = tone.shadows.coerceIn(-1f, 1f)

        val rLut = IntArray(256)
        val gLut = IntArray(256)
        val bLut = IntArray(256)

        for (value in 0..255) {
            val base = (value / 255f * exposureScale).coerceIn(0f, 1f)
            val toned = shapeTone(base, highlights, shadows)
            rLut[value] = channelByte(toned + warmth * 0.090f)
            gLut[value] = channelByte(toned + warmth * 0.015f)
            bLut[value] = channelByte(toned - warmth * 0.090f)
        }
        return ToneLuts(rLut, gLut, bLut)
    }

    /** Non-linear highlight / shadow lift with a smooth squared rolloff. */
    private fun shapeTone(value: Float, highlights: Float, shadows: Float): Float {
        var v = value
        if (shadows != 0f) {
            val weight = ((0.5f - v) * 2f).coerceIn(0f, 1f)
            v += shadows * weight * weight * 0.45f
        }
        if (highlights != 0f) {
            val weight = ((v - 0.5f) * 2f).coerceIn(0f, 1f)
            v += highlights * weight * weight * 0.45f
        }
        return v.coerceIn(0f, 1f)
    }

    private fun channelByte(value: Float): Int = (value.coerceIn(0f, 1f) * 255f).roundToInt()

    private class VignetteSpec(
        val strength: Float,
        val inner: Float,
        val outer: Float,
        val tintR: Int,
        val tintG: Int,
        val tintB: Int
    )

    private fun vignetteSpec(tone: ToneMap): VignetteSpec {
        val inner = tone.vignetteRadius.coerceIn(0f, 0.98f)
        val span = (tone.vignetteSoftness.coerceIn(0f, 1f) * (1f - inner))
            .coerceAtLeast(0.02f)
        val color = tone.vignetteColor
        return VignetteSpec(
            strength = tone.vignette.coerceIn(0f, 1f),
            inner = inner,
            outer = (inner + span).coerceIn(inner + 0.02f, 1f),
            tintR = (color shr 16) and 0xFF,
            tintG = (color shr 8) and 0xFF,
            tintB = color and 0xFF
        )
    }

    /**
     * One fused row-streamed pass applying the channel LUTs and/or the radial
     * vignette. Processes row by row so memory stays flat on large exports.
     */
    private fun processPixels(bitmap: Bitmap, luts: ToneLuts?, vignette: VignetteSpec?): Bitmap {
        if (luts == null && vignette == null) return bitmap

        val width = bitmap.width
        val height = bitmap.height
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val row = IntArray(width)

        // Pre-computed horizontal distance term; corners end up at exactly 1.
        val dx = FloatArray(width)
        for (x in 0 until width) {
            val nx = ((x + 0.5f) / width - 0.5f) * 2f
            dx[x] = nx * nx
        }

        for (y in 0 until height) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1)

            val ny = ((y + 0.5f) / height - 0.5f) * 2f
            val dy2 = ny * ny

            for (x in 0 until width) {
                val pixel = row[x]
                var r = (pixel shr 16) and 0xFF
                var g = (pixel shr 8) and 0xFF
                var b = pixel and 0xFF

                if (luts != null) {
                    r = luts.r[r]
                    g = luts.g[g]
                    b = luts.b[b]
                }

                if (vignette != null) {
                    val d = sqrt((dx[x] + dy2) * 0.5f)
                    val shade = vignette.strength * smoothStep(
                        vignette.inner, vignette.outer, d
                    )
                    if (shade > 0f) {
                        r = (r + (vignette.tintR - r) * shade).roundToInt()
                        g = (g + (vignette.tintG - g) * shade).roundToInt()
                        b = (b + (vignette.tintB - b) * shade).roundToInt()
                    }
                }

                row[x] = (pixel and ALPHA_MASK) or
                    (r.coerceIn(0, 255) shl 16) or
                    (g.coerceIn(0, 255) shl 8) or
                    b.coerceIn(0, 255)
            }

            output.setPixels(row, 0, width, 0, y, width, 1)
        }
        return output
    }

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x < edge0) 0f else 1f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    // ------------------------------------------------------------ brush strokes

    /**
     * Rasterises [strokes] into a transparent layer the size of the image.
     * ERASER strokes clear previously drawn brush pixels, so erasing never
     * punches holes in the photograph itself.
     *
     * Returns `null` when there is nothing to draw.
     */
    fun renderBrushLayer(width: Int, height: Int, strokes: List<BrushStroke>): Bitmap? {
        val drawable = strokes.filter { it.points.isNotEmpty() && it.widthFraction > 0f }
        if (drawable.isEmpty() || width <= 0 || height <= 0) return null

        val layer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(layer)

        drawable.forEach { stroke ->
            drawStroke(canvas, strokePath(stroke.points, width, height), stroke, width)
        }
        return layer
    }

    /**
     * Draws the stroke layer over [bitmap] and returns a **new** bitmap;
     * [bitmap] itself is never modified.
     */
    fun compositeBrushLayer(bitmap: Bitmap, layer: Bitmap?): Bitmap {
        if (layer == null) return bitmap
        val output = writableCopy(bitmap) ?: return bitmap
        Canvas(output).drawBitmap(
            layer,
            0f,
            0f,
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        )
        return output
    }

    /** Convenience: render + composite in one call. */
    fun drawBrushStrokes(bitmap: Bitmap, strokes: List<BrushStroke>): Bitmap {
        if (strokes.isEmpty()) return bitmap
        val layer = renderBrushLayer(bitmap.width, bitmap.height, strokes) ?: return bitmap
        return compositeBrushLayer(bitmap, layer)
    }

    /** Builds a smoothed freehand path from normalized samples. */
    private fun strokePath(points: List<BrushPoint>, width: Int, height: Int): Path {
        val path = Path()
        val first = points.first()
        var prevX = first.x * width
        var prevY = first.y * height
        path.moveTo(prevX, prevY)

        if (points.size == 1) {
            // Degenerate dot: a tiny segment renders as a round-capped dot.
            path.lineTo(prevX + 0.01f, prevY)
            return path
        }

        // Quadratic midpoint smoothing turns raw touch samples into a curve.
        for (index in 1 until points.size) {
            val point = points[index]
            val x = point.x * width
            val y = point.y * height
            path.quadTo(prevX, prevY, (prevX + x) * 0.5f, (prevY + y) * 0.5f)
            prevX = x
            prevY = y
        }
        path.lineTo(prevX, prevY)
        return path
    }

    private fun drawStroke(canvas: Canvas, path: Path, stroke: BrushStroke, imageWidth: Int) {
        val strokeWidth = (stroke.widthFraction * imageWidth).coerceAtLeast(1f)
        val alpha = (stroke.alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)

        when (stroke.mode) {
            BrushMode.ERASER -> canvas.drawPath(path, eraserPaint(strokeWidth))

            BrushMode.NEON -> {
                val glow = stroke.glow.coerceIn(0.2f, 3f)
                val color = stroke.strokeColor

                // Outer halo -> inner halo -> hot core.
                canvas.drawPath(
                    path,
                    baseStrokePaint(strokeWidth * (1f + 1.6f * glow)).apply {
                        this.color = color
                        this.alpha = (alpha * 0.22f).roundToInt().coerceIn(0, 255)
                        maskFilter = BlurMaskFilter(
                            (strokeWidth * 1.15f * glow).coerceAtLeast(1f),
                            BlurMaskFilter.Blur.NORMAL
                        )
                    }
                )
                canvas.drawPath(
                    path,
                    baseStrokePaint(strokeWidth * (0.8f + 0.6f * glow)).apply {
                        this.color = color
                        this.alpha = (alpha * 0.45f).roundToInt().coerceIn(0, 255)
                        maskFilter = BlurMaskFilter(
                            (strokeWidth * 0.45f * glow).coerceAtLeast(1f),
                            BlurMaskFilter.Blur.NORMAL
                        )
                    }
                )
                canvas.drawPath(
                    path,
                    baseStrokePaint(strokeWidth * 0.45f).apply {
                        this.color = lighten(color, 0.55f)
                        this.alpha = alpha
                    }
                )
            }

            BrushMode.NORMAL -> canvas.drawPath(
                path,
                baseStrokePaint(strokeWidth).apply {
                    this.color = stroke.strokeColor
                    this.alpha = alpha
                }
            )
        }
    }

    /**
     * CLEAR only affects the transparent brush layer, so the photo underneath
     * always survives an eraser stroke.
     */
    @Suppress("DEPRECATION")
    private fun eraserPaint(strokeWidth: Float): Paint =
        baseStrokePaint(strokeWidth).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }

    private fun baseStrokePaint(strokeWidth: Float): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.strokeWidth = strokeWidth
        }

    private fun lighten(color: Int, amount: Float): Int {
        val a = (color ushr 24) and 0xFF
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val factor = amount.coerceIn(0f, 1f)
        val nr = (r + (255 - r) * factor).roundToInt()
        val ng = (g + (255 - g) * factor).roundToInt()
        val nb = (b + (255 - b) * factor).roundToInt()
        return (a shl 24) or (nr shl 16) or (ng shl 8) or nb
    }

    // ----------------------------------------------------------------- stickers

    /** Draws emoji / glyph stickers (rotated, scaled, alpha-blended) onto [bitmap]. */
    fun drawStickers(bitmap: Bitmap, stickers: List<Sticker>): Bitmap {
        val visible = stickers.filter { it.text.isNotBlank() && it.sizeFraction > 0f }
        if (visible.isEmpty()) return bitmap
        val output = writableCopy(bitmap) ?: return bitmap

        val canvas = Canvas(output)
        visible.forEach { sticker ->
            val textSize = (sticker.sizeFraction * output.width).coerceAtLeast(1f)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                this.textSize = textSize
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                alpha = (sticker.alpha.coerceIn(0f, 1f) * 255f).roundToInt()
                setShadowLayer(
                    textSize * 0.08f,
                    textSize * 0.02f,
                    textSize * 0.02f,
                    0x55000000
                )
            }

            val centerX = sticker.xFraction * output.width
            val centerY = sticker.yFraction * output.height
            val halfWidth = paint.measureText(sticker.text) / 2f

            canvas.save()
            canvas.rotate(sticker.rotationDegrees, centerX, centerY)
            canvas.drawText(
                sticker.text,
                centerX - halfWidth,
                centerY + textSize * 0.35f,
                paint
            )
            canvas.restore()
        }
        return output
    }

    // ------------------------------------------------------------ text overlays

    /** Bakes the text overlays into the bitmap using the same metrics as the preview. */
    fun drawOverlays(bitmap: Bitmap, overlays: List<TextOverlayItem>): Bitmap {
        if (overlays.isEmpty()) return bitmap
        val output = writableCopy(bitmap) ?: return bitmap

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

    // -------------------------------------------------------------- full render

    /**
     * Runs the complete pipeline. Any stage can be omitted by passing `null` /
     * an empty list, so the preview renderer and the exporter share one path.
     */
    fun render(
        source: Bitmap,
        rotationDegrees: Int = 0,
        cropRect: RectF? = null,
        adjustments: Adjustments? = null,
        filter: FilterPreset? = null,
        tone: ToneMap? = null,
        brushStrokes: List<BrushStroke> = emptyList(),
        stickers: List<Sticker> = emptyList(),
        overlays: List<TextOverlayItem> = emptyList()
    ): Bitmap {
        var result = rotate(source, rotationDegrees)

        if (cropRect != null) result = crop(result, cropRect)

        if (adjustments != null && filter != null) {
            result = applyColorMatrix(result, buildColorMatrix(adjustments, filter))
        }

        if (tone != null && !tone.isEmpty) {
            result = if (tone.hasSharpness) {
                val toned = applyTone(result, tone)
                val sharpened = applySharpness(toned, tone.sharpness)
                applyVignette(sharpened, tone)
            } else {
                applyToneAndVignette(result, tone)
            }
        }

        if (brushStrokes.isNotEmpty()) result = drawBrushStrokes(result, brushStrokes)
        if (stickers.isNotEmpty()) result = drawStickers(result, stickers)
        if (overlays.isNotEmpty()) result = drawOverlays(result, overlays)

        return result
    }

    // ------------------------------------------------------------------ helpers

    private const val ALPHA_MASK = 0xFF000000.toInt()

    /** Forces a fully transparent RGB color (e.g. `0xFF3B30`) to be opaque. */
    private fun opaque(color: Int): Int =
        if ((color ushr 24) == 0) color or ALPHA_MASK else color

    /**
     * Always returns a distinct, mutable ARGB_8888 bitmap so pipeline stages can
     * draw into it without clobbering the caller's (often cached) source.
     */
    private fun writableCopy(bitmap: Bitmap): Bitmap? = runCatching {
        bitmap.copy(Bitmap.Config.ARGB_8888, true)
    }.getOrNull()

    private fun normalize(degrees: Int): Int = ((degrees % 360) + 360) % 360
}