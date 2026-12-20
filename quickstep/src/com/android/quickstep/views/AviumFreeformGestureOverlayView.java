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
 * <p>Uses four independent edge springs ({@code left, top, right, bottom}) plus a wrap-state
 * spring so the top-right frosted orb fluidly blooms around the live card on capture, trails as a
 * soft vertical frosted capsule when the card pulls away, and snaps back cleanly to a circle with
 * C1 velocity continuity across every state transition.
 */
public final class AviumFreeformGestureOverlayView extends View {

    public enum State {
        HIDDEN,
        APPROACHING,
        ARMED,
        COMMITTED
    }

    // WMShell pinned window top-right geometry constants (WindowResizingAlgorithm / TaskWindowSurfaceInfo)
    private static final float WM_BOUNDARY_GAP_PX = 44f;
    private static final float WM_PINNED_SCALE_DEFAULT = 0.28f;
    private static final float WM_POPUP_DEFAULT_RATIO = 16f / 9f;
    private static final float WM_CRADLE_SCALE_RATIO = 0.96f;
    private static final float WM_HANDOFF_START_SCALE_RATIO = 0.96f;

    // Orb emergence / dismissal springs
    private static final float APPEAR_STIFFNESS = 560f;
    private static final float APPEAR_DAMPING = 0.78f;
    private static final float DISMISS_STIFFNESS = 720f;
    private static final float DISMISS_DAMPING = 0.88f;

    // 4-edge direct springs: top/right lead slightly while left/bottom sweep around organically
    private static final float EDGE_NEAR_ARM_STIFFNESS = 640f;
    private static final float EDGE_NEAR_ARM_DAMPING = 0.78f;
    private static final float EDGE_FAR_ARM_STIFFNESS = 470f;
    private static final float EDGE_FAR_ARM_DAMPING = 0.74f;

    private static final float EDGE_NEAR_ORB_STIFFNESS = 460f;
    private static final float EDGE_NEAR_ORB_DAMPING = 0.78f;
    private static final float EDGE_FAR_ORB_STIFFNESS = 320f;
    private static final float EDGE_FAR_ORB_DAMPING = 0.72f;

    private static final float WRAP_ARM_STIFFNESS = 520f;
    private static final float WRAP_ARM_DAMPING = 0.76f;
    private static final float WRAP_DISARM_STIFFNESS = 360f;
    private static final float WRAP_DISARM_DAMPING = 0.74f;

    private static final long FAST_EFFECTS_MS = 150L;
    private static final PathInterpolator FAST_EFFECTS_INTERPOLATOR =
            new PathInterpolator(0.2f, 0f, 0f, 1f);

    private final float mDensity;
    private final float mOrbRadiusPx;
    private final float mOrbIconHalfSizePx;
    private final float mWrapPaddingPx;
    private final float mBorderStrokePx;
    private final float mInnerShadowOuterExpandPx;
    private final float mInnerShadowInnerExpandPx;
    private final float mMagneticLeanMaxPx;
    private final float mAnchorMarginRightPx;
    private final float mAnchorMarginTopPx;
    private final float mMinTopMarginPx;
    private final float mMinRightMarginPx;

    @ColorInt private int mGlassFillColor;
    @ColorInt private int mGlassBorderColor;
    @ColorInt private int mInnerShadowOuterColor;
    @ColorInt private int mInnerShadowInnerColor;
    @ColorInt private int mIconColor;

    @Nullable private final Drawable mIconDrawable;

    // Pre-allocated drawing objects (zero per-frame allocations)
    private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mInnerShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mMorphRect = new RectF();
    private final RectF mInnerShadowRect = new RectF();
    private final RectF mBorderRect = new RectF();
    private final RectF mWindowRect = new RectF();

    private final FloatValueHolder mAppearHolder = new FloatValueHolder(0f);
    private final FloatValueHolder mWrapHolder = new FloatValueHolder(0f);
    private final FloatValueHolder mLeftHolder = new FloatValueHolder(0f);
    private final FloatValueHolder mTopHolder = new FloatValueHolder(0f);
    private final FloatValueHolder mRightHolder = new FloatValueHolder(0f);
    private final FloatValueHolder mBottomHolder = new FloatValueHolder(0f);

