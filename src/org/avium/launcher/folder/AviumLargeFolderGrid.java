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

import android.graphics.Paint;
import android.graphics.Rect;

import androidx.annotation.Nullable;

import com.android.launcher3.BubbleTextView;
import com.android.launcher3.DeviceProfile;
import com.android.launcher3.Utilities;
import com.android.launcher3.deviceprofile.WorkspaceProfile;
import com.android.launcher3.folder.FolderIcon;
import com.android.launcher3.model.data.FolderInfo;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.views.ActivityContext;

import java.util.List;

public final class AviumLargeFolderGrid {

    static final float BACKGROUND_WIDTH_FACTOR = 0.96f;
    static final float BACKGROUND_HEIGHT_FACTOR = 0.94f;

    public static final float BACKGROUND_RADIUS_FACTOR = 0.34f;
    public static final float CARD_MAX_CORNER_RADIUS_DP = 24f;

    private static final float MIN_SCALE_OUTER_PAD_RATIO = 0.050f;
    private static final float BASE_OUTER_PAD_RATIO = 0.046f;
    private static final float MAX_SCALE_OUTER_PAD_RATIO = 0.038f;

    private static final float MIN_SCALE_INNER_GAP_RATIO = 0.038f;
    private static final float BASE_INNER_GAP_RATIO = 0.036f;
    private static final float MAX_SCALE_INNER_GAP_RATIO = 0.028f;

    private static float resolveUserIconScale(@Nullable ActivityContext activity) {
        if (activity == null) {
            return 1f;
        }
        DeviceProfile dp = activity.getDeviceProfile();
        if (dp == null || dp.inv == null) {
            return 1f;
        }
        return Utilities.boundToRange(dp.inv.getUserIconScale(), 0.80f, 1.20f);
    }

    private static float resolveUserIconScale(@Nullable FolderIcon folderIcon) {
        if (folderIcon == null) {
            return 1f;
        }
        return resolveUserIconScale(ActivityContext.lookupContextNoThrow(folderIcon.getContext()));
    }

    private static float outerPadRatio(float userIconScale) {
        if (userIconScale < 1f) {
            float t = Utilities.boundToRange((1f - userIconScale) / 0.20f, 0f, 1f);
            return BASE_OUTER_PAD_RATIO + (MIN_SCALE_OUTER_PAD_RATIO - BASE_OUTER_PAD_RATIO) * t;
        }
        float t = Utilities.boundToRange((userIconScale - 1f) / 0.20f, 0f, 1f);
        return BASE_OUTER_PAD_RATIO + (MAX_SCALE_OUTER_PAD_RATIO - BASE_OUTER_PAD_RATIO) * t;
    }

    private static float innerGapRatio(float userIconScale) {
        if (userIconScale < 1f) {
            float t = Utilities.boundToRange((1f - userIconScale) / 0.20f, 0f, 1f);
            return BASE_INNER_GAP_RATIO + (MIN_SCALE_INNER_GAP_RATIO - BASE_INNER_GAP_RATIO) * t;
        }
        float t = Utilities.boundToRange((userIconScale - 1f) / 0.20f, 0f, 1f);
        return BASE_INNER_GAP_RATIO + (MAX_SCALE_INNER_GAP_RATIO - BASE_INNER_GAP_RATIO) * t;
    }

    private static float unitIconRatio(float userIconScale) {
        return (1f - 2f * outerPadRatio(userIconScale) - 2f * innerGapRatio(userIconScale)) / 3f;
    }

    private static float axisSpanFactor(int slotCount, float userIconScale) {
        int n = Math.max(1, slotCount);
        return 2f * outerPadRatio(userIconScale)
                + n * unitIconRatio(userIconScale)
                + Math.max(0, n - 1) * innerGapRatio(userIconScale);
    }

    public static float resolveCardCornerRadiusPx(float density, float cardW, float cardH) {
        float minSide = Math.max(1f, Math.min(cardW, cardH));
        return Math.min(CARD_MAX_CORNER_RADIUS_DP * density, minSide * BACKGROUND_RADIUS_FACTOR);
    }

