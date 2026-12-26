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

import android.content.Context
import com.android.launcher3.anim.AnimatedFloat
import com.android.launcher3.statemanager.BaseState
import com.android.launcher3.statemanager.StatefulContainer
import com.android.launcher3.util.MultiPropertyFactory

/**
 * Base interface for controlling depth effects from Launcher3.
 */
interface BaseDepthController {

    /**
     * Property for state transitions depth.
     */
    val stateDepth: MultiPropertyFactory<*>.MultiProperty?

    /**
     * Property for the widget picker depth.
     */
    val widgetDepth: MultiPropertyFactory<*>.MultiProperty?

    /**
     * Property for folder expansion wallpaper zoom.
     */
    val folderZoom: MultiPropertyFactory<*>.MultiProperty?

    /**
     * Immediately commits the target depth for async blur & scrim chasing (e.g. on finger release
     * or programmatic state transition) to avoid double-easing lag.
     */
    fun commitAsyncBlurTargetDepth(depth: Float) {}

    fun commitAsyncBlurTargetForState(state: BaseState<*>) {}

    /** Clears any committed async blur target override so live drag depth drives blur directly. */
    fun clearAsyncBlurTargetOverride() {}

    /**
     * Drives live gesture-coupled Overview blur & scrim target [0f, 1f] (matching AviumShade's
     * Control Center drag curve) while swiping up from an app or Home into Overview.
     */
    fun setGestureOverviewBlurFraction(fraction: Float) {}

    /** Clears live gesture-coupled Overview blur override once the gesture ends or cancels. */
    fun clearGestureOverviewBlurFraction() {}

    /**
     * Seeds the async blur driver from [depth] when starting a programmatic reveal (e.g. 3-button
     * Home from an app) while the driver is idle so the release curve plays smoothly from peak.
     */
    fun seedAsyncBlurFromDepthIfIdle(depth: Float) {}

    /** Marks whether an expanded Folder overlay is actively blurring the underlying workspace. */
    fun setFolderOverlayBlurActive(active: Boolean) {}

    /** Marks whether the Edge Letter Index overlay is actively blurring the underlying workspace. */
    fun setIndexOverlayBlurActive(active: Boolean) {}

    /**
     * Property for overlay depth effects (e.g. AppIndex overlay).
     */
    val overlayDepth: MultiPropertyFactory<*>.MultiProperty?
        get() = null

    /** Sets the early wakeup state for SurfaceFlinger during expensive blur transitions. */
    fun setEarlyWakeup(inEarlyWakeUp: Boolean) {}
}
