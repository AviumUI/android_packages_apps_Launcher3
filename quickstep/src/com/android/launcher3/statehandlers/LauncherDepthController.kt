/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.launcher3.statehandlers

import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.Flags
import com.android.launcher3.LauncherState
import com.android.launcher3.Utilities
import com.android.launcher3.uioverrides.QuickstepLauncher
import com.android.launcher3.util.BlurBackgroundHelper
import com.android.launcher3.util.ListenableRef
import org.avium.motion.blur.AviumBlurFocusCurve

/** Controls blur and wallpaper zoom, for the Launcher surface only. */
class LauncherDepthController(
    private val launcher: QuickstepLauncher,
    blurState: ListenableRef<Boolean>,
) : DepthController<LauncherState, QuickstepLauncher>(launcher, blurState) {

    /**
     * Latches workspace view blur across the async BLUR_OUT tail after All Apps settles back to
     * NORMAL so icons and wallpaper always unblur in unified lockstep with zero early snap-pop.
     */
    private var mWorkspaceBlurLatched = false
    private var mAsyncScrimLatchedBaseColor = Color.TRANSPARENT
    private var mFolderOverlayBlurActive = false
    private var mIndexOverlayBlurActive = false

    private fun shouldStateBlurBackground(state: LauncherState): Boolean {
        return state == LauncherState.ALL_APPS ||
            state.isInOverview ||
            state == LauncherState.HINT_STATE ||
            state == LauncherState.BACKGROUND_APP
    }

    override fun resolveStateBlurTarget(toState: LauncherState): Float {
        return if (shouldStateBlurBackground(toState)) toState.getDepth(launcher) else 0f
    }

    private fun isInteractiveClearBlurState(state: LauncherState?): Boolean {
        return state == LauncherState.SPRING_LOADED || state == LauncherState.EDIT_MODE
    }

    override fun getBlurStateDepth(): Float {
        val stateManager = launcher.stateManager
        val currentState = stateManager.state
        val stableState = stateManager.currentStableState
        val targetState = stateManager.targetState
        if (isInteractiveClearBlurState(currentState) || isInteractiveClearBlurState(targetState)) {
            return 0f
        }
        val currentBlurs = shouldStateBlurBackground(currentState)
        val stableBlurs = shouldStateBlurBackground(stableState)
        val targetBlurs = targetState != null && shouldStateBlurBackground(targetState)
        if (!currentBlurs && !stableBlurs && !targetBlurs) {
            return 0f
        }
        return stateDepth.value
    }

    override fun setFolderOverlayBlurActive(active: Boolean) {
        val target = if (active) OVERLAY_BLUR_DEPTH else 0f
        if (mFolderOverlayBlurActive == active &&
            ((active && folderDepth.value > 0f) || (!active && folderDepth.value == 0f))
        ) {
            return
        }
        mFolderOverlayBlurActive = active
        folderDepth.value = target
        applyDepthAndBlur()
    }

    override fun setIndexOverlayBlurActive(active: Boolean) {
        val target = if (active) OVERLAY_BLUR_DEPTH else 0f
        if (mIndexOverlayBlurActive == active &&
            ((active && indexOverlayDepth.value > 0f) || (!active && indexOverlayDepth.value == 0f))
        ) {
            return
        }
        mIndexOverlayBlurActive = active
        indexOverlayDepth.value = target
        applyDepthAndBlur()
    }

    override fun clearWorkspaceDepthTargets() {
        mWorkspaceBlurLatched = false
        mFolderOverlayBlurActive = false
        mIndexOverlayBlurActive = false
        mAsyncScrimLatchedBaseColor = Color.TRANSPARENT
        launcher.depthBlurTargets.forEach { it.setRenderEffect(null) }
        if (canRunAsyncBlur()) {
            launcher.scrimView?.clearAviumAsyncBlurScrim()
        }
    }

    override fun onDepthAndBlurApplied() {
        super.onDepthAndBlurApplied()
        blurWorkspaceDepthTargets()
        syncAsyncBlurScrim()
    }

    /** Returns `true` if the workspace should be blurred. This return value is only for tests. */
    @VisibleForTesting
    fun blurWorkspaceDepthTargets(): Boolean {
        if (Flags.allAppsSurface()) {
            // AllApps is in a separate layer, so we use background blur and don't blur views.
            return false
        }
        val stateManager = launcher.stateManager
        val currentStableState = stateManager.currentStableState
        val targetState = stateManager.targetState ?: stateManager.state
        // Only blur workspace if the current state wants to blur based on the target state.
        val shouldBlurWorkspace =
            currentStableState.shouldBlurWorkspace(launcher, targetState)
        // Also keep workspace icons in optical lockstep with wallpaper blur across
        // Home <-> Overview and App -> Home reveal transitions without changing the return value
        // checked by unit tests.
        val hasOpenFolder =
            AbstractFloatingView.hasOpenView(launcher, AbstractFloatingView.TYPE_FOLDER)
        if (hasOpenFolder && folderDepth.value > 0.001f) {
            mFolderOverlayBlurActive = true
        } else if (!hasOpenFolder && !mFolderOverlayBlurActive && folderDepth.value > 0f) {
            folderDepth.value = 0f
        } else if (
            mFolderOverlayBlurActive &&
                folderDepth.value <= 0.001f &&
                !hasOpenFolder &&
                !isAsyncBlurChasing()
        ) {
            mFolderOverlayBlurActive = false
        }
        val isOverviewOrRevealWorkspaceTransition =
            !Utilities.shouldReduceWorkspaceBlurUsage(launcher) &&
                ((currentStableState == LauncherState.NORMAL &&
                    (targetState.isInOverview ||
                        targetState == LauncherState.HINT_STATE ||
                        isGestureOverviewBlurActive())) ||
                    ((currentStableState.isInOverview ||
                        currentStableState == LauncherState.BACKGROUND_APP) &&
                        targetState == LauncherState.NORMAL))
        val isNormalOverlayBlurActive =
            !Utilities.shouldReduceWorkspaceBlurUsage(launcher) &&
                (mFolderOverlayBlurActive ||
                    mIndexOverlayBlurActive ||
                    widgetDepth.value > 0.001f)
        val activeWorkspaceBlur =
            shouldBlurWorkspace ||
                isOverviewOrRevealWorkspaceTransition ||
                isNormalOverlayBlurActive
        // Map foreground workspace labels & icons with a steeper perceptual focus curve (~50ms
        // ahead of wallpaper Kawase blur) and detach RenderEffect cleanly below 0.55px sigma so
        // desktop text locks into razor-sharp native subpixel rendering with zero lingering fuzz.
        val linearRadius =
            if (mCurrentLinearBlurExact > 0f) mCurrentLinearBlurExact else mCurrentBlur.toFloat()
        val foregroundSigma =
            if (mMaxBlurRadius > 0) {
                AviumBlurFocusCurve.mapForegroundBlurSigma(
                    linearRadius,
                    mMaxBlurRadius.toFloat(),
                )
            } else {
                0f
            }
        val hasVisibleBlur = foregroundSigma > 0f

        if (activeWorkspaceBlur && hasVisibleBlur) {
            mWorkspaceBlurLatched = true
        } else if (!hasVisibleBlur) {
            mWorkspaceBlurLatched = false
        }

        val applyWorkspaceBlur = (activeWorkspaceBlur || mWorkspaceBlurLatched) && hasVisibleBlur

        val blurEffect =
            if (applyWorkspaceBlur) {
                RenderEffect.createBlurEffect(
                    foregroundSigma,
                    foregroundSigma,
                    Shader.TileMode.DECAL,
                )
            } else {
                null
            }
        Log.d(
            TAG,
            "shouldBlurWorkspace: $shouldBlurWorkspace" +
                " overviewHome: $isOverviewOrRevealWorkspaceTransition" +
                " latched: $mWorkspaceBlurLatched" +
                " targetState: $targetState" +
                " currentStableState: $currentStableState" +
                " mCurrentBlur: $mCurrentBlur" +
                " mLauncher.getDepthBlurTargets(): ${launcher.depthBlurTargets}",
        )
        launcher.depthBlurTargets.forEach { it.setRenderEffect(blurEffect) }
        return shouldBlurWorkspace
    }

    private fun resolveAsyncScrimBaseColor(
        currentState: LauncherState,
        stableState: LauncherState,
        targetState: LauncherState,
    ): Int {
        return when {
            mIndexOverlayBlurActive ->
                BlurBackgroundHelper.getFullBleedBlurScrimColor(launcher, shouldBlur())
            isGestureOverviewBlurActive() ->
                LauncherState.OVERVIEW.getWorkspaceScrimColor(launcher)
            targetState == LauncherState.ALL_APPS ->
                LauncherState.ALL_APPS.getWorkspaceScrimColor(launcher)
            targetState.isInOverview || targetState == LauncherState.HINT_STATE ->
                LauncherState.OVERVIEW.getWorkspaceScrimColor(launcher)
            (currentState == LauncherState.ALL_APPS || stableState == LauncherState.ALL_APPS) &&
                !shouldStateBlurBackground(targetState) ->
                LauncherState.ALL_APPS.getWorkspaceScrimColor(launcher)
            (currentState.isInOverview ||
                currentState == LauncherState.HINT_STATE ||
                currentState == LauncherState.BACKGROUND_APP ||
                stableState.isInOverview ||
                stableState == LauncherState.HINT_STATE ||
                stableState == LauncherState.BACKGROUND_APP) &&
                !shouldStateBlurBackground(targetState) ->
                if (mAsyncScrimLatchedBaseColor != Color.TRANSPARENT) {
                    mAsyncScrimLatchedBaseColor
                } else {
                    LauncherState.OVERVIEW.getWorkspaceScrimColor(launcher)
                }
            !shouldStateBlurBackground(currentState) &&
                !shouldStateBlurBackground(stableState) &&
                !shouldStateBlurBackground(targetState) &&
                mAsyncScrimLatchedBaseColor != Color.TRANSPARENT ->
                mAsyncScrimLatchedBaseColor
            else -> Color.TRANSPARENT
        }
    }

    private fun syncAsyncBlurScrim() {
        if (!canRunAsyncBlur()) {
            return
        }
        val scrimView = launcher.scrimView ?: return
        val stateManager = launcher.stateManager
        val currentState = stateManager.state
        val stableState = stateManager.currentStableState
        val targetState = stateManager.targetState ?: currentState
        val baseColor = resolveAsyncScrimBaseColor(currentState, stableState, targetState)

        if (baseColor != Color.TRANSPARENT && shouldBlur()) {
            if (mCurrentBlur > 0 || mCurrentBlurScrimAlpha > 0.015f || isAsyncBlurChasing()) {
                mAsyncScrimLatchedBaseColor = baseColor
                scrimView.setAviumAsyncBlurScrim(baseColor, mCurrentBlurScrimAlpha)
            } else {
                mAsyncScrimLatchedBaseColor = Color.TRANSPARENT
                scrimView.clearAviumAsyncBlurScrim()
            }
        } else {
            mAsyncScrimLatchedBaseColor = Color.TRANSPARENT
            scrimView.clearAviumAsyncBlurScrim()
        }
    }

    companion object {
        private const val OVERLAY_BLUR_DEPTH = 0.33f
    }
}