    public static void getMiniOverflowSlotRect(Rect parentSlotRect, int miniIndex, Rect outRect) {
        int q = Math.max(0, Math.min(3, miniIndex));
        float cell = Math.max(1f, parentSlotRect.width());
        float miniPad = cell * 0.04f;
        float miniGap = cell * 0.09f;
        float miniSize = Math.max(1f, (cell - miniPad * 2f - miniGap) / 2f);
        int row = q / 2;
        int col = q % 2;
        float left = parentSlotRect.left + miniPad + col * (miniSize + miniGap);
        float top = parentSlotRect.top + miniPad + row * (miniSize + miniGap);
        outRect.set(
                Math.round(left),
                Math.round(top),
                Math.round(left + miniSize),
                Math.round(top + miniSize));
    }

    public static boolean isItemVisibleOnWorkspace(FolderInfo info, int rank) {
        if (!AviumLargeFolderManager.isLargeFolder(info) || rank < 0) {
            return false;
        }
        int total = info.getContents().size();
        int capacity = getWorkspaceGridCapacity(info);
        int visibleLimit = total > capacity ? (capacity - 1 + 4) : Math.min(total, capacity);
        return rank < visibleLimit;
    }

    public static int computeSingleCellTopPadding(
            DeviceProfile dp, int singleCellHeightPx, @Nullable BubbleTextView labelView) {
        WorkspaceProfile wp = dp.getWorkspaceProfile();
        boolean showLabel = labelView != null
                ? labelView.shouldShowLabel()
                : !wp.isItemsLabelHidden();
        boolean shouldCenterIcon = wp.getIconCenterVertically() || !showLabel;
        if (shouldCenterIcon) {
            int iconSize = wp.getIconSizePx();
            int textHeight = 0;
            int drawablePad = 0;
            if (showLabel && labelView != null) {
                Paint.FontMetrics fm = labelView.getPaint().getFontMetrics();
                textHeight = (int) Math.ceil(fm.bottom - fm.top);
                drawablePad = labelView.getCompoundDrawablePadding();
            }
            int contentHeight = iconSize + drawablePad + textHeight;
            return Math.max(0, (singleCellHeightPx - contentHeight) / 2);
        }
        if (wp.getCellYPaddingPx() >= 0) {
            return wp.getCellYPaddingPx();
        }
        return Math.max(0, (singleCellHeightPx - dp.getCellContentHeight(0 /* WORKSPACE */)) / 2);
    }

    public static void getIconBounds(FolderIcon folderIcon, Rect outBounds) {
        ActivityContext activity = ActivityContext.lookupContextNoThrow(folderIcon.getContext());
        if (activity != null) {
            getIconBoundsForCellSize(
                    activity,
                    folderIcon,
                    folderIcon.getWidth(),
                    folderIcon.getHeight(),
                    outBounds);
            return;
        }
        getIconBoundsForSize(
                folderIcon.getWidth(), folderIcon.getHeight(),
                folderIcon.getPaddingLeft(), folderIcon.getPaddingTop(),
                folderIcon.getPaddingRight(), folderIcon.getPaddingBottom(),
                outBounds);
    }

