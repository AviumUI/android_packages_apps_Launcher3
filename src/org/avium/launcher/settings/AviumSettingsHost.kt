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

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.android.launcher3.Flags
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherPrefChangeListener
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.dagger.LauncherComponentProvider
import com.android.launcher3.graphics.ShapeDelegate
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.notification.NotificationListener
import com.android.launcher3.settings.NotificationDotsPreference
import com.android.launcher3.settings.SettingsActivity
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.Executors.MODEL_EXECUTOR
import org.avium.launcher.extras.AviumBiometricHelper
import org.avium.launcher.extras.AviumHiddenAppEntry
import org.avium.launcher.extras.AviumHiddenAppsScreen
import org.avium.launcher.extras.AviumHiddenAppsStore
import org.avium.launcher.extras.AviumIconPackBridge
import org.avium.launcher.extras.AviumIconPackOption
import org.avium.launcher.extras.AviumIconPackPickerScreen
import org.avium.launcher.extras.AviumIconPreviewSample
import org.avium.launcher.module.R as AviumR
import com.android.launcher3.util.PackageManagerHelper.loadPackageName
import com.android.launcher3.util.SettingsCache
import com.android.launcher3.util.SettingsCache.NOTIFICATION_BADGING_URI

/**
 * Thin Launcher3 host bridge connecting [LauncherPrefs], [InvariantDeviceProfile],
 * [SettingsCache], and [WallpaperManager] to the standalone Compose [AviumSettingsScreen].
 */
object AviumSettingsHost {
    private const val NOTIFICATION_ENABLED_LISTENERS = "enabled_notification_listeners"
    private const val EXTRA_SHOW_FRAGMENT_ARGS = ":settings:show_fragment_args"
    private const val LAUNCHER_RESTART_DELAY_MILLIS = 500L

    private enum class Destination {
        MAIN,
        HIDDEN_APPS,
        ICON_PACKS,
    }

