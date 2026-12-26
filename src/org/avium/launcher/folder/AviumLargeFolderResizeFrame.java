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

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

import static com.android.launcher3.AbstractFloatingView.TYPE_ACTION_POPUP;
import static com.android.launcher3.AbstractFloatingView.TYPE_WIDGET_RESIZE_FRAME;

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
import android.os.Build;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewRootImpl;
import android.view.ViewConfiguration;
import android.widget.Toast;
import com.android.launcher3.views.ActivityContext;

import androidx.annotation.Nullable;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.CellLayout;
import com.android.launcher3.DeviceProfile;
import com.android.launcher3.DropTarget.DragObject;
import com.android.launcher3.Launcher;
import com.android.launcher3.LauncherPrefs;
import com.android.launcher3.LauncherSettings;
import com.android.launcher3.R;
import com.android.launcher3.celllayout.CellLayoutLayoutParams;
import com.android.launcher3.dragndrop.DragController.DragListener;
import com.android.launcher3.dragndrop.DragLayer;
import com.android.launcher3.dragndrop.DragOptions;
import com.android.launcher3.folder.FolderIcon;
import com.android.launcher3.graphics.ShapeDelegate;
import com.android.launcher3.graphics.ThemeManager;
import com.android.launcher3.model.data.FolderInfo;
import com.android.launcher3.util.Themes;
import com.android.launcher3.views.BaseDragLayer;

import org.avium.motion.blur.AviumChaseSpring1D;
import org.avium.motion.blur.AviumChaseSpringSpec;
import org.avium.motion.blur.AviumFrameTiming;

/**
 * Interactive corner-handle resize overlay for BOTH standard 1x1 folders and large folders,
 * replicating AviumShade's 2D Control Center resize feel:
 * - Concentric bottom-right curved arc handle + primary selection outline
 * - Progressive magnetic pull resistance before crossing the detent threshold
 * - Live 120Hz spring-morphed opaque folder card background & corner radius (no abrupt size jumps)
 * - Generous 65% crystal-sharp dead-zone with creamy 120Hz inner-content-only blur across snaps
 * - Unclipped circular 1x1 folder preview rendering throughout the entire transition
 */