    public static void getIconBoundsForCellSize(
            ActivityContext activity,
            @Nullable FolderIcon folderIcon,
            int viewWidth,
            int viewHeight,
            Rect outBounds) {
        DeviceProfile dp = activity.getDeviceProfile();
        WorkspaceProfile wp = dp.getWorkspaceProfile();
        int singleCellW = wp.getCellWidthPx();
        int singleCellH = wp.getCellHeightPx();
        int previewSize = dp.getFolderProfile().getFolderIconSizePx();
        if (singleCellW <= 0 || singleCellH <= 0 || previewSize <= 0
                || viewWidth <= 0 || viewHeight <= 0) {
            int padLeft = folderIcon != null ? folderIcon.getPaddingLeft() : 0;
            int padTop = folderIcon != null ? folderIcon.getPaddingTop() : 0;
            int padRight = folderIcon != null ? folderIcon.getPaddingRight() : 0;
            int padBottom = folderIcon != null ? folderIcon.getPaddingBottom() : 0;
            getIconBoundsForSize(
                    viewWidth, viewHeight, padLeft, padTop, padRight, padBottom, outBounds);
            return;
        }

        float density = activity.asContext().getResources().getDisplayMetrics().density;
        float userIconScale = resolveUserIconScale(activity);
        BubbleTextView labelView = folderIcon != null ? folderIcon.getFolderName() : null;
        int singleCellTopPad = computeSingleCellTopPadding(dp, singleCellH, labelView);
        int baseIconTop = singleCellTopPad + dp.getFolderProfile().getFolderIconOffsetYPx();
        int bottomReserve = Math.max(0, singleCellH - (baseIconTop + previewSize));

        int borderX = Math.max(0, wp.getCellLayoutBorderSpacePx().x);
        int borderY = Math.max(0, wp.getCellLayoutBorderSpacePx().y);
        int stepCellW = Math.max(1, singleCellW + borderX);
        int stepCellH = Math.max(1, singleCellH + borderY);
        int effectiveSpanX = Math.max(1, Math.round((float) (viewWidth + borderX) / stepCellW));
        int effectiveSpanY = Math.max(1, Math.round((float) (viewHeight + borderY) / stepCellH));

        int minEdge = Math.round(2f * density);
        // Align multi-column folder left & right edges 100% flush with neighboring 1x1 app icons
        // across the entire 80%..120% icon size range: as 1x1 icons grow (smaller iconInsetX),
        // Large Folders expand outward in exact lockstep while staying locked to grid columns.
        int iconInsetX = Math.max(minEdge, (singleCellW - previewSize) / 2);
        int twoColViewW = singleCellW * 2 + borderX;
        float refSpan = Math.max((float) previewSize, (float) (twoColViewW - iconInsetX * 2));
        // Guarantee that any Large Folder axis (2x1 height, 1x2 width, etc.) is at least
        // as thick as a 1x1 desktop icon's visible size (previewSize), even at 120% scale.
        int singleAxisThickness = Math.max(
                previewSize,
                Math.round(refSpan * axisSpanFactor(1, userIconScale)));

        int maxAvailW = Math.max(1, viewWidth - minEdge * 2);
        int left;
        int right;
        int cardW;
        if (effectiveSpanX == 1) {
            cardW = Math.min(maxAvailW, singleAxisThickness);
            left = Math.max(minEdge, (viewWidth - cardW) / 2);
            right = left + cardW;
        } else {
            left = Math.min(iconInsetX, Math.max(minEdge, (viewWidth - singleAxisThickness) / 2));
            right = Math.max(left + 1, viewWidth - left);
            cardW = right - left;
        }

        int top;
        int bottom;
        if (effectiveSpanY == 1) {
            int iconCenterY = baseIconTop + previewSize / 2;
            int rowH = Math.min(Math.max(1, viewHeight - minEdge * 2), singleAxisThickness);
            top = Math.max(minEdge, Math.min(viewHeight - rowH - minEdge, iconCenterY - rowH / 2));
            bottom = top + rowH;
        } else {
            // Align multi-row folder bottom flush with the last occupied row's 1x1 icon bottom
            // (viewHeight - bottomReserve == baseIconTop + previewSize + (effectiveSpanY - 1) * stepCellH).
            // With 1:1 square row pitch (stepCellH == stepCellW), 2x2 / 3x3 / 4x4 are exact 1:1 squares
            // while maximum expansion fills all occupied rows with zero dead space below.
            top = Math.max(minEdge, baseIconTop);
            int rowAlignedBottom = Math.max(
                    top + singleAxisThickness,
                    viewHeight - bottomReserve);
            int maxBottom = Math.max(top + singleAxisThickness, viewHeight - minEdge);
            bottom = Math.min(maxBottom, rowAlignedBottom);
        }

        outBounds.set(left, top, right, bottom);
    }

    public static void getIconBoundsForSize(
            int viewWidth, int viewHeight,
            int padLeft, int padTop, int padRight, int padBottom,
            Rect outBounds) {
        int availableWidth = Math.max(0, viewWidth - padLeft - padRight);
        int availableHeight = Math.max(0, viewHeight - padTop - padBottom);
        int width = Math.round(availableWidth * BACKGROUND_WIDTH_FACTOR);
        int height = Math.round(availableHeight * BACKGROUND_HEIGHT_FACTOR);
        int left = padLeft + (availableWidth - width) / 2;
        int top = padTop + (availableHeight - height) / 2;
        outBounds.set(left, top, left + width, top + height);
    }

    public static float getGridIconSize(FolderIcon folderIcon) {
        Rect bounds = new Rect();
        getIconBounds(folderIcon, bounds);
        int cols = getWorkspaceGridColumnCount(folderIcon.mInfo);
        int rows = getWorkspaceGridRowCount(folderIcon.mInfo);
        return resolveGridMetrics(bounds, cols, rows, resolveUserIconScale(folderIcon))[0];
    }

