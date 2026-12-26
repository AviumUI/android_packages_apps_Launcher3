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

package org.avium.launcher.settings

import android.graphics.Matrix
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import org.avium.launcher.module.R
import org.avium.launcher.theme.AviumCorners

/**
 * Subtle geometric inner glyphs rendered as abstract app icon contents inside the user's real
 * active desktop icon silhouette (from Wallpaper & Style / ThemeManager).
 */
private val InnerIconContentGlyphs: List<RoundedPolygon> =
    listOf(
        MaterialShapes.Clover4Leaf,
        MaterialShapes.Diamond,
        MaterialShapes.Heart,
        MaterialShapes.Sunny,
        MaterialShapes.Arch,
        MaterialShapes.Flower,
        MaterialShapes.SoftBurst,
        MaterialShapes.Pill,
        MaterialShapes.Gem,
        MaterialShapes.Cookie4Sided,
        MaterialShapes.Pentagon,
        MaterialShapes.PuffyDiamond,
    )

private fun AviumIconShapeData?.toComposeShape(): Shape {
    if (this == null) return CircleShape
    val sourcePath = this.path
    return GenericShape { size, _ ->
        if (size.width > 0f && size.height > 0f) {
            val scaled = android.graphics.Path()
            val matrix =
                Matrix().apply {
                    setScale(size.width / 100f, size.height / 100f)
                }
            sourcePath.transform(matrix, scaled)
            addPath(scaled.asComposePath())
        }
    }
}

/**
 * Top illustration matching Android 17 Settings' IllustrationPreference visual language
 * (412:300 viewport, 28dp rounded `surface` card, open-bottomed `outline` phone silhouette flush
 * to the bottom edge, calm Monet tonal restraint).
 *
 * All app icons dynamically mirror the real active desktop icon shape from Wallpaper & Style
 * (`ThemeManager`), while subtle M3E geometric polygons serve as clean abstract icon content.
 */
