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

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package org.avium.launcher.extras

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.avium.launcher.module.R
import org.avium.launcher.settings.AviumIconShapeData
import org.avium.launcher.settings.AviumSettingsSectionHeader
import org.avium.launcher.theme.AviumCardShapes
import org.avium.launcher.theme.AviumCorners
import org.avium.launcher.theme.AviumLauncherTheme

@Composable
fun AviumIconPackPickerScreen(
    packs: List<AviumIconPackOption>,
    selectedPackage: String,
    previewSamples: List<AviumIconPreviewSample>,
    iconShape: AviumIconShapeData?,
    onNavigateBack: () -> Unit,
    onSelectPack: (String) -> Unit,
) {
    AviumLauncherTheme {
        val colorScheme = MaterialTheme.colorScheme
        val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
        val haptic = LocalHapticFeedback.current

        val activeLabel =
            packs.firstOrNull { it.packageName == selectedPackage }?.label
                ?: stringResource(R.string.avium_icon_pack_default_title)

        Scaffold(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = colorScheme.surfaceContainer,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.avium_icon_pack_title),
                            style =
                                MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Medium,
                                ),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    },
                    navigationIcon = {
                        FilledTonalIconButton(
                            onClick = onNavigateBack,
                            shape = CircleShape,
                            colors =
                                IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = colorScheme.surfaceBright,
                                    contentColor = colorScheme.onSurface,
                                ),
                            modifier = Modifier.padding(start = 12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription =
                                    stringResource(R.string.avium_settings_navigate_up),
                            )
                        }
                    },
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = colorScheme.surfaceContainer,
                            scrolledContainerColor = colorScheme.surfaceContainerHigh,
                            titleContentColor = colorScheme.onSurface,
                        ),
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    item(key = "preview_card") {
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            shape = RoundedCornerShape(24.dp),
                            color = colorScheme.surfaceBright,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(20.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = stringResource(R.string.avium_icon_pack_preview_label),
                                        style = MaterialTheme.typography.labelLargeEmphasized,
                                        color = colorScheme.primary,
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = colorScheme.secondaryContainer,
                                    ) {
                                        Text(
                                            text = activeLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier =
                                                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(18.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                ) {
                                    previewSamples.take(4).forEach { sample ->
                                        Column(
                                            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            AviumDrawableIcon(
                                                drawable = sample.drawable,
                                                contentDescription = sample.label,
                                                size = 54.dp,
                                                iconShape = iconShape,
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = sample.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colorScheme.onSurfaceVariant,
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

                    item(key = "header_available") {
                        AviumSettingsSectionHeader(
                            title = stringResource(R.string.avium_icon_pack_section_installed),
                        )
                    }

                    item(key = "group_packs") {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(AviumCorners.GroupOuter)),
                            verticalArrangement = Arrangement.spacedBy(AviumCorners.SegmentedGap),
                        ) {
                            packs.forEachIndexed { index, pack ->
                                val isSelected = pack.packageName == selectedPackage
                                val rowBg by
                                    animateColorAsState(
                                        targetValue =
                                            if (isSelected) {
                                                colorScheme.primaryContainer.copy(alpha = 0.45f)
                                            } else {
                                                colorScheme.surfaceBright
                                            },
                                        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                        label = "iconPackRowBg",
                                    )
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = AviumCardShapes.forPosition(index, packs.size),
                                    color = rowBg,
                                ) {
                                    Row(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 68.dp)
                                                .clickable(role = Role.RadioButton) {
                                                    if (!isSelected) {
                                                        haptic.performHapticFeedback(
                                                            HapticFeedbackType.TextHandleMove,
                                                        )
                                                        onSelectPack(pack.packageName)
                                                    }
                                                }
                                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (pack.isSystemDefault) {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .size(44.dp)
                                                        .clip(CircleShape)
                                                        .background(colorScheme.secondaryContainer),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.AutoAwesome,
                                                    contentDescription = null,
                                                    tint = colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.size(22.dp),
                                                )
                                            }
                                        } else {
                                            AviumDrawableIcon(
                                                drawable = pack.packIcon,
                                                contentDescription = pack.label,
                                                size = 44.dp,
                                                iconShape = iconShape,
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = pack.label,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight =
                                                    if (isSelected) FontWeight.SemiBold
                                                    else FontWeight.Normal,
                                                color = colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            val subtitle =
                                                when {
                                                    pack.isSystemDefault ->
                                                        stringResource(
                                                            R.string.avium_icon_pack_default_summary,
                                                        )
                                                    pack.hasFallbackMask ->
                                                        stringResource(
                                                            R.string.avium_icon_pack_mapped_with_mask,
                                                            pack.mappedCount,
                                                        )
                                                    else ->
                                                        stringResource(
                                                            R.string.avium_icon_pack_mapped_only,
                                                            pack.mappedCount,
                                                        )
                                                }
                                            Text(
                                                text = subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (isSelected) {
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .size(28.dp)
                                                        .clip(CircleShape)
                                                        .background(colorScheme.primary),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = colorScheme.onPrimary,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (packs.none { !it.isSystemDefault }) {
                        item(key = "no_third_party_hint") {
                            Spacer(modifier = Modifier.height(14.dp))
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(AviumCorners.GroupOuter),
                                color = colorScheme.surfaceBright,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Style,
                                        contentDescription = null,
                                        tint = colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Text(
                                        text =
                                            stringResource(R.string.avium_icon_pack_empty_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(24.dp))
                        Spacer(
                            modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)
                        )
                    }
                }
            }
        }
    }
}
