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
package org.avium.launcher.folder;

import static com.android.launcher3.LauncherSettings.Favorites.DESKTOP_ICON_FLAG;
import static com.android.launcher3.icons.BitmapInfo.FLAG_THEMED;
import static com.android.launcher3.icons.IconNormalizer.ICON_VISIBLE_AREA_FACTOR;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.Nullable;

import com.android.app.animation.Interpolators;
import com.android.launcher3.LauncherAppState;
import com.android.launcher3.R;
import com.android.launcher3.Utilities;
import com.android.launcher3.apppairs.AppPairIconDrawingParams;
import com.android.launcher3.apppairs.AppPairIconGraphic;
import com.android.launcher3.folder.FolderIcon;
import com.android.launcher3.graphics.ThemeManager;
import com.android.launcher3.icons.DotRenderer;
import com.android.launcher3.model.data.AppPairInfo;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.WorkspaceItemInfo;
import com.android.launcher3.util.Themes;
import com.android.launcher3.views.ActivityContext;

import java.util.IdentityHashMap;
import java.util.List;

public final class AviumLargeFolderIconRenderer {

    private static final Object OVERFLOW_DOT_KEY = new Object();
    private static final OvershootInterpolator DOT_APPEAR_INTERPOLATOR =
            new OvershootInterpolator(1.1f);

    private static final class DotScaleEntry {
        boolean targetVisible;
        float scale;
        @Nullable ValueAnimator animator;
    }

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect mTempRect = new Rect();
    private final Rect mMiniSlotRect = new Rect();
    private final RectF mTempRectF = new RectF();
    private final RectF mMiniPlaceholderRectF = new RectF();
    private final Path mClipPath = new Path();
    private final DotRenderer.DrawParams mDotParams = new DotRenderer.DrawParams();
    @Nullable private DotRenderer mDirectDotRenderer;
    private int mDirectDotIconSize = -1;
    @Nullable private DotRenderer mMiniDotRenderer;
    private int mMiniDotIconSize = -1;
    private RenderNode mContentRenderNode;
    @Nullable private ItemInfo mHiddenDropItem;
    @Nullable private ItemInfo mHiddenLaunchItem;
    private float mResizeDotScale = 1f;
    private final IdentityHashMap<ItemInfo, Drawable> mIconCache = new IdentityHashMap<>();
    private final IdentityHashMap<ItemInfo, Boolean> mPendingIconLoads = new IdentityHashMap<>();
    private final IdentityHashMap<Object, DotScaleEntry> mDotScaleEntries = new IdentityHashMap<>();

    public void setHiddenDropItem(@Nullable ItemInfo item, @Nullable FolderIcon host) {
        if (mHiddenDropItem == item) {
            return;
        }
        mHiddenDropItem = item;
        if (host != null) {
            host.invalidate();
        }
    }

    @Nullable
    public ItemInfo getHiddenDropItem() {
        return mHiddenDropItem;
    }

    public void setHiddenLaunchItem(@Nullable ItemInfo item, @Nullable FolderIcon host) {
        if (mHiddenLaunchItem == item) {
            return;
        }
        mHiddenLaunchItem = item;
        if (host != null) {
            host.invalidate();
        }
    }

    public void setResizeDotScale(float scale, @Nullable FolderIcon host) {
        float clamped = Utilities.boundToRange(scale, 0f, 1f);
        if (Float.compare(mResizeDotScale, clamped) == 0) {
            return;
        }
        mResizeDotScale = clamped;
        if (host != null) {
            host.invalidate();
        }
    }

    public void animateItemDotAppear(@Nullable ItemInfo item, @Nullable FolderIcon host) {
        if (item == null || host == null || !host.isShown()) {
            return;
        }
        ActivityContext activity = ActivityContext.lookupContextNoThrow(host.getContext());
        if (activity == null || activity.getDotInfoForItem(item) == null) {
            return;
        }
        startDotEntryAnimation(host, item, 0f, 1f, true);
    }

    public void animateAllVisibleDotsAppear(@Nullable FolderIcon host) {
        mResizeDotScale = 1f;
        if (host == null || host.mInfo == null || !host.isShown()) {
            return;
        }
        ActivityContext activity = ActivityContext.lookupContextNoThrow(host.getContext());
        if (activity == null) {
            return;
        }
        for (ItemInfo item : host.mInfo.getContents()) {
            if (activity.getDotInfoForItem(item) != null) {
                startDotEntryAnimation(host, item, 0f, 1f, true);
            }
        }
        DotScaleEntry overflow = mDotScaleEntries.get(OVERFLOW_DOT_KEY);
        if (overflow != null && overflow.targetVisible) {
            startDotEntryAnimation(host, OVERFLOW_DOT_KEY, 0f, 1f, true);
        }
    }

