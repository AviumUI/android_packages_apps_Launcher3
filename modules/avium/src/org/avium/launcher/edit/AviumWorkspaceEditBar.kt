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

package org.avium.launcher.edit

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.avium.launcher.module.R
import org.avium.launcher.theme.AviumLauncherTheme
import org.avium.motion.blur.AviumBlurPolicy
import org.avium.motion.blur.rememberAviumAsyncBlurState
import org.avium.motion.blur.rememberCrossWindowBlurEnabled

data class AviumWorkspaceEditState(
    val visible: Boolean = true,
    val workspaceLocked: Boolean = false,
    val blurEnabled: Boolean = true,
)

interface AviumWorkspaceEditCallbacks {
    fun onWallpaper()
    fun onWidgets()
    fun onToggleWorkspaceLock()
    fun onSettings()
    fun onDismiss()
    fun onDismissAnimationFinished()
    fun onBlurDepthChanged(depthFraction: Float)
}

@Composable
fun AviumWorkspaceEditOverlay(
    state: AviumWorkspaceEditState,
    callbacks: AviumWorkspaceEditCallbacks,
) {
    AviumLauncherTheme {
        val colorScheme = MaterialTheme.colorScheme
        val motionScheme = MaterialTheme.motionScheme
        val haptic = LocalHapticFeedback.current

        val context = LocalContext.current
        val crossWindowBlurEnabled by rememberCrossWindowBlurEnabled()
        val blurEnabled =
            crossWindowBlurEnabled &&
                remember(context, state.blurEnabled, crossWindowBlurEnabled) {
                    AviumBlurPolicy.isLauncherBlurEffective(context, state.blurEnabled)
                }
        // Drive 0..100 virtual units through AviumBlurMotion's 120Hz chase spring + focus curve
        // and map to DepthController's 0..0.22 wallpaper blur+zoom range (~67% soft frosted blur).
        val targetUnits = if (state.visible && blurEnabled) 100f else 0f
        val latestTargetUnits by rememberUpdatedState(targetUnits)
        val latestTargetScrim by rememberUpdatedState(if (state.visible) 0.14f else 0f)
        val asyncBlur =
            rememberAviumAsyncBlurState(
                targetRadiusPx = { latestTargetUnits },
                targetScrimAlpha = { latestTargetScrim },
                maxRadiusPx = { 100f },
            )

        val currentDepth = (asyncBlur.radiusPx.floatValue / 100f).coerceIn(0f, 1f) * 0.22f
        LaunchedEffect(currentDepth) {
            callbacks.onBlurDepthChanged(currentDepth)
        }

        // Track lock toggle pulse so the top status pill appears transiently on user toggle
        var hasToggledLock by remember { mutableStateOf(false) }
        var lockBannerToken by remember { mutableIntStateOf(0) }
        var showTransientBanner by remember { mutableStateOf(false) }
        LaunchedEffect(lockBannerToken) {
            if (lockBannerToken > 0) {
                showTransientBanner = true
                delay(1600L)
                showTransientBanner = false
            }
        }

        // Notify host once close animation settles so DragLayer view can be removed cleanly
        LaunchedEffect(state.visible) {
            if (!state.visible) {
                delay(240L)
                callbacks.onDismissAnimationFinished()
            }
        }

        val showTopStatusPill = state.visible && (state.workspaceLocked || showTransientBanner)
        val toolbarCd = stringResource(R.string.avium_edit_toolbar_cd)

        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = asyncBlur.scrimAlpha.floatValue))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { callbacks.onDismiss() },
                    ),
        ) {
            // Top expressive lock-state indicator pill
            AnimatedVisibility(
                visible = showTopStatusPill,
                enter =
                    slideInVertically(
                        animationSpec = motionScheme.defaultSpatialSpec(),
                        initialOffsetY = { -it },
                    ) + fadeIn(animationSpec = motionScheme.fastEffectsSpec()),
                exit =
                    slideOutVertically(
                        animationSpec = motionScheme.fastSpatialSpec(),
                        targetOffsetY = { -it },
                    ) + fadeOut(animationSpec = motionScheme.fastEffectsSpec()),
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(top = 14.dp),
            ) {
                val pillContainerColor =
                    when {
                        state.workspaceLocked ->
                            if (blurEnabled) colorScheme.tertiaryContainer.copy(alpha = 0.88f)
                            else colorScheme.tertiaryContainer
                        blurEnabled -> colorScheme.surfaceContainerHigh.copy(alpha = 0.84f)
                        else -> colorScheme.surfaceContainerHigh
                    }
                Surface(
                    shape = CircleShape,
                    color = pillContainerColor,
                    shadowElevation = if (blurEnabled) 2.dp else 4.dp,
                    modifier =
                        Modifier.border(
                            width = 1.dp,
                            color =
                                colorScheme.outlineVariant.copy(
                                    alpha = if (blurEnabled) 0.40f else 0.30f,
                                ),
                            shape = CircleShape,
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(22.dp)
                                    .clip(MaterialShapes.Cookie6Sided.toShape())
                                    .background(
                                        if (state.workspaceLocked) colorScheme.tertiary
                                        else colorScheme.primaryContainer,
                                    ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector =
                                    if (state.workspaceLocked) Icons.Rounded.Lock
                                    else Icons.Rounded.LockOpen,
                                contentDescription = null,
                                tint =
                                    if (state.workspaceLocked) colorScheme.onTertiary
                                    else colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text =
                                stringResource(
                                    if (state.workspaceLocked) {
                                        R.string.avium_edit_layout_locked_banner
                                    } else {
                                        R.string.avium_edit_layout_unlocked_banner
                                    },
                                ),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color =
                                if (state.workspaceLocked) colorScheme.onTertiaryContainer
                                else colorScheme.onSurface,
                        )
                    }
                }
            }

            // Bottom floating capsule toolbar
            AnimatedVisibility(
                visible = state.visible,
                enter =
                    slideInVertically(
                        animationSpec = motionScheme.defaultSpatialSpec(),
                        initialOffsetY = { (it * 1.15f).toInt() },
                    ) +
                        scaleIn(
                            animationSpec = motionScheme.defaultSpatialSpec(),
                            initialScale = 0.90f,
                        ) +
                        fadeIn(animationSpec = motionScheme.fastEffectsSpec()),
                exit =
                    slideOutVertically(
                        animationSpec = motionScheme.fastSpatialSpec(),
                        targetOffsetY = { (it * 1.1f).toInt() },
                    ) +
                        scaleOut(
                            animationSpec = motionScheme.fastSpatialSpec(),
                            targetScale = 0.94f,
                        ) +
                        fadeOut(animationSpec = motionScheme.fastEffectsSpec()),
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = 16.dp, vertical = 20.dp),
            ) {
                val containerColor =
                    if (blurEnabled) colorScheme.surfaceContainerHigh.copy(alpha = 0.84f)
                    else colorScheme.surfaceContainerHigh
                val capsuleBorderColor =
                    colorScheme.outlineVariant.copy(alpha = if (blurEnabled) 0.42f else 0.34f)

                HorizontalFloatingToolbar(
                    expanded = true,
                    colors =
                        FloatingToolbarDefaults.standardFloatingToolbarColors(
                            toolbarContainerColor = containerColor,
                            toolbarContentColor = colorScheme.onSurface,
                        ),
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier =
                        Modifier
                            .semantics { contentDescription = toolbarCd }
                            .border(
                                width = 1.dp,
                                color = capsuleBorderColor,
                                shape = CircleShape,
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            ),
                ) {
                    AviumEditToolbarAction(
                        icon = Icons.Outlined.Palette,
                        label = stringResource(R.string.avium_edit_wallpaper),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            callbacks.onWallpaper()
                        },
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    AviumEditToolbarAction(
                        icon = Icons.Outlined.Widgets,
                        label = stringResource(R.string.avium_edit_widgets),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            callbacks.onWidgets()
                        },
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    AviumEditLockToggleAction(
                        locked = state.workspaceLocked,
                        onToggle = {
                            hasToggledLock = true
                            lockBannerToken += 1
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            callbacks.onToggleWorkspaceLock()
                        },
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    AviumEditToolbarAction(
                        icon = Icons.Outlined.Settings,
                        label = stringResource(R.string.avium_edit_settings),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            callbacks.onSettings()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AviumEditToolbarAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier =
            Modifier
                .widthIn(min = 68.dp)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true),
                    onClick = onClick,
                )
                .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colorScheme.onSurface,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AviumEditLockToggleAction(
    locked: Boolean,
    onToggle: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val motionScheme = MaterialTheme.motionScheme
    val cornerRadius by
        animateDpAsState(
            targetValue = if (locked) 16.dp else 28.dp,
            animationSpec = motionScheme.fastSpatialSpec(),
            label = "editLockCorner",
        )
    val bgColor by
        animateColorAsState(
            targetValue = if (locked) colorScheme.primaryContainer else Color.Transparent,
            animationSpec = motionScheme.fastEffectsSpec(),
            label = "editLockBg",
        )
    val contentColor by
        animateColorAsState(
            targetValue = if (locked) colorScheme.onPrimaryContainer else colorScheme.onSurface,
            animationSpec = motionScheme.fastEffectsSpec(),
            label = "editLockFg",
        )
    val labelColor by
        animateColorAsState(
            targetValue =
                if (locked) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant,
            animationSpec = motionScheme.fastEffectsSpec(),
            label = "editLockLabel",
        )
    val shape = RoundedCornerShape(cornerRadius)

    Column(
        modifier =
            Modifier
                .widthIn(min = 68.dp)
                .clip(shape)
                .background(bgColor)
                .clickable(
                    role = Role.Switch,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true),
                    onClick = onToggle,
                )
                .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AnimatedContent(
            targetState = locked,
            transitionSpec = {
                (fadeIn(motionScheme.fastEffectsSpec()) +
                    scaleIn(motionScheme.fastSpatialSpec(), initialScale = 0.8f)) togetherWith
                    (fadeOut(motionScheme.fastEffectsSpec()) +
                        scaleOut(motionScheme.fastSpatialSpec(), targetScale = 0.8f))
            },
            label = "editLockIcon",
        ) { isLocked ->
            Icon(
                imageVector = if (isLocked) Icons.Filled.Lock else Icons.Outlined.LockOpen,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text =
                stringResource(
                    if (locked) R.string.avium_edit_locked else R.string.avium_edit_lock,
                ),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (locked) FontWeight.SemiBold else FontWeight.Medium,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
