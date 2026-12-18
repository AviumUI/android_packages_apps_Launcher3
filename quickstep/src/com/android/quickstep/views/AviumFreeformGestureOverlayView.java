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

package com.android.quickstep.views;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowInsets;
import android.view.animation.PathInterpolator;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import com.android.launcher3.R;
import com.android.launcher3.util.Themes;
import com.android.launcher3.views.BaseDragLayer;

/**
 * Full-screen frosted-glass overlay for the swipe-up freeform window gesture.
 *
 * <p>Choreography:
 * <ol>
 *   <li><b>Approaching:</b> A translucent frosted-glass circle with the mini-window icon emerges
 *       from the top-right corner with a subtle sweeping progress arc.</li>
 *   <li><b>Armed (Catch &amp; Cradle):</b> The circle fluidly blooms outward via staggered
 *       dual-spring physics to wrap around the live app window, while the window is pulled into a
 *       compact top-right corner cradle framed cleanly by the frosted rounded-rect shell.</li>
 *   <li><b>Committed (Release):</b> The frosted frame dissolves cleanly as the app window blooms
 *       in place into the floating mini-window.</li>
 * </ol>
 */
public final class AviumFreeformGestureOverlayView extends View {

    public enum State {
        HIDDEN,
        APPROACHING,
        ARMED,
        COMMITTED
    }

    // Exact WMShell pinned window constants (WindowResizingAlgorithm / TaskWindowSurfaceInfo:
    // mIsPinnedWindowSmall defaults to true -> 0.28f, bounds ratio = 16:9)
    private static final float WM_BOUNDARY_GAP_PX = 44f;
    private static final float WM_PINNED_SCALE_DEFAULT = 0.28f;
    private static final float WM_POPUP_DEFAULT_RATIO = 16f / 9f;
    private static final float WM_CRADLE_SCALE_RATIO = 0.94f;
    private static final float WM_HANDOFF_START_SCALE_RATIO = 0.96f;

    // Expressive spatial springs
    private static final float APPEAR_STIFFNESS = 580f;
    private static final float APPEAR_DAMPING = 0.72f;
    private static final float DISMISS_STIFFNESS = 780f;
    private static final float DISMISS_DAMPING = 0.88f;

    // Staggered dual-spring wrap (top-right leads, bottom-left sweeps around to envelop)
    private static final float WRAP_NEAR_ARM_STIFFNESS = 680f;
    private static final float WRAP_NEAR_ARM_DAMPING = 0.68f;
    private static final float WRAP_FAR_ARM_STIFFNESS = 440f;
    private static final float WRAP_FAR_ARM_DAMPING = 0.64f;

    private static final float WRAP_NEAR_DISARM_STIFFNESS = 560f;
    private static final float WRAP_NEAR_DISARM_DAMPING = 0.80f;
    private static final float WRAP_FAR_DISARM_STIFFNESS = 480f;
    private static final float WRAP_FAR_DISARM_DAMPING = 0.78f;

    private static final long FAST_EFFECTS_MS = 150L;
    private static final PathInterpolator FAST_EFFECTS_INTERPOLATOR =
            new PathInterpolator(0.2f, 0f, 0f, 1f);

    private final float mDensity;
    private final float mOrbRadiusPx;
    private final float mOrbIconHalfSizePx;
    private final float mWrapPaddingPx;
    private final float mRingOffsetPx;
    private final float mRingStrokePx;
    private final float mBorderStrokePx;
    private final float mInnerShadowOuterExpandPx;
    private final float mInnerShadowInnerExpandPx;
    private final float mMagneticLeanMaxPx;
    private final float mAnchorMarginRightPx;
    private final float mAnchorMarginTopPx;
    private final float mMinTopMarginPx;
    private final float mMinRightMarginPx;

    // Adaptive frosted-glass palette matched to current wallpaper brightness
    @ColorInt private int mGlassFillColor;
    @ColorInt private int mGlassBorderColor;
    @ColorInt private int mInnerShadowOuterColor;
    @ColorInt private int mInnerShadowInnerColor;
    @ColorInt private int mIconColor;
    @ColorInt private int mProgressTrackColor;
    @ColorInt private int mProgressArcColor;

    @Nullable private final Drawable mIconDrawable;

    // Pre-allocated drawing objects (zero per-frame allocations)
    private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mInnerShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mMorphRect = new RectF();
    private final RectF mInnerShadowRect = new RectF();
    private final RectF mBorderRect = new RectF();
    private final RectF mArcRect = new RectF();
    private final RectF mWindowRect = new RectF();
    private final RectF mFallbackRefRect = new RectF();

