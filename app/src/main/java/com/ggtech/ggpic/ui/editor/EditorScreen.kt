package com.ggtech.ggpic.ui.editor

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Paint as NativePaint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush as GradientBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.ggtech.ggpic.R
import com.ggtech.ggpic.ui.theme.EditorDivider
import com.ggtech.ggpic.ui.theme.EditorOnSurface
import com.ggtech.ggpic.ui.theme.EditorOnSurfaceMuted
import com.ggtech.ggpic.ui.theme.EditorSurface
import com.ggtech.ggpic.ui.theme.EditorSurfaceElevated
import com.ggtech.ggpic.ui.theme.SwatchWhite
import com.ggtech.ggpic.ui.theme.TextSwatches
import java.io.File
import java.io.FileOutputStream
import kotlin.math.pow
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Uniform hit box for the compact top bar actions. */
private val TopBarActionSize: Dp = 38.dp

/** Height of the bottom tool panel well. */
private val ToolPanelHeight: Dp = 216.dp

/** Cache sub-directory used when handing images to other apps. */
private const val SHARED_IMAGE_DIR = "shared_images"

/** Which overlay editor is capturing canvas gestures, if any. */
private enum class StudioMode { NONE, DRAW, STICKERS }

/** Live brush configuration bound to the draw panel. */
private data class BrushSettings(
    val color: Color = Color(0xFFFF3B30),
    val widthFraction: Float = 0.028f,
    val opacity: Float = 1f,
    val neon: Boolean = false,
    val eraser: Boolean = false
) {
    val mode: BitmapProcessor.BrushMode
        get() = when {
            eraser -> BitmapProcessor.BrushMode.ERASER
            neon -> BitmapProcessor.BrushMode.NEON
            else -> BitmapProcessor.BrushMode.NORMAL
        }
}

/** Colors offered in the draw panel. */
private val BrushSwatches: List<Color> = listOf(
    Color(0xFFFFFFFF),
    Color(0xFF000000),
    Color(0xFFFF3B30),
    Color(0xFFFF9500),
    Color(0xFFFFD60A),
    Color(0xFF34C759),
    Color(0xFF32ADE6),
    Color(0xFF5E5CE6),
    Color(0xFFAF52DE),
    Color(0xFFFF2D55)
)

/** Emoji stickers. */
private val EmojiStickers: List<String> = listOf(
    "\uD83D\uDE00", "\uD83D\uDE0D", "\uD83D\uDE02", "\uD83D\uDE0E", "\uD83E\uDD29",
    "\uD83D\uDD25", "\u2728", "\uD83C\uDF08", "\uD83C\uDF1F", "\u2764\uFE0F",
    "\uD83D\uDC4D", "\uD83C\uDF89", "\uD83D\uDC51", "\uD83C\uDF3C", "\uD83D\uDE80"
)

/** Geometric "vector" glyphs — scalable, so they export through the same path. */
private val ShapeStickers: List<String> = listOf(
    "\u25CF", // filled circle
    "\u25A0", // filled square
    "\u25B2", // triangle
    "\u2605", // star
    "\u2764", // heart
    "\u25C6", // diamond
    "\u2726", // four point star
    "\u27A4", // arrow
    "\u2B55", // ring
    "\u2501"  // bar
)

