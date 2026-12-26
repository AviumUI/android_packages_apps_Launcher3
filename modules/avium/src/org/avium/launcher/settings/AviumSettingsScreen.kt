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

package org.avium.launcher.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.AddToHomeScreen
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StayCurrentLandscape
import androidx.compose.material.icons.outlined.SwipeDown
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.material.icons.outlined.PhotoSizeSelectLarge
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.avium.launcher.module.R
import org.avium.launcher.theme.AviumLauncherTheme

@Composable
fun AviumSettingsScreen(
    state: AviumSettingsState,
    callbacks: AviumSettingsCallbacks,
) {
    AviumLauncherTheme {
        val colorScheme = MaterialTheme.colorScheme
        val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
        var liveIconSizeScale by remember(state.iconSizeScale) {
            mutableIntStateOf(state.iconSizeScale)
        }

        Scaffold(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = colorScheme.surfaceContainer,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.avium_home_settings_title),
                            style =
                                MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Medium,
                                ),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    },
                    navigationIcon = {
                        FilledTonalIconButton(
                            onClick = callbacks::onNavigateBack,
                            shape = CircleShape,
                            colors =
                                IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = colorScheme.surfaceContainerHighest,
                                    contentColor = colorScheme.onSurface,
                                ),
                            modifier = Modifier.padding(start = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.avium_settings_navigate_up),
                            )
                        }
                    },
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = colorScheme.surfaceContainer,
                            scrolledContainerColor = colorScheme.surfaceContainer,
                            titleContentColor = colorScheme.onSurface,
                        ),
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier.fillMaxSize().padding(top = innerPadding.calculateTopPadding()),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    item(key = "home_intro") {
                        Text(
                            text = stringResource(R.string.avium_home_settings_subtitle),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 16.dp),
                        )
                    }
                    item(key = "home_illustration") {
                        AviumHomeSettingsIllustration(
                            columns = state.previewColumns,
                            rows = state.previewRows,
                            iconSizeScale = liveIconSizeScale,
                            iconShape = state.iconShape,
                            showLabels = state.showDesktopLabels,
                            themedIcons = state.allAppsThemedIcons,
                            showSearchBar = state.showQsbSection && state.showQsbOnHomeScreen,
                            workspaceLocked = state.workspaceLocked,
                            swipeDownAction = state.swipeDownAction,
                        )
                    }

                    item(key = "header_layout") {
                        AviumSettingsSectionHeader(
                            title = stringResource(R.string.avium_settings_section_layout),
                        )
                    }
                    item(key = "group_layout") {
                        val layoutItems = buildList<AviumSettingItemContent> {
                            if (state.gridOptions.isNotEmpty()) {
                                add {
                                    AviumGridSelectorRow(
                                        icon = Icons.Outlined.GridView,
                                        options = state.gridOptions,
                                        selectedName = state.selectedGridName,
                                        currentRows = state.previewRows,
                                        onSelect = callbacks::onSelectGrid,
                                    )
                                }
                            }
                            add {
                                AviumIconSizeSliderRow(
                                    icon = Icons.Outlined.PhotoSizeSelectLarge,
                                    scalePercent = liveIconSizeScale,
                                    onPreviewScaleChange = { liveIconSizeScale = it },
                                    onCommitScaleChange = {
                                        liveIconSizeScale = it
                                        callbacks.onIconSizeScaleChange(it)
                                    },
                                )
                            }
                            add {
                                AviumFolderStyleSelectorRow(
                                    icon = Icons.Outlined.Folder,
                                    selected = state.folderStyle,
                                    onSelect = callbacks::onFolderStyleChange,
                                )
                            }
                            add {
                                AviumSwitchSettingRow(
                                    icon = Icons.Outlined.Lock,
                                    title = state.titleLockLayout,
                                    summary =
                                        if (state.workspaceLocked) state.summaryLockLayoutOn
                                        else state.summaryLockLayoutOff,
                                    checked = state.workspaceLocked,
                                    highlighted = state.highlightKey == "pref_workspace_lock",
                                    onCheckedChange = callbacks::onWorkspaceLockedChange,
                                )
                            }
                            add {
                                AviumSwitchSettingRow(
                                    icon = Icons.AutoMirrored.Outlined.AddToHomeScreen,
                                    title = state.titleAutoAddIcons,
                                    summary = state.summaryAutoAddIcons,
                                    checked = state.addNewAppsToHome,
                                    highlighted = state.highlightKey == "pref_add_icon_to_home",
                                    onCheckedChange = callbacks::onAddNewAppsToHomeChange,
                                )
                            }
                            if (state.showAllowRotation) {
                                add {
                                    AviumSwitchSettingRow(
                                        icon = Icons.Outlined.ScreenRotation,
                                        title = state.titleAllowRotation,
                                        summary = state.summaryAllowRotation,
                                        checked = state.allowRotation,
                                        highlighted = state.highlightKey == "pref_allowRotation",
                                        onCheckedChange = callbacks::onAllowRotationChange,
                                    )
                                }
                            }
                            if (state.showFixedLandscape) {
                                add {
                                    AviumSwitchSettingRow(
                                        icon = Icons.Outlined.StayCurrentLandscape,
                                        title = stringResource(R.string.avium_settings_fixed_landscape_title),
                                        summary = stringResource(R.string.avium_settings_fixed_landscape_summary),
                                        checked = state.fixedLandscape,
                                        highlighted = state.highlightKey == "pref_fixed_landscape_mode",
                                        onCheckedChange = callbacks::onFixedLandscapeChange,
                                    )
                                }
                            }
                        }
                        AviumSegmentedCardGroup(items = layoutItems)
                    }

                    item(key = "header_icons") {
                        AviumSettingsSectionHeader(
                            title = stringResource(R.string.avium_settings_section_icons),
                        )
                    }
                    item(key = "group_icons") {
                        val iconItems =
                            listOf<AviumSettingItemContent>(
                                {
                                    AviumSwitchSettingRow(
                                        icon = Icons.AutoMirrored.Outlined.Label,
                                        title = state.titleDesktopShowLabels,
                                        summary = stringResource(R.string.avium_settings_desktop_labels_summary),
                                        checked = state.showDesktopLabels,
                                        highlighted = state.highlightKey == "pref_desktop_show_labels",
                                        onCheckedChange = callbacks::onShowDesktopLabelsChange,
                                    )
                                },
                                {
                                    AviumSwitchSettingRow(
                                        icon = Icons.Outlined.Apps,
                                        title = state.titleDrawerShowLabels,
                                        summary = stringResource(R.string.avium_settings_drawer_labels_summary),
                                        checked = state.showDrawerLabels,
                                        highlighted = state.highlightKey == "pref_drawer_show_labels",
                                        onCheckedChange = callbacks::onShowDrawerLabelsChange,
                                    )
                                },
                                {
                                    AviumSwitchSettingRow(
                                        icon = Icons.Outlined.Palette,
                                        title = state.titleThemedIconsDrawer,
                                        summary = state.summaryThemedIconsDrawer,
                                        checked = state.allAppsThemedIcons,
                                        highlighted = state.highlightKey == "pref_allapps_themed_icons",
                                        onCheckedChange = callbacks::onAllAppsThemedIconsChange,
                                    )
                                },
                                {
                                    AviumNavigationSettingRow(
                                        icon = Icons.Outlined.Style,
                                        title = stringResource(R.string.avium_icon_pack_title),
                                        summary =
                                            state.iconPackSummary.ifBlank {
                                                stringResource(R.string.avium_icon_pack_default_title)
                                            },
                                        highlighted = state.highlightKey == "pref_icon_pack_package",
                                        onClick = callbacks::onOpenIconPackPicker,
                                    )
                                },
                                {
                                    AviumNavigationSettingRow(
                                        icon = Icons.Outlined.NotificationsActive,
                                        title = state.titleNotificationDots,
                                        summary = state.notificationDotsSummary,
                                        showWarning = state.notificationDotsWarning,
                                        highlighted = state.highlightKey == "pref_icon_badging",
                                        onClick = callbacks::onOpenNotificationDots,
                                    )
                                },
                            )
                        AviumSegmentedCardGroup(items = iconItems)
                    }

                    item(key = "header_search") {
                        AviumSettingsSectionHeader(
                            title = stringResource(R.string.avium_settings_section_search),
                        )
                    }
                    item(key = "group_search") {
                        val searchItems = buildList<AviumSettingItemContent> {
                            add {
                                AviumSwitchSettingRow(
                                    icon = Icons.Outlined.BlurOn,
                                    title = stringResource(R.string.avium_settings_drawer_blur_title),
                                    summary = stringResource(R.string.avium_settings_drawer_blur_summary),
                                    checked = state.drawerBlurEnabled,
                                    highlighted = state.highlightKey == "pref_drawer_blur_enabled",
                                    onCheckedChange = callbacks::onDrawerBlurEnabledChange,
                                )
                            }
                            add {
                                AviumNavigationSettingRow(
                                    icon = Icons.Outlined.VisibilityOff,
                                    title = stringResource(R.string.avium_hidden_apps_title),
                                    summary =
                                        if (state.hiddenAppsCount > 0) {
                                            stringResource(
                                                R.string.avium_hidden_apps_count_summary,
                                                state.hiddenAppsCount,
                                            )
                                        } else {
                                            stringResource(R.string.avium_hidden_apps_empty_summary)
                                        },
                                    highlighted = state.highlightKey == "pref_hidden_apps",
                                    onClick = callbacks::onOpenHiddenApps,
                                )
                            }
                            add {
                                AviumSwitchSettingRow(
                                    icon = Icons.Outlined.Keyboard,
                                    title = state.titleDrawerOpenKeyboard,
                                    summary = state.summaryDrawerOpenKeyboard,
                                    checked = state.drawerOpenKeyboard,
                                    highlighted = state.highlightKey == "pref_drawer_open_keyboard",
                                    onCheckedChange = callbacks::onDrawerOpenKeyboardChange,
                                )
                            }
                            if (state.showQsbSection) {
                                add {
                                    AviumSwitchSettingRow(
                                        icon = Icons.Outlined.Search,
                                        title = state.titleShowSearchBar,
                                        summary = state.summaryShowSearchBar,
                                        checked = state.showQsbOnHomeScreen,
                                        highlighted = state.highlightKey == "pref_show_qsb_on_homescreen",
                                        onCheckedChange = callbacks::onShowQsbOnHomeScreenChange,
                                    )
                                }
                                if (state.searchProviderSummary != null) {
                                    add {
                                        AviumNavigationSettingRow(
                                            icon = Icons.Outlined.Search,
                                            title = state.titleSearchProvider,
                                            summary = state.searchProviderSummary,
                                            highlighted = state.highlightKey == "pref_search_provider",
                                            onClick = callbacks::onOpenSearchProvider,
                                        )
                                    }
                                }
                                if (state.showCustomizeSearchBar) {
                                    add {
                                        AviumNavigationSettingRow(
                                            icon = Icons.Outlined.Tune,
                                            title = state.titleCustomizeSearchBar,
                                            summary = null,
                                            highlighted = state.highlightKey == "pref_customize_search_bar",
                                            onClick = callbacks::onOpenCustomizeSearchBar,
                                        )
                                    }
                                }
                            }
                        }
                        AviumSegmentedCardGroup(items = searchItems)
                    }

                    item(key = "header_gestures") {
                        AviumSettingsSectionHeader(
                            title = stringResource(R.string.avium_settings_section_gestures),
                        )
                    }
                    item(key = "group_gestures") {
                        val gestureItems =
                            listOf<AviumSettingItemContent>(
                                {
                                    AviumSwitchSettingRow(
                                        icon = Icons.Outlined.PowerSettingsNew,
                                        title = state.titleDoubleTapSleep,
                                        summary = state.summaryDoubleTapSleep,
                                        checked = state.doubleTapSleep,
                                        highlighted = state.highlightKey == "pref_sleep_gesture",
                                        onCheckedChange = callbacks::onDoubleTapSleepChange,
                                    )
                                },
                                {
                                    AviumSwipeDownSelectorRow(
                                        icon = Icons.Outlined.SwipeDown,
                                        selected = state.swipeDownAction,
                                        onSelect = callbacks::onSwipeDownActionChange,
                                    )
                                },
                                {
                                    AviumSwitchSettingRow(
                                        icon = Icons.Outlined.ViewCarousel,
                                        title = state.titleTabletOverview,
                                        summary =
                                            if (state.tabletOverviewStyle) state.summaryTabletOverviewOn
                                            else state.summaryTabletOverviewOff,
                                        checked = state.tabletOverviewStyle,
                                        highlighted = state.highlightKey == "pref_tablet_overview_style",
                                        onCheckedChange = callbacks::onTabletOverviewStyleChange,
                                    )
                                },
                            )
                        AviumSegmentedCardGroup(items = gestureItems)
                    }

                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(24.dp))
                        Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                    }
                }
            }
        }
    }
}
