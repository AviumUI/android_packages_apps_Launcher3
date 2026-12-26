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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.avium.launcher.module.R
import org.avium.launcher.search.AviumPinyinSearchMatcher
import org.avium.launcher.settings.AviumIconShapeData
import org.avium.launcher.settings.AviumSegmentedCardGroup
import org.avium.launcher.settings.AviumSettingItemContent
import org.avium.launcher.settings.AviumSettingsSectionHeader
import org.avium.launcher.settings.AviumSwitchSettingRow
import org.avium.launcher.theme.AviumCardShapes
import org.avium.launcher.theme.AviumCorners
import org.avium.launcher.theme.AviumLauncherTheme

@Composable
fun AviumHiddenAppsScreen(
    apps: List<AviumHiddenAppEntry>,
    requireAuth: Boolean,
    authAvailable: Boolean,
    iconShape: AviumIconShapeData?,
    onNavigateBack: () -> Unit,
    onToggleHidden: (AviumHiddenAppEntry, Boolean) -> Unit,
    onRequireAuthChange: (Boolean) -> Unit,
) {
    AviumLauncherTheme {
        val colorScheme = MaterialTheme.colorScheme
        val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
        var query by remember { mutableStateOf("") }

        val filteredApps =
            remember(apps, query) {
                val trimmed = query.trim()
                if (trimmed.isEmpty()) {
                    apps
                } else {
                    apps.mapNotNull { entry ->
                        val match = AviumPinyinSearchMatcher.match(trimmed, entry.label)
                        if (match != null) entry to match.score else null
                    }
                        .sortedWith(
                            compareByDescending<Pair<AviumHiddenAppEntry, Int>> { it.second }
                                .thenBy { it.first.label.lowercase() }
                        )
                        .map { it.first }
                }
            }

        val hiddenEntries = remember(filteredApps) { filteredApps.filter { it.isHidden } }
        val visibleEntries = remember(filteredApps) { filteredApps.filter { !it.isHidden } }
        val totalHiddenCount = remember(apps) { apps.count { it.isHidden } }

        Scaffold(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = colorScheme.surfaceContainer,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.avium_hidden_apps_title),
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
                    item(key = "gesture_tip_card") {
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            shape = RoundedCornerShape(AviumCorners.GroupOuter),
                            color = colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.VisibilityOff,
                                        contentDescription = null,
                                        tint = colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text =
                                            stringResource(
                                                R.string.avium_hidden_apps_gesture_tip_title,
                                            ),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colorScheme.onSurface,
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text =
                                            stringResource(
                                                R.string.avium_hidden_apps_gesture_tip_desc,
                                            ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    item(key = "auth_setting") {
                        AviumSegmentedCardGroup(
                            items =
                                listOf<AviumSettingItemContent>({
                                    AviumSwitchSettingRow(
                                        icon = Icons.Outlined.Fingerprint,
                                        title =
                                            stringResource(
                                                R.string.avium_hidden_apps_auth_title,
                                            ),
                                        summary =
                                            if (authAvailable) {
                                                stringResource(
                                                    R.string.avium_hidden_apps_auth_summary,
                                                )
                                            } else {
                                                stringResource(
                                                    R.string.avium_hidden_apps_auth_unavailable,
                                                )
                                            },
                                        checked = requireAuth,
                                        onCheckedChange = onRequireAuthChange,
                                    )
                                }),
                        )
                    }

                    item(key = "search_bar") {
                        Spacer(modifier = Modifier.height(14.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = CircleShape,
                            color = colorScheme.surfaceBright,
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (query.isEmpty()) {
                                        Text(
                                            text =
                                                stringResource(
                                                    R.string.avium_hidden_apps_search_hint,
                                                ),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    BasicTextField(
                                        value = query,
                                        onValueChange = { query = it },
                                        singleLine = true,
                                        textStyle =
                                            MaterialTheme.typography.bodyLarge.copy(
                                                color = colorScheme.onSurface,
                                            ),
                                        cursorBrush = SolidColor(colorScheme.primary),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                if (query.isNotEmpty()) {
                                    IconButton(
                                        onClick = { query = "" },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = null,
                                            tint = colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (hiddenEntries.isNotEmpty()) {
                        item(key = "header_hidden") {
                            AviumSettingsSectionHeader(
                                title =
                                    stringResource(
                                        R.string.avium_hidden_apps_section_hidden,
                                        totalHiddenCount,
                                    ),
                            )
                        }
                        item(key = "group_hidden") {
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(AviumCorners.GroupOuter)),
                                verticalArrangement = Arrangement.spacedBy(AviumCorners.SegmentedGap),
                            ) {
                                hiddenEntries.forEachIndexed { index, entry ->
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = AviumCardShapes.forPosition(index, hiddenEntries.size),
                                        color = colorScheme.surfaceBright,
                                    ) {
                                        HiddenAppToggleRow(
                                            entry = entry,
                                            iconShape = iconShape,
                                            onToggle = { next -> onToggleHidden(entry, next) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "header_visible") {
                        AviumSettingsSectionHeader(
                            title = stringResource(R.string.avium_hidden_apps_section_all),
                        )
                    }

                    if (visibleEntries.isEmpty() && hiddenEntries.isEmpty()) {
                        item(key = "empty_search") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(AviumCorners.GroupOuter),
                                color = colorScheme.surfaceBright,
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(28.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text =
                                            stringResource(R.string.avium_hidden_apps_no_match),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else if (visibleEntries.isNotEmpty()) {
                        items(
                            count = visibleEntries.size,
                            key = { idx -> "vis_${visibleEntries[idx].storageKey}" },
                        ) { index ->
                            val entry = visibleEntries[index]
                            Surface(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            bottom =
                                                if (index == visibleEntries.lastIndex) 0.dp
                                                else AviumCorners.SegmentedGap
                                        ),
                                shape = AviumCardShapes.forPosition(index, visibleEntries.size),
                                color = colorScheme.surfaceBright,
                            ) {
                                HiddenAppToggleRow(
                                    entry = entry,
                                    iconShape = iconShape,
                                    onToggle = { next -> onToggleHidden(entry, next) },
                                )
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

@Composable
private fun HiddenAppToggleRow(
    entry: AviumHiddenAppEntry,
    iconShape: AviumIconShapeData?,
    onToggle: (Boolean) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(role = Role.Switch) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggle(!entry.isHidden)
                }
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AviumDrawableIcon(
            drawable = entry.icon,
            contentDescription = entry.label,
            size = 40.dp,
            iconShape = iconShape,
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = entry.label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = entry.isHidden,
            onCheckedChange = { next ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle(next)
            },
            thumbContent = {
                Icon(
                    imageVector = if (entry.isHidden) Icons.Rounded.Check else Icons.Rounded.Close,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize),
                )
            },
        )
    }
}
