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
import android.animation.ObjectAnimator;
import android.view.View;
import android.view.animation.PathInterpolator;

import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;

import org.avium.launcher.theme.AviumMotionSpecs;

public class OverlayAnimator {

    private static final int EFFECTS_DURATION_MS = 180;
    private static final PathInterpolator EFFECTS_INTERPOLATOR =
            new PathInterpolator(0.2f, 0f, 0f, 1f);

    private ObjectAnimator mAlphaAnim;
    private SpringAnimation mTranslationXAnim;
    private SpringAnimation mScaleXAnim;
    private SpringAnimation mScaleYAnim;

    public void animate(View overlay, boolean show, boolean isLeftEdge, Runnable onHideEnd) {
        cancel();

        float slidePx = 28f * overlay.getResources().getDisplayMetrics().density;
        float hiddenOffset = isLeftEdge ? -slidePx : slidePx;

        if (show) {
            overlay.setVisibility(View.VISIBLE);
            overlay.setAlpha(0f);
            overlay.setTranslationX(hiddenOffset);
            overlay.setScaleX(0.94f);
            overlay.setScaleY(0.94f);
        }

        float targetAlpha = show ? 1f : 0f;
        float targetTx = show ? 0f : hiddenOffset;
        float targetScale = show ? 1f : 0.94f;

        mAlphaAnim = ObjectAnimator.ofFloat(overlay, View.ALPHA, overlay.getAlpha(), targetAlpha);
        mAlphaAnim.setDuration(EFFECTS_DURATION_MS);
        mAlphaAnim.setInterpolator(EFFECTS_INTERPOLATOR);
        if (!show) {
            mAlphaAnim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    overlay.setVisibility(View.GONE);
                    overlay.setTranslationX(0f);
                    overlay.setScaleX(1f);
                    overlay.setScaleY(1f);
                    if (onHideEnd != null) {
                        onHideEnd.run();
                    }
                }
            });
        }
        mAlphaAnim.start();

        float stiffness = show
                ? AviumMotionSpecs.DEFAULT_SPATIAL_STIFFNESS
                : AviumMotionSpecs.FAST_SPATIAL_STIFFNESS;
        float damping = show
                ? AviumMotionSpecs.DEFAULT_SPATIAL_DAMPING
                : AviumMotionSpecs.FAST_SPATIAL_DAMPING;

        mTranslationXAnim = AviumMotionSpecs.createSpring(
                overlay, DynamicAnimation.TRANSLATION_X, targetTx, stiffness, damping);
        mScaleXAnim = AviumMotionSpecs.createSpring(
                overlay, DynamicAnimation.SCALE_X, targetScale, stiffness, damping);
        mScaleYAnim = AviumMotionSpecs.createSpring(
                overlay, DynamicAnimation.SCALE_Y, targetScale, stiffness, damping);
        mTranslationXAnim.start();
        mScaleXAnim.start();
        mScaleYAnim.start();
    }

    public void cancel() {
        if (mAlphaAnim != null) {
            mAlphaAnim.cancel();
            mAlphaAnim = null;
        }
        if (mTranslationXAnim != null) {
            mTranslationXAnim.cancel();
            mTranslationXAnim = null;
        }
        if (mScaleXAnim != null) {
            mScaleXAnim.cancel();
            mScaleXAnim = null;
        }
        if (mScaleYAnim != null) {
            mScaleYAnim.cancel();
            mScaleYAnim = null;
        }
    }
}
