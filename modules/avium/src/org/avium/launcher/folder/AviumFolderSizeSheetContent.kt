/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.avium.launcher.folder

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.function.IntPredicate
import org.avium.launcher.module.R
import org.avium.launcher.theme.AviumLauncherTheme

private data class FolderSizeCardModel(val spanX: Int, val spanY: Int)

/**
 * Dynamic-color Material 3 Expressive bottom sheet for selecting folder dimensions, featuring
 * a clean Drag Handle, mini proportional grid previews, and morphing corner radii on selection.
 */
@Composable
fun AviumFolderSizeSheetScreen(
    title: String,
    spanXs: IntArray,
    spanYs: IntArray,
    selectedIndex: Int,
    onSelected: IntPredicate,
) {
    AviumLauncherTheme {
        val colorScheme = MaterialTheme.colorScheme
        val motionScheme = MaterialTheme.motionScheme
        val haptic = LocalHapticFeedback.current
        val options =
            remember(spanXs, spanYs) {
                spanXs.indices.map { index -> FolderSizeCardModel(spanXs[index], spanYs[index]) }
            }
        var currentSelected by remember(selectedIndex, options) { mutableIntStateOf(selectedIndex) }

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(
                        color = colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    )
                    .navigationBarsPadding()
                    .padding(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Material 3 standard Drag Handle
            Box(
                modifier =
                    Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(colorScheme.outlineVariant)
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = title,
                style =
                    MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                    ),
                color = colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.avium_folder_size_sheet_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(18.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                contentPadding = PaddingValues(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                userScrollEnabled = options.size > 9,
            ) {
                itemsIndexed(options) { index, option ->
                    val isSelected = index == currentSelected
                    FolderSizeMorphTile(
                        spanX = option.spanX,
                        spanY = option.spanY,
                        isSelected = isSelected,
                        onClick = {
                            if (onSelected.test(index)) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentSelected = index
                            }
                        },
                        motionScheme = motionScheme,
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderSizeMorphTile(
    spanX: Int,
    spanY: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
    motionScheme: androidx.compose.material3.MotionScheme,
) {
    val colorScheme = MaterialTheme.colorScheme
    val cornerRadius by
        animateDpAsState(
            targetValue = if (isSelected) 24.dp else 16.dp,
            animationSpec = motionScheme.fastSpatialSpec(),
            label = "folderTileCorner",
        )
    val containerColor by
        animateColorAsState(
            targetValue =
                if (isSelected) colorScheme.primaryContainer else colorScheme.surfaceBright,
            animationSpec = motionScheme.fastEffectsSpec(),
            label = "folderTileBg",
        )
    val contentColor by
        animateColorAsState(
            targetValue =
                if (isSelected) colorScheme.onPrimaryContainer else colorScheme.onSurface,
            animationSpec = motionScheme.fastEffectsSpec(),
            label = "folderTileFg",
        )
    val borderColor by
        animateColorAsState(
            targetValue =
                if (isSelected) colorScheme.primary
                else colorScheme.outlineVariant.copy(alpha = 0.55f),
            animationSpec = motionScheme.fastEffectsSpec(),
            label = "folderTileBorder",
        )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        border = BorderStroke(if (isSelected) 2.dp else 1.dp, borderColor),
        modifier =
            Modifier
                .fillMaxWidth()
                .height(86.dp)
                .semantics {
                    role = Role.RadioButton
                    selected = isSelected
                },
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            MiniFolderProportionDiagram(
                spanX = spanX,
                spanY = spanY,
                isSelected = isSelected,
            )
            Text(
                text = "${spanX}×${spanY}",
                style =
                    MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    ),
                color = contentColor,
                maxLines = 1,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun MiniFolderProportionDiagram(
    spanX: Int,
    spanY: Int,
    isSelected: Boolean,
) {
    val colorScheme = MaterialTheme.colorScheme
    val isSingle = spanX == 1 && spanY == 1
    val maxDim = maxOf(spanX, spanY, 2).toFloat()
    val boxW = if (isSingle) 22.dp else (36.dp * (spanX / maxDim).coerceIn(0.44f, 1f))
    val boxH = if (isSingle) 22.dp else (36.dp * (spanY / maxDim).coerceIn(0.44f, 1f))
    val cardColor =
        if (isSelected) colorScheme.primary.copy(alpha = 0.24f)
        else colorScheme.secondaryContainer.copy(alpha = 0.72f)
    val dotColor =
        if (isSelected) colorScheme.primary else colorScheme.onSecondaryContainer.copy(alpha = 0.70f)
    val dotCols = if (isSingle) 2 else spanX.coerceAtMost(3)
    val dotRows = if (isSingle) 2 else spanY.coerceAtMost(3)
    val dotSize =
        when {
            isSingle -> 4.dp
            dotCols >= 3 || dotRows >= 3 -> 3.5.dp
            else -> 4.5.dp
        }
    val dotGap = if (isSingle || dotCols >= 3 || dotRows >= 3) 2.dp else 2.5.dp

    Box(
        modifier = Modifier.size(38.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(width = boxW, height = boxH)
                    .clip(RoundedCornerShape(if (isSingle) 9.dp else 8.dp))
                    .background(cardColor)
                    .padding(3.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(dotGap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                repeat(dotRows) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(dotGap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        repeat(dotCols) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(dotSize)
                                        .clip(CircleShape)
                                        .background(dotColor)
                            )
                        }
                    }
                }
            }
        }
    }
}