@Composable
fun EditorScreen(
    imageUri: Uri?,
    onClose: () -> Unit,
    viewModel: EditorViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val historyState by viewModel.history.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    /** True only while the user holds the "Before / After" button. */
    var showOriginal by remember { mutableStateOf(false) }

    // Studio state lives beside the ViewModel: it feeds the live canvas overlay and
    // the export/share call from one place, without re-rendering the preview bitmap.
    var studioMode by remember { mutableStateOf(StudioMode.NONE) }
    var brushSettings by remember { mutableStateOf(BrushSettings()) }
    var tone by remember { mutableStateOf(BitmapProcessor.ToneMap()) }
    val brushStrokes = remember { mutableStateListOf<BitmapProcessor.BrushStroke>() }
    var liveStroke by remember { mutableStateOf<BitmapProcessor.BrushStroke?>(null) }
    val stickers = remember { mutableStateListOf<BitmapProcessor.Sticker>() }
    var selectedSticker by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(imageUri) {
        imageUri?.let(viewModel::loadImage)
        // A brand new photo starts with a clean studio state too.
        brushStrokes.clear()
        stickers.clear()
        liveStroke = null
        selectedSticker = null
        tone = BitmapProcessor.ToneMap()
        brushSettings = BrushSettings()
        studioMode = StudioMode.NONE
    }

    val savedMessage = stringResource(R.string.save_success)
    val failedMessage = stringResource(R.string.save_failed)
    LaunchedEffect(state.saveResult) {
        when (state.saveResult) {
            SaveResult.SUCCESS -> snackbarHostState.showSnackbar(savedMessage)
            SaveResult.FAILED -> snackbarHostState.showSnackbar(failedMessage)
            null -> Unit
        }
        if (state.saveResult != null) viewModel.consumeSaveResult()
    }

    // Legacy write permission (API <= 28) is required before inserting into MediaStore.
    val needsLegacyWritePermission = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P
    var pendingSave by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && pendingSave) viewModel.save()
        pendingSave = false
    }

    val requestSave: () -> Unit = {
        val granted = !needsLegacyWritePermission || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            viewModel.save()
        } else {
            pendingSave = true
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    // Direct share: preview + tone + brush + stickers + text overlays composited here,
    // then handed to another app through FileProvider (WhatsApp / Instagram / …).
    val requestShare: () -> Unit = {
        val preview = state.preview
        if (preview == null) {
            scope.launch { snackbarHostState.showSnackbar("Nothing to share yet") }
        } else {
            scope.launch {
                val ok = withContext(Dispatchers.Default) {
                    val rendered = BitmapProcessor.render(
                        source = preview,
                        tone = tone.takeIf { !it.isEmpty },
                        brushStrokes = brushStrokes.toList(),
                        stickers = stickers.toList(),
                        overlays = state.overlays
                    )
                    shareBitmap(context, rendered)
                }
                if (!ok) snackbarHostState.showSnackbar("Couldn't share the image")
            }
        }
    }

    Scaffold(
        containerColor = EditorSurface,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            EditorTopBar(
                isSaving = state.isSaving,
                canUndo = historyState.canUndo,
                canRedo = historyState.canRedo,
                canCompare = state.preview != null && !state.isLoading,
                canShare = state.preview != null && !state.isSaving,
                onClose = onClose,
                onUndo = viewModel::undo,
                onRedo = viewModel::redo,
                onCompareChange = { held -> showOriginal = held },
                onShare = requestShare,
                onReset = {
                    viewModel.resetAll()
                    tone = BitmapProcessor.ToneMap()
                    brushStrokes.clear()
                    stickers.clear()
                    selectedSticker = null
                },
                onSave = requestSave
            )

            HorizontalDivider(color = EditorDivider, thickness = 1.dp)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(EditorSurface),
                contentAlignment = Alignment.Center
            ) {
                when {
                    state.isLoading -> CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary
                    )

                    state.loadFailed || imageUri == null -> Text(
                        text = stringResource(R.string.error_load_image),
                        color = EditorOnSurfaceMuted,
                        style = MaterialTheme.typography.bodyLarge
                    )

                    else -> EditorCanvas(
                        uiState = state,
                        fallbackUri = imageUri,
                        showOriginal = showOriginal,
                        studioMode = studioMode,
                        tone = tone,
                        brushStrokes = brushStrokes,
                        liveStroke = liveStroke,
                        stickers = stickers,
                        selectedSticker = selectedSticker,
                        onStrokeStart = { point ->
                            liveStroke = BitmapProcessor.BrushStroke(
                                points = listOf(point),
                                color = brushSettings.color.toArgb(),
                                widthFraction = brushSettings.widthFraction,
                                mode = brushSettings.mode,
                                alpha = brushSettings.opacity
                            )
                        },
                        onStrokeAppend = { point ->
                            val current = liveStroke
                            if (current != null) {
                                liveStroke = current.copy(points = current.points + point)
                            }
                        },
                        onStrokeFinish = {
                            val current = liveStroke
                            if (current != null && current.points.isNotEmpty()) {
                                brushStrokes.add(current)
                            }
                            liveStroke = null
                        },
                        onSelectSticker = { index -> selectedSticker = index },
                        onTransformSticker = { index, dx, dy, zoom, rotation ->
                            if (index in stickers.indices) {
                                val item = stickers[index]
                                stickers[index] = item.copy(
                                    xFraction = (item.xFraction + dx).coerceIn(0f, 1f),
                                    yFraction = (item.yFraction + dy).coerceIn(0f, 1f),
                                    sizeFraction = (item.sizeFraction * zoom)
                                        .coerceIn(0.05f, 0.65f),
                                    rotationDegrees = normalizeDegrees(
                                        item.rotationDegrees + rotation
                                    )
                                )
                            }
                        },
                        onSelectOverlay = viewModel::selectOverlay,
                        onMoveOverlay = viewModel::moveOverlay
                    )
                }
            }

            EditorToolPanels(
                state = state,
                viewModel = viewModel,
                previewModel = state.preview ?: imageUri,
                studioMode = studioMode,
                onStudioModeChange = { mode ->
                    studioMode = if (studioMode == mode) StudioMode.NONE else mode
                    if (studioMode != StudioMode.NONE) viewModel.selectOverlay(null)
                },
                brushSettings = brushSettings,
                onBrushSettingsChange = { brushSettings = it },
                tone = tone,
                onToneChange = { tone = it },
                brushStrokes = brushStrokes,
                liveStrokeActive = liveStroke != null,
                stickers = stickers,
                selectedSticker = selectedSticker,
                onAddSticker = { glyph ->
                    stickers.add(
                        BitmapProcessor.Sticker(
                            text = glyph,
                            xFraction = 0.5f,
                            yFraction = 0.45f,
                            sizeFraction = 0.18f
                        )
                    )
                    selectedSticker = stickers.lastIndex
                },
                onDeleteSticker = {
                    selectedSticker?.let { index ->
                        if (index in stickers.indices) stickers.removeAt(index)
                    }
                    selectedSticker = null
                },
                onSelectSticker = { selectedSticker = it }
            )
        }
    }
}

