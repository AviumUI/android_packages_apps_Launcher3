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
package org.avium.launcher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;

import com.android.launcher3.R;
import com.android.launcher3.util.SafeCloseable;
import com.android.launcher3.views.ActivityContext;

import org.avium.launcher.theme.AviumMotionSpecs;

public class LetterIndicatorView extends View {

    private static final float CURRENT_LETTER_SIZE_DP = 54f;
    private static final float CAPSULE_BLUR_SIGMA_DP = 18f;
    private static final float GLASS_ACTIVE_FILL_ALPHA = 0.50f;
    private static final float GLASS_FALLBACK_FILL_ALPHA = 0.92f;
    private static final float GLASS_RIM_ALPHA = 0.42f;
    private static final float GLASS_RIM_WIDTH_DP = 1f;

    private String mLetter = "";
    private Paint mTextPaint;
    private final Path mBubblePath = new Path();
    private final Path mBubbleRimPath = new Path();
    private final RectF mBubbleRect = new RectF();
    private final RectF mBubbleRimRect = new RectF();
    private final float[] mRadii = new float[8];
    private final float[] mRimRadii = new float[8];
    private AviumCapsuleBlurHelper mCapsuleBlurHelper;
    @Nullable private View mBackdropRoot;
    @Nullable private SafeCloseable mBlurStateCloseable;
    private boolean mWindowBlurEnabled;
    private float mDensity;
    private float mSize;
    private float mBlurSigmaPx;
    private float mRimWidthPx;
    private boolean mIsLeftEdge = true;
    private int mLastLeft = Integer.MIN_VALUE;
    private int mLastTop = Integer.MIN_VALUE;
    private SpringAnimation mScaleXAnim;
    private SpringAnimation mScaleYAnim;

    public LetterIndicatorView(Context context) {
        super(context);
        init(context);
    }

    private void init(Context context) {
        mDensity = context.getResources().getDisplayMetrics().density;
        mSize = CURRENT_LETTER_SIZE_DP * mDensity;
        mBlurSigmaPx = CAPSULE_BLUR_SIGMA_DP * mDensity;
        mRimWidthPx = GLASS_RIM_WIDTH_DP * mDensity;

        mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        mTextPaint.setTypeface(Typeface.create("google-sans-flex", Typeface.BOLD));
        mTextPaint.setTextSize(26f * mDensity);
        mTextPaint.setTextAlign(Paint.Align.CENTER);

        mWindowBlurEnabled = AviumCapsuleBlurHelper.isWindowBlurEnabled(context);
        mCapsuleBlurHelper = new AviumCapsuleBlurHelper(this, "AviumLetterIndicatorBlur");
    }

    public void setBackdropRoot(@Nullable View backdropRoot) {
        if (mBackdropRoot != backdropRoot) {
            mBackdropRoot = backdropRoot;
            invalidate();
        }
    }

    public void setLetter(String letter) {
        String normalized = letter != null ? letter : "";
        boolean changed = !normalized.equals(mLetter) && !normalized.isEmpty();
        mLetter = normalized;
        invalidate();
        if (changed) {
            playPopSpring();
        }
    }

    public void setLeftEdge(boolean isLeftEdge) {
        mIsLeftEdge = isLeftEdge;
        invalidate();
    }

    public int getIndicatorSize() {
        return Math.round(mSize);
    }

