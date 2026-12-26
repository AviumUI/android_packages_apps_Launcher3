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

package org.avium.launcher.edit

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
import com.android.launcher3.popup.WorkspaceLongPressOptions
import com.android.launcher3.views.BaseDragLayer
import org.avium.launcher.theme.AviumMotionSpecs

/**
 * Thin AbstractFloatingView host mounting [AviumWorkspaceEditOverlay] edge-to-edge in Launcher's
 * DragLayer. Integrates natively with predictive back, closeAllOpenViews lifecycle, workspace
 * spatial scale spring, and SurfaceFlinger wallpaper blur driven by AviumBlurMotion's 120Hz
 * critically-damped chase spring.
 */
class AviumWorkspaceEditHost private constructor(private val launcher: Launcher) :
    AbstractFloatingView(launcher, null) {

    private val uiState =
        mutableStateOf(
            AviumWorkspaceEditState(
                visible = false,
                workspaceLocked = LauncherPrefs.get(launcher).get(LauncherPrefs.WORKSPACE_LOCK),
            )
        )

    private var removed = false
    private val activeSprings = mutableListOf<SpringAnimation>()

    private val lockPrefListener = LauncherPrefChangeListener {
        val locked = LauncherPrefs.get(launcher).get(LauncherPrefs.WORKSPACE_LOCK)
        uiState.value = uiState.value.copy(workspaceLocked = locked)
    }

    private val finishCloseRunnable = Runnable { removeFromDragLayer() }

    init {
        layoutParams =
            BaseDragLayer.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply {
                ignoreInsets = true
            }

        val composeView =
            ComposeView(launcher).apply {
                layoutParams = LayoutParams(MATCH_PARENT, MATCH_PARENT)
                setContent {
                    AviumWorkspaceEditOverlay(
                        state = uiState.value,
                        callbacks =
                            object : AviumWorkspaceEditCallbacks {
                                override fun onWallpaper() {
                                    close(true)
                                    WorkspaceLongPressOptions.startWallpaperPicker(
                                        launcher,
                                        launcher.rootView,
                                    )
                                }

                                override fun onWidgets() {
                                    close(true)
                                    WorkspaceLongPressOptions.openWidgetPicker(launcher)
                                }

                                override fun onToggleWorkspaceLock() {
                                    val prefs = LauncherPrefs.get(launcher)
                                    val nextLocked = !prefs.get(LauncherPrefs.WORKSPACE_LOCK)
                                    prefs.put(LauncherPrefs.WORKSPACE_LOCK, nextLocked)
                                    uiState.value = uiState.value.copy(workspaceLocked = nextLocked)
                                }

                                override fun onSettings() {
                                    close(true)
                                    val intent =
                                        Intent(Intent.ACTION_APPLICATION_PREFERENCES)
                                            .setPackage(launcher.packageName)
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

                                override fun onBlurDepthChanged(depthFraction: Float) {
                                    applyWallpaperBlurDepth(depthFraction)
                                }
                            },
                    )
                }
            }
        addView(composeView)
    }

    private fun open() {
        mIsOpen = true
        LauncherPrefs.get(launcher).addListener(lockPrefListener, LauncherPrefs.WORKSPACE_LOCK)
        launcher.dragLayer.addView(this)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

        animateWorkspaceScale(EDIT_MODE_SCALE, animate = true)
        post {
            if (mIsOpen) {
                uiState.value = uiState.value.copy(visible = true)
            }
        }
    }

    override fun handleClose(animate: Boolean) {
        if (!mIsOpen && removed) return
        mIsOpen = false
        removeCallbacks(finishCloseRunnable)

        if (!animate) {
            animateWorkspaceScale(1f, animate = false)
            applyWallpaperBlurDepth(0f)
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
        LauncherPrefs.get(launcher).removeListener(lockPrefListener, LauncherPrefs.WORKSPACE_LOCK)
        applyWallpaperBlurDepth(0f)
        cancelActiveSprings()
        resetWorkspaceScaleImmediate()
    }

    private fun applyWallpaperBlurDepth(@Suppress("UNUSED_PARAMETER") depthFraction: Float) {
        // Keep desktop edit preview and live wallpaper crisp (0px blur) and completely decoupled
        // from folderDepth so edit-mode transitions never blur the home screen or race with folders.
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
        applyWallpaperBlurDepth(0f)
        if (parent != null) {
            launcher.dragLayer.removeView(this)
        }
    }

    companion object {
        private const val EDIT_MODE_SCALE = 0.94f
        private const val CLOSE_SAFETY_TIMEOUT_MS = 360L

        @JvmStatic
        fun show(launcher: Launcher): Boolean {
            if (getOpenView<AviumWorkspaceEditHost>(launcher, TYPE_OPTIONS_POPUP) != null) {
                return true
            }
            closeAllOpenViewsExcept(launcher, true, TYPE_OPTIONS_POPUP)
            AviumWorkspaceEditHost(launcher).open()
            return true
        }
    }
}