    public static void getGridIconTopLeft(FolderIcon folderIcon, int index, Rect outBounds) {
        Rect bounds = new Rect();
        getIconBounds(folderIcon, bounds);
        getGridIconTopLeftInBounds(folderIcon, bounds, index, outBounds);
    }

    public static void getGridIconTopLeftInBounds(
            FolderIcon folderIcon, Rect cardBounds, int index, Rect outBounds) {
        int columnCount = Math.max(1, getWorkspaceGridColumnCount(folderIcon.mInfo));
        int rowCount = Math.max(1, getWorkspaceGridRowCount(folderIcon.mInfo));
        float[] m = resolveGridMetrics(
                cardBounds, columnCount, rowCount, resolveUserIconScale(folderIcon));
        float iconSize = m[0];
        float padX = m[1];
        float padY = m[2];
        float stepX = m[3];
        float stepY = m[4];

        int row = index / columnCount;
        int col = Utilities.isRtl(folderIcon.getResources())
                ? columnCount - 1 - index % columnCount : index % columnCount;
        int left = Math.round(cardBounds.left + padX + col * stepX);
        int top = Math.round(cardBounds.top + padY + row * stepY);
        outBounds.set(left, top, Math.round(left + iconSize), Math.round(top + iconSize));
    }

    private static float[] resolveGridMetrics(
            Rect cardBounds, int cols, int rows, float userIconScale) {
        float w = Math.max(1f, cardBounds.width());
        float h = Math.max(1f, cardBounds.height());
        int c = Math.max(1, cols);
        int r = Math.max(1, rows);

        float padRatio = outerPadRatio(userIconScale);
        float gapRatio = innerGapRatio(userIconScale);
        float iconRatio = unitIconRatio(userIconScale);

        float effectiveRefSpan = Math.max(
                1f,
                Math.min(
                        w / axisSpanFactor(c, userIconScale),
                        h / axisSpanFactor(r, userIconScale)));
        float iconSize = Math.max(1f, effectiveRefSpan * iconRatio);
        float basePad = effectiveRefSpan * padRatio;
        float baseGap = effectiveRefSpan * gapRatio;
        float maxAllowedGapX = baseGap * 1.35f;
        float maxAllowedGapY = baseGap * 2.35f;

        float padX;
        float stepX;
        if (c <= 1) {
            padX = (w - iconSize) * 0.5f;
            stepX = 0f;
        } else {
            float rawGapX = (w - 2f * basePad - c * iconSize) / (c - 1);
            float gapX = Math.max(0f, Math.min(maxAllowedGapX, rawGapX));
            float totalGridW = c * iconSize + (c - 1) * gapX;
            padX = Math.max(0f, (w - totalGridW) * 0.5f);
            stepX = iconSize + gapX;
        }

        float padY;
        float stepY;
        if (r <= 1) {
            padY = (h - iconSize) * 0.5f;
            stepY = 0f;
        } else {
            float rawGapY = (h - 2f * basePad - r * iconSize) / (r - 1);
            float gapY = Math.max(0f, Math.min(maxAllowedGapY, rawGapY));
            float totalGridH = r * iconSize + (r - 1) * gapY;
            float centeredPadY = Math.max(0f, (h - totalGridH) * 0.5f);
            padY = Math.min(basePad * 2.15f, centeredPadY);
            stepY = iconSize + gapY;
        }

        return new float[] {iconSize, padX, padY, stepX, stepY};
    }

    static ItemInfo getDirectLaunchItem(FolderIcon folderIcon, float x, float y) {
        List<ItemInfo> contents = folderIcon.mInfo.getContents();
        int directCount = getDirectLaunchItemCount(folderIcon.mInfo, contents.size());
        int index = getGridIndexAt(folderIcon, x, y);
        if (index >= 0 && index < directCount) {
            Rect iconBounds = new Rect();
            getGridIconTopLeft(folderIcon, index, iconBounds);
            if (!iconBounds.contains((int) x, (int) y)) {
                return null;
            }
            return contents.get(index);
        }
        return null;
    }

    public static int getDirectLaunchItemCount(FolderInfo folderInfo, int itemCount) {
        int capacity = getWorkspaceGridCapacity(folderInfo);
        return itemCount > capacity ? capacity - 1 : Math.min(itemCount, capacity);
    }

