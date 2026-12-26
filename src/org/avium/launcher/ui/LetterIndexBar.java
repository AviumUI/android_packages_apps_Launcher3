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

import com.android.launcher3.R;
import com.android.launcher3.util.SafeCloseable;
import com.android.launcher3.views.ActivityContext;

import java.util.ArrayList;
import java.util.List;

public class LetterIndexBar extends View {

    private static final float LETTER_TEXT_SIZE_DP = 11.5f;
    private static final float LETTER_SPACING_DP = 4f;
    private static final float CAPSULE_BLUR_SIGMA_DP = 18f;
    private static final float GLASS_ACTIVE_FILL_ALPHA = 0.50f;
    private static final float GLASS_FALLBACK_FILL_ALPHA = 0.92f;
    private static final float GLASS_RIM_ALPHA = 0.42f;
    private static final float GLASS_RIM_WIDTH_DP = 1f;

    private List<String> mLetters = new ArrayList<>();
    private int mSelectedIndex = -1;
    private Paint mActiveBgPaint;
    private Paint mTextPaint;
    private Typeface mNormalTypeface;
    private Typeface mBoldTypeface;
    private final RectF mPillRect = new RectF();
    private final RectF mPillRimRect = new RectF();
    private final Path mPillClipPath = new Path();
    private final Path mPillRimPath = new Path();
    private AviumCapsuleBlurHelper mCapsuleBlurHelper;
    @Nullable private View mBackdropRoot;
    @Nullable private SafeCloseable mBlurStateCloseable;
    private boolean mWindowBlurEnabled;
    private float mDensity;
    private float mItemHeight;
    private float mSpacing;
    private float mBlurSigmaPx;
    private float mRimWidthPx;

    public LetterIndexBar(Context context) {
        super(context);
        init(context);
    }

    private void init(Context context) {
        mDensity = context.getResources().getDisplayMetrics().density;
        mNormalTypeface = Typeface.create("google-sans-flex", Typeface.NORMAL);
        mBoldTypeface = Typeface.create("google-sans-flex", Typeface.BOLD);

        mActiveBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        mActiveBgPaint.setStyle(Paint.Style.FILL);

        mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        mTextPaint.setTextSize(LETTER_TEXT_SIZE_DP * mDensity);
        mTextPaint.setTextAlign(Paint.Align.CENTER);
        mSpacing = LETTER_SPACING_DP * mDensity;

        mBlurSigmaPx = CAPSULE_BLUR_SIGMA_DP * mDensity;
        mRimWidthPx = GLASS_RIM_WIDTH_DP * mDensity;
        mWindowBlurEnabled = AviumCapsuleBlurHelper.isWindowBlurEnabled(context);
        mCapsuleBlurHelper = new AviumCapsuleBlurHelper(this, "AviumLetterIndexBarBlur");
    }

    public void setBackdropRoot(@Nullable View backdropRoot) {
        if (mBackdropRoot != backdropRoot) {
            mBackdropRoot = backdropRoot;
            invalidate();
        }
    }

    public void setLetters(List<String> letters) {
        mLetters = letters != null ? letters : new ArrayList<>();
        requestLayout();
        invalidate();
    }

    public void setSelectedIndex(int index) {
        if (mSelectedIndex == index) return;
        mSelectedIndex = index;
        invalidate();
    }

    public int getSelectedIndex() {
        return mSelectedIndex;
    }

    public int getIndexAtY(float y) {
        if (mLetters.isEmpty()) return -1;
        float totalHeight = mLetters.size() * mItemHeight + (mLetters.size() - 1) * mSpacing;
        float top = (getHeight() - totalHeight) / 2f;
        int index = (int) ((y - top) / (mItemHeight + mSpacing));
        return Math.max(0, Math.min(index, mLetters.size() - 1));
    }