// ----------------------------------------------------------------- top bar

@Composable
private fun EditorTopBar(
    isSaving: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    canCompare: Boolean,
    canShare: Boolean,
    onClose: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onCompareChange: (Boolean) -> Unit,
    onShare: () -> Unit,
    onReset: () -> Unit,
    onSave: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TopBarAction(
            icon = Icons.Filled.Close,
            contentDescription = stringResource(R.string.editor_close),
            tint = EditorOnSurface,
            onClick = onClose
        )

        Text(
            text = stringResource(R.string.editor_title),
            style = MaterialTheme.typography.titleMedium,
            color = EditorOnSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp)
        )

        TopBarAction(
            icon = Icons.Filled.Undo,
            contentDescription = "Undo",
            tint = EditorOnSurface,
            enabled = canUndo,
            onClick = onUndo
        )

        TopBarAction(
            icon = Icons.Filled.Redo,
            contentDescription = "Redo",
            tint = EditorOnSurface,
            enabled = canRedo,
            onClick = onRedo
        )

        HoldToCompareAction(
            enabled = canCompare,
            onPressedChange = onCompareChange
        )

        TopBarAction(
            icon = Icons.Filled.Share,
            contentDescription = "Share edited image",
            tint = MaterialTheme.colorScheme.primary,
            enabled = canShare,
            onClick = onShare
        )

        TopBarAction(
            icon = Icons.Filled.Refresh,
            contentDescription = stringResource(R.string.editor_reset),
            tint = EditorOnSurfaceMuted,
            onClick = onReset
        )

        TextButton(onClick = onSave, enabled = !isSaving) {
            if (isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = if (isSaving) stringResource(R.string.save_in_progress)
                else stringResource(R.string.editor_save),
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TopBarAction(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(TopBarActionSize)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.30f),
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * Press-and-hold comparison: reports `true` on press and `false` on release so the
 * canvas can temporarily swap the edited preview for the untouched original.
 */
@Composable
private fun HoldToCompareAction(
    enabled: Boolean,
    onPressedChange: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }

    // Never leave the canvas stuck on the original if we leave the screen mid-press.
    DisposableEffect(Unit) {
        onDispose { if (pressed) onPressedChange(false) }
    }

    Box(
        modifier = Modifier
            .size(TopBarActionSize)
            .clip(CircleShape)
            .background(
                if (pressed) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                else Color.Transparent
            )
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        pressed = true
                        onPressedChange(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                            onPressedChange(false)
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.Compare,
            contentDescription = "Hold to compare with the original",
            tint = if (!enabled) {
                EditorOnSurfaceMuted.copy(alpha = 0.30f)
            } else if (pressed) {
                MaterialTheme.colorScheme.primary
            } else {
                EditorOnSurface
            },
            modifier = Modifier.size(20.dp)
        )
    }
}

// ------------------------------------------------------------------ canvas

@Composable
private fun EditorCanvas(
    uiState: EditorUiState,
    fallbackUri: Uri,
    showOriginal: Boolean,
    studioMode: StudioMode,
    tone: BitmapProcessor.ToneMap,
    brushStrokes: List<BitmapProcessor.BrushStroke>,
    liveStroke: BitmapProcessor.BrushStroke?,
    stickers: SnapshotStateList<BitmapProcessor.Sticker>,
    selectedSticker: Int?,
    onStrokeStart: (BitmapProcessor.BrushPoint) -> Unit,
    onStrokeAppend: (BitmapProcessor.BrushPoint) -> Unit,
    onStrokeFinish: () -> Unit,
    onSelectSticker: (Int?) -> Unit,
    onTransformSticker: (Int, Float, Float, Float, Float) -> Unit,
    onSelectOverlay: (Long?) -> Unit,
    onMoveOverlay: (Long, Float, Float) -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        val density = LocalDensity.current
        val canvasWidthPx = with(density) { maxWidth.toPx() }
        val canvasHeightPx = with(density) { maxHeight.toPx() }

        /** Rasterised brush layer — rebuilt once per committed stroke, not per touch. */
        var brushLayer by remember { mutableStateOf<ImageBitmap?>(null) }

        LaunchedEffect(
            brushStrokes.size,
            brushStrokes.lastOrNull()?.points?.size,
            canvasWidthPx,
            canvasHeightPx
        ) {
            val width = canvasWidthPx.toInt()
            val height = canvasHeightPx.toInt()
            brushLayer = if (brushStrokes.isEmpty() || width <= 0 || height <= 0) {
                null
            } else {
                withContext(Dispatchers.Default) {
                    BitmapProcessor.renderBrushLayer(width, height, brushStrokes)
                        ?.asImageBitmap()
                }
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            val bitmap = uiState.preview

            if (showOriginal || bitmap == null) {
                // "Before" — the untouched source image, no tone, brush or stickers.
                AsyncImage(
                    model = fallbackUri,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                AsyncImage(
                    model = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    colorFilter = tonePreviewFilter(tone),
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (!showOriginal) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // Committed brush strokes.
                    brushLayer?.let { layer ->
                        drawImage(
                            image = layer,
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(
                                size.width.toInt().coerceAtLeast(1),
                                size.height.toInt().coerceAtLeast(1)
                            )
                        )
                    }

                    // In-progress stroke, drawn straight to the canvas.
                    liveStroke?.let { stroke ->
                        drawLiveStroke(stroke, size.width, size.height)
                    }

                    // Stickers.
                    stickers.forEachIndexed { index, sticker ->
                        drawStickerGlyph(
                            sticker = sticker,
                            width = size.width,
                            height = size.height,
                            selected = index == selectedSticker &&
                                studioMode == StudioMode.STICKERS
                        )
                    }

                    // Radial vignette overlay.
                    if (tone.vignette > 0.001f) {
                        val strength = tone.vignette.coerceIn(0f, 1f)
                        val tint = Color(tone.vignetteColor)
                        val radius = (maxOf(size.width, size.height) * 0.72f)
                            .coerceAtLeast(1f)
                        drawRect(
                            brush = GradientBrush.radialGradient(
                                colorStops = arrayOf(
                                    tone.vignetteRadius.coerceIn(0f, 1f) to Color.Transparent,
                                    1f to tint.copy(alpha = strength)
                                ),
                                center = Offset(size.width / 2f, size.height / 2f),
                                radius = radius
                            )
                        )
                    }
                }

                // Text overlays (still draggable).
                uiState.overlays.forEach { overlay ->
                    val isSelected = overlay.id == uiState.selectedOverlayId
                    val fontSize = with(density) { (overlay.sizeFraction * canvasWidthPx).toSp() }

                    Text(
                        text = overlay.text,
                        color = overlay.color,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = fontSize),
                        modifier = Modifier
                            .graphicsLayer {
                                translationX = overlay.xFraction * canvasWidthPx
                                translationY = overlay.yFraction * canvasHeightPx -
                                    overlay.sizeFraction * canvasWidthPx
                            }
                            .then(
                                if (isSelected) {
                                    Modifier
                                        .background(SwatchWhite.copy(alpha = 0.10f))
                                        .padding(2.dp)
                                } else {
                                    Modifier.padding(2.dp)
                                }
                            )
                            .pointerInput(overlay.id) {
                                detectDragGestures(
                                    onDragStart = { onSelectOverlay(overlay.id) }
                                ) { change, dragAmount ->
                                    change.consume()
                                    if (canvasWidthPx > 0f && canvasHeightPx > 0f) {
                                        onMoveOverlay(
                                            overlay.id,
                                            dragAmount.x / canvasWidthPx,
                                            dragAmount.y / canvasHeightPx
                                        )
                                    }
                                }
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onSelectOverlay(overlay.id) }
                    )
                }
            }

            // ------------------------------------------------- gesture surfaces
            if (!showOriginal && studioMode == StudioMode.DRAW) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(studioMode) {
                            if (canvasWidthPx <= 0f || canvasHeightPx <= 0f) return@pointerInput
                            detectDragGestures(
                                onDragStart = { offset ->
                                    onStrokeStart(
                                        BitmapProcessor.BrushPoint(
                                            x = (offset.x / canvasWidthPx).coerceIn(0f, 1f),
                                            y = (offset.y / canvasHeightPx).coerceIn(0f, 1f)
                                        )
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    onStrokeAppend(
                                        BitmapProcessor.BrushPoint(
                                            x = (change.position.x / canvasWidthPx)
                                                .coerceIn(0f, 1f),
                                            y = (change.position.y / canvasHeightPx)
                                                .coerceIn(0f, 1f)
                                        )
                                    )
                                },
                                onDragEnd = { onStrokeFinish() },
                                onDragCancel = { onStrokeFinish() }
                            )
                        }
                )
            }

            if (!showOriginal && studioMode == StudioMode.STICKERS) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(studioMode) {
                            if (canvasWidthPx <= 0f || canvasHeightPx <= 0f) return@pointerInput
                            detectTapGestures { offset ->
                                onSelectSticker(
                                    hitTestSticker(stickers, offset, canvasWidthPx, canvasHeightPx)
                                )
                            }
                        }
                        .pointerInput(studioMode) {
                            if (canvasWidthPx <= 0f || canvasHeightPx <= 0f) return@pointerInput
                            detectTransformGestures { centroid, pan, zoom, rotation ->
                                val target = selectedSticker
                                    ?: hitTestSticker(
                                        stickers,
                                        centroid,
                                        canvasWidthPx,
                                        canvasHeightPx
                                    )
                                    ?: return@detectTransformGestures

                                onTransformSticker(
                                    target,
                                    pan.x / canvasWidthPx,
                                    pan.y / canvasHeightPx,
                                    zoom,
                                    rotation
                                )
                            }
                        }
                )
            }

            if (showOriginal) {
                Text(
                    text = "Before",
                    color = EditorSurface,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(EditorOnSurface.copy(alpha = 0.78f))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
    }
}

/**
 * Approximate colour filter for exposure + warmth so the preview reacts instantly
 * while the exact LUT grade is applied on export.
 */
private fun tonePreviewFilter(tone: BitmapProcessor.ToneMap): ColorFilter? {
    if (tone.exposure == 0f && tone.warmth == 0f) return null
    val scale = 2f.pow(tone.exposure.coerceIn(-1f, 1f) * 2f)
    val warmth = tone.warmth.coerceIn(-1f, 1f)
    val redOffset = warmth * 0.090f * 255f
    val blueOffset = -warmth * 0.090f * 255f

    return ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                scale, 0f, 0f, 0f, redOffset,
                0f, scale, 0f, 0f, 0f,
                0f, 0f, scale, 0f, blueOffset,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
}

/** Nearest sticker to [offset] within a generous touch radius, or null. */
private fun hitTestSticker(
    stickers: List<BitmapProcessor.Sticker>,
    offset: Offset,
    widthPx: Float,
    heightPx: Float
): Int? {
    var bestIndex: Int? = null
    var bestDistance = Float.MAX_VALUE

    stickers.forEachIndexed { index, sticker ->
        val dx = offset.x - sticker.xFraction * widthPx
        val dy = offset.y - sticker.yFraction * heightPx
        val distance = sqrt(dx * dx + dy * dy)
        val radius = (sticker.sizeFraction * widthPx * 0.75f).coerceAtLeast(48f)

        if (distance <= radius && distance < bestDistance) {
            bestDistance = distance
            bestIndex = index
        }
    }
    return bestIndex
}

/** Draws the in-progress stroke; the blurred neon halo only appears once committed. */
private fun DrawScope.drawLiveStroke(
    stroke: BitmapProcessor.BrushStroke,
    widthPx: Float,
    heightPx: Float
) {
    if (stroke.points.isEmpty()) return
    val strokeWidth = (stroke.widthFraction * widthPx).coerceAtLeast(1f)
    val color = Color(stroke.color).copy(alpha = stroke.alpha.coerceIn(0f, 1f))

    when (stroke.mode) {
        BitmapProcessor.BrushMode.ERASER -> {
            // A live overlay cannot CLEAR the photo, so hint the erase path weakly.
            drawLivePath(stroke.points, widthPx, heightPx, strokeWidth, color.copy(alpha = 0.35f))
        }

        BitmapProcessor.BrushMode.NEON -> {
            drawLivePath(
                stroke.points, widthPx, heightPx, strokeWidth * 2.2f, color.copy(alpha = 0.22f)
            )
            drawLivePath(
                stroke.points, widthPx, heightPx, strokeWidth * 1.1f, color.copy(alpha = 0.45f)
            )
            drawLivePath(stroke.points, widthPx, heightPx, strokeWidth * 0.5f, Color.White)
        }

        BitmapProcessor.BrushMode.NORMAL ->
            drawLivePath(stroke.points, widthPx, heightPx, strokeWidth, color)
    }
}

private fun DrawScope.drawLivePath(
    points: List<BitmapProcessor.BrushPoint>,
    widthPx: Float,
    heightPx: Float,
    strokeWidth: Float,
    color: Color
) {
    if (points.size == 1) {
        drawCircle(
            color = color,
            radius = strokeWidth / 2f,
            center = Offset(points[0].x * widthPx, points[0].y * heightPx)
        )
        return
    }

    val path = ComposePath()
    path.moveTo(points[0].x * widthPx, points[0].y * heightPx)
    var previousX = points[0].x * widthPx
    var previousY = points[0].y * heightPx

    for (index in 1 until points.size) {
        val x = points[index].x * widthPx
        val y = points[index].y * heightPx
        path.quadraticBezierTo(previousX, previousY, (previousX + x) / 2f, (previousY + y) / 2f)
        previousX = x
        previousY = y
    }
    path.lineTo(previousX, previousY)

    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

/** Mirrors `BitmapProcessor.drawStickers` so preview and export agree. */
private fun DrawScope.drawStickerGlyph(
    sticker: BitmapProcessor.Sticker,
    width: Float,
    height: Float,
    selected: Boolean
) {
    if (sticker.text.isBlank()) return

    val textSize = (sticker.sizeFraction * width).coerceAtLeast(1f)
    val paint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
        this.textSize = textSize
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        alpha = (sticker.alpha.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        color = android.graphics.Color.WHITE
        setShadowLayer(textSize * 0.08f, textSize * 0.02f, textSize * 0.02f, 0x55000000)
    }

    val centerX = sticker.xFraction * width
    val centerY = sticker.yFraction * height
    val textWidth = paint.measureText(sticker.text)

    val native = drawContext.canvas.nativeCanvas
    native.save()
    native.rotate(sticker.rotationDegrees, centerX, centerY)
    native.drawText(sticker.text, centerX - textWidth / 2f, centerY + textSize * 0.35f, paint)
    native.restore()

    if (selected) {
        drawRect(
            color = Color.White.copy(alpha = 0.85f),
            topLeft = Offset(centerX - textWidth / 2f - 6f, centerY - textSize * 0.62f),
            size = Size(textWidth + 12f, textSize * 1.28f),
            style = Stroke(width = 2f)
        )
    }
}

// -------------------------------------------------------------- tool panels

@Composable
private fun EditorToolPanels(
    state: EditorUiState,
    viewModel: EditorViewModel,
    previewModel: Any?,
    studioMode: StudioMode,
    onStudioModeChange: (StudioMode) -> Unit,
    brushSettings: BrushSettings,
    onBrushSettingsChange: (BrushSettings) -> Unit,
    tone: BitmapProcessor.ToneMap,
    onToneChange: (BitmapProcessor.ToneMap) -> Unit,
    brushStrokes: SnapshotStateList<BitmapProcessor.BrushStroke>,
    liveStrokeActive: Boolean,
    stickers: SnapshotStateList<BitmapProcessor.Sticker>,
    selectedSticker: Int?,
    onAddSticker: (String) -> Unit,
    onDeleteSticker: () -> Unit,
    onSelectSticker: (Int?) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(EditorSurfaceElevated)
            .padding(top = 8.dp, bottom = 10.dp)
    ) {
        HorizontalDivider(color = EditorDivider, thickness = 1.dp)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(ToolPanelHeight)
                .padding(top = 8.dp)
        ) {
            when (studioMode) {
                StudioMode.DRAW -> DrawPanel(
                    settings = brushSettings,
                    onChange = onBrushSettingsChange,
                    strokeCount = brushStrokes.size,
                    liveStrokeActive = liveStrokeActive,
                    onUndoStroke = {
                        if (brushStrokes.isNotEmpty()) {
                            brushStrokes.removeAt(brushStrokes.lastIndex)
                        }
                    },
                    onClear = { brushStrokes.clear() }
                )

                StudioMode.STICKERS -> StickerPanel(
                    stickers = stickers,
                    selectedSticker = selectedSticker,
                    onAdd = onAddSticker,
                    onDelete = onDeleteSticker,
                    onSelect = onSelectSticker
                )

                StudioMode.NONE -> when (state.activeTool) {
                    EditorTool.ADJUST -> ExtendedAdjustPanel(
                        adjustments = state.adjustments,
                        tone = tone,
                        onBrightness = viewModel::setBrightness,
                        onContrast = viewModel::setContrast,
                        onSaturation = viewModel::setSaturation,
                        onToneChange = onToneChange
                    )

                    EditorTool.FILTERS -> FilterThumbnailPanel(
                        previewModel = previewModel,
                        selected = state.filter,
                        onSelect = viewModel::selectFilter
                    )

                    EditorTool.CROP -> CropPanel(
                        aspect = state.cropAspect,
                        onAspect = viewModel::applyCropAspect,
                        onRotateLeft = { viewModel.rotateBy(-90) },
                        onRotateRight = { viewModel.rotateBy(90) }
                    )

                    EditorTool.TEXT -> {
                        val selected =
                            state.overlays.firstOrNull { it.id == state.selectedOverlayId }
                        TextPanel(
                            selectedColor = selected?.color ?: TextSwatches.first(),
                            selectedSize = selected?.sizeFraction ?: 0.08f,
                            hasSelection = selected != null,
                            onColorSelected = viewModel::updateSelectedOverlayColor,
                            onSizeChanged = viewModel::updateSelectedOverlaySize,
                            onAdd = viewModel::addOverlay,
                            onDelete = { selected?.let { viewModel.deleteOverlay(it.id) } }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        StudioToolRow(
            studioMode = studioMode,
            onStudioModeChange = onStudioModeChange
        )

        EditorToolBar(
            activeTool = state.activeTool,
            onToolSelected = { tool ->
                onStudioModeChange(StudioMode.NONE)
                viewModel.selectTool(tool)
            }
        )
    }
}

/** Draw / Stickers launcher row, kept separate from the core tool tabs. */
@Composable
private fun StudioToolRow(
    studioMode: StudioMode,
    onStudioModeChange: (StudioMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StudioChip(
            icon = Icons.Filled.Brush,
            label = "Draw",
            active = studioMode == StudioMode.DRAW,
            onClick = { onStudioModeChange(StudioMode.DRAW) }
        )
        StudioChip(
            icon = Icons.Filled.EmojiEmotions,
            label = "Stickers",
            active = studioMode == StudioMode.STICKERS,
            onClick = { onStudioModeChange(StudioMode.STICKERS) }
        )
    }
}

@Composable
private fun StudioChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val tint = if (active) MaterialTheme.colorScheme.primary else EditorOnSurfaceMuted
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else Color.Transparent
            )
            .border(
                width = 1.dp,
                color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                else EditorDivider,
                shape = RoundedCornerShape(50)
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = tint)
    }
}

@Composable
private fun EditorToolBar(
    activeTool: EditorTool,
    onToolSelected: (EditorTool) -> Unit
) {
    val toolIcons: Map<EditorTool, ImageVector> = mapOf(
        EditorTool.CROP to Icons.Filled.Crop,
        EditorTool.ADJUST to Icons.Filled.Tune,
        EditorTool.FILTERS to Icons.Filled.FilterVintage,
        EditorTool.TEXT to Icons.Filled.TextFields
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        EditorTool.entries.forEach { tool ->
            val isActive = tool == activeTool
            val tint = if (isActive) MaterialTheme.colorScheme.primary else EditorOnSurfaceMuted

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        else Color.Transparent
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onToolSelected(tool) }
                    .padding(horizontal = 14.dp, vertical = 5.dp)
            ) {
                Icon(
                    imageVector = toolIcons.getValue(tool),
                    contentDescription = stringResource(tool.labelRes),
                    tint = tint,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(tool.labelRes),
                    style = MaterialTheme.typography.labelMedium,
                    color = tint
                )
            }
        }
    }
}

