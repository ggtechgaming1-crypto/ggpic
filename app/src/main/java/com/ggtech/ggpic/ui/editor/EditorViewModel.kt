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

/** Undo/Redo availability, exposed separately so the UI can bind buttons cheaply. */
data class HistoryAvailability(
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val undoDepth: Int = 0,
    val redoDepth: Int = 0
)

/**
 * Immutable snapshot of every user-editable parameter of the editor.
 * Rendering-only fields (preview bitmap, loading/saving flags, active tool,
 * last save result) are intentionally excluded so undo never fights the UI.
 */
private data class EditSnapshot(
    val adjustments: Adjustments,
    val filter: FilterPreset,
    val rotationDegrees: Int,
    val cropAspect: CropAspect,
    val cropRect: RectF?,
    val overlays: List<TextOverlayItem>,
    val selectedOverlayId: Long?
)

class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private companion object {
        const val PREVIEW_MAX_DIMENSION = 1280
        const val EXPORT_MAX_DIMENSION = 4096

        /** Maximum number of undo steps kept in memory. */
        const val MAX_HISTORY = 50

        /**
         * Consecutive changes sharing the same coalescing tag within this window
         * collapse into a single history entry (slider drags, overlay drags).
         */
        const val HISTORY_COALESCE_MS = 700L
    }

    /** Explicit Application reference — avoids generic inference ambiguity. */
    private val app: Application = application

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val _history = MutableStateFlow(HistoryAvailability())
    val history: StateFlow<HistoryAvailability> = _history.asStateFlow()

    private val undoStack = ArrayDeque<EditSnapshot>()
    private val redoStack = ArrayDeque<EditSnapshot>()

    private var lastPushTag: String? = null
    private var lastPushAtMillis: Long = 0L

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
                clearHistory()
                _uiState.update { it.copy(isLoading = false, loadFailed = true, preview = null) }
                return@launch
            }
            previewBase = base
            // A freshly loaded image starts with a clean history.
            clearHistory()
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

    // ------------------------------------------------------- history plumbing

    fun canUndo(): Boolean = undoStack.isNotEmpty()

    fun canRedo(): Boolean = redoStack.isNotEmpty()

    /**
     * Stores the current editable state on the undo stack before a mutation.
     *
     * @param tag when non-null, repeated calls with the same tag inside
     *   [HISTORY_COALESCE_MS] are merged so a slider drag yields one undo step.
     */
    private fun recordHistory(tag: String? = null) {
        val state = _uiState.value
        val snapshot = snapshotOf(state)

        val now = System.currentTimeMillis()
        val coalesced = tag != null &&
            tag == lastPushTag &&
            now - lastPushAtMillis <= HISTORY_COALESCE_MS

        if (coalesced) {
            lastPushAtMillis = now
            return
        }

        // Never push a no-op entry (identical to what undo would restore anyway).
        if (undoStack.lastOrNull() == snapshot) {
            lastPushTag = tag
            lastPushAtMillis = now
            return
        }

        undoStack.addLast(snapshot)
        while (undoStack.size > MAX_HISTORY) {
            undoStack.removeFirst()
        }
        redoStack.clear()

        lastPushTag = tag
        lastPushAtMillis = now
        publishHistory()
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(snapshotOf(_uiState.value))
        while (redoStack.size > MAX_HISTORY) {
            redoStack.removeFirst()
        }
        restore(previous)
        resetCoalescing()
        publishHistory()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(snapshotOf(_uiState.value))
        while (undoStack.size > MAX_HISTORY) {
            undoStack.removeFirst()
        }
        restore(next)
        resetCoalescing()
        publishHistory()
    }

    /** Drops every undo/redo entry (used when a new image is loaded or hard reset). */
    private fun clearHistory() {
        undoStack.clear()
        redoStack.clear()
        resetCoalescing()
        publishHistory()
    }

    private fun resetCoalescing() {
        lastPushTag = null
        lastPushAtMillis = 0L
    }

    private fun publishHistory() {
        _history.value = HistoryAvailability(
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
            undoDepth = undoStack.size,
            redoDepth = redoStack.size
        )
    }

    private fun snapshotOf(state: EditorUiState) = EditSnapshot(
        adjustments = state.adjustments,
        filter = state.filter,
        rotationDegrees = state.rotationDegrees,
        cropAspect = state.cropAspect,
        cropRect = state.cropRect?.let { RectF(it) },
        overlays = state.overlays,
        selectedOverlayId = state.selectedOverlayId
    )

    private fun restore(snapshot: EditSnapshot) {
        val current = _uiState.value
        val repaint = current.rotationDegrees != snapshot.rotationDegrees ||
            current.cropRect != snapshot.cropRect ||
            current.adjustments != snapshot.adjustments ||
            current.filter != snapshot.filter

        _uiState.update {
            it.copy(
                adjustments = snapshot.adjustments,
                filter = snapshot.filter,
                rotationDegrees = snapshot.rotationDegrees,
                cropAspect = snapshot.cropAspect,
                cropRect = snapshot.cropRect?.let { rect -> RectF(rect) },
                overlays = snapshot.overlays,
                selectedOverlayId = snapshot.selectedOverlayId
            )
        }

        if (repaint) renderPreview(force = true)
    }

    // ------------------------------------------------------------ tool state

    fun selectTool(tool: EditorTool) = _uiState.update { it.copy(activeTool = tool) }

    fun setBrightness(value: Float) = updateAdjustments("brightness") { it.copy(brightness = value) }

    fun setContrast(value: Float) = updateAdjustments("contrast") { it.copy(contrast = value) }

    fun setSaturation(value: Float) = updateAdjustments("saturation") { it.copy(saturation = value) }

    private fun updateAdjustments(tag: String, block: (Adjustments) -> Adjustments) {
        recordHistory(tag)
        _uiState.update { it.copy(adjustments = block(it.adjustments)) }
        renderPreview()
    }

    fun selectFilter(filter: FilterPreset) {
        if (_uiState.value.filter == filter) return
        recordHistory()
        _uiState.update { it.copy(filter = filter) }
        renderPreview()
    }

    fun rotateBy(deltaDegrees: Int) {
        val next = ((_uiState.value.rotationDegrees + deltaDegrees) % 360 + 360) % 360
        if (next == _uiState.value.rotationDegrees) return
        recordHistory()
        _uiState.update { it.copy(rotationDegrees = next) }
        applyCropAspectInternal(_uiState.value.cropAspect)
    }

    fun applyCropAspect(aspect: CropAspect) {
        if (_uiState.value.cropAspect == aspect) return
        recordHistory()
        applyCropAspectInternal(aspect)
    }

    /**
     * Resizes/positions the crop window. Pass `null` to clear it (free crop).
     * Callers should pass `commit = true` on gesture end and `false` while dragging.
     */
    fun setCropRect(rect: RectF?, commit: Boolean = true) {
        if (commit) recordHistory("crop")
        _uiState.update { it.copy(cropRect = rect?.let { RectF(it) }) }
        renderPreview()
    }

    /** Recomputes the crop rectangle for [aspect] without creating a history entry. */
    private fun applyCropAspectInternal(aspect: CropAspect) {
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
        recordHistory()
        _uiState.update {
            it.copy(overlays = it.overlays + item, selectedOverlayId = item.id)
        }
    }

    fun selectOverlay(id: Long?) = _uiState.update { it.copy(selectedOverlayId = id) }

    fun updateSelectedOverlaySize(sizeFraction: Float) {
        val id = _uiState.value.selectedOverlayId ?: return
        recordHistory("size:$id")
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
        recordHistory("color:$id")
        _uiState.update { state ->
            state.copy(
                overlays = state.overlays.map {
                    if (it.id == id) it.copy(color = color) else it
                }
            )
        }
    }

    fun moveOverlay(id: Long, dxFraction: Float, dyFraction: Float) {
        recordHistory("move:$id")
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
        if (_uiState.value.overlays.none { it.id == id }) return
        recordHistory()
        _uiState.update { state ->
            state.copy(
                overlays = state.overlays.filterNot { it.id == id },
                selectedOverlayId = if (state.selectedOverlayId == id) null
                else state.selectedOverlayId
            )
        }
    }

    // ----------------------------------------------------------------- reset

    /**
     * Restores every editing parameter to its default value.
     * The reset itself is undoable; [clearHistory] discards the undo trail.
     */
    fun resetAll() {
        val state = _uiState.value
        val alreadyClean = state.adjustments == Adjustments() &&
            state.filter == FilterPreset.NONE &&
            state.rotationDegrees == 0 &&
            state.cropAspect == CropAspect.FREE &&
            state.cropRect == null &&
            state.overlays.isEmpty()
        if (alreadyClean) return

        recordHistory()

        _uiState.update {
            it.copy(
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
        resetCoalescing()
    }

    /**
     * Resets all edits **and** wipes the undo/redo trail — use for a
     * "discard everything, start over" action.
     */
    fun resetAllAndClearHistory() {
        _uiState.update {
            it.copy(
                adjustments = Adjustments(),
                filter = FilterPreset.NONE,
                rotationDegrees = 0,
                cropAspect = CropAspect.FREE,
                cropRect = null,
                overlays = emptyList(),
                selectedOverlayId = null
            )
        }
        clearHistory()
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
        undoStack.clear()
        redoStack.clear()
        previewBase = null
        super.onCleared()
    }
}