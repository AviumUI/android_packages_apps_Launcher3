/*
 * Copyright (C) 2022 The Android Open Source Project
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
package com.android.quickstep.util;

import static android.os.Trace.TRACE_TAG_APP;

import android.app.WallpaperManager;
import android.content.Context;
import android.gui.EarlyWakeupInfo;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.os.Trace;
import android.util.FloatProperty;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.android.app.animation.Interpolators;
import com.android.launcher3.Flags;
import com.android.launcher3.R;
import com.android.launcher3.Utilities;
import com.android.launcher3.anim.AnimatedFloat;
import com.android.launcher3.statehandlers.BaseDepthController;
import com.android.launcher3.statemanager.BaseState;
import com.android.launcher3.statemanager.StatefulContainer;
import com.android.launcher3.util.ListenableRef;
import com.android.launcher3.util.MultiPropertyFactory;
import com.android.launcher3.util.MultiPropertyFactory.MultiProperty;
import com.android.systemui.shared.system.BlurUtils;

import org.avium.motion.blur.AviumBlurFocusCurve;
import org.avium.motion.blur.AviumBlurPresets;
import org.avium.motion.blur.AviumChoreographerBlurDriver;

/**
 * Utility class for applying depth effect.
 * @param <STATE> state associated with the container.
 * @param <CONTAINER> the StatefulContainer.
 */