    private final FloatValueHolder mAppearHolder = new FloatValueHolder(0f);
    private final FloatValueHolder mWrapNearHolder = new FloatValueHolder(0f);
    private final FloatValueHolder mWrapFarHolder = new FloatValueHolder(0f);

    private final SpringAnimation mAppearSpring;
    private final SpringAnimation mWrapNearSpring;
    private final SpringAnimation mWrapFarSpring;

    @Nullable private ValueAnimator mAlphaAnimator;

    private int mInsetTop = 0;
    private int mInsetRight = 0;
    private float mAnchorX = 0f;
    private float mAnchorY = 0f;
    private float mSpawnX = 0f;
    private float mSpawnY = 0f;

    private State mState = State.HIDDEN;
    private float mMasterAlpha = 0f;
    private float mApproachProgress = 0f;
    private float mAppearValue = 0f;
    private float mWrapNearValue = 0f;
    private float mWrapFarValue = 0f;
    private float mWindowCornerRadiusPx;
    private boolean mHasWindowBounds = false;
    private boolean mDetachWhenHidden = false;
    private boolean mReleaseMode = false;
    private float mReleaseProgress = 0f;

    public AviumFreeformGestureOverlayView(@NonNull Context context) {
        super(context);
        mDensity = context.getResources().getDisplayMetrics().density;
        mOrbRadiusPx = dp(27f);
        mOrbIconHalfSizePx = dp(11.5f);
        mWrapPaddingPx = dp(10.5f);
        mRingOffsetPx = dp(3f);
        mRingStrokePx = dp(2.2f);
        mBorderStrokePx = dp(0.75f);
        mInnerShadowOuterExpandPx = dp(3.5f);
        mInnerShadowInnerExpandPx = dp(1.5f);
        mMagneticLeanMaxPx = dp(10f);
        mAnchorMarginRightPx = dp(18f);
        mAnchorMarginTopPx = dp(16f);
        mMinTopMarginPx = dp(28f);
        mMinRightMarginPx = dp(20f);
        mWindowCornerRadiusPx = dp(20f);

        updateMaterialPalette(context);

        Drawable rawIcon = ContextCompat.getDrawable(context, R.drawable.ic_select_windows);
        mIconDrawable = rawIcon != null ? rawIcon.mutate() : null;

        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setWillNotDraw(false);
        setContentDescription(context.getString(R.string.avium_gesture_freeform_hint));

        mFillPaint.setStyle(Paint.Style.FILL);
        mInnerShadowPaint.setStyle(Paint.Style.FILL);

        mBorderPaint.setStyle(Paint.Style.STROKE);
        mBorderPaint.setStrokeWidth(mBorderStrokePx);

        mTrackPaint.setStyle(Paint.Style.STROKE);
        mTrackPaint.setStrokeWidth(mRingStrokePx);

        mArcPaint.setStyle(Paint.Style.STROKE);
        mArcPaint.setStrokeWidth(mRingStrokePx);
        mArcPaint.setStrokeCap(Paint.Cap.ROUND);

        mAppearSpring = createSpring(mAppearHolder, APPEAR_STIFFNESS, APPEAR_DAMPING,
                0.002f, value -> {
                    mAppearValue = value;
                    invalidate();
                });
        mWrapNearSpring = createSpring(mWrapNearHolder, WRAP_NEAR_ARM_STIFFNESS,
                WRAP_NEAR_ARM_DAMPING, 0.002f, value -> {
                    mWrapNearValue = value;
                    invalidate();
                });
        mWrapFarSpring = createSpring(mWrapFarHolder, WRAP_FAR_ARM_STIFFNESS,
                WRAP_FAR_ARM_DAMPING, 0.002f, value -> {
                    mWrapFarValue = value;
                    invalidate();
                });
    }

    private static SpringAnimation createSpring(
            FloatValueHolder holder,
            float stiffness,
            float dampingRatio,
            float minVisibleChange,
            FloatConsumer onUpdate) {
        SpringAnimation spring = new SpringAnimation(holder)
                .setSpring(new SpringForce(holder.getValue())
                        .setStiffness(stiffness)
                        .setDampingRatio(dampingRatio));
        spring.setMinimumVisibleChange(minVisibleChange);
        spring.addUpdateListener((animation, value, velocity) -> onUpdate.accept(value));
        return spring;
    }

