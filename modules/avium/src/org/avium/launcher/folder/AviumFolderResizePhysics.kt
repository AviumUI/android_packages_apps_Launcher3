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

package org.avium.launcher.folder

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.Choreographer
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tanh
import org.avium.motion.blur.AviumBlurFocusCurve
import org.avium.motion.blur.AviumBlurPolicy
import org.avium.motion.blur.AviumBlurPresets
import org.avium.motion.blur.AviumChaseSpring1D
import org.avium.motion.blur.AviumChaseSpringSpec
import org.avium.motion.blur.AviumFrameTiming

/**
 * Shared physics and visual helpers for interactive folder corner-handle resizing:
 * - Progressive magnetic pull resistance before crossing the detent threshold
 * - Generous crystal-sharp dead-zone (65% of detent) so every step stays crisp between snaps
 * - 120Hz critically-damped inner-content-only blur pulse with creamy clarify easing
 * - Concentric bottom-right curved arc handle + selection border
 */
object AviumFolderResizePhysics {

    const val DEFAULT_SNAP_THRESHOLD_FRACTION = 0.56f
    const val BLUR_DEADZONE_FRACTION = 0.65f
    const val MAX_PRE_SNAP_PULL_BLUR_RATIO = 0.42f
    const val SNAP_PEAK_BLUR_DP = 12.0f
    const val SNAP_HOLD_DURATION_SEC = 0.075f

    @JvmField
    val INNER_BLUR_IN = AviumBlurPresets.PULL_BLUR_IN
    @JvmField
    val INNER_BLUR_OUT = AviumChaseSpringSpec(stiffness = 66f, dampingRatio = 0.95f)

    @JvmStatic
    fun magneticStretchPx(deltaPx: Float, maxStretchPx: Float): Float {
        if (deltaPx == 0f || maxStretchPx <= 0f) return 0f
        val ratio = (abs(deltaPx) / (maxStretchPx * 3.0f)).coerceAtMost(3.5f)
        val resisted = maxStretchPx * tanh(ratio.toDouble()).toFloat()
        return if (deltaPx >= 0f) resisted else -resisted
    }

    @JvmStatic
    @JvmOverloads
    fun computeSnapStep(
        deltaPx: Float,
        cellStepPx: Float,
        thresholdFraction: Float = DEFAULT_SNAP_THRESHOLD_FRACTION,
    ): Int {
        val threshold = max(1f, cellStepPx * thresholdFraction)
        return when {
            deltaPx >= threshold -> 1
            deltaPx <= -threshold -> -1
            else -> 0
        }
    }

    /**
     * Normalized pre-snap blur progress with a generous sharp dead-zone:
     * - 0% .. 65% of snap threshold -> 0f (100% crystal sharp so individual grid detents read clearly)
     * - 65% .. 100% of snap threshold -> gentle anticipation ramp up to [MAX_PRE_SNAP_PULL_BLUR_RATIO]
     */
    @JvmStatic
    @JvmOverloads
    fun pullProgress(
        deltaPx: Float,
        cellStepPx: Float,
        canGrow: Boolean,
        canShrink: Boolean,
        thresholdFraction: Float = DEFAULT_SNAP_THRESHOLD_FRACTION,
    ): Float {
        val valid = (deltaPx > 0f && canGrow) || (deltaPx < 0f && canShrink)
        if (!valid) return 0f
        val threshold = max(1f, cellStepPx * thresholdFraction)
        val rawFraction = (abs(deltaPx) / threshold).coerceIn(0f, 1f)
        if (rawFraction <= BLUR_DEADZONE_FRACTION) return 0f
        val ramp =
            ((rawFraction - BLUR_DEADZONE_FRACTION) / (1f - BLUR_DEADZONE_FRACTION))
                .coerceIn(0f, 1f)
        return ramp * MAX_PRE_SNAP_PULL_BLUR_RATIO
    }
}

/**
 * Drives a 120Hz critically-damped inner-content blur radius (in px) for folder resize transitions
 * without touching the outer folder card's sharpness or opacity.
 */