@Composable
@Suppress("UNUSED_PARAMETER")
internal fun AviumHomeSettingsIllustration(
    columns: Int,
    rows: Int,
    iconSizeScale: Int = 100,
    iconShape: AviumIconShapeData?,
    showLabels: Boolean,
    themedIcons: Boolean,
    showSearchBar: Boolean,
    workspaceLocked: Boolean,
    swipeDownAction: AviumSwipeDownAction,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val motionScheme = MaterialTheme.motionScheme
    val displayCols = columns.coerceIn(2, 6)
    val displayRows = 2

    val iconContainerColor by
        animateColorAsState(
            targetValue =
                if (themedIcons) colorScheme.primaryContainer else colorScheme.secondaryContainer,
            animationSpec = motionScheme.defaultEffectsSpec(),
            label = "iconTileContainerColor",
        )
    val iconGlyphColor by
        animateColorAsState(
            targetValue =
                if (themedIcons) {
                    colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                } else {
                    colorScheme.onSecondaryContainer.copy(alpha = 0.72f)
                },
            animationSpec = motionScheme.defaultEffectsSpec(),
            label = "iconTileGlyphColor",
        )

    val ambientTransition = rememberInfiniteTransition(label = "homeSettingsWeatherMotion")
    val sunSpin by
        ambientTransition.animateFloat(
            initialValue = -12f,
            targetValue = 12f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 4800, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "sunSpin",
        )

    // Exact Settings IllustrationPreference card: 412:300 aspect ratio, 28dp corners,
    // recessed `colorScheme.surface` canvas (#0C0E12 dark / #F9F9FE light).
    Surface(
        modifier = modifier.fillMaxWidth().aspectRatio(412f / 300f),
        shape = RoundedCornerShape(AviumCorners.IllustrationOuter),
        color = colorScheme.surface,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            // Open-bottomed phone outline matching Android 17 Settings vector proportions
            // (width ~72% of 412, top margin ~12.7% of 300, bold outline stroke flush to bottom).
            val outlineColor = colorScheme.outline
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth(0.718f)
                        .fillMaxHeight(0.873f),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = 5.8.dp.toPx()
                    val half = strokePx / 2f
                    val corner = 28.dp.toPx()
                    val left = half
                    val top = half
                    val right = size.width - half
                    val bottom = size.height + strokePx

                    val path =
                        Path().apply {
                            moveTo(left, bottom)
                            lineTo(left, top + corner)
                            arcTo(
                                rect = Rect(left, top, left + corner * 2f, top + corner * 2f),
                                startAngleDegrees = 180f,
                                sweepAngleDegrees = 90f,
                                forceMoveTo = false,
                            )
                            lineTo(right - corner, top)
                            arcTo(
                                rect = Rect(right - corner * 2f, top, right, top + corner * 2f),
                                startAngleDegrees = 270f,
                                sweepAngleDegrees = 90f,
                                forceMoveTo = false,
                            )
                            lineTo(right, bottom)
                        }
                    drawPath(
                        path = path,
                        color = outlineColor,
                        style = Stroke(width = strokePx, cap = StrokeCap.Butt),
                    )
                }

                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(start = 24.dp, end = 24.dp, top = 26.dp, bottom = 12.dp)
                            .animateContentSize(animationSpec = motionScheme.defaultSpatialSpec()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Authentic Home Screen top header: clean At-a-Glance lines + single primary focal widget
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .width(88.dp)
                                        .height(10.dp)
                                        .clip(CircleShape)
                                        .background(colorScheme.primary),
                            )
                            Box(
                                modifier =
                                    Modifier
                                        .width(56.dp)
                                        .height(7.dp)
                                        .clip(CircleShape)
                                        .background(colorScheme.secondaryContainer),
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        AnimatedContent(
                            targetState = workspaceLocked,
                            transitionSpec = {
                                (scaleIn(motionScheme.fastSpatialSpec(), initialScale = 0.78f) +
                                    fadeIn(motionScheme.fastEffectsSpec())) togetherWith
                                    (scaleOut(motionScheme.fastSpatialSpec(), targetScale = 0.78f) +
                                        fadeOut(motionScheme.fastEffectsSpec()))
                            },
                            label = "homeHeaderStatusWidget",
                        ) { locked ->
                            if (locked) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(34.dp)
                                            .clip(MaterialShapes.Cookie6Sided.toShape())
                                            .background(colorScheme.primary),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription =
                                            stringResource(R.string.avium_settings_preview_locked),
                                        tint = colorScheme.onPrimary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(colorScheme.primary),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .size(16.dp)
                                                .graphicsLayer { rotationZ = sunSpin }
                                                .clip(MaterialShapes.Sunny.toShape())
                                                .background(colorScheme.onPrimary),
                                    )
                                }
                            }
                        }
                    }

                    // Spacious home icon grid: outer shape strictly follows live Wallpaper & Style
                    // icon shape, while inner content displays clean M3E geometric glyphs.
                    val baseIconSize: Dp =
                        when {
                            showSearchBar && displayCols >= 6 -> 27.dp
                            showSearchBar && displayCols == 5 -> 30.dp
                            showSearchBar && displayCols == 4 -> 34.dp
                            showSearchBar -> 38.dp
                            displayCols >= 6 -> 29.dp
                            displayCols == 5 -> 34.dp
                            displayCols == 4 -> 40.dp
                            displayCols == 3 -> 44.dp
                            else -> 46.dp
                        }
                    val clampedScale = 1f + ((iconSizeScale.coerceIn(80, 120) - 100) * 0.0075f)
                    val iconSize by
                        animateDpAsState(
                            targetValue = baseIconSize * clampedScale,
                            animationSpec = motionScheme.fastSpatialSpec(),
                            label = "previewIconSize",
                        )
                    val rowGap: Dp =
                        when {
                            showSearchBar -> 10.dp
                            showLabels -> 12.dp
                            else -> 16.dp
                        }

                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        AnimatedContent(
                            targetState = iconShape,
                            transitionSpec = {
                                fadeIn(motionScheme.fastEffectsSpec()) togetherWith
                                    fadeOut(motionScheme.fastEffectsSpec())
                            },
                            label = "desktopIconShapeTransition",
                            modifier = Modifier.fillMaxWidth(),
                        ) { targetShapeData ->
                            val desktopIconShape =
                                remember(targetShapeData) { targetShapeData.toComposeShape() }
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(rowGap),
                            ) {
                            repeat(displayRows) { rowIndex ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    repeat(displayCols) { colIndex ->
                                        val idx = rowIndex * displayCols + colIndex
                                        val glyph =
                                            InnerIconContentGlyphs[
                                                idx % InnerIconContentGlyphs.size,
                                            ]

                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .size(iconSize)
                                                        .clip(desktopIconShape)
                                                        .background(iconContainerColor),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .size(iconSize * 0.44f)
                                                            .clip(glyph.toShape())
                                                            .background(iconGlyphColor),
                                                )
                                            }
                                            AnimatedVisibility(
                                                visible = showLabels,
                                                enter = fadeIn(motionScheme.fastEffectsSpec()),
                                                exit = fadeOut(motionScheme.fastEffectsSpec()),
                                            ) {
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .width(iconSize * 0.56f)
                                                            .height(3.dp)
                                                            .clip(CircleShape)
                                                            .background(
                                                                colorScheme.outlineVariant.copy(
                                                                    alpha = 0.72f,
                                                                ),
                                                            ),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }

                    // Bottom dock search bar pill: shown only when QSB on home screen is enabled
                    AnimatedVisibility(
                        visible = showSearchBar,
                        enter =
                            expandVertically(motionScheme.fastSpatialSpec()) +
                                fadeIn(motionScheme.fastEffectsSpec()),
                        exit =
                            shrinkVertically(motionScheme.fastSpatialSpec()) +
                                fadeOut(motionScheme.fastEffectsSpec()),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(22.dp)
                                    .clip(CircleShape)
                                    .background(colorScheme.surfaceContainerHighest)
                                    .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(colorScheme.primary),
                                )
                                Box(
                                    modifier =
                                        Modifier
                                            .width(46.dp)
                                            .height(4.dp)
                                            .clip(CircleShape)
                                            .background(colorScheme.onSurfaceVariant.copy(alpha = 0.35f)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
