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

package org.avium.launcher.gesture

import android.graphics.PointF
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.LauncherState
import com.android.launcher3.anim.AnimatorListeners
import com.android.launcher3.util.TouchController
import kotlin.math.abs
import org.avium.launcher.settings.AviumSwipeDownAction

/**
 * Intercepts vertical downward swipes on empty workspace space when the user configures
 * the home swipe-down gesture to open app search.
 */
class AviumSwipeDownSearchController(
    private val launcher: Launcher,
) : TouchController {

    private val touchSlop = ViewConfiguration.get(launcher).scaledTouchSlop * 1.5f
    private val downPoint = PointF()
    private var canIntercept = false
    private var triggered = false

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                triggered = false
                canIntercept = canStartGesture(ev)
                if (canIntercept) {
                    downPoint.set(ev.x, ev.y)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!canIntercept) return false
                val dy = ev.y - downPoint.y
                val dx = ev.x - downPoint.x
                if (dy > touchSlop && dy > abs(dx)) {
                    triggered = true
                    triggerSearch()
                    return true
                }
                if (abs(dx) > touchSlop || dy < -touchSlop) {
                    canIntercept = false
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                canIntercept = false
                triggered = false
            }
        }
        return false
    }

    override fun onControllerTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            canIntercept = false
            triggered = false
        }
        return triggered
    }

    private fun canStartGesture(ev: MotionEvent): Boolean {
        val action =
            AviumSwipeDownAction.fromPrefValue(
                LauncherPrefs.get(launcher).get(LauncherPrefs.SWIPE_DOWN_ACTION)
            )
        if (action != AviumSwipeDownAction.SEARCH) return false
        if (!launcher.isInState(LauncherState.NORMAL)) return false
        if (
            AbstractFloatingView.getTopOpenViewWithType(
                launcher,
                AbstractFloatingView.TYPE_STATUS_BAR_SWIPE_DOWN_DISALLOW,
            ) != null
        ) {
            return false
        }
        val dp = launcher.deviceProfile
        val insets = dp.insets
        return ev.y > insets.top && ev.y < launcher.dragLayer.height - insets.bottom
    }

    private fun triggerSearch() {
        launcher.stateManager.goToState(
            LauncherState.ALL_APPS,
            true,
            AnimatorListeners.forSuccessCallback {
                launcher.appsView?.searchUiManager?.focusSearchField()
            },
        )
    }
}
