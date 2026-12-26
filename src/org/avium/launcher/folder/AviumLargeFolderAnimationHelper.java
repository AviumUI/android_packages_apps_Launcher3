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

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ArgbEvaluator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.FloatProperty;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.BubbleTextView;
import com.android.launcher3.CellLayout;
import com.android.launcher3.Launcher;
import com.android.launcher3.LauncherState;
import com.android.launcher3.R;
import com.android.launcher3.ShortcutAndWidgetContainer;
import com.android.launcher3.Workspace;
import com.android.launcher3.anim.SpringAnimationBuilder;
import com.android.launcher3.apppairs.AppPairIcon;
import com.android.launcher3.celllayout.CellLayoutLayoutParams;
import com.android.launcher3.folder.Folder;
import com.android.launcher3.folder.FolderIcon;
import com.android.launcher3.folder.FolderPagedView;
import com.android.launcher3.graphics.PathWrapper;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.util.Themes;
import com.android.launcher3.views.ActivityContext;
import com.android.launcher3.views.BaseDragLayer;

import java.util.ArrayList;
import java.util.List;

/**
 * Seamless 1:1 rounded-card + per-icon spring morph between any closed Large Folder
 * (1x2, 2x1, 2x2, 2x3, 3x2, 3x3, 4x2, etc.) and the expanded Folder container:
 * - Never scales the Folder ViewGroup non-uniformly (zero oval icon/text/corner distortion).
 * - Morphs the Folder background card bounds & corner radius directly at scale 1.0 while clipping
 *   FolderPagedView cleanly to the live rounded card.
 * - Flies every direct-launch icon AND every miniature icon in the 2x2 overflow preview cluster
 *   continuously at alpha = 1.0 between its exact closed slot/sub-quadrant and its open
 *   FolderPagedView cell (plus smooth off-page ghost flights for multi-page large folders),
 *   so zero preview or mini-icons ever vanish on frame 0.
 */
public final class AviumLargeFolderAnimationHelper {

    private static final float OPEN_STIFFNESS = 380f;
    private static final float OPEN_DAMPING = 0.84f;
    private static final float OPEN_MIN_VISIBLE_CHANGE = 0.002f;

    private static final float CLOSE_STIFFNESS = 430f;
    private static final float CLOSE_DAMPING = 0.95f;
    private static final float CLOSE_MIN_VISIBLE_CHANGE = 0.0035f;

    @Nullable
    public static List<View> getPreviewIconsOnPage(Folder folder, int page) {
        if (!AviumLargeFolderManager.isLargeFolder(folder.mInfo) || page != 0) {
            return null;
        }
        List<View> items = folder.getItemsOnPage(0);
        int total = folder.getItemCount();
        int capacity = AviumLargeFolderGrid.getWorkspaceGridCapacity(folder.mInfo);
        int directCount = AviumLargeFolderGrid.getDirectLaunchItemCount(folder.mInfo, total);
        int visiblePreviewCount = total > capacity ? (directCount + 4) : directCount;
        int max = Math.min(items.size(), visiblePreviewCount);
        return items.subList(0, max);
    }

    private static void resolveClosedPreviewRectForRank(
            FolderIcon folderIcon,
            int rank,
            int totalItems,
            int capacity,
            int directCount,
            Rect outLocalRect) {
        boolean hasOverflowCluster = totalItems > capacity;
        if (rank < directCount) {
            AviumLargeFolderGrid.getGridIconTopLeft(folderIcon, rank, outLocalRect);
        } else if (hasOverflowCluster && rank < directCount + 4) {
            Rect overflowParent = new Rect();
            AviumLargeFolderGrid.getGridIconTopLeft(folderIcon, capacity - 1, overflowParent);
            AviumLargeFolderGrid.getMiniOverflowSlotRect(
                    overflowParent, rank - directCount, outLocalRect);
        } else if (hasOverflowCluster) {
            Rect overflowParent = new Rect();
            AviumLargeFolderGrid.getGridIconTopLeft(folderIcon, capacity - 1, overflowParent);
            AviumLargeFolderGrid.getMiniOverflowSlotRect(overflowParent, 3, outLocalRect);
        } else {
            AviumLargeFolderGrid.getGridIconTopLeft(
                    folderIcon, Math.max(0, Math.min(rank, capacity - 1)), outLocalRect);
        }
    }

