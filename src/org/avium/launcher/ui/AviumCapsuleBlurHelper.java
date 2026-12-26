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
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RecordingCanvas;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import com.android.launcher3.R;
import com.android.launcher3.Utilities;
import com.android.launcher3.util.SafeCloseable;
import com.android.launcher3.util.WindowBlurState;
import com.android.launcher3.views.ActivityContext;

import java.util.concurrent.Executor;

/**
 * Hardware-accelerated real-time frosted glass capsule backdrop blur helper.
 *
 * <p>Records overlapping underlying non-ancestor views into a dedicated offscreen
 * {@link RenderNode} with {@link RenderEffect#createBlurEffect(float, float, Shader.TileMode)}
 * so foreground text and icons inside the host capsule remain razor-sharp at native subpixel
 * resolution. Falls back cleanly to a solid Monet surface fill when window blur is disabled.
 */
public final class AviumCapsuleBlurHelper {

    private static final float MIN_ACTIVE_BLUR_SIGMA_PX = 0.6f;
    private static final int MAX_BLEED_DP = 24;

    /** Global re-entrancy counter preventing nested backdrop captures across sibling capsules. */
    private static int sGlobalCaptureDepth = 0;

    private final View mHostView;
    private final RenderNode mBackdropBlurNode;
    private final Paint mGlassFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mRimStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix mSourceToHostMatrix = new Matrix();
    private final RectF mTempSourceBounds = new RectF();
    private final RectF mTempCaptureBounds = new RectF();

    private float mLastAppliedSigmaPx = -1f;
    @Nullable private RenderEffect mCachedBlurEffect;
    private boolean mCapturingBackdrop = false;

    public AviumCapsuleBlurHelper(@NonNull View hostView, @NonNull String debugName) {
        mHostView = hostView;
        mBackdropBlurNode = new RenderNode(debugName);
        mGlassFillPaint.setStyle(Paint.Style.FILL);
        mRimStrokePaint.setStyle(Paint.Style.STROKE);
    }

