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

package org.avium.launcher.settings

import android.graphics.Path

/**
 * Snapshot of the active home-screen icon silhouette normalized to a 100x100 viewport,
 * paired with a stable [key] for Compose equality and transition tracking.
 */
class AviumIconShapeData(
    val key: String,
    val path: Path,
) {
    override fun equals(other: Any?): Boolean =
        other is AviumIconShapeData && other.key == key

    override fun hashCode(): Int = key.hashCode()
}

data class AviumGridOption(
    val name: String,
    val label: String,
    val columns: Int,
    val rows: Int,
)

enum class AviumSwipeDownAction(val prefValue: String) {
    NOTIFICATIONS("notifications"),
    SEARCH("search"),
    NONE("none");

    companion object {
        @JvmStatic
        fun fromPrefValue(value: String?): AviumSwipeDownAction =
            entries.firstOrNull { it.prefValue == value } ?: NOTIFICATIONS
    }
}

enum class AviumFolderStyle(val prefValue: String) {
    CIRCLE("circle"),
    ROUNDED_RECT("rounded_rect");

    companion object {
        @JvmStatic
        fun fromPrefValue(value: String?): AviumFolderStyle =
            entries.firstOrNull { it.prefValue == value } ?: CIRCLE
    }
}

data class AviumSettingsState(
    val gridOptions: List<AviumGridOption> = emptyList(),
    val selectedGridName: String = "",
    val previewColumns: Int = 5,
    val previewRows: Int = 5,
    val iconSizeScale: Int = 100,
    val iconShape: AviumIconShapeData? = null,
    val workspaceLocked: Boolean = false,
    val addNewAppsToHome: Boolean = true,
    val showAllowRotation: Boolean = true,
    val allowRotation: Boolean = false,
    val showFixedLandscape: Boolean = false,
    val fixedLandscape: Boolean = false,
    val showDesktopLabels: Boolean = true,
    val showDrawerLabels: Boolean = true,
    val allAppsThemedIcons: Boolean = false,
    val iconPackSummary: String = "",
    val hiddenAppsCount: Int = 0,
    val notificationDotsSummary: String = "",
    val notificationDotsWarning: Boolean = false,
    val drawerBlurEnabled: Boolean = true,
    val drawerOpenKeyboard: Boolean = false,
    val showQsbSection: Boolean = false,
    val showQsbOnHomeScreen: Boolean = true,
    val searchProviderSummary: String? = null,
    val showCustomizeSearchBar: Boolean = false,
    val doubleTapSleep: Boolean = true,
    val swipeDownAction: AviumSwipeDownAction = AviumSwipeDownAction.NOTIFICATIONS,
    val folderStyle: AviumFolderStyle = AviumFolderStyle.CIRCLE,
    val tabletOverviewStyle: Boolean = false,
    val showDeveloperOptions: Boolean = false,
    val highlightKey: String? = null,
    val titleLockLayout: String = "",
    val summaryLockLayoutOn: String = "",
    val summaryLockLayoutOff: String = "",
    val titleNotificationDots: String = "",
    val titleAutoAddIcons: String = "",
    val summaryAutoAddIcons: String = "",
    val titleShowSearchBar: String = "",
    val summaryShowSearchBar: String = "",
    val titleSearchProvider: String = "",
    val titleCustomizeSearchBar: String = "",
    val titleDrawerOpenKeyboard: String = "",
    val summaryDrawerOpenKeyboard: String = "",
    val titleThemedIconsDrawer: String = "",
    val summaryThemedIconsDrawer: String = "",
    val titleDesktopShowLabels: String = "",
    val titleDrawerShowLabels: String = "",
    val titleAllowRotation: String = "",
    val summaryAllowRotation: String = "",
    val titleDoubleTapSleep: String = "",
    val summaryDoubleTapSleep: String = "",
    val titleTabletOverview: String = "",
    val summaryTabletOverviewOn: String = "",
    val summaryTabletOverviewOff: String = "",
)

interface AviumSettingsCallbacks {
    fun onNavigateBack()
    fun onSelectGrid(gridName: String)
    fun onIconSizeScaleChange(scalePercent: Int)
    fun onFolderStyleChange(style: AviumFolderStyle)
    fun onWorkspaceLockedChange(locked: Boolean)
    fun onAddNewAppsToHomeChange(enabled: Boolean)
    fun onAllowRotationChange(enabled: Boolean)
    fun onFixedLandscapeChange(enabled: Boolean)
    fun onShowDesktopLabelsChange(enabled: Boolean)
    fun onShowDrawerLabelsChange(enabled: Boolean)
    fun onAllAppsThemedIconsChange(enabled: Boolean)
    fun onOpenIconPackPicker()
    fun onOpenHiddenApps()
    fun onOpenNotificationDots()
    fun onDrawerBlurEnabledChange(enabled: Boolean)
    fun onDrawerOpenKeyboardChange(enabled: Boolean)
    fun onShowQsbOnHomeScreenChange(enabled: Boolean)
    fun onOpenSearchProvider()
    fun onOpenCustomizeSearchBar()
    fun onDoubleTapSleepChange(enabled: Boolean)
    fun onSwipeDownActionChange(action: AviumSwipeDownAction)
    fun onTabletOverviewStyleChange(enabled: Boolean)
    fun onOpenDeveloperOptions()
}
