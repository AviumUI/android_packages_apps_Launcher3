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

package org.avium.launcher.extras

import android.content.Intent
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherPrefChangeListener
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.graphics.ShapeDelegate
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.settings.SettingsActivity
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.Executors.MODEL_EXECUTOR
import com.android.launcher3.views.BaseDragLayer
import org.avium.launcher.module.R as AviumR
import org.avium.launcher.settings.AviumIconShapeData
import org.avium.launcher.theme.AviumMotionSpecs

/**
 * Floating [AbstractFloatingView] host presenting [AviumHiddenSpaceOverlay] in Launcher's
 * DragLayer with native predictive-back support, biometric verification, workspace spatial scale,
 * and shared 120Hz async blur via [FolderDepthController].
 */
class AviumHiddenSpaceHost private constructor(private val launcher: Launcher) :
    AbstractFloatingView(launcher, null) {

    private val uiState = mutableStateOf(AviumHiddenSpaceState(visible = false))
    private var removed = false
    private val activeSprings = mutableListOf<SpringAnimation>()
    private val finishCloseRunnable = Runnable { removeFromDragLayer() }

    private val hiddenPrefListener = LauncherPrefChangeListener { reloadHiddenAppsAsync() }

    init {
        layoutParams =
            BaseDragLayer.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply {
                ignoreInsets = true
            }

        val composeView =
            ComposeView(launcher).apply {
                layoutParams = LayoutParams(MATCH_PARENT, MATCH_PARENT)
                setContent {
                    AviumHiddenSpaceOverlay(
                        state = uiState.value,
                        callbacks =
                            object : AviumHiddenSpaceCallbacks {
                                override fun onLaunchApp(entry: AviumHiddenAppEntry) {
                                    close(false)
                                    AviumHiddenAppsStore.launchEntry(launcher, entry)
                                }

                                override fun onOpenManage() {
                                    close(true)
                                    val intent =
                                        Intent(Intent.ACTION_APPLICATION_PREFERENCES)
                                            .setPackage(launcher.packageName)
                                            .putExtra(
                                                SettingsActivity.EXTRA_INITIAL_DESTINATION,
                                                SettingsActivity.DESTINATION_HIDDEN_APPS,
                                            )
                                            .putExtra(SettingsActivity.EXTRA_AUTH_BYPASS, true)
                                            .addFlags(
                                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                                    Intent.FLAG_ACTIVITY_CLEAR_TASK
                                            )
                                    launcher.startActivity(intent)
                                }

                                override fun onDismiss() {
                                    close(true)
                                }

                                override fun onDismissAnimationFinished() {
                                    removeFromDragLayer()
                                }
                            },
                    )
                }
            }
        addView(composeView)
    }

    private fun open() {
        mIsOpen = true
        LauncherPrefs.get(launcher)
            .addListener(
                hiddenPrefListener,
                LauncherPrefs.HIDDEN_APPS,
                LauncherPrefs.ICON_PACK_PACKAGE,
            )
        launcher.dragLayer.addView(this)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        reloadHiddenAppsAsync()

        animateWorkspaceScale(SPACE_OPEN_SCALE, animate = true)
        launcher.depthController?.setFolderOverlayBlurActive(true)
        post {
            if (mIsOpen) {
                uiState.value = uiState.value.copy(visible = true)
            }
        }
    }

    private fun reloadHiddenAppsAsync() {
        val iconShape = buildIconShape()
        MODEL_EXECUTOR.execute {
            val loaded = AviumHiddenAppsStore.loadHiddenApps(launcher)
            MAIN_EXECUTOR.execute {
                if (!removed) {
                    uiState.value =
                        uiState.value.copy(
                            hiddenApps = loaded,
                            iconShape = iconShape,
                        )
                }
            }
        }
    }

    private fun buildIconShape(): AviumIconShapeData {
        val themeManager = ThemeManager.INSTANCE.get(launcher)
        val iconState = themeManager.iconState
        val prefKey = LauncherPrefs.get(launcher).get(ThemeManager.PREF_ICON_SHAPE)
        return AviumIconShapeData(
            key = "$prefKey|${iconState.iconMask}",
            path = iconState.iconShape.getPath(ShapeDelegate.DEFAULT_PATH_SIZE),
        )
    }

    override fun handleClose(animate: Boolean) {
        if (!mIsOpen && removed) return
        mIsOpen = false
        removeCallbacks(finishCloseRunnable)
        launcher.depthController?.setFolderOverlayBlurActive(false)

        if (!animate) {
            animateWorkspaceScale(1f, animate = false)
            uiState.value = uiState.value.copy(visible = false)
            removeFromDragLayer()
            return
        }

        animateWorkspaceScale(1f, animate = true)
        uiState.value = uiState.value.copy(visible = false)
        postDelayed(finishCloseRunnable, CLOSE_SAFETY_TIMEOUT_MS)
    }

    override fun isOfType(@FloatingViewType type: Int): Boolean =
        (type and TYPE_OPTIONS_POPUP) != 0

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean = false

    override fun onTouchEvent(event: MotionEvent): Boolean = true

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(finishCloseRunnable)
        LauncherPrefs.get(launcher)
            .removeListener(
                hiddenPrefListener,
                LauncherPrefs.HIDDEN_APPS,
                LauncherPrefs.ICON_PACK_PACKAGE,
            )
        launcher.depthController?.setFolderOverlayBlurActive(false)
        cancelActiveSprings()
        resetWorkspaceScaleImmediate()
    }

    private fun animateWorkspaceScale(targetScale: Float, animate: Boolean) {
        cancelActiveSprings()
        val targets = listOfNotNull<View>(launcher.workspace, launcher.hotseat)
        if (!animate) {
            targets.forEach { v ->
                v.scaleX = targetScale
                v.scaleY = targetScale
            }
            return
        }
        targets.forEach { v ->
            if (v.width > 0 && v.height > 0) {
                v.pivotX = v.width * 0.5f
                v.pivotY = v.height * 0.5f
            }
            val sx = AviumMotionSpecs.createSpatialSpring(v, DynamicAnimation.SCALE_X, targetScale)
            val sy = AviumMotionSpecs.createSpatialSpring(v, DynamicAnimation.SCALE_Y, targetScale)
            activeSprings.add(sx)
            activeSprings.add(sy)
            sx.start()
            sy.start()
        }
    }

    private fun cancelActiveSprings() {
        activeSprings.forEach { it.cancel() }
        activeSprings.clear()
    }

    private fun resetWorkspaceScaleImmediate() {
        launcher.workspace?.apply {
            scaleX = 1f
            scaleY = 1f
        }
        launcher.hotseat?.apply {
            scaleX = 1f
            scaleY = 1f
        }
    }

    private fun removeFromDragLayer() {
        if (removed) return
        removed = true
        removeCallbacks(finishCloseRunnable)
        if (parent != null) {
            launcher.dragLayer.removeView(this)
        }
    }

    companion object {
        private const val SPACE_OPEN_SCALE = 0.94f
        private const val CLOSE_SAFETY_TIMEOUT_MS = 380L

        @JvmStatic
        @JvmOverloads
        fun show(launcher: Launcher, bypassAuth: Boolean = false): Boolean {
            if (getOpenView<AviumHiddenSpaceHost>(launcher, TYPE_OPTIONS_POPUP) != null) {
                return true
            }
            val requireAuth = !bypassAuth && AviumHiddenAppsStore.isAuthEnabled(launcher)
            AviumBiometricHelper.authenticateIfRequired(
                context = launcher,
                title = launcher.getString(AviumR.string.avium_hidden_space_title),
                subtitle = launcher.getString(AviumR.string.avium_hidden_apps_auth_prompt_subtitle),
                requireAuth = requireAuth,
            ) {
                if (launcher.isDestroyed || launcher.isFinishing) return@authenticateIfRequired
                if (getOpenView<AviumHiddenSpaceHost>(launcher, TYPE_OPTIONS_POPUP) != null) {
                    return@authenticateIfRequired
                }
                closeAllOpenViews(launcher, true)
                AviumHiddenSpaceHost(launcher).open()
            }
            return true
        }
    }
}