class AviumFolderResizeBlurDriver @JvmOverloads constructor(
    private val context: Context,
    private val hostView: View,
    private val onContentBlurPx: BlurRadiusConsumer,
    private val snapPeakDp: Float = AviumFolderResizePhysics.SNAP_PEAK_BLUR_DP,
    private val holdDurationSec: Float = AviumFolderResizePhysics.SNAP_HOLD_DURATION_SEC,
) {
    fun interface BlurRadiusConsumer {
        fun onBlurRadiusChanged(blurPx: Float, normalized: Float, blurEnabled: Boolean)
    }

    private val spring = AviumChaseSpring1D(positionEpsilon = 0.10f, velocityEpsilon = 0.22f)
    private var targetBlurDp = 0f
    private var holdRemainingSec = 0f
    private var running = false
    private var frameRateAcquired = false
    private var lastFrameNanos = 0L
    private var released = false

    private val frameCallback =
        object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!running || released) return
                val dt = AviumFrameTiming.frameDeltaSeconds(frameTimeNanos, lastFrameNanos, hostView)
                lastFrameNanos = frameTimeNanos

                if (holdRemainingSec > 0f) {
                    holdRemainingSec = (holdRemainingSec - dt).coerceAtLeast(0f)
                }
                val effectiveTarget =
                    if (holdRemainingSec > 0f) max(targetBlurDp, snapPeakDp) else targetBlurDp

                spring.advance(
                    target = effectiveTarget,
                    dtSeconds = dt,
                    specIn = AviumFolderResizePhysics.INNER_BLUR_IN,
                    specOut = AviumFolderResizePhysics.INNER_BLUR_OUT,
                )
                if (spring.position < 0f) {
                    spring.snapTo(0f)
                }

                dispatchBlurDp(spring.position)

                if (holdRemainingSec <= 0f && spring.isSettled(effectiveTarget)) {
                    spring.snapTo(effectiveTarget)
                    dispatchBlurDp(effectiveTarget)
                    stopLoop()
                } else {
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
        }

    fun setPullProgress(progress: Float) {
        if (released) return
        targetBlurDp = progress.coerceIn(0f, 1f) * snapPeakDp
        if (holdRemainingSec > 0f || !spring.isSettled(targetBlurDp)) {
            startLoop()
        } else if (spring.position != targetBlurDp) {
            spring.snapTo(targetBlurDp)
            dispatchBlurDp(targetBlurDp)
        }
    }

    fun triggerSnapPulse() {
        if (released) return
        if (spring.position < snapPeakDp * 0.85f) {
            spring.position = max(spring.position, snapPeakDp * 0.94f)
        }
        if (spring.velocity < 0f) {
            spring.velocity = 0f
        }
        holdRemainingSec = holdDurationSec
        dispatchBlurDp(spring.position)
        startLoop()
    }

    fun clearToSharp() {
        if (released) return
        targetBlurDp = 0f
        if (holdRemainingSec > 0f || !spring.isSettled(0f)) {
            startLoop()
        } else if (spring.position != 0f) {
            spring.snapTo(0f)
            dispatchBlurDp(0f)
        }
    }

    fun release() {
        released = true
        stopLoop()
        spring.snapTo(0f)
        onContentBlurPx.onBlurRadiusChanged(0f, 0f, true)
    }

    private fun dispatchBlurDp(rawLinearDp: Float) {
        val focusedBlurDp =
            AviumBlurFocusCurve.mapContentFocusBlur(
                linearBlur = rawLinearDp,
                maxBlur = snapPeakDp,
                minThreshold = 0.08f,
            )
        val normalized =
            if (snapPeakDp > 0.01f) (focusedBlurDp / snapPeakDp).coerceIn(0f, 1f) else 0f
        val allowBlur =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                AviumBlurPolicy.isLauncherBlurEffective(context)
        val blurPx =
            if (allowBlur) focusedBlurDp * context.resources.displayMetrics.density else 0f
        onContentBlurPx.onBlurRadiusChanged(blurPx, normalized, allowBlur)
    }

    private fun startLoop() {
        if (running || released) return
        running = true
        lastFrameNanos = 0L
        if (!frameRateAcquired) {
            AviumFrameTiming.acquireActiveFrameRate(hostView)
            frameRateAcquired = true
        }
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun stopLoop() {
        if (running) {
            running = false
            Choreographer.getInstance().removeFrameCallback(frameCallback)
        }
        lastFrameNanos = 0L
        if (frameRateAcquired) {
            AviumFrameTiming.releaseActiveFrameRate(hostView)
            frameRateAcquired = false
        }
    }
}

/**
 * Renders the AviumShade-inspired concentric folder selection outline and bottom-right curved
 * corner arc resize handle.
 */
class AviumFolderResizeOverlayPainter(context: Context) {

    private val density = context.resources.displayMetrics.density
    private val borderPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * density
        }
    private val arcHaloPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
    private val arcPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

    private val borderRect = RectF()
    private val arcRect = RectF()

    fun draw(
        canvas: Canvas,
        bounds: RectF,
        cornerRadiusPx: Float,
        primaryColor: Int,
        surfaceColor: Int,
        borderAlpha: Float,
        arcStrokeDp: Float,
        arcAlpha: Float,
    ) {
        if (bounds.width() <= 1f || bounds.height() <= 1f) return
        val clampedRadius = cornerRadiusPx.coerceAtMost(min(bounds.width(), bounds.height()) / 2f)

        if (borderAlpha > 0.005f) {
            val bw = borderPaint.strokeWidth
            borderRect.set(
                bounds.left + bw / 2f,
                bounds.top + bw / 2f,
                bounds.right - bw / 2f,
                bounds.bottom - bw / 2f,
            )
            borderPaint.color = withAlpha(primaryColor, borderAlpha)
            val strokeCr = (clampedRadius - bw / 2f).coerceAtLeast(0f)
            canvas.drawRoundRect(borderRect, strokeCr, strokeCr, borderPaint)
        }

        if (arcAlpha > 0.005f) {
            val inset = 7f * density
            val arcR = (clampedRadius - inset).coerceAtLeast(10f * density)
            val diameter = arcR * 2f
            val left = bounds.right - inset - diameter
            val top = bounds.bottom - inset - diameter
            arcRect.set(left, top, left + diameter, top + diameter)

            val strokePx = arcStrokeDp * density
            arcHaloPaint.strokeWidth = strokePx + 3.2f * density
            arcHaloPaint.color = withAlpha(surfaceColor, arcAlpha * 0.62f)
            canvas.drawArc(arcRect, 14f, 62f, false, arcHaloPaint)

            arcPaint.strokeWidth = strokePx
            arcPaint.color = withAlpha(primaryColor, arcAlpha)
            canvas.drawArc(arcRect, 14f, 62f, false, arcPaint)
        }
    }

    private fun withAlpha(color: Int, alpha: Float): Int {
        val a = (Color.alpha(color) * alpha.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }
}