    private void playPopSpring() {
        if (mScaleXAnim != null) mScaleXAnim.cancel();
        if (mScaleYAnim != null) mScaleYAnim.cancel();
        setScaleX(0.84f);
        setScaleY(0.84f);
        mScaleXAnim = AviumMotionSpecs.createSpring(
                this, DynamicAnimation.SCALE_X, 1f,
                AviumMotionSpecs.FAST_SPATIAL_STIFFNESS,
                AviumMotionSpecs.FAST_SPATIAL_DAMPING);
        mScaleXAnim.addUpdateListener((animation, value, velocity) -> invalidate());
        mScaleYAnim = AviumMotionSpecs.createSpring(
                this, DynamicAnimation.SCALE_Y, 1f,
                AviumMotionSpecs.FAST_SPATIAL_STIFFNESS,
                AviumMotionSpecs.FAST_SPATIAL_DAMPING);
        mScaleXAnim.start();
        mScaleYAnim.start();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mWindowBlurEnabled = AviumCapsuleBlurHelper.isWindowBlurEnabled(getContext());
        if (mBlurStateCloseable != null) {
            mBlurStateCloseable.close();
        }
        mBlurStateCloseable = AviumCapsuleBlurHelper.observeWindowBlurState(
                getContext(),
                () -> {
                    boolean enabled = AviumCapsuleBlurHelper.isWindowBlurEnabled(getContext());
                    if (mWindowBlurEnabled != enabled) {
                        mWindowBlurEnabled = enabled;
                        invalidate();
                    }
                });
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (mScaleXAnim != null) mScaleXAnim.cancel();
        if (mScaleYAnim != null) mScaleYAnim.cancel();
        if (mBlurStateCloseable != null) {
            mBlurStateCloseable.close();
            mBlurStateCloseable = null;
        }
        mCapsuleBlurHelper.release();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int dim = Math.round(mSize);
        setMeasuredDimension(dim, dim);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (changed || left != mLastLeft || top != mLastTop) {
            mLastLeft = left;
            mLastTop = top;
            invalidate();
        }
    }

    @Override
    public void draw(Canvas canvas) {
        if (mCapsuleBlurHelper != null && mCapsuleBlurHelper.isCapturing()) {
            return;
        }
        super.draw(canvas);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (mCapsuleBlurHelper.isCapturing()) {
            return;
        }
        super.onDraw(canvas);

        Context ctx = getContext();
        int textColor = ctx.getColor(R.color.materialColorOnSurface);

        float inset = 2f * mDensity;
        mBubbleRect.set(inset, inset, mSize - inset, mSize - inset);
        float fullR = mBubbleRect.width() / 2f;
        float pointerR = 10f * mDensity;

        // Asymmetric teardrop capsule pointing cleanly toward the active edge letter bar.
        mRadii[0] = fullR;
        mRadii[1] = fullR;
        mRadii[2] = fullR;
        mRadii[3] = fullR;
        if (mIsLeftEdge) {
            mRadii[4] = fullR;
            mRadii[5] = fullR;
            mRadii[6] = pointerR;
            mRadii[7] = pointerR;
        } else {
            mRadii[4] = pointerR;
            mRadii[5] = pointerR;
            mRadii[6] = fullR;
            mRadii[7] = fullR;
        }

        mBubblePath.reset();
        mBubblePath.addRoundRect(mBubbleRect, mRadii, Path.Direction.CW);

        float halfRim = mRimWidthPx * 0.5f;
        mBubbleRimRect.set(
                mBubbleRect.left + halfRim,
                mBubbleRect.top + halfRim,
                Math.max(mBubbleRect.left + halfRim, mBubbleRect.right - halfRim),
                Math.max(mBubbleRect.top + halfRim, mBubbleRect.bottom - halfRim));
        for (int i = 0; i < 8; i++) {
            mRimRadii[i] = Math.max(0f, mRadii[i] - halfRim);
        }
        mBubbleRimPath.reset();
        mBubbleRimPath.addRoundRect(mBubbleRimRect, mRimRadii, Path.Direction.CW);

        View backdrop = mBackdropRoot != null ? mBackdropRoot : resolveDefaultBackdropRoot();
        mCapsuleBlurHelper.drawFrostedCapsule(
                canvas,
                mBubblePath,
                mBubbleRimPath,
                mBubbleRect,
                backdrop,
                mWindowBlurEnabled ? mBlurSigmaPx : 0f,
                mBlurSigmaPx,
                mWindowBlurEnabled,
                GLASS_ACTIVE_FILL_ALPHA,
                GLASS_FALLBACK_FILL_ALPHA,
                GLASS_RIM_ALPHA,
                mRimWidthPx);

        if (!mLetter.isEmpty()) {
            mTextPaint.setColor(textColor);
            Paint.FontMetrics fm = mTextPaint.getFontMetrics();
            float baseline = mBubbleRect.centerY() - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(mLetter, mBubbleRect.centerX(), baseline, mTextPaint);
        }
    }

    @Nullable
    private View resolveDefaultBackdropRoot() {
        ActivityContext actCtx = ActivityContext.lookupContextNoThrow(getContext());
        return actCtx != null ? actCtx.getDragLayer() : null;
    }
}