    @JvmStatic
    @JvmOverloads
    fun createComposeView(
        activity: FragmentActivity,
        highlightKey: String?,
        initialDestination: String? = null,
        authBypass: Boolean = false,
        onOpenDeveloperOptions: () -> Unit,
    ): View =
        ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                AviumSettingsRoute(
                    activity = activity,
                    highlightKey = highlightKey,
                    initialDestination = initialDestination,
                    authBypass = authBypass,
                    onOpenDeveloperOptions = onOpenDeveloperOptions,
                )
            }
        }

    @Composable
    private fun AviumSettingsRoute(
        activity: FragmentActivity,
        highlightKey: String?,
        initialDestination: String?,
        authBypass: Boolean,
        onOpenDeveloperOptions: () -> Unit,
    ) {
        val startDest =
            remember(initialDestination) {
                when (initialDestination) {
                    SettingsActivity.DESTINATION_HIDDEN_APPS -> Destination.HIDDEN_APPS
                    SettingsActivity.DESTINATION_ICON_PACKS -> Destination.ICON_PACKS
                    else -> Destination.MAIN
                }
            }
        var destination by remember(startDest) { mutableStateOf(startDest) }
        var sessionAuthenticated by remember(authBypass) { mutableStateOf(authBypass) }
        var state by remember(activity, highlightKey) {
            mutableStateOf(buildState(activity, highlightKey))
        }
        var hiddenApps by remember { mutableStateOf<List<AviumHiddenAppEntry>>(emptyList()) }
        var requireHiddenAuth by remember(activity) {
            mutableStateOf(AviumHiddenAppsStore.isAuthEnabled(activity))
        }
        val authAvailable = remember(activity) { AviumBiometricHelper.canAuthenticate(activity) }

        var iconPacks by remember { mutableStateOf<List<AviumIconPackOption>>(emptyList()) }
        var selectedIconPack by remember(activity) {
            mutableStateOf(AviumIconPackBridge.getSelectedPack(activity))
        }
        var previewSamples by remember { mutableStateOf<List<AviumIconPreviewSample>>(emptyList()) }
        var resumeTick by remember { mutableStateOf(0) }

        // Handle hardware/gesture back cleanly inside Compose subpages
        DisposableEffect(activity, startDest) {
            val backCallback =
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        if (destination != Destination.MAIN && startDest == Destination.MAIN) {
                            destination = Destination.MAIN
                        } else {
                            isEnabled = false
                            activity.onBackPressedDispatcher.onBackPressed()
                        }
                    }
                }
            activity.onBackPressedDispatcher.addCallback(backCallback)
            onDispose { backCallback.remove() }
        }

        // Load Hidden Apps list asynchronously whenever entering HIDDEN_APPS or resuming
        LaunchedEffect(destination, selectedIconPack, resumeTick) {
            if (destination == Destination.HIDDEN_APPS) {
                MODEL_EXECUTOR.execute {
                    val loaded = AviumHiddenAppsStore.loadAllLaunchableApps(activity)
                    MAIN_EXECUTOR.execute { hiddenApps = loaded }
                }
            }
        }

        // Load Icon Packs & live 4-app preview asynchronously whenever entering ICON_PACKS, switching, or resuming
        LaunchedEffect(destination, selectedIconPack, resumeTick) {
            if (destination == Destination.ICON_PACKS) {
                val activePack = selectedIconPack
                MODEL_EXECUTOR.execute {
                    val options = AviumIconPackBridge.buildPickerOptions(activity)
                    val samples = AviumIconPackBridge.buildPreviewSamples(activity, activePack)
                    MAIN_EXECUTOR.execute {
                        iconPacks = options
                        previewSamples = samples
                    }
                }
            }
        }

        DisposableEffect(activity) {
            val prefs = LauncherPrefs.get(activity)
            val idp = InvariantDeviceProfile.INSTANCE.get(activity)
            val themeManager = ThemeManager.INSTANCE.get(activity)
            val settingsCache = SettingsCache.INSTANCE.get(activity)

            fun refresh() {
                state = buildState(activity, highlightKey)
                requireHiddenAuth = AviumHiddenAppsStore.isAuthEnabled(activity)
                selectedIconPack = AviumIconPackBridge.getSelectedPack(activity)
            }

            val prefListener = LauncherPrefChangeListener { refresh() }
            prefs.addListener(
                prefListener,
                LauncherPrefs.GRID_NAME,
                LauncherPrefs.WORKSPACE_LOCK,
                LauncherPrefs.ADD_NEW_APPS_TO_HOME,
                LauncherPrefs.ALLOW_ROTATION,
                LauncherPrefs.FIXED_LANDSCAPE_MODE,
                LauncherPrefs.SHOW_DESKTOP_LABELS,
                LauncherPrefs.SHOW_DRAWER_LABELS,
                LauncherPrefs.ALLAPPS_THEMED_ICONS,
                LauncherPrefs.DRAWER_BLUR_ENABLED,
                LauncherPrefs.DRAWER_OPEN_KEYBOARD,
                LauncherPrefs.SHOW_QSB_ON_HOMESCREEN,
                LauncherPrefs.DOUBLE_TAP_SLEEP,
                LauncherPrefs.SWIPE_DOWN_ACTION,
                LauncherPrefs.FOLDER_SHAPE_STYLE,
                LauncherPrefs.ICON_SIZE_SCALE,
                LauncherPrefs.TABLET_OVERVIEW_STYLE,
                LauncherPrefs.HIDDEN_APPS,
                LauncherPrefs.HIDDEN_APPS_AUTH_ENABLED,
                LauncherPrefs.ICON_PACK_PACKAGE,
                ThemeManager.PREF_ICON_SHAPE,
            )

            val idpListener = InvariantDeviceProfile.OnIDPChangeListener { refresh() }
            idp.addOnChangeListener(idpListener)

            val iconShapeCloseable =
                themeManager.iconShapeData.forEach(MAIN_EXECUTOR) { refresh() }
            val themeListener = ThemeManager.ThemeChangeListener { refresh() }
            themeManager.addChangeListener(themeListener)

            val badgingCloseable =
                settingsCache.getListenableRef(NOTIFICATION_BADGING_URI).forEach(MAIN_EXECUTOR) {
                    refresh()
                }
            val listenerObserver =
                object : ContentObserver(MAIN_EXECUTOR.handler) {
                    override fun onChange(selfChange: Boolean) {
                        refresh()
                    }
                }
            activity.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(NOTIFICATION_ENABLED_LISTENERS),
                false,
                listenerObserver,
            )

            val lifecycleObserver = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    selectedIconPack = AviumIconPackBridge.getSelectedPack(activity)
                    requireHiddenAuth = AviumHiddenAppsStore.isAuthEnabled(activity)
                    refresh()
                    resumeTick++
                }
            }
            activity.lifecycle.addObserver(lifecycleObserver)

            onDispose {
                prefs.removeListener(
                    prefListener,
                    LauncherPrefs.GRID_NAME,
                    LauncherPrefs.WORKSPACE_LOCK,
                    LauncherPrefs.ADD_NEW_APPS_TO_HOME,
                    LauncherPrefs.ALLOW_ROTATION,
                    LauncherPrefs.FIXED_LANDSCAPE_MODE,
                    LauncherPrefs.SHOW_DESKTOP_LABELS,
                    LauncherPrefs.SHOW_DRAWER_LABELS,
                    LauncherPrefs.ALLAPPS_THEMED_ICONS,
                    LauncherPrefs.DRAWER_BLUR_ENABLED,
                    LauncherPrefs.DRAWER_OPEN_KEYBOARD,
                    LauncherPrefs.SHOW_QSB_ON_HOMESCREEN,
                    LauncherPrefs.DOUBLE_TAP_SLEEP,
                    LauncherPrefs.SWIPE_DOWN_ACTION,
                LauncherPrefs.FOLDER_SHAPE_STYLE,
                LauncherPrefs.ICON_SIZE_SCALE,
                    LauncherPrefs.TABLET_OVERVIEW_STYLE,
                    LauncherPrefs.HIDDEN_APPS,
                    LauncherPrefs.HIDDEN_APPS_AUTH_ENABLED,
                    LauncherPrefs.ICON_PACK_PACKAGE,
                    ThemeManager.PREF_ICON_SHAPE,
                )
                idp.removeOnChangeListener(idpListener)
                iconShapeCloseable.close()
                themeManager.removeChangeListener(themeListener)
                badgingCloseable.close()
                activity.contentResolver.unregisterContentObserver(listenerObserver)
                activity.lifecycle.removeObserver(lifecycleObserver)
            }
        }

        val callbacks = remember(activity, onOpenDeveloperOptions) {
            object : AviumSettingsCallbacks {
                override fun onNavigateBack() {
                    activity.onBackPressedDispatcher.onBackPressed()
                }

                override fun onIconSizeScaleChange(scalePercent: Int) {
                    val clamped = scalePercent.coerceIn(80, 120)
                    state = state.copy(iconSizeScale = clamped)
                    LauncherPrefs.get(activity).put(LauncherPrefs.ICON_SIZE_SCALE, clamped)
                }

                override fun onSelectGrid(gridName: String) {
                    val selected = state.gridOptions.firstOrNull { it.name == gridName }
                    if (selected != null) {
                        state =
                            state.copy(
                                selectedGridName = selected.name,
                                previewColumns = selected.columns,
                                previewRows = selected.rows,
                            )
                    }
                    InvariantDeviceProfile.INSTANCE.get(activity).setCurrentGrid(gridName)
                }

                override fun onWorkspaceLockedChange(locked: Boolean) {
                    state = state.copy(workspaceLocked = locked)
                    LauncherPrefs.get(activity).put(LauncherPrefs.WORKSPACE_LOCK, locked)
                }

                override fun onAddNewAppsToHomeChange(enabled: Boolean) {
                    state = state.copy(addNewAppsToHome = enabled)
                    LauncherPrefs.get(activity).put(LauncherPrefs.ADD_NEW_APPS_TO_HOME, enabled)
                }

                override fun onAllowRotationChange(enabled: Boolean) {
                    state = state.copy(allowRotation = enabled)
                    LauncherPrefs.get(activity).put(LauncherPrefs.ALLOW_ROTATION, enabled)
                }

                override fun onFixedLandscapeChange(enabled: Boolean) {
                    state = state.copy(fixedLandscape = enabled)
                    LauncherPrefs.get(activity).put(LauncherPrefs.FIXED_LANDSCAPE_MODE, enabled)
                    activity.requestedOrientation =
                        if (enabled) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                        else ActivityInfo.SCREEN_ORIENTATION_USER
                }

                override fun onShowDesktopLabelsChange(enabled: Boolean) {
                    state = state.copy(showDesktopLabels = enabled)
                    LauncherPrefs.get(activity).put(LauncherPrefs.SHOW_DESKTOP_LABELS, enabled)
                }

                override fun onShowDrawerLabelsChange(enabled: Boolean) {
                    state = state.copy(showDrawerLabels = enabled)
                    LauncherPrefs.get(activity).put(LauncherPrefs.SHOW_DRAWER_LABELS, enabled)
                }

                override fun onAllAppsThemedIconsChange(enabled: Boolean) {
                    state = state.copy(allAppsThemedIcons = enabled)
                    LauncherPrefs.get(activity).put(LauncherPrefs.ALLAPPS_THEMED_ICONS, enabled)
                }

                override fun onOpenIconPackPicker() {
                    destination = Destination.ICON_PACKS
                }

                override fun onOpenHiddenApps() {
                    val needGate =
                        !sessionAuthenticated &&
                            AviumHiddenAppsStore.isAuthEnabled(activity) &&
                            AviumHiddenAppsStore.getHiddenCount(activity) > 0
                    AviumBiometricHelper.authenticateIfRequired(
                        context = activity,
                        title = activity.getString(AviumR.string.avium_hidden_apps_title),
                        subtitle =
                            activity.getString(AviumR.string.avium_hidden_apps_auth_prompt_subtitle),
                        requireAuth = needGate,
                    ) {
                        sessionAuthenticated = true
                        destination = Destination.HIDDEN_APPS
                    }
                }

                override fun onOpenNotificationDots() {
                    val badgingEnabled =
                        SettingsCache.INSTANCE.get(activity).getValue(NOTIFICATION_BADGING_URI)
                    if (badgingEnabled && !isNotificationServiceEnabled(activity)) {
                        NotificationDotsPreference.NotificationAccessConfirmation()
                            .show(activity.supportFragmentManager, "notification_access")
                    } else {
                        val extras =
                            Bundle().apply {
                                putString(
                                    SettingsActivity.EXTRA_FRAGMENT_HIGHLIGHT_KEY,
                                    "notification_badging",
                                )
                            }
                        runCatching {
                            activity.startActivity(
                                Intent("android.settings.NOTIFICATION_SETTINGS")
                                    .putExtra(EXTRA_SHOW_FRAGMENT_ARGS, extras)
                            )
                        }
                    }
                }

                override fun onDrawerBlurEnabledChange(enabled: Boolean) {
                    state = state.copy(drawerBlurEnabled = enabled)
                    LauncherPrefs.get(activity).put(LauncherPrefs.DRAWER_BLUR_ENABLED, enabled)
                }

                override fun onDrawerOpenKeyboardChange(enabled: Boolean) {
                    state = state.copy(drawerOpenKeyboard = enabled)
                    LauncherPrefs.get(activity).put(LauncherPrefs.DRAWER_OPEN_KEYBOARD, enabled)
                }

                override fun onShowQsbOnHomeScreenChange(enabled: Boolean) {
                    state = state.copy(showQsbOnHomeScreen = enabled)
                    LauncherPrefs.get(activity).put(LauncherPrefs.SHOW_QSB_ON_HOMESCREEN, enabled)
                }

                override fun onOpenSearchProvider() {
                    val intent =
                        LauncherComponentProvider.get(activity).searchRoleApi.getRoleConfigIntent()
                    if (intent != null) {
                        runCatching { activity.startActivity(intent) }
                    }
                }

                override fun onOpenCustomizeSearchBar() {
                    LauncherComponentProvider.get(activity)
                        .oseWidgetOptionsProvider
                        .getWidgetReconfigureAction()
                        ?.invoke(activity)
                }

                override fun onDoubleTapSleepChange(enabled: Boolean) {
                    state = state.copy(doubleTapSleep = enabled)
                    LauncherPrefs.get(activity).put(LauncherPrefs.DOUBLE_TAP_SLEEP, enabled)
                }

                override fun onFolderStyleChange(style: AviumFolderStyle) {
                    state = state.copy(folderStyle = style)
                    LauncherPrefs.get(activity).put(LauncherPrefs.FOLDER_SHAPE_STYLE, style.prefValue)
                }

                override fun onSwipeDownActionChange(action: AviumSwipeDownAction) {
                    state = state.copy(swipeDownAction = action)
                    LauncherPrefs.get(activity).put(LauncherPrefs.SWIPE_DOWN_ACTION, action.prefValue)
                }

                override fun onTabletOverviewStyleChange(enabled: Boolean) {
                    state = state.copy(tabletOverviewStyle = enabled)
                    LauncherPrefs.get(activity)
                        .putSync(LauncherPrefs.TABLET_OVERVIEW_STYLE.to(enabled))
                    Toast.makeText(
                            activity,
                            R.string.pref_tablet_overview_style_restart_toast,
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                    Handler(Looper.getMainLooper())
                        .postDelayed(
                            { Process.killProcess(Process.myPid()) },
                            LAUNCHER_RESTART_DELAY_MILLIS,
                        )
                }

                override fun onOpenDeveloperOptions() {
                    onOpenDeveloperOptions()
                }
            }
        }

        AnimatedContent(
            targetState = destination,
            transitionSpec = {
                if (targetState != Destination.MAIN) {
                    (slideInHorizontally { it / 5 } + fadeIn())
                        .togetherWith(slideOutHorizontally { -it / 8 } + fadeOut())
                } else {
                    (slideInHorizontally { -it / 5 } + fadeIn())
                        .togetherWith(slideOutHorizontally { it / 8 } + fadeOut())
                }
            },
            label = "aviumSettingsSubpage",
        ) { target ->
            when (target) {
                Destination.MAIN -> {
                    AviumSettingsScreen(state = state, callbacks = callbacks)
                }

                Destination.HIDDEN_APPS -> {
                    AviumHiddenAppsScreen(
                        apps = hiddenApps,
                        requireAuth = requireHiddenAuth,
                        authAvailable = authAvailable,
                        iconShape = state.iconShape,
                        onNavigateBack = {
                            if (startDest == Destination.MAIN) {
                                destination = Destination.MAIN
                            } else {
                                activity.finish()
                            }
                        },
                        onToggleHidden = { entry, nextHidden ->
                            AviumHiddenAppsStore.setHidden(activity, entry.storageKey, nextHidden)
                            hiddenApps =
                                hiddenApps
                                    .map { item ->
                                        if (item.storageKey == entry.storageKey) {
                                            item.copy(isHidden = nextHidden)
                                        } else {
                                            item
                                        }
                                    }
                                    .sortedWith(
                                        compareByDescending<AviumHiddenAppEntry> { it.isHidden }
                                            .thenBy { it.label.lowercase() }
                                    )
                            state = buildState(activity, highlightKey)
                        },
                        onRequireAuthChange = { enabled ->
                            requireHiddenAuth = enabled
                            AviumHiddenAppsStore.setAuthEnabled(activity, enabled)
                        },
                    )
                }

                Destination.ICON_PACKS -> {
                    AviumIconPackPickerScreen(
                        packs = iconPacks,
                        selectedPackage = selectedIconPack,
                        previewSamples = previewSamples,
                        iconShape = state.iconShape,
                        onNavigateBack = {
                            if (startDest == Destination.MAIN) {
                                destination = Destination.MAIN
                            } else {
                                activity.finish()
                            }
                        },
                        onSelectPack = { packPkg ->
                            selectedIconPack = packPkg
                            AviumIconPackBridge.setSelectedPack(activity, packPkg)
                            state = buildState(activity, highlightKey)
                        },
                    )
                }
            }
        }
    }

    private fun buildState(
        context: Context,
        highlightKey: String?,
    ): AviumSettingsState {
        val prefs = LauncherPrefs.get(context)
        val idp = InvariantDeviceProfile.INSTANCE.get(context)

        val gridOptions =
            runCatching {
                val parsed = idp.parseAllGridOptions(context)
                    .filter { it.numColumns >= 3 }
                    .distinctBy { it.numColumns }
                    .sortedBy { it.numColumns }
                val effective = if (parsed.isNotEmpty()) parsed else idp.parseAllGridOptions(context).distinctBy { it.name }
                effective.map { opt ->
                    AviumGridOption(
                        name = opt.name,
                        label = "${opt.numColumns}",
                        columns = opt.numColumns,
                        rows = opt.numRows,
                    )
                }
            }.getOrDefault(emptyList())

        val currentGridName =
            prefs.get(LauncherPrefs.GRID_NAME)
                ?: gridOptions
                    .firstOrNull { it.columns == idp.numColumns && it.rows == idp.numRows }
                    ?.name
                ?: ""

        val badgingEnabled = SettingsCache.INSTANCE.get(context).getValue(NOTIFICATION_BADGING_URI)
        val serviceEnabled = !badgingEnabled || isNotificationServiceEnabled(context)
        val notificationDotsSummary =
            when {
                !badgingEnabled -> context.getString(R.string.notification_dots_desc_off)
                !serviceEnabled -> context.getString(R.string.title_missing_notification_access)
                else -> context.getString(R.string.notification_dots_desc_on)
            }

        val showQsbSection = Flags.enableFixedQsbAtBottom()
        val showQsbOnHome = prefs.get(LauncherPrefs.SHOW_QSB_ON_HOMESCREEN)
        val component = LauncherComponentProvider.get(context)
        val searchRoleIntent = runCatching { component.searchRoleApi.getRoleConfigIntent() }.getOrNull()
        val searchProviderSummary =
            if (showQsbSection && searchRoleIntent != null) {
                val pkg = runCatching { component.oseManager.oseInfo.value.pkg }.getOrNull()
                val label = pkg?.let { loadPackageName(context, it) }
                label?.toString() ?: context.getString(R.string.search_provider_none)
            } else {
                null
            }
        val showCustomizeSearchBar =
            showQsbSection &&
                showQsbOnHome &&
                runCatching { component.oseWidgetOptionsProvider.getWidgetReconfigureAction() != null }
                    .getOrDefault(false)

        val devEnabled =
            Utilities.IS_DEBUG_DEVICE &&
                SettingsCache.INSTANCE.get(context)
                    .getValue(Settings.Global.getUriFor(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED))

        val showFixedLandscape = false
        val themeManager = ThemeManager.INSTANCE.get(context)
        val iconState = themeManager.iconState
        val iconShapePrefKey = prefs.get(ThemeManager.PREF_ICON_SHAPE)
        val iconShape =
            AviumIconShapeData(
                key = "$iconShapePrefKey|${iconState.iconMask}",
                path = iconState.iconShape.getPath(ShapeDelegate.DEFAULT_PATH_SIZE),
            )

        return AviumSettingsState(
            gridOptions = gridOptions,
            selectedGridName = currentGridName,
            previewColumns = idp.numColumns,
            previewRows = idp.numRows,
            iconSizeScale = prefs.get(LauncherPrefs.ICON_SIZE_SCALE).coerceIn(80, 120),
            iconShape = iconShape,
            workspaceLocked = prefs.get(LauncherPrefs.WORKSPACE_LOCK),
            addNewAppsToHome = prefs.get(LauncherPrefs.ADD_NEW_APPS_TO_HOME),
            showAllowRotation = true,
            allowRotation = prefs.get(LauncherPrefs.ALLOW_ROTATION),
            showFixedLandscape = showFixedLandscape,
            fixedLandscape = prefs.get(LauncherPrefs.FIXED_LANDSCAPE_MODE),
            showDesktopLabels = prefs.get(LauncherPrefs.SHOW_DESKTOP_LABELS),
            showDrawerLabels = prefs.get(LauncherPrefs.SHOW_DRAWER_LABELS),
            allAppsThemedIcons = prefs.get(LauncherPrefs.ALLAPPS_THEMED_ICONS),
            iconPackSummary = AviumIconPackBridge.getSelectedPackSummary(context),
            hiddenAppsCount = AviumHiddenAppsStore.getHiddenCount(context),
            notificationDotsSummary = notificationDotsSummary,
            notificationDotsWarning = !serviceEnabled,
            drawerBlurEnabled = prefs.get(LauncherPrefs.DRAWER_BLUR_ENABLED),
            drawerOpenKeyboard = prefs.get(LauncherPrefs.DRAWER_OPEN_KEYBOARD),
            showQsbSection = showQsbSection,
            showQsbOnHomeScreen = showQsbOnHome,
            searchProviderSummary = searchProviderSummary,
            showCustomizeSearchBar = showCustomizeSearchBar,
            doubleTapSleep = prefs.get(LauncherPrefs.DOUBLE_TAP_SLEEP),
            swipeDownAction =
                AviumSwipeDownAction.fromPrefValue(prefs.get(LauncherPrefs.SWIPE_DOWN_ACTION)),
            folderStyle =
                AviumFolderStyle.fromPrefValue(prefs.get(LauncherPrefs.FOLDER_SHAPE_STYLE)),
            tabletOverviewStyle = prefs.get(LauncherPrefs.TABLET_OVERVIEW_STYLE),
            showDeveloperOptions = false,
            highlightKey = highlightKey,
            titleLockLayout = context.getString(R.string.settings_lock_layout_title),
            summaryLockLayoutOn = context.getString(R.string.settings_lock_layout_summary_on),
            summaryLockLayoutOff = context.getString(R.string.settings_lock_layout_summary_off),
            titleNotificationDots = context.getString(R.string.notification_dots_title),
            titleAutoAddIcons = context.getString(R.string.auto_add_shortcuts_label),
            summaryAutoAddIcons = context.getString(R.string.auto_add_shortcuts_description),
            titleShowSearchBar = context.getString(R.string.title_show_search_bar),
            summaryShowSearchBar = context.getString(R.string.subtitle_show_search_bar),
            titleSearchProvider = context.getString(R.string.search_provider_title),
            titleCustomizeSearchBar = context.getString(R.string.search_bar_customize),
            titleDrawerOpenKeyboard = context.getString(R.string.drawer_open_keyboard_title),
            summaryDrawerOpenKeyboard = context.getString(R.string.drawer_open_keyboard_summary),
            titleThemedIconsDrawer = context.getString(R.string.pref_themed_icons_title),
            summaryThemedIconsDrawer = context.getString(R.string.pref_themed_icons_summary),
            titleDesktopShowLabels = context.getString(R.string.desktop_show_labels),
            titleDrawerShowLabels = context.getString(R.string.drawer_show_labels),
            titleAllowRotation = context.getString(R.string.allow_rotation_title),
            summaryAllowRotation = context.getString(R.string.allow_rotation_desc),
            titleDoubleTapSleep = context.getString(R.string.pref_dt_gesture_title),
            summaryDoubleTapSleep = context.getString(R.string.pref_dt_gesture_summary),
            titleTabletOverview = context.getString(R.string.pref_tablet_overview_style_title),
            summaryTabletOverviewOn = context.getString(R.string.pref_tablet_overview_style_summary_on),
            summaryTabletOverviewOff = context.getString(R.string.pref_tablet_overview_style_summary_off),
        )
    }

    private fun isNotificationServiceEnabled(context: Context): Boolean {
        val enabledListeners =
            Settings.Secure.getString(context.contentResolver, NOTIFICATION_ENABLED_LISTENERS)
                ?: return false
        val listener = ComponentName(context, NotificationListener::class.java)
        return enabledListeners.contains(listener.flattenToString()) ||
            enabledListeners.contains(listener.flattenToShortString())
    }

}