    private void startDotEntryAnimation(
            FolderIcon host, Object key, float startScale, float endScale, boolean targetVisible) {
        DotScaleEntry entry = mDotScaleEntries.get(key);
        if (entry == null) {
            entry = new DotScaleEntry();
            mDotScaleEntries.put(key, entry);
        }
        if (entry.animator != null) {
            entry.animator.cancel();
            entry.animator = null;
        }
        entry.targetVisible = targetVisible;
        entry.scale = startScale;
        final DotScaleEntry targetEntry = entry;
        ValueAnimator anim = ValueAnimator.ofFloat(startScale, endScale);
        anim.setDuration(targetVisible ? 220L : 180L);
        anim.setInterpolator(targetVisible ? DOT_APPEAR_INTERPOLATOR : Interpolators.DECELERATE);
        anim.addUpdateListener(a -> {
            targetEntry.scale = (Float) a.getAnimatedValue();
            host.invalidate();
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (targetEntry.animator == animation) {
                    targetEntry.animator = null;
                }
            }
        });
        entry.animator = anim;
        anim.start();
        host.invalidate();
    }

    private float resolveAnimatedDotScale(FolderIcon host, Object key, boolean hasDot) {
        DotScaleEntry entry = mDotScaleEntries.get(key);
        if (entry == null) {
            entry = new DotScaleEntry();
            entry.targetVisible = hasDot;
            entry.scale = hasDot ? 1f : 0f;
            mDotScaleEntries.put(key, entry);
            return entry.scale;
        }
        if (entry.targetVisible != hasDot) {
            if (host.isShown()) {
                startDotEntryAnimation(
                        host, key, entry.scale, hasDot ? 1f : 0f, hasDot);
            } else {
                if (entry.animator != null) {
                    entry.animator.cancel();
                    entry.animator = null;
                }
                entry.targetVisible = hasDot;
                entry.scale = hasDot ? 1f : 0f;
            }
        }
        return entry.scale;
    }

    public boolean draw(Canvas canvas, FolderIcon folderIcon) {
        if (!AviumLargeFolderManager.isLargeFolder(folderIcon.mInfo)) {
            return false;
        }

        AviumLargeFolderGrid.getIconBounds(folderIcon, mTempRect);
        mTempRectF.set(mTempRect);
        float density = folderIcon.getResources().getDisplayMetrics().density;
        float radius = AviumLargeFolderGrid.resolveCardCornerRadiusPx(
                density, mTempRect.width(), mTempRect.height());

        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(Themes.getAttrColor(folderIcon.getContext(), R.attr.folderPreviewColor));
        canvas.drawRoundRect(mTempRectF, radius, radius, mPaint);

        float strokeWidth = 1f * density;
        mPaint.setStyle(Paint.Style.STROKE);
        mPaint.setStrokeWidth(strokeWidth);
        mPaint.setColor(withAlpha(
                folderIcon.getContext().getColor(R.color.materialColorOutlineVariant), 0.42f));
        mTempRectF.inset(strokeWidth / 2f, strokeWidth / 2f);
        canvas.drawRoundRect(
                mTempRectF,
                Math.max(0f, radius - strokeWidth / 2f),
                Math.max(0f, radius - strokeWidth / 2f),
                mPaint);

        List<ItemInfo> contents = folderIcon.mInfo.getContents();
        int capacity = AviumLargeFolderGrid.getWorkspaceGridCapacity(folderIcon.mInfo);
        int effectiveCount = resolveEffectiveItemCount(contents, capacity);
        int directCount = AviumLargeFolderGrid.getDirectLaunchItemCount(
                folderIcon.mInfo, effectiveCount);

        float blurPx = folderIcon.getAviumResizeContentBlurPx();
        float contentAlpha = folderIcon.getAviumResizeContentAlpha();
        if (blurPx >= 0.5f
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && canvas.isHardwareAccelerated()) {
            if (mContentRenderNode == null) {
                mContentRenderNode = new RenderNode("AviumLargeFolderContent");
            }
            AviumLargeFolderGrid.getIconBounds(folderIcon, mTempRect);
            int cardW = Math.max(1, mTempRect.width());
            int cardH = Math.max(1, mTempRect.height());
            int cardLeft = mTempRect.left;
            int cardTop = mTempRect.top;
            mContentRenderNode.setPosition(cardLeft, cardTop, cardLeft + cardW, cardTop + cardH);
            mContentRenderNode.setRenderEffect(
                    RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.DECAL));
            RecordingCanvas rc = mContentRenderNode.beginRecording();
            rc.translate(-cardLeft, -cardTop);
            drawContents(rc, folderIcon, contents, capacity, directCount, effectiveCount);
            mContentRenderNode.endRecording();

            mTempRectF.set(cardLeft, cardTop, cardLeft + cardW, cardTop + cardH);
            mClipPath.reset();
            mClipPath.addRoundRect(mTempRectF, radius, radius, Path.Direction.CW);
            int save = canvas.save();
            canvas.clipPath(mClipPath);
            canvas.drawRenderNode(mContentRenderNode);
            canvas.restoreToCount(save);
        } else if (contentAlpha < 0.99f) {
            AviumLargeFolderGrid.getIconBounds(folderIcon, mTempRect);
            int save = canvas.saveLayerAlpha(
                    mTempRect.left, mTempRect.top, mTempRect.right, mTempRect.bottom,
                    Math.round(contentAlpha * 255f));
            drawContents(canvas, folderIcon, contents, capacity, directCount, effectiveCount);
            canvas.restoreToCount(save);
        } else {
            if (mContentRenderNode != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                mContentRenderNode.setRenderEffect(null);
            }
            drawContents(canvas, folderIcon, contents, capacity, directCount, effectiveCount);
        }
        return true;
    }

    private int resolveEffectiveItemCount(List<ItemInfo> contents, int capacity) {
        int size = contents.size();
        if (mHiddenDropItem != null && size == capacity + 1) {
            int hiddenIdx = contents.indexOf(mHiddenDropItem);
            if (hiddenIdx >= capacity - 1) {
                return capacity;
            }
        }
        return size;
    }

    public void drawContentsInBounds(Canvas canvas, FolderIcon folderIcon, Rect cardBounds) {
        if (!AviumLargeFolderManager.isLargeFolder(folderIcon.mInfo)
                || cardBounds.width() <= 0 || cardBounds.height() <= 0) {
            return;
        }
        List<ItemInfo> contents = folderIcon.mInfo.getContents();
        int capacity = AviumLargeFolderGrid.getWorkspaceGridCapacity(folderIcon.mInfo);
        int effectiveCount = resolveEffectiveItemCount(contents, capacity);
        int directCount = AviumLargeFolderGrid.getDirectLaunchItemCount(
                folderIcon.mInfo, effectiveCount);
        for (int i = 0; i < directCount && i < contents.size(); i++) {
            ItemInfo item = contents.get(i);
            if (item == mHiddenDropItem || item == mHiddenLaunchItem) {
                continue;
            }
            drawItemInBounds(canvas, folderIcon, item, cardBounds, i);
        }
        if (effectiveCount > capacity) {
            drawMoreIconInBounds(
                    canvas, folderIcon, contents, directCount, cardBounds, capacity - 1);
        }
    }

    private void drawContents(
            Canvas canvas, FolderIcon folderIcon, List<ItemInfo> contents,
            int capacity, int directCount, int effectiveCount) {
        for (int i = 0; i < directCount && i < contents.size(); i++) {
            ItemInfo item = contents.get(i);
            if (item == mHiddenDropItem || item == mHiddenLaunchItem) {
                continue;
            }
            drawItem(canvas, folderIcon, item, i);
        }
        if (effectiveCount > capacity) {
            drawMoreIcon(canvas, folderIcon, contents, directCount, capacity - 1);
        }
    }

    public void clearIconCache() {
        mIconCache.clear();
        mPendingIconLoads.clear();
        mDirectDotRenderer = null;
        mDirectDotIconSize = -1;
        mMiniDotRenderer = null;
        mMiniDotIconSize = -1;
    }

    private void drawItem(Canvas canvas, FolderIcon folderIcon, ItemInfo itemInfo, int index) {
        Drawable drawable = getDrawable(folderIcon, itemInfo);
        if (drawable == null) {
            return;
        }
        AviumLargeFolderGrid.getGridIconTopLeft(folderIcon, index, mTempRect);
        drawable.setBounds(mTempRect);
        drawable.draw(canvas);
        drawItemDotIfNecessary(canvas, folderIcon, itemInfo, mTempRect, false, false);
    }

    private void drawItemInBounds(
            Canvas canvas, FolderIcon folderIcon, ItemInfo itemInfo, Rect cardBounds, int index) {
        Drawable drawable = getDrawable(folderIcon, itemInfo);
        if (drawable == null) {
            return;
        }
        AviumLargeFolderGrid.getGridIconTopLeftInBounds(folderIcon, cardBounds, index, mTempRect);
        drawable.setBounds(mTempRect);
        drawable.draw(canvas);
        drawItemDotIfNecessary(canvas, folderIcon, itemInfo, mTempRect, false, false);
    }

    private DotRenderer getOrCreateDotRenderer(int slotSizePx, boolean isMini) {
        int clampedSize = Math.max(12, slotSizePx);
        if (isMini) {
            if (mMiniDotRenderer == null || Math.abs(mMiniDotIconSize - clampedSize) > 1) {
                mMiniDotIconSize = clampedSize;
                mMiniDotRenderer = new DotRenderer(clampedSize);
            }
            return mMiniDotRenderer;
        }
        if (mDirectDotRenderer == null || Math.abs(mDirectDotIconSize - clampedSize) > 1) {
            mDirectDotIconSize = clampedSize;
            mDirectDotRenderer = new DotRenderer(clampedSize);
        }
        return mDirectDotRenderer;
    }

    private void drawItemDotIfNecessary(
            Canvas canvas,
            FolderIcon folderIcon,
            @Nullable ItemInfo itemInfo,
            Rect slotRect,
            boolean isMini,
            boolean forceShowDot) {
        if (slotRect.width() <= 0 || slotRect.height() <= 0) {
            return;
        }
        ActivityContext activity = ActivityContext.lookupContextNoThrow(folderIcon.getContext());
        boolean hasDot = forceShowDot
                || (activity != null
                        && itemInfo != null
                        && activity.getDotInfoForItem(itemInfo) != null);
        Object key = itemInfo != null ? itemInfo : OVERFLOW_DOT_KEY;
        float animatedScale = resolveAnimatedDotScale(folderIcon, key, hasDot) * mResizeDotScale;
        if (animatedScale <= 0.01f) {
            return;
        }
        Context ctx = folderIcon.getContext();
        ThemeManager tm = ThemeManager.INSTANCE.get(ctx);
        int outlineColor = tm.isIconThemeEnabled()
                ? ctx.getColor(R.color.notification_dot_outline_themed)
                : Color.WHITE;
        mDotParams.setDotColor(Themes.getAttrColor(ctx, R.attr.notificationDotColor));
        mDotParams.setOutlineColor(outlineColor);
        mDotParams.shapeInfo = tm.getIconState().getIconShapeInfo();
        mDotParams.iconBounds.set(slotRect);
        Utilities.scaleRectAboutCenter(mDotParams.iconBounds, ICON_VISIBLE_AREA_FACTOR);
        mDotParams.scale = animatedScale;
        getOrCreateDotRenderer(slotRect.width(), isMini).draw(canvas, mDotParams);
    }

    @Nullable
    public Drawable getPreviewDrawable(FolderIcon folderIcon, ItemInfo itemInfo) {
        return getDrawable(folderIcon, itemInfo);
    }

    private Drawable getDrawable(FolderIcon folderIcon, ItemInfo itemInfo) {
        Drawable drawable = mIconCache.get(itemInfo);
        if (drawable != null) {
            return drawable;
        }
        if (itemInfo instanceof WorkspaceItemInfo workspaceItemInfo) {
            drawable = workspaceItemInfo.newIcon(folderIcon.getContext(), FLAG_THEMED);
            drawable.setCallback(folderIcon);
            if (workspaceItemInfo.getMatchingLookupFlag().isVisuallyLessThan(DESKTOP_ICON_FLAG)) {
                loadHighResIcon(folderIcon, workspaceItemInfo);
                return drawable;
            }
        } else if (itemInfo instanceof AppPairInfo appPairInfo) {
            appPairInfo.fetchHiResIconsIfNeeded(
                    LauncherAppState.getInstance(folderIcon.getContext()).getIconCache());
            AppPairIconDrawingParams params = new AppPairIconDrawingParams(
                    folderIcon.getContext(), com.android.launcher3.BubbleTextView.DISPLAY_FOLDER);
            drawable = AppPairIconGraphic.composeDrawable(appPairInfo, params);
        }
        if (drawable != null) {
            drawable.setCallback(folderIcon);
            mIconCache.put(itemInfo, drawable);
        }
        return drawable;
    }

    private void loadHighResIcon(FolderIcon folderIcon, WorkspaceItemInfo itemInfo) {
        if (mPendingIconLoads.containsKey(itemInfo)) {
            return;
        }
        mPendingIconLoads.put(itemInfo, true);
        LauncherAppState.getInstance(folderIcon.getContext()).getIconCache()
                .updateIconInBackground(
                        com.android.launcher3.util.Executors.MAIN_EXECUTOR,
                        updatedInfo -> folderIcon.post(() -> {
                    mPendingIconLoads.remove(updatedInfo);
                    mIconCache.remove(updatedInfo);
                    folderIcon.invalidate();
                }), itemInfo, DESKTOP_ICON_FLAG);
    }

    private void drawMoreIcon(
            Canvas canvas, FolderIcon folderIcon, List<ItemInfo> contents,
            int startIndex, int slotIndex) {
        AviumLargeFolderGrid.getGridIconTopLeft(folderIcon, slotIndex, mTempRect);
        drawMoreIconAtRect(canvas, folderIcon, contents, startIndex, mTempRect);
    }

    private void drawMoreIconInBounds(
            Canvas canvas, FolderIcon folderIcon, List<ItemInfo> contents,
            int startIndex, Rect cardBounds, int slotIndex) {
        AviumLargeFolderGrid.getGridIconTopLeftInBounds(folderIcon, cardBounds, slotIndex, mTempRect);
        drawMoreIconAtRect(canvas, folderIcon, contents, startIndex, mTempRect);
    }

    private void drawMoreIconAtRect(
            Canvas canvas, FolderIcon folderIcon, List<ItemInfo> contents,
            int startIndex, Rect rect) {
        int placeholderColor = withAlpha(
                folderIcon.getContext().getColor(R.color.materialColorSurfaceContainerHighest),
                0.70f);
        ActivityContext activity = ActivityContext.lookupContextNoThrow(folderIcon.getContext());

        int cursor = startIndex;
        ItemInfo[] quadrantItems = new ItemInfo[4];
        for (int q = 0; q < 4; q++) {
            while (cursor < contents.size()) {
                ItemInfo candidate = contents.get(cursor++);
                if (candidate != mHiddenDropItem) {
                    quadrantItems[q] = candidate;
                    break;
                }
            }
        }
        boolean hiddenBeyondMiniHasDot = false;
        if (activity != null) {
            while (cursor < contents.size()) {
                ItemInfo rest = contents.get(cursor++);
                if (rest != mHiddenDropItem && activity.getDotInfoForItem(rest) != null) {
                    hiddenBeyondMiniHasDot = true;
                    break;
                }
            }
        }

        for (int q = 0; q < 4; q++) {
            AviumLargeFolderGrid.getMiniOverflowSlotRect(rect, q, mMiniSlotRect);
            float miniSize = Math.max(1f, mMiniSlotRect.width());
            float placeholderRadius = miniSize * 0.30f;

            ItemInfo miniItem = quadrantItems[q];
            boolean forceOverflowDot = (q == 3) && hiddenBeyondMiniHasDot;

            if (miniItem != null) {
                if (miniItem == mHiddenLaunchItem) {
                    continue;
                }
                Drawable d = getDrawable(folderIcon, miniItem);
                if (d != null) {
                    d.setBounds(mMiniSlotRect);
                    d.draw(canvas);
                    drawItemDotIfNecessary(
                            canvas, folderIcon, miniItem, mMiniSlotRect, true, forceOverflowDot);
                    continue;
                }
            }

            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(placeholderColor);
            mMiniPlaceholderRectF.set(mMiniSlotRect);
            canvas.drawRoundRect(
                    mMiniPlaceholderRectF, placeholderRadius, placeholderRadius, mPaint);
            if (forceOverflowDot) {
                drawItemDotIfNecessary(canvas, folderIcon, null, mMiniSlotRect, true, true);
            }
        }
    }

    private static int withAlpha(int color, float alpha) {
        return Color.argb(Math.round(Color.alpha(color) * alpha),
                Color.red(color), Color.green(color), Color.blue(color));
    }
}
