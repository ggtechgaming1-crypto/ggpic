package com.ggtech.ggpic.ui.editor

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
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

@Composable
fun EditorScreen(
    imageUri: Uri?,
    onClose: () -> Unit,
    viewModel: EditorViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(imageUri) {
        imageUri?.let(viewModel::loadImage)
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
                onClose = onClose,
                onReset = viewModel::resetAll,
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
                        onSelectOverlay = viewModel::selectOverlay,
                        onMoveOverlay = viewModel::moveOverlay
                    )
                }
            }

            EditorToolPanels(state = state, viewModel = viewModel)
        }
    }
}

// ----------------------------------------------------------------- top bar

@Composable
private fun EditorTopBar(
    isSaving: Boolean,
    onClose: () -> Unit,
    onReset: () -> Unit,
    onSave: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = stringResource(R.string.editor_close),
                tint = EditorOnSurface
            )
        }

        Text(
            text = stringResource(R.string.editor_title),
            style = MaterialTheme.typography.titleMedium,
            color = EditorOnSurface,
            modifier = Modifier.weight(1f)
        )

        IconButton(onClick = onReset) {
            Icon(
                imageVector = Icons.Filled.Refresh,
                contentDescription = stringResource(R.string.editor_reset),
                tint = EditorOnSurfaceMuted
            )
        }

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
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

// ------------------------------------------------------------------ canvas

@Composable
private fun EditorCanvas(
    uiState: EditorUiState,
    fallbackUri: Uri,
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

        Box(modifier = Modifier.fillMaxSize()) {
            val bitmap = uiState.preview
            if (bitmap != null) {
                AsyncImage(
                    model = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                AsyncImage(
                    model = fallbackUri,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }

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
                                (overlay.sizeFraction * canvasWidthPx)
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
    }
}

// -------------------------------------------------------------- tool panels

@Composable
private fun EditorToolPanels(
    state: EditorUiState,
    viewModel: EditorViewModel
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(EditorSurfaceElevated)
            .padding(top = 8.dp, bottom = 12.dp)
    ) {
        HorizontalDivider(color = EditorDivider, thickness = 1.dp)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .padding(top = 8.dp)
        ) {
            when (state.activeTool) {
                EditorTool.ADJUST -> AdjustPanel(
                    adjustments = state.adjustments,
                    onBrightness = viewModel::setBrightness,
                    onContrast = viewModel::setContrast,
                    onSaturation = viewModel::setSaturation
                )

                EditorTool.FILTERS -> FiltersPanel(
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
                    val selected = state.overlays.firstOrNull { it.id == state.selectedOverlayId }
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

        Spacer(Modifier.height(4.dp))

        EditorToolBar(
            activeTool = state.activeTool,
            onToolSelected = viewModel::selectTool
        )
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
            .padding(horizontal = 8.dp, vertical = 6.dp),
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
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = toolIcons.getValue(tool),
                    contentDescription = stringResource(tool.labelRes),
                    tint = tint,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(tool.labelRes),
                    style = MaterialTheme.typography.labelMedium,
                    color = tint
                )
            }
        }
    }
}