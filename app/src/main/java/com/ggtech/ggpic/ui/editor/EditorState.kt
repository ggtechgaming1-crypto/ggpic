package com.ggtech.ggpic.ui.editor

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import com.ggtech.ggpic.R

/** Which tool panel is currently open in the editor bottom sheet. */
enum class EditorTool(@StringRes val labelRes: Int) {
    CROP(R.string.tool_crop),
    ADJUST(R.string.tool_adjust),
    FILTERS(R.string.tool_filters),
    TEXT(R.string.tool_text)
}

/** Adjustment slider values, each in -100f..100f. */
data class Adjustments(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f
) {
    val isDefault: Boolean
        get() = brightness == 0f && contrast == 0f && saturation == 0f
}

/**
 * Filter presets are pure color matrices, so the on-screen preview and the
 * exported bitmap go through exactly the same math.
 */
enum class FilterPreset(
    @StringRes val labelRes: Int,
    val saturation: Float,
    val contrast: Float,
    val brightness: Float,
    val redScale: Float = 1f,
    val blueScale: Float = 1f,
    val sepia: Boolean = false
) {
    NONE(R.string.filter_none, 1f, 1f, 0f),
    VIVID(R.string.filter_vivid, 1.45f, 1.10f, 0.02f, 1.03f, 1.03f),
    WARM(R.string.filter_warm, 1.10f, 1.05f, 0.03f, 1.12f, 0.90f),
    COOL(R.string.filter_cool, 1.05f, 1.05f, 0f, 0.90f, 1.15f),
    MONO(R.string.filter_mono, 0f, 1.08f, 0f),
    SEPIA(R.string.filter_sepia, 0.30f, 1.02f, 0f, sepia = true),
    FADE(R.string.filter_fade, 0.85f, 0.82f, 0.06f),
    NOIR(R.string.filter_noir, 0f, 1.45f, -0.04f)
}

/** Crop aspect selection. [ratio] is width / height, 0f means "free" (full frame). */
enum class CropAspect(@StringRes val labelRes: Int, val ratio: Float) {
    FREE(R.string.crop_free, 0f),
    SQUARE(R.string.crop_square, 1f),
    RATIO_4_3(R.string.crop_4_3, 4f / 3f),
    RATIO_16_9(R.string.crop_16_9, 16f / 9f)
}

/** A draggable text sticker drawn over the photo. Positions are fractions 0..1. */
data class TextOverlayItem(
    val id: Long,
    val text: String,
    val color: Color,
    val sizeFraction: Float,
    val xFraction: Float = 0.08f,
    val yFraction: Float = 0.5f
)

enum class SaveResult { SUCCESS, FAILED }

data class EditorUiState(
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val preview: Bitmap? = null,
    val activeTool: EditorTool = EditorTool.ADJUST,
    val adjustments: Adjustments = Adjustments(),
    val filter: FilterPreset = FilterPreset.NONE,
    val rotationDegrees: Int = 0,
    val cropAspect: CropAspect = CropAspect.FREE,
    val cropRect: RectF? = null,
    val overlays: List<TextOverlayItem> = emptyList(),
    val selectedOverlayId: Long? = null,
    val isSaving: Boolean = false,
    val saveResult: SaveResult? = null
)