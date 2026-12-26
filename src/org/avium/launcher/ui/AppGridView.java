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
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import com.android.launcher3.R;
import com.android.launcher3.model.data.AppInfo;

import java.util.ArrayList;
import java.util.List;

public class AppGridView extends View {

    private static final int APPS_PER_ROW = 4;
    private static final float ITEM_HEIGHT_DP = 72f;
    private static final float CARD_PAD_X_DP = 10f;
    private static final float CARD_PAD_Y_DP = 12f;
    private static final float ICON_CORNER_RADIUS_DP = 12f;
    private static final float TOUCH_HORIZONTAL_PADDING_DP = 8f;
    private static final float TOUCH_VERTICAL_PADDING_DP = 12f;

    private List<AppInfo> mApps = new ArrayList<>();
    private int mSelectedIndex = -1;
    private Paint mTextPaint;
    private Paint mCardPaint;
    private float mDensity;
    private float mItemWidth;
    private float mItemHeight;
    private float mCardPadX;
    private float mCardPadY;
    private int mAppsPerRow;
    private float mScrollY = 0f;
    private float mMaxScrollY = 0f;
    private float mTotalContentHeight = 0f;
    private float mVisibleCardHeight = 0f;
    private float mAnchorY = -1f;
    private float mTouchHorizontalPadding;
    private float mTouchVerticalPadding;
    private boolean mIsLeftEdge = true;

    public AppGridView(Context context) {
        super(context);
        init(context);
    }

    private void init(Context context) {
        mDensity = context.getResources().getDisplayMetrics().density;
        mAppsPerRow = APPS_PER_ROW;
        mItemHeight = ITEM_HEIGHT_DP * mDensity;
        mCardPadX = CARD_PAD_X_DP * mDensity;
        mCardPadY = CARD_PAD_Y_DP * mDensity;
        mTouchHorizontalPadding = TOUCH_HORIZONTAL_PADDING_DP * mDensity;
        mTouchVerticalPadding = TOUCH_VERTICAL_PADDING_DP * mDensity;

        mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        mTextPaint.setTypeface(
                Typeface.create(Typeface.create("google-sans-flex", Typeface.NORMAL), 500, false));
        mTextPaint.setTextSize(11f * mDensity);
        mTextPaint.setTextAlign(Paint.Align.CENTER);

        mCardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        mCardPaint.setStyle(Paint.Style.FILL);
    }

    public void setApps(List<AppInfo> apps) {
        mApps = apps != null ? apps : new ArrayList<>();
        mSelectedIndex = -1;
        mScrollY = 0f;
        updateContentHeight();
        updatePosition();
        invalidate();
    }

    public void setSelectedIndex(int index) {
        mSelectedIndex = index;
        invalidate();
    }

    public void clearSelection() {
        mSelectedIndex = -1;
        invalidate();
    }

    public void scrollBy(float dy) {
        if (mMaxScrollY <= 0f) return;
        mScrollY = Math.max(0f, Math.min(mScrollY + dy, mMaxScrollY));
        invalidate();
    }

    public void updateScrollForY(float y) {
        if (mMaxScrollY <= 0f || getHeight() <= 0) return;
        float progress = Math.max(0f, Math.min(1f, y / getHeight()));
        mScrollY = progress * mMaxScrollY;
        invalidate();
    }

    private void updateContentHeight() {
        int rows = (mApps.size() + mAppsPerRow - 1) / mAppsPerRow;
        mTotalContentHeight = rows > 0 ? (rows * mItemHeight + mCardPadY * 2f) : 0f;
        float viewHeight = getHeight();
        mVisibleCardHeight = viewHeight > 0 ? Math.min(mTotalContentHeight, viewHeight) : mTotalContentHeight;
        mMaxScrollY = viewHeight > 0 ? Math.max(0f, mTotalContentHeight - viewHeight) : 0f;
        mScrollY = Math.max(0f, Math.min(mScrollY, mMaxScrollY));
    }

    public int getIndexAt(float x, float y) {
        if (mApps.isEmpty()) return -1;
        if (x < 0 || x >= getWidth() || y < 0 || y >= mVisibleCardHeight || mItemWidth <= 0) {
            return -1;
        }
        float width = getWidth();
        int hitIndex = -1;
        float minDistance = Float.MAX_VALUE;
        for (int i = 0; i < mApps.size(); i++) {
            int row = i / mAppsPerRow;
            int col = i % mAppsPerRow;
            float left = mIsLeftEdge
                    ? (mCardPadX + col * mItemWidth)
                    : (width - mCardPadX - (col + 1) * mItemWidth);
            float top = mCardPadY + row * mItemHeight - mScrollY;
            float hitTop = top - mTouchVerticalPadding;
            float hitBottom = top + mItemHeight + mTouchVerticalPadding;
            if (x >= left - mTouchHorizontalPadding
                    && x < left + mItemWidth + mTouchHorizontalPadding
                    && y >= hitTop && y < hitBottom) {
                float centerY = top + mItemHeight / 2f;
                float distance = Math.abs(y - centerY);
                if (distance < minDistance) {
                    minDistance = distance;
                    hitIndex = i;
                }
            }
        }
        return hitIndex;
    }

    public void setLeftEdge(boolean isLeftEdge) {
        mIsLeftEdge = isLeftEdge;
        invalidate();
    }

    public void setAnchorY(float anchorY) {
        mAnchorY = anchorY;
        updatePosition();
    }

