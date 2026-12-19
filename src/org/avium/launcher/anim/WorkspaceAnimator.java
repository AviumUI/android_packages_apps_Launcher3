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
package org.avium.launcher.anim;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.view.View;

import com.android.launcher3.Launcher;
import com.android.launcher3.Workspace;
import com.android.launcher3.statehandlers.DepthController;
import com.android.launcher3.uioverrides.QuickstepLauncher;

import java.util.List;

public class WorkspaceAnimator {

    private static final float BLUR_RADIUS = 60f;
    private static final float BLUR_STEP_PX = 2f;
    private static final float WALLPAPER_DEPTH = 0.7f;
    private static final float WORKSPACE_SCALE = 0.92f;
    private static final int ANIM_DURATION = 200;

    private final Launcher mLauncher;
    private ValueAnimator mAnimator;
    private boolean mReplacingAnimator;
    private float mLastAppliedBlurRadius = 0f;
    private RenderEffect mCachedBlurEffect;
    private boolean mHardwareLayerActive;

    public WorkspaceAnimator(Launcher launcher) {
        mLauncher = launcher;
    }

    public void animate(boolean show, Runnable onEnd) {
        animate(show, onEnd, true);
    }

    public void animateBlur(boolean show, Runnable onEnd) {
        animate(show, onEnd, false);
    }

    private void animate(boolean show, Runnable onEnd, boolean scaleWorkspace) {
        Workspace<?> workspace = mLauncher.getWorkspace();
        if (workspace == null) return;

        if (mAnimator != null && mAnimator.isRunning()) {
            mReplacingAnimator = true;
            mAnimator.cancel();
            mReplacingAnimator = false;
        }

        float targetScale = show ? WORKSPACE_SCALE : 1f;
        float startScale = workspace.getScaleX();
        float targetDepth = show ? WALLPAPER_DEPTH : 0f;

        setBlurTargetHardwareLayer(true);
        setEarlyWakeup(true);

        mAnimator = ValueAnimator.ofFloat(0f, 1f);
        ValueAnimator animator = mAnimator;
        final boolean[] cancelled = {false};
        mAnimator.setDuration(ANIM_DURATION);
        mAnimator.setInterpolator(new android.view.animation.DecelerateInterpolator());
        mAnimator.addUpdateListener(anim -> {
            float fraction = anim.getAnimatedFraction();
            if (scaleWorkspace) {
                float scale = startScale + (targetScale - startScale) * fraction;
                workspace.setScaleX(scale);
                workspace.setScaleY(scale);
            }

            float depth = show ? (targetDepth * fraction) : (WALLPAPER_DEPTH * (1f - fraction));
            setWallpaperDepth(depth);

            float blurRadius = show ? (BLUR_RADIUS * fraction) : (BLUR_RADIUS * (1f - fraction));
            applyBlur(blurRadius);
        });

        mAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled[0] = true;
                if (!mReplacingAnimator) {
                    setEarlyWakeup(false);
                    resetWorkspaceEffects(workspace, scaleWorkspace);
                }
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (mAnimator == animator) {
                    mAnimator = null;
                }
                if (cancelled[0]) {
                    return;
                }
                setEarlyWakeup(false);
                if (!show) {
                    resetWorkspaceEffects(workspace, scaleWorkspace);
                } else {
                    setBlurTargetHardwareLayer(false);
                }
                if (onEnd != null) {
                    onEnd.run();
                }
            }
        });

        mAnimator.start();
    }

    public void cancel() {
        if (mAnimator != null && mAnimator.isRunning()) {
            mAnimator.cancel();
        }
    }

    private void resetWorkspaceEffects(Workspace<?> workspace, boolean resetScale) {
        if (resetScale) {
            workspace.setScaleX(1f);
            workspace.setScaleY(1f);
        }
        applyBlur(0f);
        setBlurTargetHardwareLayer(false);
        setWallpaperDepth(0f);
    }

    private void setBlurTargetHardwareLayer(boolean enabled) {
        if (mHardwareLayerActive == enabled) {
            return;
        }
        List<View> blurTargets = mLauncher.getDepthBlurTargets();
        if (blurTargets == null || blurTargets.isEmpty()) {
            mHardwareLayerActive = false;
            return;
        }
        int layerType = enabled ? View.LAYER_TYPE_HARDWARE : View.LAYER_TYPE_NONE;
        for (View target : blurTargets) {
            if (target != null) {
                target.setLayerType(layerType, null);
            }
        }
        mHardwareLayerActive = enabled;
    }

    private void setEarlyWakeup(boolean enabled) {
        if (mLauncher instanceof QuickstepLauncher) {
            DepthController depthController = ((QuickstepLauncher) mLauncher).getDepthController();
            if (depthController != null) {
                depthController.setEarlyWakeup(enabled);
            }
        }
    }

    private void setWallpaperDepth(float depth) {
        if (mLauncher instanceof QuickstepLauncher) {
            QuickstepLauncher quickstepLauncher = (QuickstepLauncher) mLauncher;
            DepthController depthController = quickstepLauncher.getDepthController();
            if (depthController != null) {
                depthController.stateDepth.setValue(depth);
            }
        }
    }

    private void applyBlur(float blurRadius) {
        List<View> blurTargets = mLauncher.getDepthBlurTargets();
        if (blurTargets == null || blurTargets.isEmpty()) return;

        float quantized = blurRadius < 1f
                ? 0f
                : Math.min(BLUR_RADIUS, Math.round(blurRadius / BLUR_STEP_PX) * BLUR_STEP_PX);
        if (quantized == mLastAppliedBlurRadius) {
            return;
        }
        mLastAppliedBlurRadius = quantized;

        if (quantized <= 0f) {
            mCachedBlurEffect = null;
        } else {
            mCachedBlurEffect = RenderEffect.createBlurEffect(
                    quantized, quantized, Shader.TileMode.CLAMP);
        }

        for (View target : blurTargets) {
            if (target != null) {
                target.setRenderEffect(mCachedBlurEffect);
            }
        }
    }
}
