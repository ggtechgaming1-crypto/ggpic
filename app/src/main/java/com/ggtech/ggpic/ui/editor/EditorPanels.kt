package com.ggtech.ggpic.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ggtech.ggpic.R
import com.ggtech.ggpic.ui.theme.EditorDivider
import com.ggtech.ggpic.ui.theme.EditorOnSurface
import com.ggtech.ggpic.ui.theme.EditorOnSurfaceMuted
import com.ggtech.ggpic.ui.theme.EditorSurfaceElevated
import com.ggtech.ggpic.ui.theme.TextSwatches
import kotlin.math.roundToInt

// ------------------------------------------------------------------ ADJUST

@Composable
fun AdjustPanel(
    adjustments: Adjustments,
    onBrightness: (Float) -> Unit,
    onContrast: (Float) -> Unit,
    onSaturation: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
    ) {
        SliderRow(
            label = stringResource(R.string.adjust_brightness),
            value = adjustments.brightness,
            onValueChange = onBrightness
        )
        SliderRow(
            label = stringResource(R.string.adjust_contrast),
            value = adjustments.contrast,
            onValueChange = onContrast
        )
        SliderRow(
            label = stringResource(R.string.adjust_saturation),
            value = adjustments.saturation,
            onValueChange = onSaturation
        )
    }
}

@Composable
private fun SliderRow(label: String, value: Float, onValueChange: (Float) -> Unit) {
    Column(modifier = Modifier.padding(vertical = 2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = EditorOnSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = value.roundToInt().toString(),
                style = MaterialTheme.typography.labelMedium,
                color = EditorOnSurfaceMuted
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = -100f..100f,
            modifier = Modifier.height(34.dp),
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = EditorOnSurfaceMuted.copy(alpha = 0.35f)
            )
        )
    }
}

// ----------------------------------------------------------------- FILTERS

@Composable
fun FiltersPanel(
    selected: FilterPreset,
    onSelect: (FilterPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(horizontal = 20.dp)
    ) {
        items(items = FilterPreset.entries, key = { it.name }) { preset ->
            val isSelected = preset == selected
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(74.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onSelect(preset) }
            ) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary
                            else EditorSurfaceElevated
                        )
                        .then(
                            if (isSelected) {
                                Modifier.border(
                                    2.dp,
                                    MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.6f),
                                    RoundedCornerShape(16.dp)
                                )
                            } else {
                                Modifier
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(preset.labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                        else EditorOnSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

// -------------------------------------------------------------------- CROP

@Composable
fun CropPanel(
    aspect: CropAspect,
    onAspect: (CropAspect) -> Unit,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CropAspect.entries.forEach { entry ->
                val isSelected = entry == aspect
                AssistChip(
                    onClick = { onAspect(entry) },
                    label = { Text(stringResource(entry.labelRes)) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = if (isSelected) MaterialTheme.colorScheme.primary
                        else EditorSurfaceElevated,
                        labelColor = if (isSelected) MaterialTheme.colorScheme.onPrimary
                        else EditorOnSurface
                    )
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onRotateLeft,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EditorSurfaceElevated,
                    contentColor = EditorOnSurface
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.RotateLeft,
                    contentDescription = stringResource(R.string.crop_rotate_left),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.crop_rotate_left))
            }
            Button(
                onClick = onRotateRight,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EditorSurfaceElevated,
                    contentColor = EditorOnSurface
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.RotateRight,
                    contentDescription = stringResource(R.string.crop_rotate_right),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.crop_rotate_right))
            }
        }

        Spacer(Modifier.height(10.dp))

        Text(
            text = stringResource(R.string.crop_hint),
            style = MaterialTheme.typography.labelMedium,
            color = EditorOnSurfaceMuted
        )

        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(EditorDivider)
        )
    }
}

// -------------------------------------------------------------------- TEXT

@Composable
fun TextPanel(
    selectedColor: Color,
    selectedSize: Float,
    hasSelection: Boolean,
    onColorSelected: (Color) -> Unit,
    onSizeChanged: (Float) -> Unit,
    onAdd: (String, Color, Float) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    var input by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(selectedColor) }
    var size by remember { mutableFloatStateOf(selectedSize) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
    ) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = {
                Text(text = stringResource(R.string.text_hint), color = EditorOnSurfaceMuted)
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = EditorOnSurface,
                unfocusedTextColor = EditorOnSurface,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = EditorDivider,
                cursorColor = MaterialTheme.colorScheme.primary
            )
        )

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextSwatches.forEach { swatch ->
                val isSelected = swatch == color
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .then(
                            if (isSelected) {
                                Modifier.border(
                                    2.dp,
                                    MaterialTheme.colorScheme.primary,
                                    CircleShape
                                )
                            } else {
                                Modifier.border(1.dp, EditorDivider, CircleShape)
                            }
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            color = swatch
                            onColorSelected(swatch)
                        }
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.text_size),
                style = MaterialTheme.typography.labelMedium,
                color = EditorOnSurfaceMuted
            )
            Slider(
                value = size,
                onValueChange = {
                    size = it
                    if (hasSelection) onSizeChanged(it)
                },
                valueRange = 0.03f..0.20f,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary
                )
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = {
                    if (input.isNotBlank()) {
                        onAdd(input, color, size)
                        input = ""
                    }
                },
                enabled = input.isNotBlank(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.text_add))
            }
            if (hasSelection) {
                TextButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.text_delete),
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }
    }
}