    public float getLetterCenterY(int index) {
        if (mLetters.isEmpty() || index < 0 || index >= mLetters.size()) return -1;
        float totalHeight = mLetters.size() * mItemHeight + (mLetters.size() - 1) * mSpacing;
        float startY = (getHeight() - totalHeight) / 2f + mItemHeight / 2f;
        return startY + index * (mItemHeight + mSpacing);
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
        if (mBlurStateCloseable != null) {
            mBlurStateCloseable.close();
            mBlurStateCloseable = null;
        }
        mCapsuleBlurHelper.release();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        mItemHeight = LETTER_TEXT_SIZE_DP * mDensity * 1.32f;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (changed) {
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
        if (mLetters.isEmpty()) return;

        Context ctx = getContext();
        int activeBg = ctx.getColor(R.color.materialColorPrimaryContainer);
        int activeText = ctx.getColor(R.color.materialColorOnPrimaryContainer);
        int normalText = AviumCapsuleBlurHelper.withAlpha(
                ctx.getColor(R.color.materialColorOnSurfaceVariant), 0.88f);

        float width = getWidth();
        float totalHeight = mLetters.size() * mItemHeight + (mLetters.size() - 1) * mSpacing;
        float verticalPad = 8f * mDensity;
        float pillTop = Math.max(4f * mDensity, (getHeight() - totalHeight) / 2f - verticalPad);
        float pillBottom = Math.min(getHeight() - 4f * mDensity,
                (getHeight() + totalHeight) / 2f + verticalPad);
        float radius = width / 2f;

        mPillRect.set(0f, pillTop, width, pillBottom);
        mPillClipPath.reset();
        mPillClipPath.addRoundRect(mPillRect, radius, radius, Path.Direction.CW);

        float halfRim = mRimWidthPx * 0.5f;
        mPillRimRect.set(
                halfRim,
                pillTop + halfRim,
                Math.max(halfRim, width - halfRim),
                Math.max(pillTop + halfRim, pillBottom - halfRim));
        float rimRadius = Math.max(0f, radius - halfRim);
        mPillRimPath.reset();
        mPillRimPath.addRoundRect(mPillRimRect, rimRadius, rimRadius, Path.Direction.CW);

        View backdrop = mBackdropRoot != null ? mBackdropRoot : resolveDefaultBackdropRoot();
        mCapsuleBlurHelper.drawFrostedCapsule(
                canvas,
                mPillClipPath,
                mPillRimPath,
                mPillRect,
                backdrop,
                mWindowBlurEnabled ? mBlurSigmaPx : 0f,
                mBlurSigmaPx,
                mWindowBlurEnabled,
                GLASS_ACTIVE_FILL_ALPHA,
                GLASS_FALLBACK_FILL_ALPHA,
                GLASS_RIM_ALPHA,
                mRimWidthPx);

        float startY = (getHeight() - totalHeight) / 2f + mItemHeight / 2f;
        float centerX = width / 2f;
        float activeRadius = Math.min(width * 0.42f, mItemHeight * 0.58f);

        for (int i = 0; i < mLetters.size(); i++) {
            float centerY = startY + i * (mItemHeight + mSpacing);
            if (i == mSelectedIndex) {
                mActiveBgPaint.setColor(activeBg);
                canvas.drawCircle(centerX, centerY, activeRadius, mActiveBgPaint);
                mTextPaint.setColor(activeText);
                mTextPaint.setTypeface(mBoldTypeface);
                mTextPaint.setTextSize(LETTER_TEXT_SIZE_DP * mDensity * 1.12f);
            } else {
                mTextPaint.setColor(normalText);
                mTextPaint.setTypeface(mNormalTypeface);
                mTextPaint.setTextSize(LETTER_TEXT_SIZE_DP * mDensity);
            }
            Paint.FontMetrics fm = mTextPaint.getFontMetrics();
            float baseline = centerY - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(mLetters.get(i), centerX, baseline, mTextPaint);
        }
    }

    @Nullable
    private View resolveDefaultBackdropRoot() {
        ActivityContext actCtx = ActivityContext.lookupContextNoThrow(getContext());
        return actCtx != null ? actCtx.getDragLayer() : null;
    }
}
