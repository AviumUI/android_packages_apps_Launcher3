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

import android.view.MotionEvent
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherState
import com.android.launcher3.util.TouchController
import kotlin.math.hypot

/**
 * Home-screen two-finger pinch-out (spread) gesture controller opening [AviumHiddenSpaceHost].
 *
 * Intercepts as soon as a second finger touches down on [LauncherState.NORMAL] (when no floating
 * view or drag is active) so neither horizontal [com.android.launcher3.PagedView] scrolling nor
 * vertical all-apps/notification swipe controllers steal the multi-touch gesture before the spread
 * threshold is reached. Single-finger interactions remain completely untouched.
 */
class AviumHiddenAppsPinchController(private val launcher: Launcher) : TouchController {

    private val minSpreadDeltaPx = 56f * launcher.resources.displayMetrics.density
    private var trackingPinch = false
    private var triggered = false
    private var initialSpanPx = 0f

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean {
        val actionMasked = ev.actionMasked
        if (actionMasked == MotionEvent.ACTION_CANCEL || actionMasked == MotionEvent.ACTION_UP) {
            reset()
            return false
        }

        if (!canTriggerNow()) {
            reset()
            return false
        }

        if (actionMasked == MotionEvent.ACTION_POINTER_DOWN && ev.pointerCount == 2) {
            val span = computeSpan(ev)
            if (span > 1f) {
                initialSpanPx = span
                trackingPinch = true
                triggered = false
                // Claim the two-finger gesture immediately so Workspace paging and vertical state
                // swipes do not hijack the stream before the spread distance is met.
                return true
            }
        }

        return false
    }

    override fun onControllerTouchEvent(ev: MotionEvent): Boolean {
        val actionMasked = ev.actionMasked
        when (actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (trackingPinch && !triggered && ev.pointerCount == 2) {
                    val currentSpan = computeSpan(ev)
                    val delta = currentSpan - initialSpanPx
                    val ratio = if (initialSpanPx > 1f) currentSpan / initialSpanPx else 1f
                    if (delta >= minSpreadDeltaPx && ratio >= MIN_SPREAD_RATIO) {
                        triggered = true
                        AviumHiddenSpaceHost.show(launcher)
                    }
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (ev.pointerCount > 2) {
                    trackingPinch = false
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                trackingPinch = false
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                reset()
            }
        }
        return true
    }

    private fun canTriggerNow(): Boolean {
        if (!launcher.isInState(LauncherState.NORMAL)) return false
        if (AbstractFloatingView.getTopOpenView(launcher) != null) return false
        if (launcher.dragController?.isDragging == true) return false
        return true
    }

    private fun computeSpan(ev: MotionEvent): Float {
        if (ev.pointerCount < 2) return 0f
        return hypot(ev.getX(0) - ev.getX(1), ev.getY(0) - ev.getY(1))
    }

    private fun reset() {
        trackingPinch = false
        triggered = false
        initialSpanPx = 0f
    }

    companion object {
        private const val MIN_SPREAD_RATIO = 1.24f
    }
}
