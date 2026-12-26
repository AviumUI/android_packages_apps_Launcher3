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

package org.avium.launcher.extras

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.avium.launcher.module.R
import org.avium.launcher.settings.AviumIconShapeData
import org.avium.launcher.theme.AviumLauncherTheme

data class AviumHiddenSpaceState(
    val visible: Boolean = false,
    val hiddenApps: List<AviumHiddenAppEntry> = emptyList(),
    val iconShape: AviumIconShapeData? = null,
)

interface AviumHiddenSpaceCallbacks {
    fun onLaunchApp(entry: AviumHiddenAppEntry)
    fun onOpenManage()
    fun onDismiss()
    fun onDismissAnimationFinished()
}

@Composable
fun AviumHiddenSpaceOverlay(
    state: AviumHiddenSpaceState,
    callbacks: AviumHiddenSpaceCallbacks,
) {
    AviumLauncherTheme {
        val colorScheme = MaterialTheme.colorScheme
        val haptic = LocalHapticFeedback.current
        val scaleAnim = remember { Animatable(0.90f) }
        val alphaAnim = remember { Animatable(0f) }
        val defaultEffects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        val defaultSpatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        val fastSpatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
        val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

        var hasBeenShown by remember { mutableStateOf(false) }

        LaunchedEffect(state.visible) {
            if (state.visible) {
                hasBeenShown = true
                launch { alphaAnim.animateTo(1f, defaultEffects) }
                scaleAnim.animateTo(1f, defaultSpatial)
            } else if (hasBeenShown) {
                launch { scaleAnim.animateTo(0.92f, fastSpatial) }
                alphaAnim.animateTo(0f, fastEffects)
                callbacks.onDismissAnimationFinished()
            }
        }

        val backdropInteraction = remember { MutableInteractionSource() }
        val cardInteraction = remember { MutableInteractionSource() }

        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.24f * alphaAnim.value))
                    .clickable(
                        interactionSource = backdropInteraction,
                        indication = null,
                        onClick = callbacks::onDismiss,
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp)
                        .graphicsLayer {
                            alpha = alphaAnim.value.coerceIn(0f, 1f)
                            scaleX = scaleAnim.value
                            scaleY = scaleAnim.value
                        }
                        .clickable(
                            interactionSource = cardInteraction,
                            indication = null,
                            onClick = {},
                        ),
                shape = RoundedCornerShape(28.dp),
                color = colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
                shadowElevation = 12.dp,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.VisibilityOff,
                                contentDescription = null,
                                tint = colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.avium_hidden_space_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSurface,
                            )
                            Text(
                                text =
                                    if (state.hiddenApps.isEmpty()) {
                                        stringResource(R.string.avium_hidden_space_empty_subtitle)
                                    } else {
                                        stringResource(
                                            R.string.avium_hidden_apps_count_summary,
                                            state.hiddenApps.size,
                                        )
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalIconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                callbacks.onOpenManage()
                            },
                            shape = CircleShape,
                            colors =
                                IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = colorScheme.secondaryContainer,
                                    contentColor = colorScheme.onSecondaryContainer,
                                ),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription =
                                    stringResource(R.string.avium_hidden_space_manage),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        FilledTonalIconButton(
                            onClick = callbacks::onDismiss,
                            shape = CircleShape,
                            colors =
                                IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = colorScheme.surfaceContainerHighest,
                                    contentColor = colorScheme.onSurfaceVariant,
                                ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription =
                                    stringResource(R.string.avium_settings_navigate_up),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    if (state.hiddenApps.isEmpty()) {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp, horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = stringResource(R.string.avium_hidden_space_empty_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            FilledTonalButton(
                                onClick = callbacks::onOpenManage,
                                shape = CircleShape,
                            ) {
                                Text(text = stringResource(R.string.avium_hidden_space_add_cta))
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                            contentPadding = PaddingValues(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(
                                items = state.hiddenApps,
                                key = { it.storageKey },
                            ) { entry ->
                                Column(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable {
                                                haptic.performHapticFeedback(
                                                    HapticFeedbackType.TextHandleMove,
                                                )
                                                callbacks.onLaunchApp(entry)
                                            }
                                            .padding(vertical = 6.dp, horizontal = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    AviumDrawableIcon(
                                        drawable = entry.icon,
                                        contentDescription = entry.label,
                                        size = 50.dp,
                                        iconShape = state.iconShape,
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = entry.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