    public static int getWorkspaceGridCapacity(FolderInfo folderInfo) {
        return Math.max(2, getWorkspaceGridColumnCount(folderInfo)
                * getWorkspaceGridRowCount(folderInfo));
    }

    private static int getGridIndexAt(FolderIcon folderIcon, float x, float y) {
        Rect bounds = new Rect();
        getIconBounds(folderIcon, bounds);
        if (!bounds.contains((int) x, (int) y)) {
            return -1;
        }
        int cols = Math.max(1, getWorkspaceGridColumnCount(folderIcon.mInfo));
        int rows = Math.max(1, getWorkspaceGridRowCount(folderIcon.mInfo));
        float[] m = resolveGridMetrics(
                bounds, cols, rows, resolveUserIconScale(folderIcon));
        float iconSize = m[0];
        float padX = m[1];
        float padY = m[2];
        float stepX = m[3];
        float stepY = m[4];

        int col = 0;
        if (cols > 1 && stepX > 0f) {
            col = Math.min(cols - 1, Math.max(0, Math.round((x - bounds.left - padX - iconSize * 0.5f) / stepX)));
        }
        int row = 0;
        if (rows > 1 && stepY > 0f) {
            row = Math.min(rows - 1, Math.max(0, Math.round((y - bounds.top - padY - iconSize * 0.5f) / stepY)));
        }
        if (Utilities.isRtl(folderIcon.getResources())) {
            col = cols - 1 - col;
        }
        return row * cols + col;
    }

    public static int getColumnCountForSpan(int spanX) {
        int sx = Math.max(1, spanX);
        return sx <= 1 ? 1 : (2 * sx - 1);
    }

    public static int getRowCountForSpan(int spanY) {
        int sy = Math.max(1, spanY);
        return sy <= 1 ? 1 : (2 * sy - 1);
    }

    public static boolean getItemVisualSlotBounds(
            FolderIcon folderIcon,
            ItemInfo targetItem,
            @Nullable ItemInfo hiddenDropItem,
            Rect outBounds) {
        if (folderIcon == null || folderIcon.mInfo == null || targetItem == null) {
            return false;
        }
        List<ItemInfo> contents = folderIcon.mInfo.getContents();
        int capacity = getWorkspaceGridCapacity(folderIcon.mInfo);
        int rawSize = contents.size();
        int effectiveCount = rawSize;
        if (hiddenDropItem != null && rawSize == capacity + 1) {
            int hiddenIdx = contents.indexOf(hiddenDropItem);
            if (hiddenIdx >= capacity - 1) {
                effectiveCount = capacity;
            }
        }
        int directCount = getDirectLaunchItemCount(folderIcon.mInfo, effectiveCount);

        for (int i = 0; i < directCount && i < rawSize; i++) {
            if (contents.get(i) == targetItem) {
                getGridIconTopLeft(folderIcon, i, outBounds);
                return outBounds.width() > 0 && outBounds.height() > 0;
            }
        }

        if (effectiveCount > capacity) {
            int cursor = directCount;
            for (int q = 0; q < 4; q++) {
                ItemInfo candidate = null;
                while (cursor < rawSize) {
                    ItemInfo next = contents.get(cursor++);
                    if (next != hiddenDropItem) {
                        candidate = next;
                        break;
                    }
                }
                if (candidate == targetItem) {
                    Rect parentSlot = new Rect();
                    getGridIconTopLeft(folderIcon, capacity - 1, parentSlot);
                    getMiniOverflowSlotRect(parentSlot, q, outBounds);
                    return outBounds.width() > 0 && outBounds.height() > 0;
                }
            }
        }
        return false;
    }

    public static int getWorkspaceGridColumnCount(FolderInfo folderInfo) {
        int spanX = folderInfo == null ? AviumLargeFolderManager.LARGE_FOLDER_SPAN
                : Math.max(1, folderInfo.spanX);
        return getColumnCountForSpan(spanX);
    }

    public static int getWorkspaceGridRowCount(FolderInfo folderInfo) {
        int spanY = folderInfo == null ? AviumLargeFolderManager.LARGE_FOLDER_SPAN
                : Math.max(1, folderInfo.spanY);
        return getRowCountForSpan(spanY);
    }

    private AviumLargeFolderGrid() {
    }
}