    /** Returns whether cross-window / capsule frosted blur is currently active for {@code ctx}. */
    public static boolean isWindowBlurEnabled(@NonNull Context ctx) {
        if (Utilities.shouldReduceWorkspaceBlurUsage(ctx)) {
            return false;
        }
        try {
            Boolean enabled = WindowBlurState.getInstance(ctx).getValue();
            return Boolean.TRUE.equals(enabled);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Registers a UI-thread observer for live cross-window blur toggle updates. */
    @Nullable
    public static SafeCloseable observeWindowBlurState(
            @NonNull Context ctx, @NonNull Runnable onChanged) {
        try {
            ActivityContext activityContext = ActivityContext.lookupContextNoThrow(ctx);
            Executor executor = activityContext != null
                    ? activityContext.getUiExecutor()
                    : ctx.getMainExecutor();
            return WindowBlurState.getInstance(ctx).forEach(executor, enabled -> {
                onChanged.run();
                return null;
            });
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Resolves an opaque dark/light Monet base color so premultiplied blur never ghosts. */
    public static int resolveBackdropBaseColor(@NonNull Context ctx) {
        int raw = Utilities.isDarkTheme(ctx)
                ? ctx.getColor(R.color.materialColorSurfaceContainerLow)
                : ctx.getColor(R.color.materialColorSurfaceContainerLowest);
        return ColorUtils.setAlphaComponent(raw, 255);
    }

    public static int withAlpha(int color, float alpha) {
        float clamped = Math.max(0f, Math.min(1f, alpha));
        return Color.argb(
                Math.round(Color.alpha(color) * clamped),
                Color.red(color),
                Color.green(color),
                Color.blue(color));
    }

    /** True while this helper is actively recording underlying views into its blur RenderNode. */
    public boolean isCapturing() {
        return mCapturingBackdrop;
    }

    /**
     * Renders real-time frosted backdrop blur clipped to {@code capsuleClipPath}, followed by
     * analytical anti-aliased Monet glass tint fill and {@code rimWidthPx} outline rim.
     */
    public void drawFrostedCapsule(
            @NonNull Canvas canvas,
            @NonNull Path capsuleClipPath,
            @NonNull Path capsuleRimPath,
            @NonNull RectF capsuleBounds,
            @Nullable View backdropRoot,
            float sigmaPx,
            float maxSigmaPx,
            boolean blurEnabled,
            float activeFillAlpha,
            float fallbackFillAlpha,
            float rimAlpha,
            float rimWidthPx) {
        if (mCapturingBackdrop || capsuleBounds.isEmpty()) {
            return;
        }

        Context ctx = mHostView.getContext();
        int surfaceHigh = ctx.getColor(R.color.materialColorSurfaceContainerHigh);
        int outlineVariant = ctx.getColor(R.color.materialColorOutlineVariant);

        boolean canDrawBackdropBlur = blurEnabled
                && sGlobalCaptureDepth == 0
                && canvas.isHardwareAccelerated()
                && mHostView.isAttachedToWindow()
                && backdropRoot != null
                && backdropRoot.isAttachedToWindow()
                && backdropRoot.getWidth() > 0
                && backdropRoot.getHeight() > 0
                && sigmaPx >= MIN_ACTIVE_BLUR_SIGMA_PX;

        if (canDrawBackdropBlur) {
            int bleed = Math.min(
                    Utilities.dpToPx(MAX_BLEED_DP),
                    Math.max(4, Math.round(sigmaPx * 1.35f)));
            int capLeft = (int) Math.floor(capsuleBounds.left) - bleed;
            int capTop = (int) Math.floor(capsuleBounds.top) - bleed;
            int capRight = (int) Math.ceil(capsuleBounds.right) + bleed;
            int capBottom = (int) Math.ceil(capsuleBounds.bottom) + bleed;
            int capWidth = Math.max(1, capRight - capLeft);
            int capHeight = Math.max(1, capBottom - capTop);

            if (mCachedBlurEffect == null || Math.abs(sigmaPx - mLastAppliedSigmaPx) >= 0.05f) {
                mLastAppliedSigmaPx = sigmaPx;
                mCachedBlurEffect = RenderEffect.createBlurEffect(
                        sigmaPx, sigmaPx, Shader.TileMode.CLAMP);
                mBackdropBlurNode.setRenderEffect(mCachedBlurEffect);
            }
            mBackdropBlurNode.setPosition(capLeft, capTop, capRight, capBottom);
            mTempCaptureBounds.set(capLeft, capTop, capRight, capBottom);

            mCapturingBackdrop = true;
            sGlobalCaptureDepth++;
            RecordingCanvas recordingCanvas = mBackdropBlurNode.beginRecording(capWidth, capHeight);
            try {
                recordingCanvas.translate(-capLeft, -capTop);
                drawBackdropIntoHostSpace(recordingCanvas, backdropRoot);
            } finally {
                mBackdropBlurNode.endRecording();
                sGlobalCaptureDepth--;
                mCapturingBackdrop = false;
            }

            int clipSave = canvas.save();
            canvas.clipPath(capsuleClipPath);
            canvas.drawRenderNode(mBackdropBlurNode);
            canvas.restoreToCount(clipSave);
        } else if (!blurEnabled && mBackdropBlurNode.hasDisplayList()) {
            mBackdropBlurNode.discardDisplayList();
        }

        float effectiveFillAlpha;
        if (canDrawBackdropBlur) {
            float progress = maxSigmaPx > MIN_ACTIVE_BLUR_SIGMA_PX
                    ? Math.max(0f, Math.min(1f, sigmaPx / maxSigmaPx))
                    : 1f;
            effectiveFillAlpha =
                    fallbackFillAlpha + (activeFillAlpha - fallbackFillAlpha) * progress;
        } else {
            effectiveFillAlpha = fallbackFillAlpha;
        }

        mGlassFillPaint.setColor(withAlpha(surfaceHigh, effectiveFillAlpha));
        canvas.drawPath(capsuleClipPath, mGlassFillPaint);

        if (rimWidthPx > 0f && rimAlpha > 0f) {
            mRimStrokePaint.setStrokeWidth(rimWidthPx);
            mRimStrokePaint.setColor(withAlpha(outlineVariant, rimAlpha));
            canvas.drawPath(capsuleRimPath, mRimStrokePaint);
        }
    }

    public void discardDisplayList() {
        if (mBackdropBlurNode.hasDisplayList()) {
            mBackdropBlurNode.discardDisplayList();
        }
    }

    public void release() {
        mCapturingBackdrop = false;
        mLastAppliedSigmaPx = -1f;
        mCachedBlurEffect = null;
        mBackdropBlurNode.setRenderEffect(null);
        if (mBackdropBlurNode.hasDisplayList()) {
            mBackdropBlurNode.discardDisplayList();
        }
    }

    private void drawBackdropIntoHostSpace(@NonNull Canvas rec, @NonNull View backdropRoot) {
        if (backdropRoot == mHostView) {
            return;
        }
        if (backdropRoot instanceof ViewGroup && isAncestorOf(backdropRoot, mHostView)) {
            drawUnderlyingDescendants(rec, (ViewGroup) backdropRoot, mHostView);
        } else {
            drawSingleViewIntoHostSpace(rec, backdropRoot);
        }
    }

    private void drawUnderlyingDescendants(
            @NonNull Canvas rec, @NonNull ViewGroup group, @NonNull View stopAtSelf) {
        int childCount = group.getChildCount();
        for (int i = 0; i < childCount; i++) {
            View child = group.getChildAt(i);
            if (child == stopAtSelf) {
                break;
            }
            if (child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0.005f) {
                continue;
            }
            if (child instanceof ViewGroup && isAncestorOf(child, stopAtSelf)) {
                drawUnderlyingDescendants(rec, (ViewGroup) child, stopAtSelf);
            } else {
                drawSingleViewIntoHostSpace(rec, child);
            }
        }
    }

    private void drawSingleViewIntoHostSpace(@NonNull Canvas rec, @NonNull View source) {
        if (source == mHostView
                || source instanceof com.android.launcher3.Workspace
                || source instanceof com.android.launcher3.Hotseat
                || source.getVisibility() != View.VISIBLE
                || source.getAlpha() <= 0.005f
                || source.getWidth() <= 0
                || source.getHeight() <= 0) {
            return;
        }

        mSourceToHostMatrix.reset();
        source.transformMatrixToGlobal(mSourceToHostMatrix);
        mHostView.transformMatrixToLocal(mSourceToHostMatrix);

        mTempSourceBounds.set(0f, 0f, source.getWidth(), source.getHeight());
        mSourceToHostMatrix.mapRect(mTempSourceBounds);
        if (!RectF.intersects(mTempSourceBounds, mTempCaptureBounds)) {
            return;
        }

        int save = rec.save();
        rec.concat(mSourceToHostMatrix);
        float alpha = source.getAlpha();
        if (alpha < 0.999f) {
            rec.saveLayerAlpha(
                    0f,
                    0f,
                    source.getWidth(),
                    source.getHeight(),
                    Math.round(alpha * 255f));
        }
        rec.translate(-source.getScrollX(), -source.getScrollY());
        source.draw(rec);
        rec.restoreToCount(save);
    }

    private static boolean isAncestorOf(@NonNull View candidateAncestor, @NonNull View descendant) {
        if (candidateAncestor == descendant) {
            return true;
        }
        ViewParent parent = descendant.getParent();
        while (parent instanceof View) {
            if (parent == candidateAncestor) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }
}