    private final SpringAnimation mAppearSpring;
    private final SpringAnimation mWrapSpring;
    private final SpringAnimation mLeftSpring;
    private final SpringAnimation mTopSpring;
    private final SpringAnimation mRightSpring;
    private final SpringAnimation mBottomSpring;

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
    private float mWrapValue = 0f;
    private float mEdgeLeft = 0f;
    private float mEdgeTop = 0f;
    private float mEdgeRight = 0f;
    private float mEdgeBottom = 0f;
    private boolean mEdgesInitialized = false;
    private float mWindowCornerRadiusPx;
    private boolean mHasWindowBounds = false;
    private boolean mDetachWhenHidden = false;
    private boolean mReleaseMode = false;
    private float mReleaseProgress = 0f;

    public AviumFreeformGestureOverlayView(@NonNull Context context) {
        super(context);
        mDensity = context.getResources().getDisplayMetrics().density;
        mOrbRadiusPx = dp(34f);
        mOrbIconHalfSizePx = dp(12.5f);
        mWrapPaddingPx = dp(10f);
        mBorderStrokePx = dp(0.75f);
        mInnerShadowOuterExpandPx = dp(3.5f);
        mInnerShadowInnerExpandPx = dp(1.5f);
        mMagneticLeanMaxPx = dp(16f);
        mAnchorMarginRightPx = dp(24f);
        mAnchorMarginTopPx = dp(34f);
        mMinTopMarginPx = dp(44f);
        mMinRightMarginPx = dp(24f);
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

        mAppearSpring = createSpring(mAppearHolder, APPEAR_STIFFNESS, APPEAR_DAMPING,
                0.002f, value -> {
                    mAppearValue = value;
                    if (mState == State.APPROACHING || mState == State.HIDDEN) {
                        updateEdgeSpringTargets();
                    }
                    invalidate();
                });
        mWrapSpring = createSpring(mWrapHolder, WRAP_ARM_STIFFNESS, WRAP_ARM_DAMPING,
                0.002f, value -> {
                    mWrapValue = value;
                    invalidate();
                });
        mLeftSpring = createSpring(mLeftHolder, EDGE_FAR_ORB_STIFFNESS, EDGE_FAR_ORB_DAMPING,
                0.5f, value -> {
                    mEdgeLeft = value;
                    invalidate();
                });
        mTopSpring = createSpring(mTopHolder, EDGE_NEAR_ORB_STIFFNESS, EDGE_NEAR_ORB_DAMPING,
                0.5f, value -> {
                    mEdgeTop = value;
                    invalidate();
                });
        mRightSpring = createSpring(mRightHolder, EDGE_NEAR_ORB_STIFFNESS, EDGE_NEAR_ORB_DAMPING,
                0.5f, value -> {
                    mEdgeRight = value;
                    invalidate();
                });
        mBottomSpring = createSpring(mBottomHolder, EDGE_FAR_ORB_STIFFNESS, EDGE_FAR_ORB_DAMPING,
                0.5f, value -> {
                    mEdgeBottom = value;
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

    private void updateMaterialPalette(@NonNull Context context) {
        boolean lightWallpaper = Themes.getAttrBoolean(context, R.attr.isWorkspaceDarkText);
        if (lightWallpaper) {
            mGlassFillColor = Color.argb(148, 240, 243, 249);
            mGlassBorderColor = Color.argb(115, 255, 255, 255);
            mInnerShadowOuterColor = Color.argb(14, 0, 0, 0);
            mInnerShadowInnerColor = Color.argb(30, 0, 0, 0);
            mIconColor = Color.argb(228, 36, 40, 48);
        } else {
            mGlassFillColor = Color.argb(104, 210, 216, 228);
            mGlassBorderColor = Color.argb(56, 255, 255, 255);
            mInnerShadowOuterColor = Color.argb(18, 0, 0, 0);
            mInnerShadowInnerColor = Color.argb(38, 0, 0, 0);
            mIconColor = Color.argb(242, 255, 255, 255);
        }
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

    /** Attaches this full-screen overlay into the given {@link BaseDragLayer}. */
    public void attachTo(@NonNull BaseDragLayer<?> dragLayer) {
        updateMaterialPalette(dragLayer.getContext());
        if (getParent() == dragLayer) {
            updateInsets(dragLayer.getRootWindowInsets());
            return;
        }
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

    /** Returns the top-right orb anchor X in {@link BaseDragLayer} coordinates. */
    public float getOrbAnchorX() {
        if (mAnchorX <= 0f) {
            updateAnchorMetrics(getEffectiveWidth(), getEffectiveHeight());
        }
        return mAnchorX;
    }

    /** Returns the top-right orb anchor Y in {@link BaseDragLayer} coordinates. */
    public float getOrbAnchorY() {
        if (mAnchorY <= 0f) {
            updateAnchorMetrics(getEffectiveWidth(), getEffectiveHeight());
        }
        return mAnchorY;
    }

    /**
     * Computes the top-right cradle rectangle using the exact WMShell pinned aspect ratio (16:9)
     * and handoff origin so the card smoothly morphs proportion during shrink and lands with zero
     * outer-bounds jump on release.
     */
    public void computeTopRightCradleRect(
            @NonNull RectF referenceRect, @NonNull RectF outCradleRect) {
        computeAlignedTopRightRect(
                referenceRect, WM_CRADLE_SCALE_RATIO, /* usePopupAspect= */ true, outCradleRect);
    }

    /**
     * Computes the exact WMShell pinned-window start rectangle (16:9 at 0.96 * 0.28 scale) matching
     * {@code RecentsTransitionHandler.cleanUpPausingOrClosingTask} sub-pixel for sub-pixel.
     */
    public void computeTopRightLandingRect(
            @NonNull RectF referenceRect, @NonNull RectF outTargetRect) {
        computeAlignedTopRightRect(
                referenceRect, WM_HANDOFF_START_SCALE_RATIO, /* usePopupAspect= */ true,
                outTargetRect);
    }

    private void computeAlignedTopRightRect(
            @NonNull RectF referenceRect,
            float scaleRatio,
            boolean usePopupAspect,
            @NonNull RectF outRect) {
        int width = getEffectiveWidth();
        int height = getEffectiveHeight();
        if (width <= 0 || height <= 0) {
            outRect.set(referenceRect);
            return;
        }
        float refAspect = (referenceRect.width() > 1f && referenceRect.height() > 1f)
                ? (referenceRect.height() / referenceRect.width())
                : (height >= width ? WM_POPUP_DEFAULT_RATIO : (1f / WM_POPUP_DEFAULT_RATIO));

        // Exact WMShell 16:9 pinned bounds used for top/left center-compensated start origin
        boolean useLandscape = !referenceRect.isEmpty()
                ? referenceRect.width() > referenceRect.height()
                : width > height;
        float shortEdge = Math.min(width, height);
        float wmFullW;
        float wmFullH;
        if (useLandscape) {
            wmFullH = shortEdge * WM_PINNED_SCALE_DEFAULT;
            wmFullW = wmFullH * WM_POPUP_DEFAULT_RATIO;
        } else {
            wmFullW = shortEdge * WM_PINNED_SCALE_DEFAULT;
            wmFullH = wmFullW * WM_POPUP_DEFAULT_RATIO;
        }
        float availW = Math.max(1f, width - WM_BOUNDARY_GAP_PX);
        float availH = Math.max(1f, height - WM_BOUNDARY_GAP_PX * 2f);
        float wmFit = Math.min(1f,
                Math.min(availW / Math.max(1f, wmFullW), availH / Math.max(1f, wmFullH)));
        wmFullW *= wmFit;
        wmFullH *= wmFit;

        float finalLeft = (width - WM_BOUNDARY_GAP_PX) - wmFullW;
        float finalTop = WM_BOUNDARY_GAP_PX * 2f;
        float startLeft = finalLeft + wmFullW * (1f - scaleRatio) * 0.5f;
        float startTop = finalTop + wmFullH * (1f - scaleRatio) * 0.5f;
        float scaledW = wmFullW * scaleRatio;
        float scaledH = usePopupAspect ? (wmFullH * scaleRatio) : (scaledW * refAspect);
        outRect.set(startLeft, startTop, startLeft + scaledW, startTop + scaledH);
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
        if (mState == State.ARMED || mState == State.APPROACHING) {
            updateEdgeSpringTargets();
        }
        if (mState != State.HIDDEN || mMasterAlpha > 0.002f) {
            invalidate();
        }
    }

    /**
     * Updates the overlay state, emergence progress, and 2D magnetic proximity to the top-right orb.
     */
    public boolean updateGesture(float appearProgress, float proximity, boolean armed) {
        if (mState == State.COMMITTED) {
            return false;
        }
        float clampedAppear = clamp(appearProgress, 0f, 1f);
        float clampedProximity = clamp(proximity, 0f, 1f);
        mApproachProgress = clampedProximity;
        mDetachWhenHidden = false;
        mReleaseMode = false;

        State prevState = mState;
        State nextState = armed ? State.ARMED : State.APPROACHING;
        mState = nextState;

        if (mAnchorX <= 0f && mAnchorY <= 0f) {
            updateAnchorMetrics(getEffectiveWidth(), getEffectiveHeight());
        }

        if (prevState == State.HIDDEN) {
            if (mMasterAlpha <= 0.01f) {
                resetSpringsToHidden();
            }
            animateMasterAlpha(1f, FAST_EFFECTS_MS, false);
        }

        if (!mEdgesInitialized && mAnchorX > 0f) {
            float initR = mOrbRadiusPx * 0.55f;
            snapEdgesTo(mSpawnX - initR, mSpawnY - initR, mSpawnX + initR, mSpawnY + initR);
        }

        if (nextState == State.ARMED) {
            boolean justArmed = prevState != State.ARMED;
            if (justArmed) {
                animateMasterAlpha(1f, FAST_EFFECTS_MS, false);
            }
            animateSpringTo(mAppearSpring, mAppearValue, 1f, APPEAR_STIFFNESS, APPEAR_DAMPING);
            animateSpringTo(mWrapSpring, mWrapValue, 1f, WRAP_ARM_STIFFNESS, WRAP_ARM_DAMPING);
            updateEdgeSpringTargets();
            invalidate();
            return justArmed;
        }

        float appearTarget = Math.max(0.70f, smoothstep(0.0f, 0.45f, clampedAppear));
        animateSpringTo(mAppearSpring, mAppearValue, appearTarget, APPEAR_STIFFNESS, APPEAR_DAMPING);
        animateSpringTo(mWrapSpring, mWrapValue, 0f, WRAP_DISARM_STIFFNESS, WRAP_DISARM_DAMPING);
        updateEdgeSpringTargets();
        invalidate();
        return false;
    }

    private void computeCurrentOrbBounds(@NonNull float[] outBounds) {
        if (mAnchorX <= 0f && mAnchorY <= 0f) {
            updateAnchorMetrics(getEffectiveWidth(), getEffectiveHeight());
        }
        float appearT = clamp(mAppearValue, 0f, 1.15f);
        float leanT = mReleaseMode ? 0f : smoothstep(0.12f, 1.0f, mApproachProgress);
        float orbBaseCx = lerp(mSpawnX, mAnchorX, mAppearValue);
        float orbBaseCy = lerp(mSpawnY, mAnchorY, mAppearValue);

        float dirX = mHasWindowBounds ? (mWindowRect.centerX() - mAnchorX) : -1f;
        float dirY = mHasWindowBounds ? (mWindowRect.centerY() - mAnchorY) : 1f;
        float dirLen = (float) Math.hypot(dirX, dirY);
        float unitX = dirLen > 1f ? dirX / dirLen : -0.707f;
        float unitY = dirLen > 1f ? dirY / dirLen : 0.707f;

        float appearScale = lerp(0.55f, 1f, appearT);
        float approachScale = 0.94f + 0.18f * leanT;
        float orbR = Math.max(dp(12f), mOrbRadiusPx * appearScale * approachScale);

        float cx = orbBaseCx + unitX * mMagneticLeanMaxPx * leanT;
        float cy = orbBaseCy + unitY * mMagneticLeanMaxPx * leanT;
        outBounds[0] = cx - orbR;
        outBounds[1] = cy - orbR;
        outBounds[2] = cx + orbR;
        outBounds[3] = cy + orbR;
        outBounds[4] = cx;
        outBounds[5] = cy;
        outBounds[6] = orbR;
    }

    private final float[] mOrbMetrics = new float[7];

    private void updateEdgeSpringTargets() {
        if (!mEdgesInitialized || mReleaseMode) {
            return;
        }
        if (mState == State.ARMED && mHasWindowBounds) {
            float targetL = mWindowRect.left - mWrapPaddingPx;
            float targetT = mWindowRect.top - mWrapPaddingPx;
            float targetR = mWindowRect.right + mWrapPaddingPx;
            float targetB = mWindowRect.bottom + mWrapPaddingPx;
            animateSpringTo(mLeftSpring, mEdgeLeft, targetL,
                    EDGE_FAR_ARM_STIFFNESS, EDGE_FAR_ARM_DAMPING);
            animateSpringTo(mTopSpring, mEdgeTop, targetT,
                    EDGE_NEAR_ARM_STIFFNESS, EDGE_NEAR_ARM_DAMPING);
            animateSpringTo(mRightSpring, mEdgeRight, targetR,
                    EDGE_NEAR_ARM_STIFFNESS, EDGE_NEAR_ARM_DAMPING);
            animateSpringTo(mBottomSpring, mEdgeBottom, targetB,
                    EDGE_FAR_ARM_STIFFNESS, EDGE_FAR_ARM_DAMPING);
        } else {
            computeCurrentOrbBounds(mOrbMetrics);
            animateSpringTo(mLeftSpring, mEdgeLeft, mOrbMetrics[0],
                    EDGE_FAR_ORB_STIFFNESS, EDGE_FAR_ORB_DAMPING);
            animateSpringTo(mTopSpring, mEdgeTop, mOrbMetrics[1],
                    EDGE_NEAR_ORB_STIFFNESS, EDGE_NEAR_ORB_DAMPING);
            animateSpringTo(mRightSpring, mEdgeRight, mOrbMetrics[2],
                    EDGE_NEAR_ORB_STIFFNESS, EDGE_NEAR_ORB_DAMPING);
            animateSpringTo(mBottomSpring, mEdgeBottom, mOrbMetrics[3],
                    EDGE_FAR_ORB_STIFFNESS, EDGE_FAR_ORB_DAMPING);
        }
    }

    private static void animateSpringTo(
            SpringAnimation spring,
            float currentValue,
            float targetValue,
            float stiffness,
            float dampingRatio) {
        if (!spring.isRunning()) {
            spring.setStartValue(currentValue);
            spring.setStartVelocity(0f);
        }
        spring.getSpring()
                .setStiffness(stiffness)
                .setDampingRatio(dampingRatio);
        spring.animateToFinalPosition(targetValue);
    }

    private void snapEdgesTo(float left, float top, float right, float bottom) {
        mLeftSpring.cancel();
        mTopSpring.cancel();
        mRightSpring.cancel();
        mBottomSpring.cancel();
        mEdgeLeft = left;
        mEdgeTop = top;
        mEdgeRight = right;
        mEdgeBottom = bottom;
        mLeftHolder.setValue(left);
        mTopHolder.setValue(top);
        mRightHolder.setValue(right);
        mBottomHolder.setValue(bottom);
        mLeftSpring.setStartValue(left);
        mTopSpring.setStartValue(top);
        mRightSpring.setStartValue(right);
        mBottomSpring.setStartValue(bottom);
        mEdgesInitialized = true;
    }

    /** Begins the synchronized release dissolve as the app window settles into freeform. */
    public void beginReleaseAnimation() {
        mState = State.COMMITTED;
        mDetachWhenHidden = false;
        mReleaseMode = true;
        mReleaseProgress = 0f;

        cancelAllAnimations();
        mAppearValue = 1f;
        mWrapValue = 1f;
        mMasterAlpha = 1f;
        invalidate();
    }

    /** Updates the frosted frame as the app window settles into its top-right landing bounds. */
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
            resetSpringsToHidden();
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

        animateSpringTo(mAppearSpring, mAppearValue, 0f, DISMISS_STIFFNESS, DISMISS_DAMPING);
        animateSpringTo(mWrapSpring, mWrapValue, 0f, WRAP_DISARM_STIFFNESS, WRAP_DISARM_DAMPING);
        updateEdgeSpringTargets();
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
            float fadeOut = smoothstep(0.06f, 0.86f, mReleaseProgress);
            effectiveAlpha = mMasterAlpha * (1f - fadeOut);
        } else {
            effectiveAlpha = mMasterAlpha;
        }
        if (effectiveAlpha <= 0.002f) {
            return;
        }

        final float wrapT = clamp(mWrapValue, 0f, 1f);
        final float currentPad = mReleaseMode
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
            if (!mEdgesInitialized) {
                computeCurrentOrbBounds(mOrbMetrics);
                snapEdgesTo(mOrbMetrics[0], mOrbMetrics[1], mOrbMetrics[2], mOrbMetrics[3]);
            }
            float morphL = mEdgeLeft;
            float morphT = mEdgeTop;
            float morphR = mEdgeRight;
            float morphB = mEdgeBottom;
            float minSpan = dp(20f);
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

            float fullPillRadius = Math.min(mMorphRect.width(), mMorphRect.height()) * 0.5f;
            float targetRadius = mWindowCornerRadiusPx + currentPad;
            float sharpenT = smoothstep(0.55f, 1.0f, wrapT);
            morphRadius = lerp(fullPillRadius, targetRadius, sharpenT);
        }
        morphRadius = Math.min(
                morphRadius, Math.min(mMorphRect.width(), mMorphRect.height()) * 0.5f);

        // 1. Clean frosted-glass circle / liquid capsule / rounded-rect cradle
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
        float innerShadowVis = (mReleaseMode ? 1f : smoothstep(0.40f, 1.0f, wrapT))
                * effectiveAlpha;
        if (innerShadowVis > 0.01f && mHasWindowBounds && !mWindowRect.isEmpty()) {
            float outerExpand = Math.min(
                    mInnerShadowOuterExpandPx, Math.max(0f, currentPad - dp(1f)));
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

        // 4. Clean centered mini-window icon while in orb state; fades out swiftly as the
        //    orb elongates into a vertical frosted capsule and returns cleanly on retract.
        float iconVis = (1f - smoothstep(0.05f, 0.34f, wrapT)) * effectiveAlpha;
        if (!mReleaseMode && iconVis > 0.01f && mIconDrawable != null) {
            float appearScale = lerp(0.55f, 1f, clamp(mAppearValue, 0f, 1.12f));
            float leanT = smoothstep(0.12f, 1.0f, mApproachProgress);
            float iconScale = appearScale * (1f + 0.08f * leanT) * (1f - 0.16f * wrapT);
            int half = Math.max(1, Math.round(mOrbIconHalfSizePx * iconScale));
            float iconCx = mMorphRect.centerX();
            float iconCy = mMorphRect.centerY();

            canvas.save();
            canvas.translate(iconCx, iconCy);
            if (leanT > 0.01f) {
                canvas.rotate(-5f * leanT * (1f - wrapT));
            }
            mIconDrawable.setTint(withAlpha(mIconColor, iconVis));
            mIconDrawable.setBounds(-half, -half, half, half);
            mIconDrawable.draw(canvas);
            canvas.restore();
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
        mWrapSpring.cancel();
        mLeftSpring.cancel();
        mTopSpring.cancel();
        mRightSpring.cancel();
        mBottomSpring.cancel();
        mAppearValue = 0f;
        mWrapValue = 0f;
        mAppearHolder.setValue(0f);
        mWrapHolder.setValue(0f);
        mAppearSpring.setStartValue(0f);
        mAppearSpring.setStartVelocity(0f);
        mWrapSpring.setStartValue(0f);
        mWrapSpring.setStartVelocity(0f);
        mEdgesInitialized = false;
    }

    private void cancelAllAnimations() {
        mAppearSpring.cancel();
        mWrapSpring.cancel();
        mLeftSpring.cancel();
        mTopSpring.cancel();
        mRightSpring.cancel();
        mBottomSpring.cancel();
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
