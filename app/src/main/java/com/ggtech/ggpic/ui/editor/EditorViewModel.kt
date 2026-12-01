package com.ggtech.ggpic.ui.editor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ggtech.ggpic.data.RecentEditsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private companion object {
        const val PREVIEW_MAX_DIMENSION = 1280
        const val EXPORT_MAX_DIMENSION = 4096
    }

    /** Explicit Application reference — avoids generic inference ambiguity. */
    private val app: Application = application

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private var sourceUri: Uri? = null
    private var previewBase: Bitmap? = null
    private var renderJob: Job? = null

    // ---------------------------------------------------------------- loading

    fun loadImage(uri: Uri) {
        if (sourceUri == uri && previewBase != null) return
        sourceUri = uri
        _uiState.update {
            it.copy(isLoading = true, loadFailed = false, preview = null)
        }

        viewModelScope.launch {
            val base = withContext(Dispatchers.IO) {
                BitmapProcessor.decodeBitmap(app, uri, PREVIEW_MAX_DIMENSION)
            }
            if (base == null) {
                previewBase = null
                _uiState.update { it.copy(isLoading = false, loadFailed = true, preview = null) }
                return@launch
            }
            previewBase = base
            renderPreview(force = true)
        }
    }

    // -------------------------------------------------------------- rendering

    private fun renderPreview(force: Boolean = false) {
        val base = previewBase ?: return
        if (!force && _uiState.value.preview == null) return

        renderJob?.cancel()
        val snapshot = _uiState.value

        renderJob = viewModelScope.launch {
            val rendered = withContext(Dispatchers.Default) {
                val rotated = BitmapProcessor.rotate(base, snapshot.rotationDegrees)
                val cropped = snapshot.cropRect?.let { BitmapProcessor.crop(rotated, it) } ?: rotated
                BitmapProcessor.applyColorMatrix(
                    cropped,
                    BitmapProcessor.buildColorMatrix(snapshot.adjustments, snapshot.filter)
                )
            }
            _uiState.update { it.copy(preview = rendered, isLoading = false, loadFailed = false) }
        }
    }

    // ------------------------------------------------------------ tool state

    fun selectTool(tool: EditorTool) = _uiState.update { it.copy(activeTool = tool) }

    fun setBrightness(value: Float) = updateAdjustments { it.copy(brightness = value) }

    fun setContrast(value: Float) = updateAdjustments { it.copy(contrast = value) }

    fun setSaturation(value: Float) = updateAdjustments { it.copy(saturation = value) }

    private fun updateAdjustments(block: (Adjustments) -> Adjustments) {
        _uiState.update { it.copy(adjustments = block(it.adjustments)) }
        renderPreview()
    }

    fun selectFilter(filter: FilterPreset) {
        _uiState.update { it.copy(filter = filter) }
        renderPreview()
    }

    fun rotateBy(deltaDegrees: Int) {
        val next = ((_uiState.value.rotationDegrees + deltaDegrees) % 360 + 360) % 360
        val aspect = _uiState.value.cropAspect
        _uiState.update { it.copy(rotationDegrees = next) }
        applyCropAspect(aspect)
    }

    fun applyCropAspect(aspect: CropAspect) {
        val base = previewBase
        val rotation = _uiState.value.rotationDegrees
        val rect = if (base == null || aspect == CropAspect.FREE) {
            null
        } else {
            val (width, height) = BitmapProcessor.rotatedSize(base.width, base.height, rotation)
            centeredCropRect(width, height, aspect.ratio)
        }
        _uiState.update { it.copy(cropAspect = aspect, cropRect = rect) }
        renderPreview()
    }

    private fun centeredCropRect(width: Int, height: Int, ratio: Float): RectF {
        if (ratio <= 0f || width <= 0 || height <= 0) return RectF(0f, 0f, 1f, 1f)

        val target = if (width >= height) ratio else 1f / ratio
        var cropWidth = width.toFloat()
        var cropHeight = cropWidth / target
        if (cropHeight > height) {
            cropHeight = height.toFloat()
            cropWidth = cropHeight * target
        }

        val left = (width - cropWidth) / 2f / width
        val top = (height - cropHeight) / 2f / height
        return RectF(left, top, left + cropWidth / width, top + cropHeight / height)
    }

    // -------------------------------------------------------------- overlays

    fun addOverlay(text: String, color: Color, sizeFraction: Float) {
        if (text.isBlank()) return
        val item = TextOverlayItem(
            id = System.nanoTime(),
            text = text.trim(),
            color = color,
            sizeFraction = sizeFraction
        )
        _uiState.update {
            it.copy(overlays = it.overlays + item, selectedOverlayId = item.id)
        }
    }

    fun selectOverlay(id: Long?) = _uiState.update { it.copy(selectedOverlayId = id) }

    fun updateSelectedOverlaySize(sizeFraction: Float) {
        val id = _uiState.value.selectedOverlayId ?: return
        _uiState.update { state ->
            state.copy(
                overlays = state.overlays.map {
                    if (it.id == id) it.copy(sizeFraction = sizeFraction) else it
                }
            )
        }
    }

    fun updateSelectedOverlayColor(color: Color) {
        val id = _uiState.value.selectedOverlayId ?: return
        _uiState.update { state ->
            state.copy(
                overlays = state.overlays.map {
                    if (it.id == id) it.copy(color = color) else it
                }
            )
        }
    }

    fun moveOverlay(id: Long, dxFraction: Float, dyFraction: Float) {
        _uiState.update { state ->
            state.copy(
                overlays = state.overlays.map {
                    if (it.id != id) it
                    else it.copy(
                        xFraction = (it.xFraction + dxFraction).coerceIn(0f, 0.95f),
                        yFraction = (it.yFraction + dyFraction).coerceIn(0.02f, 0.98f)
                    )
                }
            )
        }
    }

    fun deleteOverlay(id: Long) {
        _uiState.update { state ->
            state.copy(
                overlays = state.overlays.filterNot { it.id == id },
                selectedOverlayId = if (state.selectedOverlayId == id) null
                else state.selectedOverlayId
            )
        }
    }

    // ----------------------------------------------------------------- reset

    fun resetAll() {
        _uiState.update { state ->
            state.copy(
                adjustments = Adjustments(),
                filter = FilterPreset.NONE,
                rotationDegrees = 0,
                cropAspect = CropAspect.FREE,
                cropRect = null,
                overlays = emptyList(),
                selectedOverlayId = null
            )
        }
        renderPreview(force = true)
    }

    fun consumeSaveResult() = _uiState.update { it.copy(saveResult = null) }

    // ------------------------------------------------------------------ save

    fun save() {
        val uri = sourceUri ?: return
        if (_uiState.value.isSaving) return
        val snapshot = _uiState.value
        _uiState.update { it.copy(isSaving = true, saveResult = null) }

        viewModelScope.launch {
            val saved: Uri? = withContext(Dispatchers.IO) {
                val full = BitmapProcessor.decodeBitmap(app, uri, EXPORT_MAX_DIMENSION)
                if (full == null) {
                    null
                } else {
                    val rotated = BitmapProcessor.rotate(full, snapshot.rotationDegrees)
                    val cropped = snapshot.cropRect
                        ?.let { BitmapProcessor.crop(rotated, it) }
                        ?: rotated
                    val colored = BitmapProcessor.applyColorMatrix(
                        cropped,
                        BitmapProcessor.buildColorMatrix(snapshot.adjustments, snapshot.filter)
                    )
                    val composite = BitmapProcessor.drawOverlays(colored, snapshot.overlays)
                    ImageSaver.saveToGallery(app, composite)
                }
            }

            if (saved != null) {
                RecentEditsRepository.add(app, saved)
            }
            _uiState.update {
                it.copy(
                    isSaving = false,
                    saveResult = if (saved != null) SaveResult.SUCCESS else SaveResult.FAILED
                )
            }
        }
    }

    override fun onCleared() {
        renderJob?.cancel()
        previewBase = null
        super.onCleared()
    }
}