public class BaseDepthControllerImpl<
        STATE extends BaseState<STATE>,
        CONTAINER extends Context & StatefulContainer<STATE>> implements BaseDepthController {

    // Includes both Wallpaper Zoom and Blur
    private static final FloatProperty<BaseDepthControllerImpl<?, ?>> DEPTH =
            new FloatProperty<>("depth") {
                @Override
                public void setValue(BaseDepthControllerImpl depthController, float depth) {
                    depthController.setDepth(depth);
                }

                @Override
                public Float get(BaseDepthControllerImpl depthController) {
                    return depthController.mDepth;
                }
            };

    private static final int DEPTH_INDEX_STATE_TRANSITION = 0;
    private static final int DEPTH_INDEX_WIDGET = 1;
    private static final int DEPTH_INDEX_FOLDER = 2;
    private static final int DEPTH_INDEX_OVERLAY = 3;
    private static final int DEPTH_INDEX_COUNT = 4;

    private static final int ZOOM_INDEX_FOLDER = 0;
    private static final int ZOOM_INDEX_COUNT = 1;

    // b/291401432
    protected static final String TAG = "BaseDepthController";
    private static final boolean DEBUG = false;

    protected final CONTAINER mContainer;
    /** Property to set the depth for state transition. */
    public final MultiProperty stateDepth;
    /** Property to set the depth for widget picker. */
    public final MultiProperty widgetDepth;
    /** Property to set the depth for big folder expansion. */
    public final MultiProperty folderDepth;
    /** Property to set the depth for floating home overlays (e.g. Edge Letter Index). */
    public final MultiProperty indexOverlayDepth;
    /** Property to set just the wallpaper zoom for folder expansion. */
    public final MultiProperty folderZoom;

    /**
     * Blur radius when completely zoomed out, in pixels.
     */
    protected final int mMaxBlurRadius;
    protected final WallpaperManager mWallpaperManager;
    protected boolean mCrossWindowBlursEnabled;

    /**
     * Ratio from 0 to 1, where 0 is fully zoomed out, and 1 is zoomed in.
     *
     * @see android.service.wallpaper.WallpaperService.Engine#onZoomChanged(float)
     */
    private float mDepth;
    // Used just for animating wallpaper zoom without affecting blur.
    private final AnimatedFloat mWallpaperZoomOnly = new AnimatedFloat(this::applyDepthAndBlur);

    protected SurfaceControl mBaseSurface;
    protected SurfaceControl mBaseSurfaceOverride;
    // May be temporarily null while the container is being created, in which case all blur
    // requests will be applied immediately rather than synced to the RenderThread. This shouldn't
    // really happen in practice since we won't apply blur until the container is interactive.
    @Nullable protected SurfaceTransactionApplier mSurfaceTransactionApplier;

    // Hints that there is potentially content behind container and that we shouldn't optimize by
    // marking the container surface as opaque.  Only used in certain container states.
    private boolean mHasContentBehindContainer;

    /** Pause blur but allow transparent, can be used when launch something behind the container. */
    protected boolean mPauseBlurs;

    /**
     * Last blur value, in pixels, that was applied.
     */
    protected int mCurrentBlur;
    /**
     * If we requested early wake-up offsets to SurfaceFlinger.
     */
    protected boolean mInEarlyWakeUp;

    protected boolean mWaitingOnSurfaceValidity;

    private SurfaceControl mBlurSurface = null;
    /**
     * Info for early wakeup requests to SurfaceFlinger.
     */
    private final EarlyWakeupInfo mEarlyWakeupInfo = new EarlyWakeupInfo();

    /** Shared 120Hz async blur driver unified with AviumShade (Control Center & Notifications). */
    private final AviumChoreographerBlurDriver mAsyncBlurDriver;
    protected float mCurrentLinearBlurExact;
    protected float mCurrentBlurExact;
    protected float mCurrentBlurScrimAlpha;
    private float mCommittedAsyncBlurDepth = -1f;
    private float mGestureOverviewBlurFraction = -1f;
    private static final float OVERLAY_WALLPAPER_ZOOM_MAX = 0.125f;
    private boolean mPendingIsSurfaceOpaque;
    private boolean mLastAppliedOpaque;
    private float mLastAppliedWallpaperZoom = -1f;

    public BaseDepthControllerImpl(CONTAINER container, ListenableRef<Boolean> blurState) {
        mContainer = container;
        mCrossWindowBlursEnabled = blurState.getValue();
        mMaxBlurRadius = container.getResources().getDimensionPixelSize(
                R.dimen.max_depth_blur_radius_enhanced);
        mWallpaperManager = container.getSystemService(WallpaperManager.class);

        MultiPropertyFactory<BaseDepthControllerImpl<?, ?>> depthProperty =
                new MultiPropertyFactory<>(this, DEPTH, DEPTH_INDEX_COUNT, Float::max);
        stateDepth = depthProperty.get(DEPTH_INDEX_STATE_TRANSITION);
        widgetDepth = depthProperty.get(DEPTH_INDEX_WIDGET);
        folderDepth = depthProperty.get(DEPTH_INDEX_FOLDER);
        indexOverlayDepth = depthProperty.get(DEPTH_INDEX_OVERLAY);

        if (Flags.enableExpressiveFolderExpansion()) {
            MultiPropertyFactory<AnimatedFloat> folderZoomFactory =
                    new MultiPropertyFactory<>(mWallpaperZoomOnly, AnimatedFloat.VALUE,
                            ZOOM_INDEX_COUNT, Float::max);
            folderZoom = folderZoomFactory.get(ZOOM_INDEX_FOLDER);
        } else {
            folderZoom = null;
        }

        mEarlyWakeupInfo.token = new Binder();
        mEarlyWakeupInfo.trace = BaseDepthControllerImpl.class.getName();

        mAsyncBlurDriver = new AviumChoreographerBlurDriver(
                AviumBlurPresets.BLUR_IN,
                AviumBlurPresets.BLUR_OUT,
                AviumBlurPresets.SCRIM_IN,
                AviumBlurPresets.SCRIM_OUT,
                this::onAsyncBlurFrame);

        mContainer.closeOnDestroy(blurState.forEach(mContainer.getUiExecutor(), blurEnabled -> {
            if (mCrossWindowBlursEnabled == blurEnabled) {
                return null;
            }
            Log.d(TAG, "onBlurStateChanged - blurEnabled: " + blurEnabled);
            mCrossWindowBlursEnabled = blurEnabled;
            applyDepthAndBlur();
            return null;
        }));
    }

    @Override
    public MultiProperty getStateDepth() {
        return stateDepth;
    }

    @Override
    public MultiProperty getWidgetDepth() {
        return widgetDepth;
    }

    @Override
    public MultiProperty getOverlayDepth() {
        return indexOverlayDepth;
    }

    @Override
    public MultiProperty getFolderZoom() {
        return folderZoom;
    }

    /**
     * Sets the applier to use for syncing surface transactions to the RenderThread.
     *
     * @param surfaceTransactionApplier created in container to be in sync with the other Surface
     *                                  transactions e.g. in RecentsView.
     */
    public void setSurfaceTransactionApplier(
            @Nullable SurfaceTransactionApplier surfaceTransactionApplier) {
        mSurfaceTransactionApplier = surfaceTransactionApplier;
    }

    public void setHasContentBehindContainer(boolean hasContentBehindContainer) {
        mHasContentBehindContainer = hasContentBehindContainer;
    }

    public void pauseBlursOnWindows(boolean pause) {
        if (mPauseBlurs == pause) {
            return;
        }
        mPauseBlurs = pause;
        applyDepthAndBlur();
    }

    /**
     * Returns whether blur should currently be applied.
     */
    @VisibleForTesting
    public boolean shouldBlur() {
        boolean hasOpaqueBg = mContainer.getScrimView().isFullyOpaque();
        return mCrossWindowBlursEnabled && !hasOpaqueBg && !mPauseBlurs;
    }

    protected void onInvalidSurface() { }

    protected void applyDepthAndBlur() {
        applyDepthAndBlur(
                null,
                /* applyTransactionImmediately */ false,
                /* snapAsyncBlur */ false,
                /* skipSimilarBlur */ true);
    }

    /**
     * Applies depth and blur to the container.
     *
     * @param surfaceTransaction optional SurfaceTransaction to apply the blur to.
     * @param applyTransactionImmediately whether to apply the surface transaction immediately
     *        rather than deferring to the RenderThread applier.
     * @param snapAsyncBlur whether to snap blur directly without running the async chase spring.
     * @param skipSimilarBlur whether to skip applying blur if the change is minimal.
     */
    private void applyDepthAndBlur(@Nullable SurfaceTransaction surfaceTransaction,
            boolean applyTransactionImmediately, boolean snapAsyncBlur, boolean skipSimilarBlur) {

        syncWallpaperZoom(/* force */ false);

        if (!BlurUtils.supportsBlursOnWindows()) {
            mAsyncBlurDriver.snapSilently(0f, 0f);
            mCurrentBlur = 0;
            mCurrentLinearBlurExact = 0f;
            mCurrentBlurExact = 0f;
            mCurrentBlurScrimAlpha = 0f;
            applySurfaceTransaction(surfaceTransaction, /* applyImmediately */ true);
            clearWorkspaceDepthTargets();
            return;
        }
        if (mBaseSurface == null) {
            Log.d(TAG, "mSurface is null and mCurrentBlur is: " + mCurrentBlur);
            mAsyncBlurDriver.snapSilently(0f, 0f);
            mCurrentBlur = 0;
            mCurrentLinearBlurExact = 0f;
            mCurrentBlurExact = 0f;
            mCurrentBlurScrimAlpha = 0f;
            applySurfaceTransaction(surfaceTransaction, /* applyImmediately */ true);
            clearWorkspaceDepthTargets();
            return;
        }
        if (!mBaseSurface.isValid()) {
            Log.d(TAG, "mSurface is not valid");
            mWaitingOnSurfaceValidity = true;
            mAsyncBlurDriver.snapSilently(0f, 0f);
            mCurrentBlur = 0;
            mCurrentLinearBlurExact = 0f;
            mCurrentBlurExact = 0f;
            mCurrentBlurScrimAlpha = 0f;
            applySurfaceTransaction(surfaceTransaction, /* applyImmediately */ true);
            clearWorkspaceDepthTargets();
            onInvalidSurface();
            return;
        }
        mWaitingOnSurfaceValidity = false;
        boolean hasOpaqueBg = mContainer.getScrimView().isFullyOpaque();
        boolean isSurfaceOpaque = !mHasContentBehindContainer && hasOpaqueBg && !mPauseBlurs;
        mPendingIsSurfaceOpaque = isSurfaceOpaque;
        // Priority: live gesture-coupled Overview curve > max(state blur depth, overlay depth).
        // Interactive workspace states (e.g. SPRING_LOADED, EDIT_MODE) retain mDepth for subtle
        // wallpaper zoom while resolving state blur depth to 0f so desktop drags never blur icons
        // or wallpaper, and active overlays (open Folder, Edge Letter Index, Widget depth) are
        // never clobbered by Home reveal commits.
        float blurAmount;
        if (mGestureOverviewBlurFraction >= 0f) {
            blurAmount = mGestureOverviewBlurFraction;
        } else {
            float resolvedStateDepth =
                    mCommittedAsyncBlurDepth >= 0f
                            ? mCommittedAsyncBlurDepth
                            : getBlurStateDepth();
            float effectiveDepth = Math.max(resolvedStateDepth, getActiveOverlayDepth());
            blurAmount = mapDepthToBlur(effectiveDepth);
        }
        boolean allowBlur = shouldBlur();
        float targetBlurPx = allowBlur ? (blurAmount * mMaxBlurRadius) : 0f;
        float targetScrim = allowBlur ? blurAmount : 0f;

        if (!snapAsyncBlur && allowBlur && canRunAsyncBlur()) {
            // Attach to ScrimView (a real drawing view, not WILL_NOT_DRAW LauncherRootView) so
            // Android DVRR keeps the display locked at active peak 120Hz across the full tail.
            View hostView = mContainer.getScrimView() != null
                    ? mContainer.getScrimView() : mContainer.getRootView();
            mAsyncBlurDriver.attachHostView(hostView);
            if (surfaceTransaction != null) {
                // Hand off the currently active blur radius atomically inside the surface
                // transition transaction (e.g. removing Overview Blur leash -> restoring
                // mBaseSurface) without snapping the running 120Hz chase spring to zero.
                applyResolvedBlur(
                        surfaceTransaction,
                        applyTransactionImmediately,
                        mCurrentBlur,
                        isSurfaceOpaque,
                        mAsyncBlurDriver.isChasing()
                                || (mCurrentBlur > 0 && mCurrentBlur < mMaxBlurRadius));
            }
            mAsyncBlurDriver.setTargets(targetBlurPx, targetScrim);
            if (!mAsyncBlurDriver.isChasing()
                    && surfaceTransaction == null
                    && (!skipSimilarBlur || isSurfaceOpaque != mLastAppliedOpaque)) {
                mCurrentLinearBlurExact = targetBlurPx;
                float shapedBlur = AviumBlurFocusCurve.mapWindowBlurRadius(
                        targetBlurPx, mMaxBlurRadius);
                mCurrentBlurExact = shapedBlur;
                mCurrentBlurScrimAlpha = targetScrim;
                applyResolvedBlur(
                        null,
                        applyTransactionImmediately,
                        Math.round(shapedBlur),
                        isSurfaceOpaque,
                        false);
            }
            return;
        }

        mAsyncBlurDriver.snapSilently(targetBlurPx, targetScrim);
        mCurrentLinearBlurExact = targetBlurPx;
        syncWallpaperZoom(/* force */ false);
        float shapedBlur = allowBlur
                ? AviumBlurFocusCurve.mapWindowBlurRadius(targetBlurPx, mMaxBlurRadius)
                : 0f;
        mCurrentBlurExact = shapedBlur;
        mCurrentBlurScrimAlpha = targetScrim;
        int previousBlur = mCurrentBlur;
        int newBlur = Math.round(shapedBlur);
        int delta = Math.abs(newBlur - previousBlur);
        if (skipSimilarBlur && surfaceTransaction == null && delta < Utilities.dpToPx(1)
                && newBlur != 0 && previousBlur != 0 && blurAmount != 1f
                && isSurfaceOpaque == mLastAppliedOpaque) {
            if (DEBUG) {
                SurfaceControl blurSurface = mBlurSurface != null ? mBlurSurface : mBaseSurface;
                Log.v(TAG, "Skipping small blur delta. newBlur: " + newBlur + " previousBlur: "
                        + previousBlur + " delta: " + delta + " surface: " + blurSurface);
            }
            return;
        }
        applyResolvedBlur(
                surfaceTransaction,
                applyTransactionImmediately,
                newBlur,
                isSurfaceOpaque,
                blurAmount > 0 && blurAmount < 1);
    }

    private void syncWallpaperZoom(boolean force) {
        View rootView = mContainer.getRootView();
        IBinder windowToken = rootView != null ? rootView.getWindowToken() : null;
        if (windowToken == null) {
            return;
        }
        float stateAndWidgetZoom = Math.max(stateDepth.getValue(), widgetDepth.getValue());
        float expressiveFolderZoom =
                Flags.enableExpressiveFolderExpansion() ? mWallpaperZoomOnly.value : 0f;
        float asyncBlurFraction =
                (mMaxBlurRadius > 0)
                        ? Utilities.boundToRange(
                                mCurrentLinearBlurExact / (float) mMaxBlurRadius, 0f, 1f)
                        : 0f;
        float overlayZoom = asyncBlurFraction * OVERLAY_WALLPAPER_ZOOM_MAX;
        float targetZoom =
                Utilities.boundToRange(
                        Math.max(stateAndWidgetZoom, Math.max(expressiveFolderZoom, overlayZoom)),
                        0f,
                        1f);
        if (!force
                && mLastAppliedWallpaperZoom >= 0f
                && Math.abs(targetZoom - mLastAppliedWallpaperZoom) < 0.0015f
                && targetZoom > 0f
                && targetZoom < 1f) {
            return;
        }
        mLastAppliedWallpaperZoom = targetZoom;
        mWallpaperManager.setWallpaperZoomOut(windowToken, targetZoom);
    }

    @Override
    public void commitAsyncBlurTargetDepth(float depth) {
        float clamped = sanitizeCommittedStateBlurDepth(Utilities.boundToRange(depth, 0f, 1f));
        if (Float.compare(mCommittedAsyncBlurDepth, clamped) == 0) {
            return;
        }
        mCommittedAsyncBlurDepth = clamped;
        applyDepthAndBlur();
    }

    protected float getBlurStateDepth() {
        return stateDepth.getValue();
    }

    protected float sanitizeCommittedStateBlurDepth(float depth) {
        return depth;
    }

    protected float getActiveOverlayDepth() {
        return Math.max(
                widgetDepth.getValue(),
                Math.max(folderDepth.getValue(), indexOverlayDepth.getValue()));
    }

    @Override
    public void clearAsyncBlurTargetOverride() {
        if (mCommittedAsyncBlurDepth < 0f) {
            return;
        }
        mCommittedAsyncBlurDepth = -1f;
        applyDepthAndBlur();
    }

    @Override
    public void setGestureOverviewBlurFraction(float fraction) {
        float clamped = Utilities.boundToRange(fraction, 0f, 1f);
        if (Float.compare(mGestureOverviewBlurFraction, clamped) == 0) {
            return;
        }
        mGestureOverviewBlurFraction = clamped;
        applyDepthAndBlur();
    }

    @Override
    public void clearGestureOverviewBlurFraction() {
        if (mGestureOverviewBlurFraction < 0f) {
            return;
        }
        mGestureOverviewBlurFraction = -1f;
        applyDepthAndBlur();
    }

    @Override
    public void seedAsyncBlurFromDepthIfIdle(float depth) {
        if (mAsyncBlurDriver.isChasing() || mCurrentLinearBlurExact > 0.5f || !shouldBlur()) {
            return;
        }
        float blurAmount = mapDepthToBlur(Utilities.boundToRange(depth, 0f, 1f));
        float seedRadius = blurAmount * mMaxBlurRadius;
        if (seedRadius <= 0f) {
            return;
        }
        mAsyncBlurDriver.snapSilently(seedRadius, blurAmount);
        mCurrentLinearBlurExact = seedRadius;
        mCurrentBlurExact = AviumBlurFocusCurve.mapWindowBlurRadius(seedRadius, mMaxBlurRadius);
        mCurrentBlurScrimAlpha = blurAmount;
    }

    protected boolean isGestureOverviewBlurActive() {
        return mGestureOverviewBlurFraction >= 0f;
    }

    protected boolean canRunAsyncBlur() {
        if (Looper.myLooper() == null) {
            return false;
        }
        View rootView = mContainer.getRootView();
        return rootView != null && rootView.isAttachedToWindow();
    }

    private void onAsyncBlurFrame(float radiusPx, float scrimAlpha, boolean isChasing) {
        if (!BlurUtils.supportsBlursOnWindows() || mBaseSurface == null || !mBaseSurface.isValid()) {
            mAsyncBlurDriver.snapSilently(0f, 0f);
            mCurrentLinearBlurExact = 0f;
            mCurrentBlurExact = 0f;
            mCurrentBlurScrimAlpha = 0f;
            return;
        }
        boolean allowBlur = shouldBlur();
        float linearBlur = allowBlur ? Math.max(0f, radiusPx) : 0f;
        float exactBlur = allowBlur
                ? AviumBlurFocusCurve.mapWindowBlurRadius(linearBlur, mMaxBlurRadius)
                : 0f;
        int newBlur = Math.round(exactBlur);
        float newScrim = allowBlur ? scrimAlpha : 0f;
        boolean linearBlurChanged = Math.abs(linearBlur - mCurrentLinearBlurExact) >= 0.12f
                || (!isChasing && linearBlur != mCurrentLinearBlurExact);
        boolean exactBlurChanged = Math.abs(exactBlur - mCurrentBlurExact) >= 0.08f
                || (!isChasing && exactBlur != mCurrentBlurExact);
        boolean scrimChanged = Math.abs(newScrim - mCurrentBlurScrimAlpha) >= 0.002f
                || (!isChasing && newScrim != mCurrentBlurScrimAlpha);
        mCurrentLinearBlurExact = linearBlur;
        mCurrentBlurExact = exactBlur;
        mCurrentBlurScrimAlpha = newScrim;
        syncWallpaperZoom(/* force */ !isChasing);
        if (isChasing && newBlur == mCurrentBlur && !scrimChanged && !exactBlurChanged
                && !linearBlurChanged
                && mPendingIsSurfaceOpaque == mLastAppliedOpaque) {
            // Keep ScrimView's DVRR frame-rate vote active while chasing so VRR never drops
            // from 120Hz to 60Hz during the gentle asymptotic tail.
            View scrim = mContainer.getScrimView();
            if (scrim != null) {
                scrim.invalidate();
            }
            return;
        }
        boolean wantsEarlyWakeUp = isChasing || (newBlur > 0 && newBlur < mMaxBlurRadius);
        applyResolvedBlur(
                null,
                /* applyImmediately */ false,
                newBlur,
                mPendingIsSurfaceOpaque,
                wantsEarlyWakeUp);
    }

    private void applyResolvedBlur(
            @Nullable SurfaceTransaction surfaceTransaction,
            boolean applyImmediately,
            int newBlur,
            boolean isSurfaceOpaque,
            boolean wantsEarlyWakeUp) {
        SurfaceControl blurSurface = mBlurSurface != null ? mBlurSurface : mBaseSurface;
        if (blurSurface == null || !blurSurface.isValid()) {
            return;
        }
        mCurrentBlur = newBlur;
        mLastAppliedOpaque = isSurfaceOpaque;
        Log.v(TAG, "Applying blur: " + mCurrentBlur + " to " + blurSurface + " applyImmediately: "
                + applyImmediately);

        if (surfaceTransaction == null) {
            surfaceTransaction = new SurfaceTransaction();
        }

        surfaceTransaction.forSurface(blurSurface)
                .setBackgroundBlurRadius(mCurrentBlur)
                .setOpaque(isSurfaceOpaque);
        // Set early wake-up flags when we know we're executing an expensive operation, this way
        // SurfaceFlinger will adjust its internal offsets to avoid jank.
        if (wantsEarlyWakeUp && !mInEarlyWakeUp) {
            setEarlyWakeup(surfaceTransaction.getTransaction(), true);
        } else if (!wantsEarlyWakeUp && mInEarlyWakeUp) {
            setEarlyWakeup(surfaceTransaction.getTransaction(), false);
        }

        applySurfaceTransaction(surfaceTransaction, applyImmediately);

        onDepthAndBlurApplied();
    }

    protected void releaseAsyncBlur() {
        mAsyncBlurDriver.release();
    }

    protected boolean isAsyncBlurChasing() {
        return mAsyncBlurDriver.isChasing();
    }

    private void applySurfaceTransaction(@Nullable SurfaceTransaction surfaceTransaction,
            boolean applyImmediately) {
        if (surfaceTransaction == null) {
            return;
        }
        if (applyImmediately || mSurfaceTransactionApplier == null) {
            Log.d(TAG, "Applying blur immediately, mSurfaceTransactionApplier is null? "
                    + (mSurfaceTransactionApplier == null));
            surfaceTransaction.getTransaction().apply();
        } else {
            mSurfaceTransactionApplier.scheduleApply(surfaceTransaction);
        }
    }

    protected void clearWorkspaceDepthTargets() {}

    protected void onDepthAndBlurApplied() {}

    /**
     * Sets the early wakeup state.
     *
     * @param inEarlyWakeUp whether SurfaceFlinger's early wakeup timing should be active.
     */
    @Override
    public void setEarlyWakeup(boolean inEarlyWakeUp) {
        if (mInEarlyWakeUp == inEarlyWakeUp) {
            return;
        }
        try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
            setEarlyWakeup(transaction, inEarlyWakeUp);
            transaction.apply();
        }
    }

    /**
     * Sets the early wakeup state.
     *
     * @param transaction transaction to apply to.
     * @param start whether to start or end the early wakeup.
     */
    protected void setEarlyWakeup(@NonNull SurfaceControl.Transaction transaction, boolean start) {
        if (mInEarlyWakeUp == start) {
            return;
        }
        Log.d(TAG, "setEarlyWakeup: " + start);
        if (start) {
            Trace.instantForTrack(TRACE_TAG_APP, TAG, "notifyRendererForGpuLoadUp");
            mContainer.getRootView().getViewRootImpl().notifyRendererForGpuLoadUp("applyBlur");
            mContainer.getRootView().getViewRootImpl().notifyRendererOfExpensiveFrame("applyBlur");
            transaction.setEarlyWakeupStart(mEarlyWakeupInfo);
        } else {
            transaction.setEarlyWakeupEnd(mEarlyWakeupInfo);
        }
        mInEarlyWakeUp = start;
    }

    private void setDepth(float depth) {
        depth = Utilities.boundToRange(depth, 0, 1);
        // Depth of the container state we are in or transitioning to.
        float targetStateDepth = mContainer.getStateManager().getState().getDepth(mContainer);

        float depthF;
        if (depth == targetStateDepth) {
            // Always apply the target state depth.
            depthF = depth;
        } else {
            // Round out the depth to dedupe frequent, non-perceptable updates
            int depthI = (int) (depth * 256);
            depthF = depthI / 256f;
        }
        if (Float.compare(mDepth, depthF) == 0) {
            return;
        }
        mDepth = depthF;
        applyDepthAndBlur();
    }

    /**
     * Sets the lowest surface that should not be blurred.
     * <p>
     * Blur is applied to below {@link #mBaseSurfaceOverride}. When set to {@code null}, blur is
     * applied to below {@link #mBaseSurface}.
     * </p>
     */
    public void setBaseSurfaceOverride(@Nullable SurfaceControl baseSurfaceOverride,
            boolean applyOnDraw) {
        if (mBaseSurfaceOverride != baseSurfaceOverride) {
            boolean applyImmediately = mBaseSurfaceOverride != null && baseSurfaceOverride == null
                    && !applyOnDraw;
            mBaseSurfaceOverride = baseSurfaceOverride;
            Log.d(TAG, "setBaseSurfaceOverride: applying blur behind leash " + baseSurfaceOverride);
            SurfaceTransaction transaction = setupBlurSurface(null);
            applyDepthAndBlur(
                    transaction,
                    applyImmediately,
                    /* snapAsyncBlur */ false,
                    /* skipSimilarBlur */ false);
        }
    }

    private @Nullable SurfaceTransaction setupBlurSurface(
            @Nullable SurfaceTransaction surfaceTransaction) {

        if (mBaseSurface != null && mBaseSurfaceOverride != null) {
            if (surfaceTransaction == null) {
                surfaceTransaction = new SurfaceTransaction();
            }
            surfaceTransaction.forSurface(mBaseSurface).setBackgroundBlurRadius(0).setOpaque(false);
            if (mBlurSurface == null) {
                mBlurSurface = new SurfaceControl.Builder()
                        .setName("Overview Blur")
                        .setHidden(false)
                        .build();
                Log.d(TAG,
                        "setupBlurSurface: creating Overview Blur surface " + mBlurSurface);
                Log.d(TAG, "setupBlurSurface: reparenting " + mBlurSurface + " to " + mBaseSurface);
            }
            surfaceTransaction.forSurface(mBlurSurface).reparent(mBaseSurface);
            surfaceTransaction.forSurface(mBlurSurface).setRelativeLayer(mBaseSurfaceOverride, -1);
            Log.d(TAG, "setupBlurSurface: relayering to leash " + mBaseSurfaceOverride);
        } else if (mBlurSurface != null) {
            Log.d(TAG, "setupBlurSurface: removing blur surface " + mBlurSurface);
            if (surfaceTransaction == null) {
                surfaceTransaction = new SurfaceTransaction();
            }
            surfaceTransaction.forSurface(mBlurSurface).setRemove();
            mBlurSurface = null;
        }
        return surfaceTransaction;
    }

    private @Nullable SurfaceTransaction clearBlurOnSurface(
            @Nullable SurfaceTransaction surfaceTransaction, @Nullable SurfaceControl surface) {
        if (surface == null || !surface.isValid()) {
            return surfaceTransaction;
        }
        if (surfaceTransaction == null) {
            surfaceTransaction = new SurfaceTransaction();
        }
        surfaceTransaction.forSurface(surface).setBackgroundBlurRadius(0).setOpaque(false);
        return surfaceTransaction;
    }

    /**
     * Sets the specified app target surface to apply the blur to.
     */
    protected void setBaseSurface(SurfaceControl baseSurface) {
        if (mBaseSurface != baseSurface || mWaitingOnSurfaceValidity) {
            SurfaceControl previousBaseSurface = mBaseSurface;
            if (baseSurface == null) {
                mBaseSurfaceOverride = null;
            }
            mBaseSurface = baseSurface;
            Log.d(TAG, "setSurface:\n\tmWaitingOnSurfaceValidity: " + mWaitingOnSurfaceValidity
                    + "\n\tmBaseSurface: " + mBaseSurface);
            SurfaceTransaction transaction = clearBlurOnSurface(null, previousBaseSurface);
            transaction = setupBlurSurface(transaction);
            if (mBaseSurface == null) {
                mWaitingOnSurfaceValidity = false;
                mAsyncBlurDriver.snapSilently(0f, 0f);
                mCurrentBlur = 0;
                mCurrentLinearBlurExact = 0f;
                mCurrentBlurExact = 0f;
                mCurrentBlurScrimAlpha = 0f;
                applySurfaceTransaction(transaction, /* applyImmediately */ true);
                clearWorkspaceDepthTargets();
                return;
            }
            applyDepthAndBlur(
                    transaction,
                    /* applyTransactionImmediately */ false,
                    /* snapAsyncBlur */ false,
                    /* skipSimilarBlur */ false);
        }
    }

    /**
     * Maps depth values to blur amounts as a percentage of the max blur.
     * The blur percentage grows linearly with depth, and maxes out at 30% depth.
     */
    private static float mapDepthToBlur(float depth) {
        // Align 100% blur exactly with AllApps bottomSheetDepth (0.33f) so close swipes respond
        // immediately with zero initial deadzone.
        return Interpolators.clampToProgress(depth, 0f, 0.33f);
    }
}