// ------------------------------------------------------------- adjust panel

@Composable
private fun ExtendedAdjustPanel(
    adjustments: Adjustments,
    tone: BitmapProcessor.ToneMap,
    onBrightness: (Float) -> Unit,
    onContrast: (Float) -> Unit,
    onSaturation: (Float) -> Unit,
    onToneChange: (BitmapProcessor.ToneMap) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp)
    ) {
        PanelSectionLabel("Light")

        AdjustSlider(
            label = "Brightness",
            value = adjustments.brightness,
            range = -100f..100f,
            onChange = onBrightness
        )
        AdjustSlider(
            label = "Contrast",
            value = adjustments.contrast,
            range = -100f..100f,
            onChange = onContrast
        )
        AdjustSlider(
            label = "Exposure",
            value = tone.exposure,
            range = -1f..1f,
            onChange = { onToneChange(tone.copy(exposure = it)) }
        )
        AdjustSlider(
            label = "Warmth",
            value = tone.warmth,
            range = -1f..1f,
            onChange = { onToneChange(tone.copy(warmth = it)) }
        )

        PanelSectionLabel("Color")
        AdjustSlider(
            label = "Saturation",
            value = adjustments.saturation,
            range = -100f..100f,
            onChange = onSaturation
        )

        PanelSectionLabel("Detail")
        AdjustSlider(
            label = "Sharpness",
            value = tone.sharpness,
            range = 0f..1f,
            onChange = { onToneChange(tone.copy(sharpness = it)) }
        )
        AdjustSlider(
            label = "Vignette",
            value = tone.vignette,
            range = 0f..1f,
            onChange = { onToneChange(tone.copy(vignette = it)) }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(
                onClick = {
                    onToneChange(BitmapProcessor.ToneMap())
                    onBrightness(0f)
                    onContrast(0f)
                    onSaturation(0f)
                }
            ) {
                Text(
                    text = "Reset",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun PanelSectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = EditorOnSurfaceMuted.copy(alpha = 0.75f),
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun AdjustSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    val display: String = when {
        range.start < 0f && range.endInclusive <= 1f ->
            // Signed -100..100 style readout for exposure / warmth.
            if (value >= 0f) "+${(value * 100).toInt()}" else "${(value * 100).toInt()}"

        range.endInclusive <= 1f -> "${(value * 100).toInt()}"

        else -> value.toInt().toString()
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = EditorOnSurfaceMuted
            )
            Text(
                text = display,
                style = MaterialTheme.typography.labelMedium,
                color = EditorOnSurface
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = EditorDivider
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
        )
    }
}

// ------------------------------------------------------------- filters panel

@Composable
private fun FilterThumbnailPanel(
    previewModel: Any?,
    selected: FilterPreset,
    onSelect: (FilterPreset) -> Unit
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(FilterPreset.entries) { preset ->
            val isSelected = preset == selected
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onSelect(preset) }
                    .padding(2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(EditorSurface)
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else EditorDivider,
                            shape = RoundedCornerShape(12.dp)
                        )
                ) {
                    AsyncImage(
                        model = previewModel,
                        contentDescription = preset.displayName(),
                        contentScale = ContentScale.Crop,
                        colorFilter = presetFilter(preset),
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = preset.displayName(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isSelected) MaterialTheme.colorScheme.primary
                    else EditorOnSurfaceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Live per-preset thumbnail grade, matching the export colour matrix. */
private fun presetFilter(preset: FilterPreset): ColorFilter =
    ColorFilter.colorMatrix(
        ColorMatrix(BitmapProcessor.buildColorMatrix(Adjustments(), preset).array)
    )

private fun FilterPreset.displayName(): String =
    name.lowercase().replace('_', ' ').replaceFirstChar { it.titlecase() }

// ---------------------------------------------------------------- draw panel

@Composable
private fun DrawPanel(
    settings: BrushSettings,
    onChange: (BrushSettings) -> Unit,
    strokeCount: Int,
    liveStrokeActive: Boolean,
    onUndoStroke: () -> Unit,
    onClear: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudioChip(
                    icon = Icons.Filled.Brush,
                    label = if (settings.eraser) "Eraser" else "Brush",
                    active = settings.eraser,
                    onClick = { onChange(settings.copy(eraser = !settings.eraser)) }
                )
                StudioChip(
                    icon = Icons.Filled.FilterVintage,
                    label = "Neon",
                    active = settings.neon && !settings.eraser,
                    onClick = {
                        onChange(settings.copy(neon = !settings.neon, eraser = false))
                    }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(
                    onClick = onUndoStroke,
                    enabled = strokeCount > 0 && !liveStrokeActive
                ) {
                    Text(
                        text = "Undo",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (strokeCount > 0) MaterialTheme.colorScheme.primary
                        else EditorOnSurfaceMuted.copy(alpha = 0.4f)
                    )
                }
                TextButton(
                    onClick = onClear,
                    enabled = strokeCount > 0 && !liveStrokeActive
                ) {
                    Text(
                        text = "Clear",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (strokeCount > 0) MaterialTheme.colorScheme.primary
                        else EditorOnSurfaceMuted.copy(alpha = 0.4f)
                    )
                }
            }
        }

        AdjustSlider(
            label = "Size",
            value = settings.widthFraction,
            range = 0.005f..0.12f,
            onChange = { onChange(settings.copy(widthFraction = it)) }
        )
        AdjustSlider(
            label = "Opacity",
            value = settings.opacity,
            range = 0.05f..1f,
            onChange = { onChange(settings.copy(opacity = it)) }
        )

        Spacer(Modifier.height(4.dp))
        PanelSectionLabel("Color")

        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(BrushSwatches) { swatch ->
                val isSelected = swatch.value == settings.color.value
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else EditorDivider,
                            shape = CircleShape
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onChange(settings.copy(color = swatch, eraser = false)) }
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = if (settings.eraser) "Eraser removes brush strokes only"
            else "Drag on the photo to paint",
            style = MaterialTheme.typography.labelSmall,
            color = EditorOnSurfaceMuted
        )
        Spacer(Modifier.height(8.dp))
    }
}

// ------------------------------------------------------------- sticker panel

@Composable
private fun StickerPanel(
    stickers: SnapshotStateList<BitmapProcessor.Sticker>,
    selectedSticker: Int?,
    onAdd: (String) -> Unit,
    onDelete: () -> Unit,
    onSelect: (Int?) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (selectedSticker != null) "Selected #${selectedSticker + 1}"
                else "Tap to add · drag to move · pinch to zoom / rotate",
                style = MaterialTheme.typography.labelSmall,
                color = EditorOnSurfaceMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(
                    onClick = { onSelect(null) },
                    enabled = selectedSticker != null
                ) {
                    Text(
                        text = "Deselect",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selectedSticker != null) MaterialTheme.colorScheme.primary
                        else EditorOnSurfaceMuted.copy(alpha = 0.4f)
                    )
                }
                TextButton(onClick = onDelete, enabled = selectedSticker != null) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete sticker",
                        tint = if (selectedSticker != null) MaterialTheme.colorScheme.primary
                        else EditorOnSurfaceMuted.copy(alpha = 0.4f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        PanelSectionLabel("Emoji")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(EmojiStickers) { glyph ->
                StickerCell(glyph = glyph) { onAdd(glyph) }
            }
        }

        PanelSectionLabel("Shapes")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ShapeStickers) { glyph ->
                StickerCell(glyph = glyph) { onAdd(glyph) }
            }
        }

        if (stickers.isNotEmpty()) {
            PanelSectionLabel("On photo")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(stickers.size) { index ->
                    val isSelected = index == selectedSticker
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                } else {
                                    Color.Transparent
                                }
                            )
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                else EditorDivider,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onSelect(if (isSelected) null else index) }
                    ) {
                        Text(
                            text = stickers[index].text,
                            style = MaterialTheme.typography.titleMedium,
                            color = EditorOnSurface
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun StickerCell(glyph: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(EditorSurface)
            .border(width = 1.dp, color = EditorDivider, shape = RoundedCornerShape(10.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        Text(
            text = glyph,
            style = MaterialTheme.typography.titleLarge,
            color = EditorOnSurface,
            maxLines = 1
        )
    }
}

// ------------------------------------------------------------------ sharing

/**
 * Writes [bitmap] into the shared cache directory and launches a chooser with a
 * FileProvider content URI, granting temporary read access to the target app.
 *
 * Requires a provider in AndroidManifest.xml:
 * `<provider android:name="androidx.core.content.FileProvider"
 *   android:authorities="${applicationId}.fileprovider"
 *   android:exported="false" android:grantUriPermissions="true">`
 * with a `<cache-path name="shared_images" path="shared_images/" />` entry.
 */
private suspend fun shareBitmap(context: Context, bitmap: Bitmap): Boolean {
    val authority = "${context.packageName}.fileprovider"

    val contentUri = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, SHARED_IMAGE_DIR).apply { mkdirs() }
            val file = File(dir, "ggpic_${System.currentTimeMillis()}.jpg")
            FileOutputStream(file).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)
            }
            FileProvider.getUriForFile(context, authority, file)
        }.getOrNull()
    } ?: return false

    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, contentUri)
        clipData = ClipData.newRawUri("ggpic", contentUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    val chooser = Intent.createChooser(sendIntent, "Share image").apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    return runCatching { context.startActivity(chooser) }.isSuccess
}

// ------------------------------------------------------------------ helpers

private fun normalizeDegrees(degrees: Float): Float {
    var value = degrees % 360f
    if (value > 180f) value -= 360f
    if (value < -180f) value += 360f
    return value
}