    private interface FloatConsumer {
        void accept(float value);
    }

    /** Removes all instances of this overlay from the given {@link BaseDragLayer}. */
    public static void removeAllFrom(@Nullable BaseDragLayer<?> dragLayer) {
        if (dragLayer == null) {
            return;
        }
        for (int i = dragLayer.getChildCount() - 1; i >= 0; i--) {
            View child = dragLayer.getChildAt(i);
            if (child instanceof AviumFreeformGestureOverlayView) {
                ((AviumFreeformGestureOverlayView) child).dismiss(/* immediate= */ true);
            }
        }
    }

    private void updateMaterialPalette(@NonNull Context context) {
        boolean lightWallpaper = Themes.getAttrBoolean(context, R.attr.isWorkspaceDarkText);
        if (lightWallpaper) {
            // Milky frosted glass with crisp dark glyph over light wallpapers
            mGlassFillColor = Color.argb(148, 240, 243, 249);
            mGlassBorderColor = Color.argb(120, 255, 255, 255);
            mInnerShadowOuterColor = Color.argb(14, 0, 0, 0);
            mInnerShadowInnerColor = Color.argb(30, 0, 0, 0);
            mIconColor = Color.argb(228, 36, 40, 48);
            mProgressTrackColor = Color.argb(46, 36, 40, 48);
            mProgressArcColor = Color.argb(198, 36, 40, 48);
        } else {
            // Smoked translucent silver-gray frosted glass over dark wallpapers
            mGlassFillColor = Color.argb(104, 210, 216, 228);
            mGlassBorderColor = Color.argb(62, 255, 255, 255);
            mInnerShadowOuterColor = Color.argb(18, 0, 0, 0);
            mInnerShadowInnerColor = Color.argb(38, 0, 0, 0);
            mIconColor = Color.argb(242, 255, 255, 255);
            mProgressTrackColor = Color.argb(54, 255, 255, 255);
            mProgressArcColor = Color.argb(224, 255, 255, 255);
        }
    }

    /** Attaches this full-screen overlay into the given {@link BaseDragLayer}. */
    public void attachTo(@NonNull BaseDragLayer<?> dragLayer) {
        updateMaterialPalette(dragLayer.getContext());
        if (getParent() == dragLayer) {
            updateInsets(dragLayer.getRootWindowInsets());
            return;
        }
        // Guarantee no stale overlay from an earlier gesture can ever remain attached
        for (int i = dragLayer.getChildCount() - 1; i >= 0; i--) {
            View child = dragLayer.getChildAt(i);
            if (child instanceof AviumFreeformGestureOverlayView && child != this) {
                ((AviumFreeformGestureOverlayView) child).dismiss(/* immediate= */ true);
            }
        }
        detachFromParent();
        BaseDragLayer.LayoutParams lp = new BaseDragLayer.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.ignoreInsets = true;
        dragLayer.addView(this, lp);
        bringToFront();
        updateInsets(dragLayer.getRootWindowInsets());
        if (dragLayer.getWidth() > 0 && dragLayer.getHeight() > 0) {
            updateAnchorMetrics(dragLayer.getWidth(), dragLayer.getHeight());
        }
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        updateInsets(insets);
        return super.onApplyWindowInsets(insets);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateAnchorMetrics(w, h);
    }