public class AviumLargeFolderResizeFrame extends AbstractFloatingView
        implements View.OnKeyListener, DragListener {

    private static final float HANDLE_HIT_SIZE_DP = 60f;
    private static final float MAX_STRETCH_W_DP = 24f;
    private static final float MAX_STRETCH_H_DP = 20f;
    private static final float SNAP_THRESHOLD_FRACTION =
            AviumFolderResizePhysics.DEFAULT_SNAP_THRESHOLD_FRACTION;
    private static final float SNAP_FLIGHT_SEC = 0.34f;
    private static final float SMALL_FOLDER_OUTLINE_OUTSET_DP = 3.5f;

    private static final AviumChaseSpringSpec SPEC_PULL = new AviumChaseSpringSpec(980f, 0.92f);
    private static final AviumChaseSpringSpec SPEC_SNAP = new AviumChaseSpringSpec(310f, 0.82f);
    private static final AviumChaseSpringSpec SPEC_ALPHA = new AviumChaseSpringSpec(340f, 0.96f);

    private final Launcher mLauncher;
    private final float mDensity;
    private final float mTouchSlop;
    private final float mMaxStretchW;
    private final float mMaxStretchH;
    private final float mHandleHitRadius;
    private final AviumFolderResizeOverlayPainter mPainter;

    private final Paint mCardFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mCardStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mClipPath = new Path();
    private final Rect mCellRect = new Rect();
    private final Rect mCellLayoutRect = new Rect();
    private final Rect mTempRect = new Rect();
    private final Rect mTargetLocalCardRect = new Rect();
    private final RectF mBaseTargetRect = new RectF();
    private final RectF mAnimatedCardRect = new RectF();
    private final RectF mOutlineRect = new RectF();
    private final RectF mStrokeRect = new RectF();
    private final RectF mClipRectF = new RectF();
    private final int[] mDirectionVector = new int[2];
    private final int[] mLastDirectionVector = new int[2];

    private final AviumChaseSpring1D mLeftSpring = new AviumChaseSpring1D(0f, 0f, 0.35f, 0.6f);
    private final AviumChaseSpring1D mTopSpring = new AviumChaseSpring1D(0f, 0f, 0.35f, 0.6f);
    private final AviumChaseSpring1D mRightSpring = new AviumChaseSpring1D(0f, 0f, 0.35f, 0.6f);
    private final AviumChaseSpring1D mBottomSpring = new AviumChaseSpring1D(0f, 0f, 0.35f, 0.6f);
    private final AviumChaseSpring1D mCornerSpring = new AviumChaseSpring1D(0f, 0f, 0.25f, 0.5f);
    private final AviumChaseSpring1D mOutlineOutsetSpring =
            new AviumChaseSpring1D(0f, 0f, 0.1f, 0.2f);
    private final AviumChaseSpring1D mHairlineAlphaSpring =
            new AviumChaseSpring1D(0f, 0f, 0.005f, 0.01f);
    private final AviumChaseSpring1D mArcStrokeSpring =
            new AviumChaseSpring1D(3.6f, 0f, 0.03f, 0.08f);
    private final AviumChaseSpring1D mBorderAlphaSpring =
            new AviumChaseSpring1D(0f, 0f, 0.004f, 0.01f);
    private final AviumChaseSpring1D mTextAlphaSpring =
            new AviumChaseSpring1D(1f, 0f, 0.004f, 0.01f);
    private final AviumChaseSpring1D mDotScaleSpring =
            new AviumChaseSpring1D(1f, 0f, 0.004f, 0.01f);

    private FolderIcon mFolderIcon;
    private FolderInfo mFolderInfo;
    private CellLayout mCellLayout;
    private DragLayer mDragLayer;
    @Nullable private AviumFolderResizeBlurDriver mBlurDriver;
    @Nullable private RenderNode mContentRenderNode;

    private int mOriginalCellX;
    private int mOriginalCellY;
    private int mOriginalSpanX;
    private int mOriginalSpanY;
    private boolean mOriginalWasLarge;

    private int mCurrentCellX;
    private int mCurrentCellY;
    private int mCurrentSpanX;
    private int mCurrentSpanY;
    private boolean mHasModifiedLayout;
    private boolean mBoundsInitialized;
    private boolean mOwnsFolderSurface;

    private boolean mTrackingHandle;
    private boolean mIsDragging;
    private float mStartFingerX;
    private float mStartFingerY;
    private float mDetentFingerX;
    private float mDetentFingerY;
    private float mStretchW;
    private float mStretchH;
    private float mTargetCornerRadiusPx;
    private float mTargetOutlineOutsetPx;
    private float mTargetHairlineAlpha;
    private float mSnapFlightSec;

    private float mContentBlurPx;
    private float mContentBlurNormalized;
    private float mContentAlpha = 1f;

    private boolean mLoopRunning;
    private boolean mFrameRateAcquired;
    private long mLastFrameNanos;
    private boolean mClosing;
    private boolean mAutoCloseWhenSettled;

    private final Choreographer.FrameCallback mFrameCallback =
            new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long frameTimeNanos) {
                    if (!mLoopRunning || mClosing) {
                        return;
                    }
                    float dt = AviumFrameTiming.frameDeltaSeconds(
                            frameTimeNanos, mLastFrameNanos, AviumLargeFolderResizeFrame.this);
                    mLastFrameNanos = frameTimeNanos;

                    if (mSnapFlightSec > 0f) {
                        mSnapFlightSec = Math.max(0f, mSnapFlightSec - dt);
                    }

                    if (mFolderIcon != null && mFolderIcon.isAttachedToWindow()) {
                        refreshBaseTargetBounds();
                    }

                    float tLeft = mBaseTargetRect.left;
                    float tTop = mBaseTargetRect.top;
                    float tRight = mBaseTargetRect.right + mStretchW;
                    float tBottom = mBaseTargetRect.bottom + mStretchH;
                    float tStroke = mIsDragging ? 4.8f : 3.6f;
                    float tBorderAlpha = mAutoCloseWhenSettled ? 0f : 1f;
                    float tTextAlpha = mOwnsFolderSurface ? 0f : 1f;
                    float tDotScale = (mIsDragging || mSnapFlightSec > 0.08f
                            || mContentBlurNormalized > 0.16f) ? 0f : 1f;

                    AviumChaseSpringSpec boundsSpec =
                            (mIsDragging && mSnapFlightSec <= 0f) ? SPEC_PULL : SPEC_SNAP;

                    mLeftSpring.advance(tLeft, dt, boundsSpec, boundsSpec);
                    mTopSpring.advance(tTop, dt, boundsSpec, boundsSpec);
                    mRightSpring.advance(tRight, dt, boundsSpec, boundsSpec);
                    mBottomSpring.advance(tBottom, dt, boundsSpec, boundsSpec);
                    mCornerSpring.advance(mTargetCornerRadiusPx, dt, SPEC_SNAP, SPEC_SNAP);
                    mOutlineOutsetSpring.advance(mTargetOutlineOutsetPx, dt, SPEC_SNAP, SPEC_SNAP);
                    mHairlineAlphaSpring.advance(mTargetHairlineAlpha, dt, SPEC_ALPHA, SPEC_ALPHA);
                    mArcStrokeSpring.advance(tStroke, dt, SPEC_ALPHA, SPEC_ALPHA);
                    mBorderAlphaSpring.advance(tBorderAlpha, dt, SPEC_ALPHA, SPEC_ALPHA);
                    mTextAlphaSpring.advance(tTextAlpha, dt, SPEC_ALPHA, SPEC_ALPHA);
                    mDotScaleSpring.advance(tDotScale, dt, SPEC_ALPHA, SPEC_ALPHA);

                    if (mOwnsFolderSurface && mFolderIcon != null) {
                        mFolderIcon.getFloatingViewTextAlpha().setValue(
                                clampFloat(mTextAlphaSpring.getPosition(), 0f, 1f));
                        mFolderIcon.getAviumLargeFolderIconRenderer().setResizeDotScale(
                                clampFloat(mDotScaleSpring.getPosition(), 0f, 1f), null);
                    }

                    mAnimatedCardRect.set(
                            mLeftSpring.getPosition(),
                            mTopSpring.getPosition(),
                            mRightSpring.getPosition(),
                            mBottomSpring.getPosition());
                    invalidate();

                    boolean blurSettled = !mAutoCloseWhenSettled
                            || (mContentBlurPx < 0.5f && mContentBlurNormalized <= 0.005f);
                    boolean settled = mSnapFlightSec <= 0f
                            && !mIsDragging
                            && blurSettled
                            && mLeftSpring.isSettled(tLeft)
                            && mTopSpring.isSettled(tTop)
                            && mRightSpring.isSettled(tRight)
                            && mBottomSpring.isSettled(tBottom)
                            && mCornerSpring.isSettled(mTargetCornerRadiusPx)
                            && mOutlineOutsetSpring.isSettled(mTargetOutlineOutsetPx)
                            && mHairlineAlphaSpring.isSettled(mTargetHairlineAlpha)
                            && mArcStrokeSpring.isSettled(tStroke)
                            && mBorderAlphaSpring.isSettled(tBorderAlpha)
                            && mTextAlphaSpring.isSettled(tTextAlpha);

                    if (settled) {
                        mLeftSpring.snapTo(tLeft);
                        mTopSpring.snapTo(tTop);
                        mRightSpring.snapTo(tRight);
                        mBottomSpring.snapTo(tBottom);
                        mCornerSpring.snapTo(mTargetCornerRadiusPx);
                        mOutlineOutsetSpring.snapTo(mTargetOutlineOutsetPx);
                        mHairlineAlphaSpring.snapTo(mTargetHairlineAlpha);
                        mArcStrokeSpring.snapTo(tStroke);
                        mBorderAlphaSpring.snapTo(tBorderAlpha);
                        mAnimatedCardRect.set(tLeft, tTop, tRight, tBottom);
                        invalidate();
                        stopAnimationLoop();
                        if (mAutoCloseWhenSettled && !mClosing) {
                            close(false /* animate */);
                        }
                    } else {
                        Choreographer.getInstance().postFrameCallback(this);
                    }
                }
            };

    public AviumLargeFolderResizeFrame(Context context) {
        super(context, null);
        mLauncher = Launcher.getLauncher(context);
        mDensity = getResources().getDisplayMetrics().density;
        mTouchSlop = ViewConfiguration.get(context).getScaledTouchSlop() * 0.45f;
        mMaxStretchW = MAX_STRETCH_W_DP * mDensity;
        mMaxStretchH = MAX_STRETCH_H_DP * mDensity;
        mHandleHitRadius = (HANDLE_HIT_SIZE_DP * mDensity) * 0.5f;
        mPainter = new AviumFolderResizeOverlayPainter(context);

        mCardFillPaint.setStyle(Paint.Style.FILL);
        mCardStrokePaint.setStyle(Paint.Style.STROKE);
        mCardStrokePaint.setStrokeWidth(1f * mDensity);

        setWillNotDraw(false);
        setFocusableInTouchMode(true);
        setOnKeyListener(this);
        BaseDragLayer.LayoutParams lp = new BaseDragLayer.LayoutParams(MATCH_PARENT, MATCH_PARENT);
        lp.ignoreInsets = true;
        setLayoutParams(lp);
        mLauncher.getDragController().addDragListener(this);
    }

    public static void showForFolder(@Nullable View view, @Nullable CellLayout cellLayout) {
        if (!(view instanceof FolderIcon folderIcon)
                || folderIcon.mInfo == null
                || folderIcon.mInfo.container != LauncherSettings.Favorites.CONTAINER_DESKTOP
                || cellLayout == null
                || folderIcon.getParent() == null) {
            return;
        }
        if (LauncherPrefs.get(folderIcon.getContext()).get(LauncherPrefs.WORKSPACE_LOCK)) {
            return;
        }

        Launcher launcher = Launcher.getLauncher(folderIcon.getContext());
        DragLayer dragLayer = launcher.getDragLayer();
        AbstractFloatingView.closeAllOpenViewsExcept(
                launcher, true /* animate */, TYPE_ACTION_POPUP);

        AviumLargeFolderResizeFrame frame = new AviumLargeFolderResizeFrame(launcher);
        frame.setupForFolder(folderIcon, cellLayout, dragLayer);
        frame.setTag(folderIcon.getTag());
        frame.setAccessibilityDelegate(launcher.getAccessibilityDelegate());
        frame.setContentDescription(launcher.getString(
                R.string.widget_frame_name, folderIcon.mInfo.contentDescription));
        dragLayer.addView(frame);
        frame.mIsOpen = true;
        frame.post(frame::initializeBoundsAndReveal);
    }

    public static boolean animateProgrammaticToggle(
            @Nullable ActivityContext activityContext,
            @Nullable FolderIcon folderIcon,
            @Nullable FolderInfo folderInfo,
            boolean enlarge) {
        if (folderIcon == null || folderInfo == null
                || folderInfo.container != LauncherSettings.Favorites.CONTAINER_DESKTOP
                || folderIcon.getParent() == null) {
            return false;
        }
        if (LauncherPrefs.get(folderIcon.getContext()).get(LauncherPrefs.WORKSPACE_LOCK)) {
            return false;
        }
        Launcher launcher;
        if (activityContext instanceof Launcher l) {
            launcher = l;
        } else {
            ActivityContext lookedUp = ActivityContext.lookupContextNoThrow(folderIcon.getContext());
            if (!(lookedUp instanceof Launcher l)) {
                return false;
            }
            launcher = l;
        }
        CellLayout cellLayout = launcher.getCellLayout(folderInfo.container, folderInfo.screenId);
        if (cellLayout == null) {
            return false;
        }

        AviumLargeFolderResizeFrame existing = AbstractFloatingView.getOpenView(
                launcher, TYPE_WIDGET_RESIZE_FRAME);
        AviumLargeFolderResizeFrame frame;
        if (existing != null && existing.mFolderIcon == folderIcon && !existing.mClosing) {
            frame = existing;
        } else {
            if (existing != null) {
                existing.close(false /* animate */);
            }
            DragLayer dragLayer = launcher.getDragLayer();
            frame = new AviumLargeFolderResizeFrame(launcher);
            frame.setupForFolder(folderIcon, cellLayout, dragLayer);
            frame.setTag(folderIcon.getTag());
            frame.mBorderAlphaSpring.snapTo(0f);
            dragLayer.addView(frame);
            frame.mIsOpen = true;
        }
        return frame.startProgrammaticToggle(enlarge);
    }

    private boolean startProgrammaticToggle(boolean enlarge) {
        if (mClosing || mFolderIcon == null || !mFolderIcon.isAttachedToWindow()) {
            close(false /* animate */);
            return false;
        }
        if (!mBoundsInitialized) {
            refreshBaseTargetBounds();
            mLeftSpring.snapTo(mBaseTargetRect.left);
            mTopSpring.snapTo(mBaseTargetRect.top);
            mRightSpring.snapTo(mBaseTargetRect.right);
            mBottomSpring.snapTo(mBaseTargetRect.bottom);
            mCornerSpring.snapTo(mTargetCornerRadiusPx);
            mOutlineOutsetSpring.snapTo(mTargetOutlineOutsetPx);
            mHairlineAlphaSpring.snapTo(mTargetHairlineAlpha);
            mAnimatedCardRect.set(mBaseTargetRect);
            mBoundsInitialized = true;
        }
        mTrackingHandle = false;
        mIsDragging = false;
        mStretchW = 0f;
        mStretchH = 0f;
        mAutoCloseWhenSettled = true;
        acquireFolderSurfaceOwnership();

        boolean toggled;
        if (enlarge) {
            int span = AviumLargeFolderManager.LARGE_FOLDER_SPAN;
            toggled = tryApplySnap(span, span, false /* commit */)
                    || tryApplySnap(span, 1, false /* commit */)
                    || tryApplySnap(1, span, false /* commit */);
        } else {
            toggled = tryApplySnap(1, 1, false /* commit */);
        }

        if (!toggled) {
            if (enlarge) {
                Toast.makeText(mLauncher, R.string.out_of_space, Toast.LENGTH_SHORT).show();
            }
            close(false /* animate */);
            return true;
        }

        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        if (mBlurDriver != null) {
            mBlurDriver.setPullProgress(0f);
            mBlurDriver.triggerSnapPulse();
            mBlurDriver.clearToSharp();
        }
        mSnapFlightSec = SNAP_FLIGHT_SEC;
        startAnimationLoop();
        return true;
    }

    private void setupForFolder(FolderIcon folderIcon, CellLayout cellLayout, DragLayer dragLayer) {
        mFolderIcon = folderIcon;
        mFolderInfo = folderIcon.mInfo;
        mCellLayout = cellLayout;
        mDragLayer = dragLayer;
        mBlurDriver = new AviumFolderResizeBlurDriver(
                getContext(),
                this,
                (blurPx, normalized, blurEnabled) -> {
                    mContentBlurPx = blurPx;
                    mContentBlurNormalized = normalized;
                    mContentAlpha = blurEnabled ? 1f : (1f - normalized * 0.25f);
                    invalidate();
                },
                AviumFolderResizePhysics.SNAP_PEAK_BLUR_DP,
                AviumFolderResizePhysics.SNAP_HOLD_DURATION_SEC);

        if (folderIcon.getLayoutParams() instanceof CellLayoutLayoutParams lp) {
            mOriginalCellX = lp.getCellX();
            mOriginalCellY = lp.getCellY();
            mOriginalSpanX = lp.cellHSpan;
            mOriginalSpanY = lp.cellVSpan;
            mOriginalWasLarge = AviumLargeFolderManager.isLargeFolder(mFolderInfo);

            mCurrentCellX = mOriginalCellX;
            mCurrentCellY = mOriginalCellY;
            mCurrentSpanX = mOriginalSpanX;
            mCurrentSpanY = mOriginalSpanY;

            lp.setTmpCellX(mOriginalCellX);
            lp.setTmpCellY(mOriginalCellY);
            lp.useTmpCoords = true;
        }
        mCellLayout.markCellsAsUnoccupiedForView(mFolderIcon);
    }

    private void acquireFolderSurfaceOwnership() {
        if (mOwnsFolderSurface || mFolderIcon == null || mClosing) {
            return;
        }
        mOwnsFolderSurface = true;
        float startTextAlpha = clampFloat(
                mFolderIcon.getFloatingViewTextAlpha().getValue(), 0f, 1f);
        mTextAlphaSpring.snapTo(startTextAlpha);
        mDotScaleSpring.snapTo(mAutoCloseWhenSettled ? 0f : 1f);
        mFolderIcon.getAviumLargeFolderIconRenderer().setResizeDotScale(
                mDotScaleSpring.getPosition(), null);
        mFolderIcon.setIconVisible(false);
        invalidate();
    }

    private void releaseFolderSurfaceOwnership() {
        if (mOwnsFolderSurface && mFolderIcon != null) {
            mFolderIcon.setIconVisible(true);
            mFolderIcon.getAviumLargeFolderIconRenderer().setResizeDotScale(1f, null);

            float currentTextAlpha = clampFloat(mTextAlphaSpring.getPosition(), 0f, 1f);
            mFolderIcon.getFloatingViewTextAlpha().setValue(currentTextAlpha);
            if (mFolderIcon.isShown() && currentTextAlpha < 0.99f) {
                android.animation.Animator fade =
                        mFolderIcon.getFloatingViewTextAlpha().animateToValue(1f);
                fade.setDuration(200);
                fade.setInterpolator(com.android.app.animation.Interpolators.DECELERATE);
                fade.start();
            } else {
                mFolderIcon.getFloatingViewTextAlpha().setValue(1f);
            }

            if (mFolderIcon.isShown()) {
                if (AviumLargeFolderManager.isLargeFolder(mFolderInfo)) {
                    if (mDotScaleSpring.getPosition() < 0.85f) {
                        mFolderIcon.getAviumLargeFolderIconRenderer()
                                .animateAllVisibleDotsAppear(mFolderIcon);
                    }
                } else if (mFolderIcon.hasDot()) {
                    mFolderIcon.animateDotScale(0f, 1f);
                }
            }
        }
        mOwnsFolderSurface = false;
        if (mContentRenderNode != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            mContentRenderNode.setRenderEffect(null);
        }
    }

    private void initializeBoundsAndReveal() {
        if (mClosing || mFolderIcon == null || !mFolderIcon.isAttachedToWindow()) {
            return;
        }
        refreshBaseTargetBounds();
        mLeftSpring.snapTo(mBaseTargetRect.left);
        mTopSpring.snapTo(mBaseTargetRect.top);
        mRightSpring.snapTo(mBaseTargetRect.right);
        mBottomSpring.snapTo(mBaseTargetRect.bottom);
        mCornerSpring.snapTo(mTargetCornerRadiusPx);
        mOutlineOutsetSpring.snapTo(mTargetOutlineOutsetPx);
        mHairlineAlphaSpring.snapTo(mTargetHairlineAlpha);
        mAnimatedCardRect.set(mBaseTargetRect);
        mBoundsInitialized = true;
        startAnimationLoop();
        requestFocus();
    }

    private boolean isSmallFolderCircular() {
        if (AviumLargeFolderManager.isLargeFolder(mFolderInfo)) {
            return false;
        }
        ShapeDelegate shape = ThemeManager.INSTANCE.get(getContext()).getFolderShape();
        return shape instanceof ShapeDelegate.Circle;
    }

    private void refreshBaseTargetBounds() {
        if (mFolderIcon == null || mCellLayout == null || mDragLayer == null) {
            return;
        }
        mCellLayout.cellToRect(mCurrentCellX, mCurrentCellY, mCurrentSpanX, mCurrentSpanY, mCellRect);
        mDragLayer.getViewRectRelativeToSelf(mCellLayout, mCellLayoutRect);
        float cellLeft = mCellLayoutRect.left + mCellRect.left;
        float cellTop = mCellLayoutRect.top + mCellRect.top;
        int cellW = mCellRect.width();
        int cellH = mCellRect.height();

        if (mCurrentSpanX > 1 || mCurrentSpanY > 1) {
            AviumLargeFolderGrid.getIconBoundsForCellSize(
                    mLauncher,
                    mFolderIcon,
                    cellW,
                    cellH,
                    mTargetLocalCardRect);
            mBaseTargetRect.set(
                    cellLeft + mTargetLocalCardRect.left,
                    cellTop + mTargetLocalCardRect.top,
                    cellLeft + mTargetLocalCardRect.right,
                    cellTop + mTargetLocalCardRect.bottom);
            mTargetCornerRadiusPx = AviumLargeFolderGrid.resolveCardCornerRadiusPx(
                    mDensity, mBaseTargetRect.width(), mBaseTargetRect.height());
            mTargetOutlineOutsetPx = 0f;
            mTargetHairlineAlpha = 1f;
        } else {
            DeviceProfile dp = mLauncher.getDeviceProfile();
            int previewSize = dp.getFolderProfile().getFolderIconSizePx();
            int offsetX = (cellW - previewSize) / 2;
            int offsetY = mFolderIcon.getPaddingTop()
                    + dp.getFolderProfile().getFolderIconOffsetYPx();
            mTargetLocalCardRect.set(offsetX, offsetY, offsetX + previewSize, offsetY + previewSize);
            mBaseTargetRect.set(
                    cellLeft + offsetX,
                    cellTop + offsetY,
                    cellLeft + offsetX + previewSize,
                    cellTop + offsetY + previewSize);
            ShapeDelegate folderShape = ThemeManager.INSTANCE.get(getContext()).getFolderShape();
            float half = previewSize * 0.5f;
            if (folderShape instanceof ShapeDelegate.RoundedSquare rs
                    && !(folderShape instanceof ShapeDelegate.Circle)) {
                mTargetCornerRadiusPx = half * rs.getRadiusRatio();
                mTargetHairlineAlpha = 1f;
            } else {
                mTargetCornerRadiusPx = half;
                mTargetHairlineAlpha = 0f;
            }
            mTargetOutlineOutsetPx = SMALL_FOLDER_OUTLINE_OUTSET_DP * mDensity;
        }
    }

    private boolean isInCornerHandleHitZone(float x, float y) {
        if (!mBoundsInitialized) {
            refreshBaseTargetBounds();
            mAnimatedCardRect.set(mBaseTargetRect);
            mBoundsInitialized = true;
        }
        float outset = mOutlineOutsetSpring.getPosition();
        float cx = mAnimatedCardRect.right + outset - 8f * mDensity;
        float cy = mAnimatedCardRect.bottom + outset - 8f * mDensity;
        return Math.abs(x - cx) <= mHandleHitRadius && Math.abs(y - cy) <= mHandleHitRadius;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!mBoundsInitialized || mFolderInfo == null || mFolderIcon == null) {
            return;
        }
        Context ctx = getContext();
        float cardRadius = Math.min(
                mCornerSpring.getPosition(),
                Math.min(mAnimatedCardRect.width(), mAnimatedCardRect.height()) * 0.5f);

        // Layer 1 & 2: While resizing, draw the live spring-morphed opaque folder card and its
        // inner icons directly in DragLayer so both growing and shrinking animate smoothly with
        // zero parent clipping and 1:1 alignment with the selection outline.
        if (mOwnsFolderSurface && mAnimatedCardRect.width() > 1f && mAnimatedCardRect.height() > 1f) {
            drawAnimatedFolderCard(canvas, cardRadius);
            drawAnimatedFolderInnerIcons(canvas, cardRadius);
        }

        // Layer 3: Concentric primary selection outline and bottom-right curved arc handle.
        float outset = mOutlineOutsetSpring.getPosition();
        mOutlineRect.set(
                mAnimatedCardRect.left - outset,
                mAnimatedCardRect.top - outset,
                mAnimatedCardRect.right + outset,
                mAnimatedCardRect.bottom + outset);
        float outlineRadius = Math.min(
                cardRadius + outset,
                Math.min(mOutlineRect.width(), mOutlineRect.height()) * 0.5f);

        int primary = ctx.getColor(R.color.materialColorPrimary);
        int surface = ctx.getColor(R.color.materialColorSurface);
        mPainter.draw(
                canvas,
                mOutlineRect,
                outlineRadius,
                primary,
                surface,
                mBorderAlphaSpring.getPosition(),
                mArcStrokeSpring.getPosition(),
                mBorderAlphaSpring.getPosition());
    }

    private void drawAnimatedFolderCard(Canvas canvas, float cardRadius) {
        Context ctx = getContext();
        mCardFillPaint.setColor(Themes.getAttrColor(ctx, R.attr.folderPreviewColor));
        canvas.drawRoundRect(mAnimatedCardRect, cardRadius, cardRadius, mCardFillPaint);

        float hairlineAlpha = mHairlineAlphaSpring.getPosition();
        if (hairlineAlpha > 0.01f) {
            float sw = mCardStrokePaint.getStrokeWidth();
            mCardStrokePaint.setColor(withAlpha(
                    ctx.getColor(R.color.materialColorOutlineVariant),
                    0.42f * clampFloat(hairlineAlpha, 0f, 1f)));
            mStrokeRect.set(mAnimatedCardRect);
            mStrokeRect.inset(sw / 2f, sw / 2f);
            float strokeR = Math.max(0f, cardRadius - sw / 2f);
            canvas.drawRoundRect(mStrokeRect, strokeR, strokeR, mCardStrokePaint);
        }
    }

    private void drawAnimatedFolderInnerIcons(Canvas canvas, float cardRadius) {
        boolean isLarge = AviumLargeFolderManager.isLargeFolder(mFolderInfo);
        boolean circular1x1 = isSmallFolderCircular();

        float targetW = Math.max(1f, mTargetLocalCardRect.width());
        float targetH = Math.max(1f, mTargetLocalCardRect.height());
        float fitScale = clampFloat(
                Math.min(mAnimatedCardRect.width() / targetW, mAnimatedCardRect.height() / targetH),
                0.55f, 1.0f);

        // On circular 1x1 folders, gently tuck icons inward during peak blur so the frosted halo
        // stays cleanly inside the dark circle, and smoothly relax the clip outward as blur clears
        // so the 4 icons are NEVER sliced flat before the animation finishes.
        float contentScale = fitScale;
        float clipExpandPx = 0f;
        if (circular1x1) {
            contentScale = fitScale * (1f - 0.08f * mContentBlurNormalized);
            float clearFactor = 1f - clampFloat(mContentBlurNormalized / 0.45f, 0f, 1f);
            clipExpandPx = clearFactor * (mAnimatedCardRect.width() * 0.09f);
        }

        boolean useHwBlur = mContentBlurPx >= 0.5f
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && canvas.isHardwareAccelerated();

        if (!useHwBlur) {
            if (mContentRenderNode != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                mContentRenderNode.setRenderEffect(null);
            }
            int save = canvas.save();
            // For settled circular 1x1 with zero blur, skip hard circular clipping completely
            // to match resting FolderIcon (where icons can softly kiss the circle rim).
            if (!circular1x1 || mContentBlurNormalized > 0.02f || fitScale < 0.99f) {
                clipToAnimatedCard(canvas, cardRadius, clipExpandPx);
            }
            if (mContentAlpha < 0.99f) {
                canvas.saveLayerAlpha(
                        mAnimatedCardRect.left - clipExpandPx,
                        mAnimatedCardRect.top - clipExpandPx,
                        mAnimatedCardRect.right + clipExpandPx,
                        mAnimatedCardRect.bottom + clipExpandPx,
                        Math.round(mContentAlpha * 255f));
            }
            drawTransformedInnerIcons(canvas, isLarge, contentScale);
            canvas.restoreToCount(save);
            return;
        }

        if (mContentRenderNode == null) {
            mContentRenderNode = new RenderNode("AviumFolderResizeInnerContent");
        }
        int blurPad = (int) Math.ceil(mContentBlurPx * 2.5f) + 8;
        int nodeLeft = (int) Math.floor(mAnimatedCardRect.left - clipExpandPx) - blurPad;
        int nodeTop = (int) Math.floor(mAnimatedCardRect.top - clipExpandPx) - blurPad;
        int nodeW = Math.max(1,
                (int) Math.ceil(mAnimatedCardRect.width() + clipExpandPx * 2f) + blurPad * 2);
        int nodeH = Math.max(1,
                (int) Math.ceil(mAnimatedCardRect.height() + clipExpandPx * 2f) + blurPad * 2);

        mContentRenderNode.setPosition(nodeLeft, nodeTop, nodeLeft + nodeW, nodeTop + nodeH);
        mContentRenderNode.setRenderEffect(
                RenderEffect.createBlurEffect(mContentBlurPx, mContentBlurPx, Shader.TileMode.DECAL));

        RecordingCanvas rc = mContentRenderNode.beginRecording();
        rc.translate(-nodeLeft, -nodeTop);
        drawTransformedInnerIcons(rc, isLarge, contentScale);
        mContentRenderNode.endRecording();

        int save = canvas.save();
        clipToAnimatedCard(canvas, cardRadius, clipExpandPx);
        canvas.drawRenderNode(mContentRenderNode);
        canvas.restoreToCount(save);
    }

    private void clipToAnimatedCard(Canvas canvas, float cardRadius, float expandPx) {
        mClipRectF.set(
                mAnimatedCardRect.left - expandPx,
                mAnimatedCardRect.top - expandPx,
                mAnimatedCardRect.right + expandPx,
                mAnimatedCardRect.bottom + expandPx);
        float r = Math.min(
                cardRadius + expandPx,
                Math.min(mClipRectF.width(), mClipRectF.height()) * 0.5f);
        mClipPath.reset();
        mClipPath.addRoundRect(mClipRectF, r, r, Path.Direction.CW);
        canvas.clipPath(mClipPath);
    }

    private void drawTransformedInnerIcons(Canvas canvas, boolean isLarge, float scale) {
        int save = canvas.save();
        canvas.translate(mAnimatedCardRect.centerX(), mAnimatedCardRect.centerY());
        if (scale != 1f) {
            canvas.scale(scale, scale);
        }
        if (isLarge) {
            canvas.translate(-mTargetLocalCardRect.exactCenterX(), -mTargetLocalCardRect.exactCenterY());
            mFolderIcon.getAviumLargeFolderIconRenderer().drawContentsInBounds(
                    canvas, mFolderIcon, mTargetLocalCardRect);
        } else {
            mFolderIcon.getPreviewItemManager().recomputePreviewDrawingParams();
            mFolderIcon.getFolderBackground().getBoundsForAvium(mTempRect);
            if (mTempRect.isEmpty()) {
                mFolderIcon.getFolderBackground().setup(
                        getContext(), mLauncher, mFolderIcon,
                        mCellRect.width(), mFolderIcon.getPaddingTop());
                mFolderIcon.getFolderBackground().getBoundsForAvium(mTempRect);
            }
            canvas.translate(-mTempRect.exactCenterX(), -mTempRect.exactCenterY());
            mFolderIcon.getPreviewItemManager().draw(canvas);
        }
        canvas.restoreToCount(save);
    }

    @Override
    public boolean onControllerInterceptTouchEvent(MotionEvent ev) {
        if (mAutoCloseWhenSettled) {
            return false;
        }
        AbstractFloatingView openPopup =
                AbstractFloatingView.getOpenView(mLauncher, TYPE_ACTION_POPUP);
        if (openPopup != null && mDragLayer != null && mDragLayer.isEventOverView(openPopup, ev)) {
            return false;
        }
        if (ev.getAction() != MotionEvent.ACTION_DOWN) {
            return mTrackingHandle;
        }
        if (isInCornerHandleHitZone(ev.getX(), ev.getY())) {
            beginTrackingHandle(ev.getX(), ev.getY());
            return true;
        }
        close(false /* animate */);
        return false;
    }

    @Override
    public boolean onControllerTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        float x = ev.getX();
        float y = ev.getY();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                if (isInCornerHandleHitZone(x, y)) {
                    beginTrackingHandle(x, y);
                    return true;
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                if (!mTrackingHandle) {
                    return false;
                }
                handleMove(x, y);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!mTrackingHandle) {
                    return false;
                }
                handleUp(action == MotionEvent.ACTION_CANCEL);
                return true;
            default:
                return mTrackingHandle;
        }
    }

    private void beginTrackingHandle(float x, float y) {
        mTrackingHandle = true;
        mIsDragging = false;
        mStartFingerX = x;
        mStartFingerY = y;
        mDetentFingerX = x;
        mDetentFingerY = y;
        mStretchW = 0f;
        mStretchH = 0f;
        AbstractFloatingView.closeOpenViews(mLauncher, true, TYPE_ACTION_POPUP);
        acquireFolderSurfaceOwnership();
        startAnimationLoop();
    }

    private void handleMove(float x, float y) {
        if (!mIsDragging) {
            float totalDist = (float) Math.hypot(x - mStartFingerX, y - mStartFingerY);
            if (totalDist < mTouchSlop) {
                return;
            }
            mIsDragging = true;
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            startAnimationLoop();
        }

        float dx = x - mDetentFingerX;
        float dy = y - mDetentFingerY;
        float cellStepX = Math.max(1f,
                mCellLayout.getCellWidth()
                        + mLauncher.getDeviceProfile().getWorkspaceProfile()
                                .getCellLayoutBorderSpacePx().x);
        float cellStepY = Math.max(1f,
                mCellLayout.getCellHeight()
                        + mLauncher.getDeviceProfile().getWorkspaceProfile()
                                .getCellLayoutBorderSpacePx().y);

        int hInc = AviumFolderResizePhysics.computeSnapStep(dx, cellStepX, SNAP_THRESHOLD_FRACTION);
        int vInc = AviumFolderResizePhysics.computeSnapStep(dy, cellStepY, SNAP_THRESHOLD_FRACTION);

        if (hInc != 0 || vInc != 0) {
            int prevSpanX = mCurrentSpanX;
            int prevSpanY = mCurrentSpanY;
            int desiredSpanX = clamp(mCurrentSpanX + hInc, 1, mCellLayout.getCountX());
            int desiredSpanY = clamp(mCurrentSpanY + vInc, 1, mCellLayout.getCountY());
            if ((desiredSpanX != mCurrentSpanX || desiredSpanY != mCurrentSpanY)
                    && tryApplySnap(desiredSpanX, desiredSpanY, false /* commitNow */)) {
                if (mCurrentSpanX != prevSpanX) {
                    mDetentFingerX = x;
                    mStretchW = 0f;
                }
                if (mCurrentSpanY != prevSpanY) {
                    mDetentFingerY = y;
                    mStretchH = 0f;
                }
                if (mBlurDriver != null) {
                    mBlurDriver.setPullProgress(0f);
                    mBlurDriver.triggerSnapPulse();
                }
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                mSnapFlightSec = SNAP_FLIGHT_SEC;
                startAnimationLoop();
                return;
            }
        }

        boolean canGrowX = mCurrentSpanX < mCellLayout.getCountX();
        boolean canShrinkX = mCurrentSpanX > 1;
        boolean canGrowY = mCurrentSpanY < mCellLayout.getCountY();
        boolean canShrinkY = mCurrentSpanY > 1;

        boolean validX = (dx > 0f && canGrowX) || (dx < 0f && canShrinkX);
        boolean validY = (dy > 0f && canGrowY) || (dy < 0f && canShrinkY);

        mStretchW = validX ? AviumFolderResizePhysics.magneticStretchPx(dx, mMaxStretchW) : 0f;
        mStretchH = validY ? AviumFolderResizePhysics.magneticStretchPx(dy, mMaxStretchH) : 0f;

        float px = AviumFolderResizePhysics.pullProgress(
                dx, cellStepX, canGrowX, canShrinkX, SNAP_THRESHOLD_FRACTION);
        float py = AviumFolderResizePhysics.pullProgress(
                dy, cellStepY, canGrowY, canShrinkY, SNAP_THRESHOLD_FRACTION);
        if (mBlurDriver != null) {
            mBlurDriver.setPullProgress(Math.max(px, py));
        }
        startAnimationLoop();
    }

    private void handleUp(boolean cancelled) {
        boolean wasDragging = mIsDragging;
        mTrackingHandle = false;
        mIsDragging = false;
        mStretchW = 0f;
        mStretchH = 0f;

        if (!cancelled && !wasDragging) {
            performTapToggleSize();
        } else if (mBlurDriver != null) {
            mBlurDriver.clearToSharp();
        }
        startAnimationLoop();
    }

    private void performTapToggleSize() {
        boolean toggled;
        if (mCurrentSpanX == 1 && mCurrentSpanY == 1) {
            toggled = tryApplySnap(2, 2, false)
                    || tryApplySnap(2, 1, false)
                    || tryApplySnap(1, 2, false);
        } else {
            toggled = tryApplySnap(1, 1, false);
        }
        if (toggled) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (mBlurDriver != null) {
                mBlurDriver.triggerSnapPulse();
            }
            mSnapFlightSec = SNAP_FLIGHT_SEC;
        }
    }

    private boolean tryApplySnap(int targetSpanX, int targetSpanY, boolean commit) {
        if (!(mFolderIcon.getLayoutParams() instanceof CellLayoutLayoutParams lp)) {
            return false;
        }
        int countX = mCellLayout.getCountX();
        int countY = mCellLayout.getCountY();
        int spanX = clamp(targetSpanX, 1, countX);
        int spanY = clamp(targetSpanY, 1, countY);

        int cellX = Math.max(0, Math.min(mCurrentCellX, countX - spanX));
        int cellY = Math.max(0, Math.min(mCurrentCellY, countY - spanY));

        mDirectionVector[0] = Integer.compare(spanX, mCurrentSpanX);
        mDirectionVector[1] = Integer.compare(spanY, mCurrentSpanY);
        if (mDirectionVector[0] != 0 || mDirectionVector[1] != 0) {
            mLastDirectionVector[0] = mDirectionVector[0];
            mLastDirectionVector[1] = mDirectionVector[1];
        }

        if (!mCellLayout.createAreaForAviumLargeFolderResize(
                cellX, cellY, spanX, spanY, mFolderIcon, mDirectionVector,
                commit, !mAutoCloseWhenSettled /* showPreviewWobble */)) {
            return false;
        }

        mCurrentCellX = cellX;
        mCurrentCellY = cellY;
        mCurrentSpanX = spanX;
        mCurrentSpanY = spanY;
        mHasModifiedLayout = true;

        boolean nowLarge = (spanX > 1 || spanY > 1);
        lp.setTmpCellX(cellX);
        lp.setTmpCellY(cellY);
        lp.cellHSpan = spanX;
        lp.cellVSpan = spanY;
        mFolderInfo.spanX = spanX;
        mFolderInfo.spanY = spanY;
        mFolderInfo.setOption(AviumLargeFolderManager.FLAG_LARGE_FOLDER, nowLarge, null);
        AviumLargeFolderManager.syncIconState(mFolderIcon);
        mFolderIcon.requestLayout();
        mFolderIcon.invalidate();

        // Update destination bounds immediately on the same frame via CellLayout.cellToRect
        // so the animated background card glides smoothly toward the new target without waiting.
        refreshBaseTargetBounds();
        startAnimationLoop();
        return true;
    }

    private void commitOrRestoreOnClose() {
        if (mFolderIcon == null || mFolderInfo == null
                || !(mFolderIcon.getLayoutParams() instanceof CellLayoutLayoutParams lp)) {
            return;
        }
        if (!mHasModifiedLayout) {
            lp.useTmpCoords = false;
            mCellLayout.markCellsAsOccupiedForView(mFolderIcon);
            return;
        }
        boolean committed = mCellLayout.createAreaForAviumLargeFolderResize(
                mCurrentCellX, mCurrentCellY, mCurrentSpanX, mCurrentSpanY,
                mFolderIcon, mLastDirectionVector, true /* commit */);
        if (committed) {
            boolean nowLarge = (mCurrentSpanX > 1 || mCurrentSpanY > 1);
            lp.setCellX(mCurrentCellX);
            lp.setCellY(mCurrentCellY);
            lp.setTmpCellX(mCurrentCellX);
            lp.setTmpCellY(mCurrentCellY);
            lp.cellHSpan = mCurrentSpanX;
            lp.cellVSpan = mCurrentSpanY;
            lp.useTmpCoords = false;
            mFolderInfo.cellX = mCurrentCellX;
            mFolderInfo.cellY = mCurrentCellY;
            mFolderInfo.spanX = mCurrentSpanX;
            mFolderInfo.spanY = mCurrentSpanY;
            mFolderInfo.setOption(AviumLargeFolderManager.FLAG_LARGE_FOLDER, nowLarge, null);
            AviumLargeFolderManager.syncIconState(mFolderIcon);
            mFolderIcon.requestLayout();
            mLauncher.getModelWriter().updateItemInDatabase(mFolderInfo);
        } else {
            restoreOriginalLayout();
        }
        mCellLayout.markCellsAsOccupiedForView(mFolderIcon);
    }

    private void restoreOriginalLayout() {
        if (!(mFolderIcon.getLayoutParams() instanceof CellLayoutLayoutParams lp)) {
            return;
        }
        lp.setCellX(mOriginalCellX);
        lp.setCellY(mOriginalCellY);
        lp.setTmpCellX(mOriginalCellX);
        lp.setTmpCellY(mOriginalCellY);
        lp.cellHSpan = mOriginalSpanX;
        lp.cellVSpan = mOriginalSpanY;
        lp.useTmpCoords = false;
        mFolderInfo.cellX = mOriginalCellX;
        mFolderInfo.cellY = mOriginalCellY;
        mFolderInfo.spanX = mOriginalSpanX;
        mFolderInfo.spanY = mOriginalSpanY;
        mFolderInfo.setOption(AviumLargeFolderManager.FLAG_LARGE_FOLDER, mOriginalWasLarge, null);
        AviumLargeFolderManager.syncIconState(mFolderIcon);
        mFolderIcon.requestLayout();
    }

    private void startAnimationLoop() {
        if (mLoopRunning || mClosing) return;
        mLoopRunning = true;
        mLastFrameNanos = 0L;
        if (!mFrameRateAcquired) {
            AviumFrameTiming.acquireActiveFrameRate(this);
            mFrameRateAcquired = true;
        }
        Choreographer.getInstance().postFrameCallback(mFrameCallback);
    }

    private void stopAnimationLoop() {
        if (mLoopRunning) {
            mLoopRunning = false;
            Choreographer.getInstance().removeFrameCallback(mFrameCallback);
        }
        mLastFrameNanos = 0L;
        if (mFrameRateAcquired) {
            AviumFrameTiming.releaseActiveFrameRate(this);
            mFrameRateAcquired = false;
        }
    }

    @Override
    protected void handleClose(boolean animate) {
        if (!mIsOpen) {
            return;
        }
        mClosing = true;
        mIsOpen = false;
        stopAnimationLoop();
        if (mBlurDriver != null) {
            mBlurDriver.release();
            mBlurDriver = null;
        }
        releaseFolderSurfaceOwnership();
        if (mFolderIcon != null) {
            mFolderIcon.setScaleX(1f);
            mFolderIcon.setScaleY(1f);
            mFolderIcon.setAlpha(1f);
            mFolderIcon.resetPivot();
            mFolderIcon.setAviumResizeContentBlur(0f, 1f);
        }
        mLauncher.getDragController().removeDragListener(this);
        commitOrRestoreOnClose();
        mDragLayer.removeView(this);
    }

    @Override
    protected boolean isOfType(@FloatingViewType int type) {
        return (type & TYPE_WIDGET_RESIZE_FRAME) != 0;
    }

    @Override
    public void onDragStart(DragObject dragObject, DragOptions options) {
        close(true /* animate */);
    }

    @Override
    public void onDragEnd() {
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopAnimationLoop();
        if (mBlurDriver != null) {
            mBlurDriver.release();
            mBlurDriver = null;
        }
        releaseFolderSurfaceOwnership();
        if (mFolderIcon != null) {
            mFolderIcon.setScaleX(1f);
            mFolderIcon.setScaleY(1f);
            mFolderIcon.setAlpha(1f);
            mFolderIcon.resetPivot();
            mFolderIcon.setAviumResizeContentBlur(0f, 1f);
        }
        mLauncher.getDragController().removeDragListener(this);
    }

    @Override
    public boolean onKey(View v, int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_MOVE_HOME
                || keyCode == KeyEvent.KEYCODE_MOVE_END
                || keyCode == KeyEvent.KEYCODE_PAGE_UP
                || keyCode == KeyEvent.KEYCODE_PAGE_DOWN) {
            close(false /* animate */);
            if (mFolderIcon != null) {
                mFolderIcon.requestFocus();
            }
            return true;
        }
        return false;
    }

    private static int withAlpha(int color, float alpha) {
        int a = Math.round(Color.alpha(color) * clampFloat(alpha, 0f, 1f));
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
    }

    private static int clamp(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }

    private static float clampFloat(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }
}