    public static void populateMorphAnimators(
            Folder folder, AnimatorSet animatorSet, boolean isOpening) {
        FolderIcon folderIcon = folder.getFolderIcon();
        ActivityContext activity = folder.getFolderActivityContext();
        BaseDragLayer.LayoutParams lp = (BaseDragLayer.LayoutParams) folder.getLayoutParams();
        FolderPagedView content = folder.getContent();
        View footer = folder.getFooterView();
        View folderName = folder.getFolderName();
        GradientDrawable folderBackground = (GradientDrawable) folder.getBackground();

        int folderW = Math.max(1, lp.width);
        int folderH = Math.max(1, lp.height);
        folder.measure(
                View.MeasureSpec.makeMeasureSpec(folderW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(folderH, View.MeasureSpec.EXACTLY));

        Rect iconDragLayerRect = new Rect();
        float scaleToDragLayer = resolveTargetFolderIconRectInDragLayer(
                activity, folderIcon, isOpening, iconDragLayerRect);
        if (scaleToDragLayer <= 0f) {
            scaleToDragLayer = 1f;
        }
        Rect localCardBounds = new Rect();
        AviumLargeFolderManager.getIconBounds(folderIcon, localCardBounds);

        float closedCardLeftDL = iconDragLayerRect.left + localCardBounds.left * scaleToDragLayer;
        float closedCardTopDL = iconDragLayerRect.top + localCardBounds.top * scaleToDragLayer;
        float closedCardW = Math.max(1f, localCardBounds.width() * scaleToDragLayer);
        float closedCardH = Math.max(1f, localCardBounds.height() * scaleToDragLayer);

        float density = folder.getResources().getDisplayMetrics().density;
        float openRadius = Math.max(32f * density, folderBackground.getCornerRadius());
        float closedRadius = Math.min(
                openRadius,
                AviumLargeFolderGrid.resolveCardCornerRadiusPx(
                        density * scaleToDragLayer, closedCardW, closedCardH));

        int contentTopOffset = folder.getContentAreaTop();
        float openCardW = folderW;
        float openCardH = Math.max(1f, folderH - contentTopOffset);
        float startBgTop = Math.max(
                0f, Math.min((float) contentTopOffset, folderH - closedCardH));

        float startFolderTx = closedCardLeftDL - lp.x;
        float startFolderTy = closedCardTopDL - (lp.y + startBgTop);

        int initialColor = Themes.getAttrColor(folder.getContext(), R.attr.folderPreviewColor);
        int finalColor = folder.getBackgroundColor();
        folderBackground.mutate();

        int page = isOpening ? content.getCurrentPage() : content.getDestinationPage();
        CellLayout pageLayout = content.getPageAt(page);
        List<View> pageItems = folder.getItemsOnPage(page);
        int itemsPerPage = Math.max(1, content.itemsPerPage());
        int pageStartRank = page * itemsPerPage;
        int pageEndRankExclusive = pageStartRank + pageItems.size();

        int totalItems = folder.getItemCount();
        int capacity = AviumLargeFolderGrid.getWorkspaceGridCapacity(folder.mInfo);
        int directCount = AviumLargeFolderGrid.getDirectLaunchItemCount(folder.mInfo, totalItems);
        int closedPreviewVisibleLimit =
                totalItems > capacity ? Math.min(totalItems, directCount + 4) : directCount;

        ArrayList<IconFlight> flights = new ArrayList<>(pageItems.size());
        float fallbackOpenIconSize =
                activity.getDeviceProfile().getFolderProfile().getChildIconSizePx();
        if (pageLayout != null) {
            ShortcutAndWidgetContainer sw = pageLayout.getShortcutsAndWidgets();
            int pageVisLeft = (pageLayout.getWidth() > 0)
                    ? (pageLayout.getLeft() - content.getScrollX())
                    : content.getPaddingLeft();
            int pageVisTop = (pageLayout.getHeight() > 0)
                    ? pageLayout.getTop()
                    : content.getPaddingTop();
            int swLeft = (sw.getWidth() > 0)
                    ? sw.getLeft()
                    : (pageLayout.getPaddingLeft()
                            + (int) Math.ceil(pageLayout.getUnusedHorizontalSpace() / 2f));
            int swTop = (sw.getHeight() > 0) ? sw.getTop() : pageLayout.getPaddingTop();

            Rect slotRect = new Rect();
            for (int i = 0; i < pageItems.size(); i++) {
                View iconView = pageItems.get(i);
                if (!(iconView.getLayoutParams() instanceof CellLayoutLayoutParams vLp)) {
                    continue;
                }
                vLp.isLockedToGrid = true;
                sw.setupLp(iconView);

                BubbleTextView btv = getBubbleTextView(iconView);
                float baseIconSize = Math.max(1f, btv.getIconSize());
                fallbackOpenIconSize = baseIconSize;
                float pivotX = vLp.width * 0.5f;
                float pivotY = iconView.getPaddingTop() + baseIconSize * 0.5f;

                float openCenterDLXAtStart = lp.x + startFolderTx
                        + folder.getPaddingLeft() + pageVisLeft + swLeft + vLp.x + pivotX;
                float openCenterDLYAtStart = lp.y + startFolderTy
                        + contentTopOffset + pageVisTop + swTop + vLp.y + pivotY;

                int globalRank = pageStartRank + i;
                boolean visibleInClosedPreview = globalRank < closedPreviewVisibleLimit;
                resolveClosedPreviewRectForRank(
                        folderIcon, globalRank, totalItems, capacity, directCount, slotRect);

                float closedCenterDLX =
                        iconDragLayerRect.left + slotRect.exactCenterX() * scaleToDragLayer;
                float closedCenterDLY =
                        iconDragLayerRect.top + slotRect.exactCenterY() * scaleToDragLayer;
                float closedSizePx = Math.max(1f, slotRect.width() * scaleToDragLayer);

                float startScale = closedSizePx / baseIconSize;
                float startTx = closedCenterDLX - openCenterDLXAtStart;
                float startTy = closedCenterDLY - openCenterDLYAtStart;

                flights.add(new IconFlight(
                        iconView, btv, pivotX, pivotY,
                        startTx, startTy, startScale, visibleInClosedPreview));
            }
        }

        // For large folders (e.g. 3x3 with >12 apps, or closing from page 1+) where some icons
        // visible in the closed preview live on a non-active page of the expanded Folder, build
        // smooth clipped ghost flights so zero closed-preview icons ever vanish on frame 0.
        ArrayList<GhostDrawableFlight> ghostFlights = new ArrayList<>();
        List<ItemInfo> allInfos = folder.mInfo.getContents();
        AviumLargeFolderIconRenderer renderer = folderIcon.getAviumLargeFolderIconRenderer();
        if (renderer != null && closedPreviewVisibleLimit > 0) {
            Rect slotRect = new Rect();
            int openCols = Math.max(1, activity.getDeviceProfile().getFolderProfile().getNumColumns());
            int openRows = Math.max(1, activity.getDeviceProfile().getFolderProfile().getNumRows());
            float cellStepY = openCardH / (float) (openRows + 0.5f);
            for (int rank = 0; rank < closedPreviewVisibleLimit && rank < allInfos.size(); rank++) {
                if (rank >= pageStartRank && rank < pageEndRankExclusive) {
                    continue;
                }
                Drawable baseDrawable = renderer.getPreviewDrawable(folderIcon, allInfos.get(rank));
                if (baseDrawable == null) {
                    continue;
                }
                Drawable ghost = baseDrawable.getConstantState() != null
                        ? baseDrawable.getConstantState().newDrawable(folder.getResources()).mutate()
                        : baseDrawable;
                resolveClosedPreviewRectForRank(
                        folderIcon, rank, totalItems, capacity, directCount, slotRect);
                float closedCenterDLX =
                        iconDragLayerRect.left + slotRect.exactCenterX() * scaleToDragLayer;
                float closedCenterDLY =
                        iconDragLayerRect.top + slotRect.exactCenterY() * scaleToDragLayer;
                float closedSizePx = Math.max(1f, slotRect.width() * scaleToDragLayer);

                //Closed center in Folder local coordinates at progress = 0 (folder translated by startFolderTx/Ty)
                float startLocalCX = closedCenterDLX - (lp.x + startFolderTx);
                float startLocalCY = closedCenterDLY - (lp.y + startFolderTy);

                // Open destination in Folder local coordinates at progress = 1 (gliding off toward
                // the target page direction, clipped cleanly inside the morphing folder card)
                boolean toRightPage = rank >= pageEndRankExclusive;
                int rankInPage = rank % itemsPerPage;
                int targetRow = Math.min(openRows - 1, rankInPage / openCols);
                float endLocalCX = toRightPage
                        ? (openCardW + fallbackOpenIconSize * 0.65f)
                        : (-fallbackOpenIconSize * 0.65f);
                float endLocalCY = contentTopOffset + (targetRow + 0.85f) * cellStepY;

                ghostFlights.add(new GhostDrawableFlight(
                        ghost,
                        startLocalCX,
                        startLocalCY,
                        closedSizePx,
                        endLocalCX,
                        endLocalCY,
                        fallbackOpenIconSize));
            }
        }

        MorphState state = new MorphState(
                folder, content, footer, folderName, folderBackground, pageLayout,
                isOpening, folderW, folderH, contentTopOffset,
                startFolderTx, startFolderTy,
                startBgTop, closedCardW, closedCardH, openCardW, openCardH,
                closedRadius, openRadius, initialColor, finalColor,
                16f * density, flights, ghostFlights);

        // Apply initial frame synchronously before Folder.animateOpen advances play time by 1 frame
        state.prepareInitialFrame();

        Animator morphSpring = new SpringAnimationBuilder(folder.getContext())
                .setStiffness(isOpening ? OPEN_STIFFNESS : CLOSE_STIFFNESS)
                .setDampingRatio(isOpening ? OPEN_DAMPING : CLOSE_DAMPING)
                .setStartValue(isOpening ? 0f : 1f)
                .setEndValue(isOpening ? 1f : 0f)
                .setMinimumVisibleChange(
                        isOpening ? OPEN_MIN_VISIBLE_CHANGE : CLOSE_MIN_VISIBLE_CHANGE)
                .build(state, MORPH_PROGRESS);
        animatorSet.play(morphSpring);
        animatorSet.addListener(state);
    }

    /**
     * Resolves [folderIcon]'s exact DragLayer bounds and cumulative scale at the true destination
     * state (including both scale and translationY when Workspace is transitioning to
     * SPRING_LOADED during drag-exit from an open folder).
     */
    public static float resolveTargetFolderIconRectInDragLayer(
            ActivityContext activity,
            FolderIcon folderIcon,
            boolean isOpening,
            Rect outRect) {
        if (!isOpening && activity instanceof Launcher launcher && launcher.getWorkspace() != null) {
            Workspace<?> ws = launcher.getWorkspace();
            LauncherState targetState = launcher.getStateManager().getTargetState();
            LauncherState destState =
                    targetState != null ? targetState : launcher.getStateManager().getState();
            if (destState != null) {
                LauncherState.ScaleAndTranslation sat =
                        destState.getWorkspaceScaleAndTranslation(launcher);
                float savedSx = ws.getScaleX();
                float savedSy = ws.getScaleY();
                float savedTx = ws.getTranslationX();
                float savedTy = ws.getTranslationY();
                try {
                    ws.setScaleX(sat.scale);
                    ws.setScaleY(sat.scale);
                    ws.setTranslationX(sat.translationX);
                    ws.setTranslationY(sat.translationY);
                    return activity.getDragLayer()
                            .getDescendantRectRelativeToSelf(folderIcon, outRect);
                } finally {
                    ws.setScaleX(savedSx);
                    ws.setScaleY(savedSy);
                    ws.setTranslationX(savedTx);
                    ws.setTranslationY(savedTy);
                }
            }
        }
        return activity.getDragLayer().getDescendantRectRelativeToSelf(folderIcon, outRect);
    }

    private static BubbleTextView getBubbleTextView(View v) {
        return v instanceof AppPairIcon api ? api.getTitleTextView() : (BubbleTextView) v;
    }

    private static final FloatProperty<MorphState> MORPH_PROGRESS =
            new FloatProperty<MorphState>("largeFolderMorphProgress") {
                @Override
                public void setValue(MorphState state, float value) {
                    state.applyProgress(value);
                }

                @Override
                public Float get(MorphState state) {
                    return state.mProgress;
                }
            };

    private static final class IconFlight {
        final View iconView;
        final BubbleTextView labelView;
        final float pivotX;
        final float pivotY;
        final float startTx;
        final float startTy;
        final float startScale;
        final boolean visibleInClosedPreview;

        IconFlight(
                View iconView, BubbleTextView labelView,
                float pivotX, float pivotY,
                float startTx, float startTy,
                float startScale, boolean visibleInClosedPreview) {
            this.iconView = iconView;
            this.labelView = labelView;
            this.pivotX = pivotX;
            this.pivotY = pivotY;
            this.startTx = startTx;
            this.startTy = startTy;
            this.startScale = startScale;
            this.visibleInClosedPreview = visibleInClosedPreview;
        }
    }

    private static final class GhostDrawableFlight {
        final Drawable drawable;
        final float startCX;
        final float startCY;
        final float startSize;
        final float endCX;
        final float endCY;
        final float endSize;

        GhostDrawableFlight(
                Drawable drawable,
                float startCX, float startCY, float startSize,
                float endCX, float endCY, float endSize) {
            this.drawable = drawable;
            this.startCX = startCX;
            this.startCY = startCY;
            this.startSize = startSize;
            this.endCX = endCX;
            this.endCY = endCY;
            this.endSize = endSize;
        }
    }

    private static final class GhostOverlayDrawable extends Drawable {
        private final List<GhostDrawableFlight> mGhosts;
        private final Path mClipPath = new Path();
        private final RectF mCardRect = new RectF();
        private float mCardRadius;
        private float mProgress;

        GhostOverlayDrawable(List<GhostDrawableFlight> ghosts) {
            mGhosts = ghosts;
        }

        void update(float left, float top, float right, float bottom, float radius, float progress) {
            mCardRect.set(left, top, right, bottom);
            mCardRadius = radius;
            mProgress = progress;
            invalidateSelf();
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            if (mGhosts.isEmpty() || mCardRect.width() <= 1f || mCardRect.height() <= 1f) {
                return;
            }
            float clamped = clamp01(mProgress);
            int alpha = Math.round(255f * (1f - clamp01(clamped / 0.78f)));
            if (alpha <= 1) {
                return;
            }
            mClipPath.reset();
            mClipPath.addRoundRect(mCardRect, mCardRadius, mCardRadius, Path.Direction.CW);
            int save = canvas.save();
            canvas.clipPath(mClipPath);
            for (GhostDrawableFlight g : mGhosts) {
                float cx = lerp(g.startCX, g.endCX, mProgress);
                float cy = lerp(g.startCY, g.endCY, mProgress);
                float size = Math.max(2f, lerp(g.startSize, g.endSize, mProgress));
                float half = size * 0.5f;
                g.drawable.setAlpha(alpha);
                g.drawable.setBounds(
                        Math.round(cx - half),
                        Math.round(cy - half),
                        Math.round(cx + half),
                        Math.round(cy + half));
                g.drawable.draw(canvas);
            }
            canvas.restoreToCount(save);
        }

        @Override
        public void setAlpha(int alpha) {}

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {}

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private static final class MorphState extends AnimatorListenerAdapter {
        private final Folder mFolder;
        private final FolderPagedView mContent;
        private final View mFooter;
        private final View mFolderName;
        private final GradientDrawable mBackground;
        @Nullable private final CellLayout mPageLayout;
        private final boolean mIsOpening;
        private final int mFolderW;
        private final int mFolderH;
        private final int mContentTopOffset;
        private final float mStartFolderTx;
        private final float mStartFolderTy;
        private final float mStartBgTop;
        private final float mClosedCardW;
        private final float mClosedCardH;
        private final float mOpenCardW;
        private final float mOpenCardH;
        private final float mClosedRadius;
        private final float mOpenRadius;
        private final int mInitialColor;
        private final int mFinalColor;
        private final float mTitleSlidePx;
        private final List<IconFlight> mFlights;
        @Nullable private final GhostOverlayDrawable mGhostOverlay;
        private final ArgbEvaluator mArgbEvaluator = new ArgbEvaluator();
        private final PathWrapper mContentClip = new PathWrapper();
        private final RectF mClipRectF = new RectF();

        private boolean mSavedClips;
        private boolean mOverlayAttached;
        private boolean mFolderClipChildren;
        private boolean mFolderClipToPadding;
        private boolean mContentClipChildren;
        private boolean mContentClipToPadding;
        private boolean mPageClipChildren;
        private boolean mPageClipToPadding;
        float mProgress;

        MorphState(
                Folder folder, FolderPagedView content, View footer, View folderName,
                GradientDrawable background, @Nullable CellLayout pageLayout,
                boolean isOpening, int folderW, int folderH, int contentTopOffset,
                float startFolderTx, float startFolderTy,
                float startBgTop, float closedCardW, float closedCardH,
                float openCardW, float openCardH,
                float closedRadius, float openRadius,
                int initialColor, int finalColor, float titleSlidePx,
                List<IconFlight> flights,
                List<GhostDrawableFlight> ghostFlights) {
            mFolder = folder;
            mContent = content;
            mFooter = footer;
            mFolderName = folderName;
            mBackground = background;
            mPageLayout = pageLayout;
            mIsOpening = isOpening;
            mFolderW = folderW;
            mFolderH = folderH;
            mContentTopOffset = contentTopOffset;
            mStartFolderTx = startFolderTx;
            mStartFolderTy = startFolderTy;
            mStartBgTop = startBgTop;
            mClosedCardW = closedCardW;
            mClosedCardH = closedCardH;
            mOpenCardW = openCardW;
            mOpenCardH = openCardH;
            mClosedRadius = closedRadius;
            mOpenRadius = openRadius;
            mInitialColor = initialColor;
            mFinalColor = finalColor;
            mTitleSlidePx = titleSlidePx;
            mFlights = flights;
            mGhostOverlay = ghostFlights.isEmpty() ? null : new GhostOverlayDrawable(ghostFlights);
        }

        void prepareInitialFrame() {
            mFolder.setAlpha(1f);
            mFolder.setScaleX(1f);
            mFolder.setScaleY(1f);
            mContent.setAlpha(1f);
            mContent.setScaleX(1f);
            mContent.setScaleY(1f);
            mFooter.setScaleX(1f);
            mFooter.setScaleY(1f);
            if (mGhostOverlay != null && !mOverlayAttached) {
                mGhostOverlay.setBounds(0, 0, mFolderW, mFolderH);
                mFolder.getOverlay().add(mGhostOverlay);
                mOverlayAttached = true;
            }
            for (IconFlight f : mFlights) {
                f.iconView.setPivotX(f.pivotX);
                f.iconView.setPivotY(f.pivotY);
            }
            applyProgress(mIsOpening ? 0f : 1f);
        }

        void applyProgress(float p) {
            mProgress = p;
            float clamped = clamp01(p);

            mFolder.setTranslationX(lerp(mStartFolderTx, 0f, p));
            mFolder.setTranslationY(lerp(mStartFolderTy, 0f, p));

            float bgTop = lerp(mStartBgTop, mContentTopOffset, p);
            float bgW = Math.max(1f, lerp(mClosedCardW, mOpenCardW, p));
            float bgH = Math.max(1f, lerp(mClosedCardH, mOpenCardH, p));
            float bgRadius = Math.min(
                    Math.min(bgW, bgH) * 0.5f,
                    Math.max(0f, lerp(mClosedRadius, mOpenRadius, clamped)));

            mBackground.setBounds(
                    0,
                    Math.round(bgTop),
                    Math.round(bgW),
                    Math.round(bgTop + bgH));
            mBackground.setCornerRadius(bgRadius);
            int bgColor = (Integer) mArgbEvaluator.evaluate(clamped, mInitialColor, mFinalColor);
            mBackground.setColor(bgColor);

            float clipLeft = -mFolder.getPaddingLeft();
            float clipTop = bgTop - mContentTopOffset;
            mClipRectF.set(clipLeft, clipTop, clipLeft + bgW, clipTop + bgH);
            mContentClip.reset();
            mContentClip.setBounds(
                    mClipRectF.left, mClipRectF.top, mClipRectF.right, mClipRectF.bottom);
            mContentClip.setCornerRadius(bgRadius);
            mContentClip.getPath().addRoundRect(mClipRectF, bgRadius, bgRadius, Path.Direction.CW);
            mContent.setClipPath(mContentClip);

            if (mGhostOverlay != null) {
                mGhostOverlay.update(0f, bgTop, bgW, bgTop + bgH, bgRadius, p);
            }

            float labelAlpha = mIsOpening
                    ? clamp01((clamped - 0.36f) / 0.64f)
                    : clamp01((clamped - 0.58f) / 0.42f);
            float overflowAlpha = mIsOpening
                    ? clamp01((clamped - 0.14f) / 0.72f)
                    : clamp01((clamped - 0.22f) / 0.68f);
            float headerAlpha = mIsOpening
                    ? clamp01((clamped - 0.18f) / 0.82f)
                    : clamp01((clamped - 0.55f) / 0.45f);
            float footerAlpha = mIsOpening
                    ? clamp01((clamped - 0.45f) / 0.55f)
                    : clamp01((clamped - 0.65f) / 0.35f);

            mFolderName.setAlpha(headerAlpha);
            mFolderName.setTranslationY((1f - clamped) * mTitleSlidePx);
            mFooter.setAlpha(footerAlpha);

            for (IconFlight f : mFlights) {
                float scale = Math.max(0.05f, lerp(f.startScale, 1f, p));
                f.iconView.setPivotX(f.pivotX);
                f.iconView.setPivotY(f.pivotY);
                f.iconView.setScaleX(scale);
                f.iconView.setScaleY(scale);
                f.iconView.setTranslationX(lerp(f.startTx, 0f, p));
                f.iconView.setTranslationY(lerp(f.startTy, 0f, p));
                f.iconView.setAlpha(f.visibleInClosedPreview ? 1f : overflowAlpha);
                f.labelView.getFloatingViewTextAlpha().setValue(labelAlpha);
            }

            mFolder.invalidate();
        }

        @Override
        public void onAnimationStart(Animator animation) {
            mFolderClipChildren = mFolder.getClipChildren();
            mFolderClipToPadding = mFolder.getClipToPadding();
            mContentClipChildren = mContent.getClipChildren();
            mContentClipToPadding = mContent.getClipToPadding();
            mFolder.setClipChildren(false);
            mFolder.setClipToPadding(false);
            mContent.setClipChildren(false);
            mContent.setClipToPadding(false);
            if (mPageLayout != null) {
                mPageClipChildren = mPageLayout.getClipChildren();
                mPageClipToPadding = mPageLayout.getClipToPadding();
                mPageLayout.setClipChildren(false);
                mPageLayout.setClipToPadding(false);
            }
            if (mGhostOverlay != null && !mOverlayAttached) {
                mGhostOverlay.setBounds(0, 0, mFolderW, mFolderH);
                mFolder.getOverlay().add(mGhostOverlay);
                mOverlayAttached = true;
            }
            mSavedClips = true;
        }

        @Override
        public void onAnimationEnd(Animator animation) {
            if (mGhostOverlay != null && mOverlayAttached) {
                mFolder.getOverlay().remove(mGhostOverlay);
                mOverlayAttached = false;
            }
            mFolder.setAlpha(1f);
            mFolder.setScaleX(1f);
            mFolder.setScaleY(1f);
            mFolder.setTranslationX(0f);
            mFolder.setTranslationY(0f);

            mBackground.setBounds(0, mContentTopOffset, mFolderW, mFolderH);
            mBackground.setCornerRadius(mOpenRadius);
            mBackground.setColor(mIsOpening ? mFinalColor : mInitialColor);

            mContent.setAlpha(1f);
            mContent.setScaleX(1f);
            mContent.setScaleY(1f);
            mContent.setClipPath(null);

            mFooter.setAlpha(1f);
            mFooter.setScaleX(1f);
            mFooter.setScaleY(1f);

            mFolderName.setAlpha(1f);
            mFolderName.setTranslationY(0f);

            for (IconFlight f : mFlights) {
                f.iconView.setAlpha(1f);
                f.iconView.setScaleX(1f);
                f.iconView.setScaleY(1f);
                f.iconView.setTranslationX(0f);
                f.iconView.setTranslationY(0f);
                f.iconView.resetPivot();
                f.labelView.getFloatingViewTextAlpha().setValue(1f);
            }

            if (mSavedClips) {
                mFolder.setClipChildren(mFolderClipChildren);
                mFolder.setClipToPadding(mFolderClipToPadding);
                mContent.setClipChildren(mContentClipChildren);
                mContent.setClipToPadding(mContentClipToPadding);
                if (mPageLayout != null) {
                    mPageLayout.setClipChildren(mPageClipChildren);
                    mPageLayout.setClipToPadding(mPageClipToPadding);
                }
            }
            mFolder.invalidate();
        }
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private AviumLargeFolderAnimationHelper() {
    }
}