    private void updatePosition() {
        if (mAnchorY < 0) return;
        View parent = (View) getParent();
        if (parent == null) return;
        int parentHeight = parent.getHeight();
        int effectiveHeight = Math.round(mVisibleCardHeight > 0 ? mVisibleCardHeight : getHeight());
        if (effectiveHeight <= 0 || parentHeight <= 0) return;

        int safeTop = Math.round(24f * mDensity);
        int safeBottom = Math.round(24f * mDensity);
        WindowInsets rootInsets = getRootWindowInsets();
        if (rootInsets != null) {
            Insets sysBars = rootInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars());
            safeTop = Math.max(safeTop, sysBars.top + Math.round(16f * mDensity));
            safeBottom = Math.max(safeBottom, sysBars.bottom + Math.round(16f * mDensity));
        }

        int newTop = Math.round(mAnchorY - effectiveHeight / 2f);
        newTop = Math.max(safeTop, Math.min(newTop, Math.max(safeTop, parentHeight - effectiveHeight - safeBottom)));

        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) getLayoutParams();
        if (params != null && params.topMargin != newTop) {
            params.topMargin = newTop;
            setLayoutParams(params);
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        updateContentHeight();
        updatePosition();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        mItemWidth = Math.max(1f, (w - mCardPadX * 2f) / mAppsPerRow);
        updateContentHeight();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mApps.isEmpty() || mVisibleCardHeight <= 0f) return;

        float width = getWidth();
        float cardHeight = mVisibleCardHeight;
        Context ctx = getContext();
        int surfaceHigh = ctx.getColor(R.color.materialColorSurfaceContainerHigh);
        int outlineVariant = ctx.getColor(R.color.materialColorOutlineVariant);
        boolean blurActive = AviumCapsuleBlurHelper.isWindowBlurEnabled(ctx);
        int cardAlpha = blurActive ? 145 : 242;
        int cardBg = Color.argb(cardAlpha, Color.red(surfaceHigh), Color.green(surfaceHigh), Color.blue(surfaceHigh));
        int cardBorder = Color.argb(115, Color.red(outlineVariant), Color.green(outlineVariant), Color.blue(outlineVariant));
        int selectedTileBg = ctx.getColor(R.color.materialColorPrimaryContainer);
        int normalLabelColor = ctx.getColor(R.color.materialColorOnSurface);
        int selectedLabelColor = ctx.getColor(R.color.materialColorOnPrimaryContainer);

        float cardRadius = 28f * mDensity;
        RectF cardRect = new RectF(0f, 0f, width, cardHeight);
        mCardPaint.setStyle(Paint.Style.FILL);
        mCardPaint.setColor(cardBg);
        canvas.drawRoundRect(cardRect, cardRadius, cardRadius, mCardPaint);

        mCardPaint.setStyle(Paint.Style.STROKE);
        mCardPaint.setStrokeWidth(1f * mDensity);
        mCardPaint.setColor(cardBorder);
        cardRect.inset(0.5f * mDensity, 0.5f * mDensity);
        canvas.drawRoundRect(cardRect, cardRadius, cardRadius, mCardPaint);
        mCardPaint.setStyle(Paint.Style.FILL);

        int save = canvas.save();
        canvas.clipRect(0f, 0f, width, cardHeight);

        float iconSize = 44f * mDensity;
        float liftOffset = 5f * mDensity;
        float cornerRadius = ICON_CORNER_RADIUS_DP * mDensity;

        for (int i = 0; i < mApps.size(); i++) {
            int row = i / mAppsPerRow;
            int col = i % mAppsPerRow;

            float left = mIsLeftEdge
                    ? (mCardPadX + col * mItemWidth)
                    : (width - mCardPadX - (col + 1) * mItemWidth);
            float top = mCardPadY + row * mItemHeight - mScrollY;
            float centerX = left + mItemWidth / 2f;

            if (top + mItemHeight < -liftOffset || top > cardHeight + liftOffset) {
                continue;
            }

            boolean isSelected = (i == mSelectedIndex);
            float offsetY = isSelected ? -liftOffset : 0f;

            if (isSelected) {
                float tilePad = 3f * mDensity;
                RectF selRect = new RectF(
                        left + tilePad,
                        top + tilePad + offsetY,
                        left + mItemWidth - tilePad,
                        top + mItemHeight - tilePad + offsetY);
                mCardPaint.setColor(selectedTileBg);
                canvas.drawRoundRect(selRect, 16f * mDensity, 16f * mDensity, mCardPaint);
            }

            AppInfo app = mApps.get(i);
            Bitmap icon = app.bitmap != null ? app.bitmap.icon : null;
            float iconTop = top + 6f * mDensity + offsetY;
            if (icon != null) {
                float iconLeft = centerX - iconSize / 2f;
                RectF iconRect = new RectF(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize);
                BitmapShader shader = new BitmapShader(icon, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                Paint roundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                roundPaint.setShader(shader);
                android.graphics.Matrix matrix = new android.graphics.Matrix();
                matrix.setRectToRect(new RectF(0, 0, icon.getWidth(), icon.getHeight()), iconRect,
                        android.graphics.Matrix.ScaleToFit.FILL);
                shader.setLocalMatrix(matrix);
                canvas.drawRoundRect(iconRect, cornerRadius, cornerRadius, roundPaint);
            }

            String title = app.title != null ? app.title.toString() : "";
            if (title.length() > 5) {
                title = title.substring(0, 4) + "...";
            }
            mTextPaint.setColor(isSelected ? selectedLabelColor : normalLabelColor);
            canvas.drawText(title, centerX, iconTop + iconSize + 14f * mDensity, mTextPaint);
        }
        canvas.restoreToCount(save);
    }
}
