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

import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import com.android.launcher3.Launcher;
import com.android.launcher3.Utilities;
import com.android.launcher3.dragndrop.DragLayer;
import com.android.launcher3.folder.FolderIcon;
import com.android.launcher3.icons.FastBitmapDrawable;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.views.BaseDragLayer;
import com.android.launcher3.views.FloatingIconViewCompanion;

/**
 * Lightweight DragLayer anchor representing a single visible app icon slot (or mini-overflow slot)
 * inside a closed Large {@link FolderIcon}, allowing native {@code FloatingIconView} app-open and
 * app-close transitions to expand directly out of and morph cleanly back into that exact inner icon.
 */
public final class AviumLargeFolderSlotIconView extends View implements FloatingIconViewCompanion {

    private final Launcher mLauncher;
    private final Rect mTempLocalRect = new Rect();
    private final RectF mTempDragLayerRectF = new RectF();
    private final Runnable mSafetyRestoreRunnable = this::detachAndRestore;

    @Nullable private FolderIcon mFolderIcon;
    @Nullable private ItemInfo mItemInfo;
    private boolean mSlotHidden;

    public AviumLargeFolderSlotIconView(Launcher launcher) {
        super(launcher);
        mLauncher = launcher;
        setVisibility(INVISIBLE);
        setWillNotDraw(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void attachAndBind(FolderIcon folderIcon, ItemInfo itemInfo, boolean isOpening) {
        removeCallbacks(mSafetyRestoreRunnable);
        if (mSlotHidden && mFolderIcon != null && mFolderIcon != folderIcon) {
            mFolderIcon.getAviumLargeFolderIconRenderer().setHiddenLaunchItem(null, mFolderIcon);
            mSlotHidden = false;
        }
        mFolderIcon = folderIcon;
        mItemInfo = itemInfo;
        setTag(itemInfo);

        DragLayer dragLayer = mLauncher.getDragLayer();
        getSlotLocationBounds(mLauncher, isOpening, mTempDragLayerRectF, mTempLocalRect);
        int w = Math.max(1, Math.round(mTempDragLayerRectF.width()));
        int h = Math.max(1, Math.round(mTempDragLayerRectF.height()));
        int x = Math.round(mTempDragLayerRectF.left);
        int y = Math.round(mTempDragLayerRectF.top);

        BaseDragLayer.LayoutParams lp = getLayoutParams() instanceof BaseDragLayer.LayoutParams existing
                ? existing
                : new BaseDragLayer.LayoutParams(w, h);
        lp.width = w;
        lp.height = h;
        lp.x = x;
        lp.y = y;
        lp.customPosition = true;
        lp.ignoreInsets = true;
        setLayoutParams(lp);
        if (getParent() != dragLayer) {
            if (getParent() instanceof ViewGroup vg) {
                vg.removeView(this);
            }
            dragLayer.addView(this);
        }
        layout(x, y, x + w, y + h);
        postDelayed(mSafetyRestoreRunnable, 2500L);
    }

    public void getSlotLocationBounds(
            Launcher launcher, boolean isOpening, RectF outRect, Rect outViewBounds) {
        FolderIcon folderIcon = mFolderIcon;
        ItemInfo itemInfo = mItemInfo;
        if (folderIcon == null
                || itemInfo == null
                || !folderIcon.isAttachedToWindow()
                || !AviumLargeFolderManager.isLargeFolder(folderIcon.mInfo)) {
            outViewBounds.set(0, 0, Math.max(1, getWidth()), Math.max(1, getHeight()));
            outRect.set(getLeft(), getTop(), getRight(), getBottom());
            return;
        }

        AviumLargeFolderIconRenderer renderer = folderIcon.getAviumLargeFolderIconRenderer();
        boolean found = AviumLargeFolderGrid.getItemVisualSlotBounds(
                folderIcon, itemInfo, renderer.getHiddenDropItem(), outViewBounds);
        if (!found) {
            AviumLargeFolderGrid.getIconBounds(folderIcon, outViewBounds);
        }
        Utilities.getBoundsForViewInDragLayer(
                launcher.getDragLayer(),
                folderIcon,
                outViewBounds,
                !isOpening /* ignoreTransform */,
                null /* recycle */,
                outRect);
    }

    @Nullable
    public FastBitmapDrawable getSlotFastBitmapDrawable() {
        if (mFolderIcon == null || mItemInfo == null) {
            return null;
        }
        Drawable d = mFolderIcon.getAviumLargeFolderIconRenderer()
                .getPreviewDrawable(mFolderIcon, mItemInfo);
        return d instanceof FastBitmapDrawable fbd ? fbd : null;
    }

    @Override
    public void setIconVisible(boolean visible) {
        removeCallbacks(mSafetyRestoreRunnable);
        if (!visible) {
            mSlotHidden = true;
            if (mFolderIcon != null && mItemInfo != null) {
                mFolderIcon.getAviumLargeFolderIconRenderer()
                        .setHiddenLaunchItem(mItemInfo, mFolderIcon);
            }
            postDelayed(mSafetyRestoreRunnable, 3000L);
        } else {
            boolean wasHidden = mSlotHidden;
            mSlotHidden = false;
            if (mFolderIcon != null) {
                mFolderIcon.getAviumLargeFolderIconRenderer()
                        .setHiddenLaunchItem(null, mFolderIcon);
            }
            if (wasHidden) {
                post(this::detachFromDragLayer);
            } else {
                postDelayed(mSafetyRestoreRunnable, 600L);
            }
        }
    }

    @Override
    public void setForceHideDot(boolean hide) {
        setForceHideDotImmediate(hide);
    }

    @Override
    public void setForceHideDotImmediate(boolean hide) {
        if (!hide && mFolderIcon != null && mItemInfo != null) {
            mFolderIcon.getAviumLargeFolderIconRenderer()
                    .animateItemDotAppear(mItemInfo, mFolderIcon);
        }
    }

    public void detachAndRestore() {
        removeCallbacks(mSafetyRestoreRunnable);
        mSlotHidden = false;
        if (mFolderIcon != null) {
            mFolderIcon.getAviumLargeFolderIconRenderer().setHiddenLaunchItem(null, mFolderIcon);
        }
        detachFromDragLayer();
    }

    private void detachFromDragLayer() {
        if (getParent() instanceof ViewGroup vg) {
            vg.removeView(this);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(mSafetyRestoreRunnable);
        if (mSlotHidden && mFolderIcon != null) {
            mSlotHidden = false;
            mFolderIcon.getAviumLargeFolderIconRenderer().setHiddenLaunchItem(null, mFolderIcon);
        }
    }
}