    private void updateInsets(@Nullable WindowInsets insets) {
        int newTop = 0;
        int newRight = 0;
        if (insets != null) {
            Insets safe = insets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout());
            newTop = safe.top;
            newRight = safe.right;
        }
        if (newTop != mInsetTop || newRight != mInsetRight) {
            mInsetTop = newTop;
            mInsetRight = newRight;
            if (getWidth() > 0 && getHeight() > 0) {
                updateAnchorMetrics(getWidth(), getHeight());
                invalidate();
            }
        }
    }

    private void updateAnchorMetrics(int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        float rightPad = Math.max(mMinRightMarginPx, mInsetRight + mAnchorMarginRightPx);
        float topPad = Math.max(mMinTopMarginPx, mInsetTop + mAnchorMarginTopPx);
        mAnchorX = width - rightPad - mOrbRadiusPx;
        mAnchorY = topPad + mOrbRadiusPx;
        mSpawnX = width + mOrbRadiusPx * 0.45f;
        mSpawnY = Math.max(0f, mInsetTop) - mOrbRadiusPx * 0.45f;
    }

    /**
     * Computes the compact top-right cradle rectangle where the app window sits snugly inside the
     * frosted frame while the user holds the gesture in {@link State#ARMED}. Centered directly on
     * WMShell's exact pinned-window position so releasing causes zero positional jump.
     */
    public void computeTopRightCradleRect(
            @NonNull RectF referenceRect, @NonNull RectF outCradleRect) {
        computeScaledPinnedRect(referenceRect, WM_CRADLE_SCALE_RATIO, outCradleRect);
    }

    /**
     * Computes the exact top-right landing rectangle matching WMShell's pinned window start rect
     * (WindowResizingAlgorithm / TaskWindowSurfaceInfo / PopUpViewTransitionAnimationSpec).
     */
    public void computeTopRightLandingRect(
            @NonNull RectF referenceRect, @NonNull RectF outTargetRect) {
        computeScaledPinnedRect(referenceRect, WM_HANDOFF_START_SCALE_RATIO, outTargetRect);
    }

    private void computeScaledPinnedRect(
            @NonNull RectF referenceRect, float scaleRatio, @NonNull RectF outRect) {
        int width = getEffectiveWidth();
        int height = getEffectiveHeight();
        if (width <= 0 || height <= 0) {
            outRect.set(referenceRect);
            return;
        }
        boolean useLandscape = !referenceRect.isEmpty()
                ? referenceRect.width() > referenceRect.height()
                : width > height;
        float shortEdge = Math.min(width, height);
        float fullW;
        float fullH;
        if (useLandscape) {
            // Landscape: WindowResizingAlgorithm.getPopUpViewDefalutBounds -> (short * 16/9, short)
            fullH = shortEdge * WM_PINNED_SCALE_DEFAULT;
            fullW = fullH * WM_POPUP_DEFAULT_RATIO;
        } else {
            // Portrait: WindowResizingAlgorithm.getPopUpViewDefalutBounds -> (short, short * 16/9)
            fullW = shortEdge * WM_PINNED_SCALE_DEFAULT;
            fullH = fullW * WM_POPUP_DEFAULT_RATIO;
        }
        float availW = Math.max(1f, width - WM_BOUNDARY_GAP_PX);
        float availH = Math.max(1f, height - WM_BOUNDARY_GAP_PX * 2f);
        float fitFactor = Math.min(1f,
                Math.min(availW / Math.max(1f, fullW), availH / Math.max(1f, fullH)));
        fullW *= fitFactor;
        fullH *= fitFactor;

        float finalRight = width - WM_BOUNDARY_GAP_PX;
        float finalTop = WM_BOUNDARY_GAP_PX * 2f;
        float finalCx = finalRight - fullW * 0.5f;
        float finalCy = finalTop + fullH * 0.5f;

        float scaledW = fullW * scaleRatio;
        float scaledH = fullH * scaleRatio;
        outRect.set(
                finalCx - scaledW * 0.5f, finalCy - scaledH * 0.5f,
                finalCx + scaledW * 0.5f, finalCy + scaledH * 0.5f);
    }

    private int getEffectiveWidth() {
        int width = getWidth();
        if (width <= 0 && getParent() instanceof View) {
            width = ((View) getParent()).getWidth();
        }
        return width;
    }

    private int getEffectiveHeight() {
        int height = getHeight();
        if (height <= 0 && getParent() instanceof View) {
            height = ((View) getParent()).getHeight();
        }
        return height;
    }

    /** Updates the live app window bounds and corner radius (in {@link BaseDragLayer} coords). */
    public void updateWindowBounds(@NonNull RectF windowRect, float cornerRadiusPx) {
        if (windowRect.isEmpty()) {
            return;
        }
        mWindowRect.set(windowRect);
        mWindowCornerRadiusPx = Math.max(0f, cornerRadiusPx);
        mHasWindowBounds = true;
        if (mState != State.HIDDEN || mMasterAlpha > 0.002f) {
            invalidate();
        }
    }

    /**
     * Updates the overlay state and continuous gesture progress.
     *
     * @param approachProgress normalized progress in {@code [0, 1]} between hint start and trigger
     * @param armed whether the swipe has passed the trigger threshold
     * @return {@code true} if the overlay just transitioned into {@link State#ARMED}
     */
    public boolean updateGesture(float approachProgress, boolean armed) {
        if (mState == State.COMMITTED) {
            return false;
        }
        float clamped = clamp(approachProgress, 0f, 1f);
        mApproachProgress = clamped;
        mDetachWhenHidden = false;
        mReleaseMode = false;

        State prevState = mState;
        State nextState = armed ? State.ARMED : State.APPROACHING;
        mState = nextState;

        if (prevState == State.HIDDEN) {
            if (mMasterAlpha <= 0.01f) {
                resetSpringsToHidden();
            }
            animateMasterAlpha(1f, FAST_EFFECTS_MS, false);
        }

        if (nextState == State.ARMED) {
            boolean justArmed = prevState != State.ARMED;
            if (justArmed) {
                animateMasterAlpha(1f, FAST_EFFECTS_MS, false);
                if (!mAppearSpring.isRunning()) {
                    mAppearSpring.setStartValue(mAppearValue);
                    mAppearSpring.setStartVelocity(0f);
                }
                mAppearSpring.getSpring()
                        .setStiffness(APPEAR_STIFFNESS)
                        .setDampingRatio(APPEAR_DAMPING);
                mAppearSpring.animateToFinalPosition(1f);

                if (!mWrapNearSpring.isRunning()) {
                    mWrapNearSpring.setStartValue(mWrapNearValue);
                    mWrapNearSpring.setStartVelocity(0f);
                }
                mWrapNearSpring.getSpring()
                        .setStiffness(WRAP_NEAR_ARM_STIFFNESS)
                        .setDampingRatio(WRAP_NEAR_ARM_DAMPING);
                mWrapNearSpring.animateToFinalPosition(1f);

                if (!mWrapFarSpring.isRunning()) {
                    mWrapFarSpring.setStartValue(mWrapFarValue);
                    mWrapFarSpring.setStartVelocity(0f);
                }
                mWrapFarSpring.getSpring()
                        .setStiffness(WRAP_FAR_ARM_STIFFNESS)
                        .setDampingRatio(WRAP_FAR_ARM_DAMPING);
                mWrapFarSpring.animateToFinalPosition(1f);
            }
            invalidate();
            return justArmed;
        }

        // State.APPROACHING: top-right frosted circle glides in smoothly with finger
        float appearTarget = Math.max(0.30f, smoothstep(0.0f, 0.50f, clamped));
        if (!mAppearSpring.isRunning()) {
            mAppearSpring.setStartValue(mAppearValue);
            mAppearSpring.setStartVelocity(0f);
        }
        mAppearSpring.getSpring()
                .setStiffness(APPEAR_STIFFNESS)
                .setDampingRatio(APPEAR_DAMPING);
        mAppearSpring.animateToFinalPosition(appearTarget);

        if (prevState == State.ARMED || mWrapNearValue > 0.002f || mWrapFarValue > 0.002f) {
            if (!mWrapNearSpring.isRunning()) {
                mWrapNearSpring.setStartValue(mWrapNearValue);
                mWrapNearSpring.setStartVelocity(0f);
            }
            mWrapNearSpring.getSpring()
                    .setStiffness(WRAP_NEAR_DISARM_STIFFNESS)
                    .setDampingRatio(WRAP_NEAR_DISARM_DAMPING);
            mWrapNearSpring.animateToFinalPosition(0f);

            if (!mWrapFarSpring.isRunning()) {
                mWrapFarSpring.setStartValue(mWrapFarValue);
                mWrapFarSpring.setStartVelocity(0f);
            }
            mWrapFarSpring.getSpring()
                    .setStiffness(WRAP_FAR_DISARM_STIFFNESS)
                    .setDampingRatio(WRAP_FAR_DISARM_DAMPING);
            mWrapFarSpring.animateToFinalPosition(0f);
        }
        invalidate();
        return false;
    }

    /** Begins the synchronized release dissolve as the app window blooms into freeform. */
    public void beginReleaseAnimation() {
        mState = State.COMMITTED;
        mDetachWhenHidden = false;
        mReleaseMode = true;
        mReleaseProgress = 0f;

        mAppearSpring.cancel();
        mWrapNearSpring.cancel();
        mWrapFarSpring.cancel();
        if (mAlphaAnimator != null) {
            mAlphaAnimator.cancel();
            mAlphaAnimator = null;
        }
        mAppearValue = 1f;
        mWrapNearValue = 1f;
        mWrapFarValue = 1f;
        mMasterAlpha = 1f;
        invalidate();
    }

    /** Updates the frosted frame as the app window blooms into its top-right landing bounds. */
    public void updateReleaseAnimation(
            @NonNull RectF currentWindowRect,
            float currentCornerRadiusPx,
            float releaseProgress) {
        if (!mReleaseMode) {
            beginReleaseAnimation();
        }
        mWindowRect.set(currentWindowRect);
        mWindowCornerRadiusPx = Math.max(0f, currentCornerRadiusPx);
        mHasWindowBounds = true;
        mReleaseProgress = clamp(releaseProgress, 0f, 1f);
        invalidate();
    }

    /** Completes release and immediately detaches from parent. */
    public void finishReleaseAnimation() {
        dismiss(/* immediate= */ true);
    }

    /**
     * Dismisses the overlay cleanly.
     *
     * @param immediate if {@code true}, cancels animations and detaches synchronously
     */
    public void dismiss(boolean immediate) {
        if (immediate) {
            cancelAllAnimations();
            mState = State.HIDDEN;
            mApproachProgress = 0f;
            mAppearValue = 0f;
            mWrapNearValue = 0f;
            mWrapFarValue = 0f;
            mAppearHolder.setValue(0f);
            mWrapNearHolder.setValue(0f);
            mWrapFarHolder.setValue(0f);
            mMasterAlpha = 0f;
            mReleaseMode = false;
            mReleaseProgress = 0f;
            mHasWindowBounds = false;
            mDetachWhenHidden = false;
            detachFromParent();
            return;
        }
        if (mState == State.HIDDEN || mState == State.COMMITTED) {
            return;
        }
        mState = State.HIDDEN;
        mApproachProgress = 0f;
        mDetachWhenHidden = true;

        mAppearSpring.getSpring()
                .setStiffness(DISMISS_STIFFNESS)
                .setDampingRatio(DISMISS_DAMPING);
        mAppearSpring.animateToFinalPosition(0f);

        mWrapNearSpring.getSpring()
                .setStiffness(WRAP_NEAR_DISARM_STIFFNESS)
                .setDampingRatio(WRAP_NEAR_DISARM_DAMPING);
        mWrapNearSpring.animateToFinalPosition(0f);

        mWrapFarSpring.getSpring()
                .setStiffness(WRAP_FAR_DISARM_STIFFNESS)
                .setDampingRatio(WRAP_FAR_DISARM_DAMPING);
        mWrapFarSpring.animateToFinalPosition(0f);

        animateMasterAlpha(0f, FAST_EFFECTS_MS, true);
    }

    @NonNull
    public State getState() {
        return mState;
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        final int width = getWidth();
        final int height = getHeight();
        if (width <= 0 || height <= 0 || mMasterAlpha <= 0.002f) {
            return;
        }
        if (mAnchorX <= 0f && mAnchorY <= 0f) {
            updateAnchorMetrics(width, height);
        }

        final float effectiveAlpha;
        if (mReleaseMode) {
            float fadeOut = smoothstep(0.08f, 0.88f, mReleaseProgress);
            effectiveAlpha = mMasterAlpha * (1f - fadeOut);
        } else {
            effectiveAlpha = mMasterAlpha;
        }
        if (effectiveAlpha <= 0.002f) {
            return;
        }

        if (!mHasWindowBounds) {
            mFallbackRefRect.set(0f, 0f, width, height);
            computeTopRightCradleRect(mFallbackRefRect, mWindowRect);
        }

        float appearT = mAppearValue;
        float wrapAvg = clamp(0.45f * mWrapNearValue + 0.55f * mWrapFarValue, 0f, 1f);
        float leanT = mReleaseMode ? 0f : smoothstep(0.35f, 1.0f, mApproachProgress);

        float orbBaseCx = lerp(mSpawnX, mAnchorX, appearT);
        float orbBaseCy = lerp(mSpawnY, mAnchorY, appearT);

        float dirX = mWindowRect.right - mAnchorX;
        float dirY = mWindowRect.top - mAnchorY;
        float dirLen = (float) Math.hypot(dirX, dirY);
        float unitX = dirLen > 1f ? dirX / dirLen : -0.707f;
        float unitY = dirLen > 1f ? dirY / dirLen : 0.707f;

        float appearScale = lerp(0.45f, 1f, clamp(appearT, 0f, 1.12f));
        float approachScale = 0.92f + 0.14f * mApproachProgress;
        float orbRadius = Math.max(dp(10f), mOrbRadiusPx * appearScale * approachScale);

        float orbCx = orbBaseCx + unitX * mMagneticLeanMaxPx * leanT * (1f - wrapAvg);
        float orbCy = orbBaseCy + unitY * mMagneticLeanMaxPx * leanT * (1f - wrapAvg);

        float currentPad = mReleaseMode
                ? lerp(mWrapPaddingPx, dp(4f), smoothstep(0f, 1f, mReleaseProgress))
                : mWrapPaddingPx;

        float morphRadius;
        if (mReleaseMode) {
            mMorphRect.set(
                    mWindowRect.left - currentPad,
                    mWindowRect.top - currentPad,
                    mWindowRect.right + currentPad,
                    mWindowRect.bottom + currentPad);
            morphRadius = mWindowCornerRadiusPx + currentPad;
        } else {
            float startL = orbCx - orbRadius;
            float startT = orbCy - orbRadius;
            float startR = orbCx + orbRadius;
            float startB = orbCy + orbRadius;

            float targetL = mWindowRect.left - currentPad;
            float targetT = mWindowRect.top - currentPad;
            float targetR = mWindowRect.right + currentPad;
            float targetB = mWindowRect.bottom + currentPad;
            float targetRadius = mWindowCornerRadiusPx + currentPad;

            float morphL = lerp(startL, targetL, mWrapFarValue);
            float morphT = lerp(startT, targetT, mWrapNearValue);
            float morphR = lerp(startR, targetR, mWrapNearValue);
            float morphB = lerp(startB, targetB, mWrapFarValue);

            float minSpan = dp(18f);
            if (morphR - morphL < minSpan) {
                float mid = (morphL + morphR) * 0.5f;
                morphL = mid - minSpan * 0.5f;
                morphR = mid + minSpan * 0.5f;
            }
            if (morphB - morphT < minSpan) {
                float mid = (morphT + morphB) * 0.5f;
                morphT = mid - minSpan * 0.5f;
                morphB = mid + minSpan * 0.5f;
            }
            mMorphRect.set(morphL, morphT, morphR, morphB);
            morphRadius = lerp(orbRadius, targetRadius, wrapAvg);
        }
        morphRadius = Math.min(
                morphRadius, Math.min(mMorphRect.width(), mMorphRect.height()) * 0.5f);

        // 1. Clean frosted-glass circle / rounded-rect cradle (no muddy outer halo)
        mFillPaint.setColor(withAlpha(mGlassFillColor, effectiveAlpha));
        canvas.drawRoundRect(mMorphRect, morphRadius, morphRadius, mFillPaint);

        // 2. Ultra-fine luminous glass rim
        mBorderRect.set(mMorphRect);
        mBorderRect.inset(mBorderStrokePx * 0.5f, mBorderStrokePx * 0.5f);
        mBorderPaint.setColor(withAlpha(mGlassBorderColor, effectiveAlpha));
        canvas.drawRoundRect(
                mBorderRect,
                Math.max(0f, morphRadius - mBorderStrokePx * 0.5f),
                Math.max(0f, morphRadius - mBorderStrokePx * 0.5f),
                mBorderPaint);

        // 3. Soft two-layer inner elevation shadow cradling the miniature app card
        float innerShadowVis = (mReleaseMode ? 1f : smoothstep(0.25f, 1.0f, wrapAvg))
                * effectiveAlpha;
        if (innerShadowVis > 0.01f && !mWindowRect.isEmpty()) {
            float outerExpand = Math.min(mInnerShadowOuterExpandPx, Math.max(0f, currentPad - dp(1f)));
            float innerExpand = Math.min(mInnerShadowInnerExpandPx, outerExpand);
            if (outerExpand > 0.5f) {
                mInnerShadowRect.set(mWindowRect);
                mInnerShadowRect.inset(-outerExpand, -outerExpand);
                mInnerShadowPaint.setColor(withAlpha(mInnerShadowOuterColor, innerShadowVis));
                canvas.drawRoundRect(
                        mInnerShadowRect,
                        mWindowCornerRadiusPx + outerExpand,
                        mWindowCornerRadiusPx + outerExpand,
                        mInnerShadowPaint);
            }
            if (innerExpand > 0.5f) {
                mInnerShadowRect.set(mWindowRect);
                mInnerShadowRect.inset(-innerExpand, -innerExpand);
                mInnerShadowPaint.setColor(withAlpha(mInnerShadowInnerColor, innerShadowVis));
                canvas.drawRoundRect(
                        mInnerShadowRect,
                        mWindowCornerRadiusPx + innerExpand,
                        mWindowCornerRadiusPx + innerExpand,
                        mInnerShadowPaint);
            }
        }

        // 4. Sweeping progress arc & centered mini-window icon while in circle state;
        //    both fade cleanly out as the circle morphs into the frosted cradle wrapping the app
        float circleElementVis = (1f - smoothstep(0.05f, 0.55f, wrapAvg)) * effectiveAlpha;
        if (!mReleaseMode && circleElementVis > 0.01f) {
            float ringR = orbRadius + mRingOffsetPx;
            mArcRect.set(orbCx - ringR, orbCy - ringR, orbCx + ringR, orbCy + ringR);
            mTrackPaint.setColor(withAlpha(mProgressTrackColor, circleElementVis));
            canvas.drawOval(mArcRect, mTrackPaint);
            if (mApproachProgress > 0.01f) {
                mArcPaint.setColor(withAlpha(mProgressArcColor, circleElementVis));
                canvas.drawArc(mArcRect, -90f, 360f * mApproachProgress, false, mArcPaint);
            }

            if (mIconDrawable != null) {
                float iconScale = appearScale * (1f + 0.08f * leanT) * (1f - 0.15f * wrapAvg);
                int half = Math.max(1, Math.round(mOrbIconHalfSizePx * iconScale));
                float iconCx = lerp(orbCx, mMorphRect.centerX(), wrapAvg * 0.35f);
                float iconCy = lerp(orbCy, mMorphRect.centerY(), wrapAvg * 0.35f);

                canvas.save();
                canvas.translate(iconCx, iconCy);
                if (leanT > 0.01f) {
                    canvas.rotate(-8f * leanT * (1f - wrapAvg));
                }
                mIconDrawable.setTint(withAlpha(mIconColor, circleElementVis));
                mIconDrawable.setBounds(-half, -half, half, half);
                mIconDrawable.draw(canvas);
                canvas.restore();
            }
        }
    }

    private void animateMasterAlpha(float targetAlpha, long durationMs, boolean detachOnEnd) {
        if (mAlphaAnimator != null) {
            mAlphaAnimator.cancel();
            mAlphaAnimator = null;
        }
        float startAlpha = mMasterAlpha;
        if (Math.abs(startAlpha - targetAlpha) < 0.005f) {
            mMasterAlpha = targetAlpha;
            invalidate();
            if (detachOnEnd && mDetachWhenHidden) {
                detachFromParent();
            }
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(startAlpha, targetAlpha);
        animator.setDuration(durationMs);
        animator.setInterpolator(FAST_EFFECTS_INTERPOLATOR);
        animator.addUpdateListener(a -> {
            mMasterAlpha = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean mCancelled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                mCancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (mAlphaAnimator == animation) {
                    mAlphaAnimator = null;
                }
                if (!mCancelled && detachOnEnd && mDetachWhenHidden) {
                    mState = State.HIDDEN;
                    resetSpringsToHidden();
                    detachFromParent();
                }
            }
        });
        mAlphaAnimator = animator;
        animator.start();
    }

    private void resetSpringsToHidden() {
        mAppearSpring.cancel();
        mWrapNearSpring.cancel();
        mWrapFarSpring.cancel();
        mAppearValue = 0f;
        mWrapNearValue = 0f;
        mWrapFarValue = 0f;
        mAppearHolder.setValue(0f);
        mWrapNearHolder.setValue(0f);
        mWrapFarHolder.setValue(0f);
        mAppearSpring.setStartValue(0f);
        mAppearSpring.setStartVelocity(0f);
        mWrapNearSpring.setStartValue(0f);
        mWrapNearSpring.setStartVelocity(0f);
        mWrapFarSpring.setStartValue(0f);
        mWrapFarSpring.setStartVelocity(0f);
    }

    private void cancelAllAnimations() {
        mAppearSpring.cancel();
        mWrapNearSpring.cancel();
        mWrapFarSpring.cancel();
        if (mAlphaAnimator != null) {
            mAlphaAnimator.cancel();
            mAlphaAnimator = null;
        }
    }

    private void detachFromParent() {
        ViewParent parent = getParent();
        if (parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(this);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAllAnimations();
        super.onDetachedFromWindow();
    }

    private float dp(float dp) {
        return dp * mDensity;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        if (edge1 <= edge0) {
            return x >= edge1 ? 1f : 0f;
        }
        float t = clamp((x - edge0) / (edge1 - edge0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    @ColorInt
    private static int withAlpha(@ColorInt int color, float alphaFraction) {
        int baseAlpha = Color.alpha(color);
        int clamped = Math.max(0, Math.min(255, Math.round(baseAlpha * alphaFraction)));
        return (color & 0x00FFFFFF) | (clamped << 24);
    }
}
