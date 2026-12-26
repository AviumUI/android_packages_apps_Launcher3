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

import android.view.View;

import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;

import com.android.launcher3.Hotseat;
import com.android.launcher3.Launcher;
import com.android.launcher3.Workspace;
import com.android.launcher3.statehandlers.BaseDepthController;

import org.avium.launcher.theme.AviumMotionSpecs;

import java.util.ArrayList;
import java.util.List;

/**
 * Coordinates workspace spatial scale and delegates wallpaper/workspace depth blur to
 * {@link BaseDepthController} so {@code LauncherDepthController} remains the single unified owner
 * of {@code Workspace} and {@code Hotseat} {@code RenderEffect}s with zero competing drivers.
 */
public class WorkspaceAnimator {

    private static final float WORKSPACE_SCALE = 0.93f;

    private final Launcher mLauncher;
    private final List<SpringAnimation> mActiveSprings = new ArrayList<>(4);

    public WorkspaceAnimator(Launcher launcher) {
        mLauncher = launcher;
    }

    public void animate(boolean show, Runnable onEnd) {
        animate(show, onEnd, true);
    }

    public void animateBlur(boolean show, Runnable onEnd) {
        BaseDepthController depthController = mLauncher.getDepthController();
        if (depthController != null) {
            depthController.setFolderOverlayBlurActive(show);
        }
        if (onEnd != null) {
            onEnd.run();
        }
    }

    private void animate(boolean show, Runnable onEnd, boolean scaleWorkspace) {
        BaseDepthController depthController = mLauncher.getDepthController();
        if (depthController != null) {
            depthController.setIndexOverlayBlurActive(show);
        }

        cancelSprings();
        if (scaleWorkspace) {
            float targetScale = show ? WORKSPACE_SCALE : 1f;
            float stiffness = show
                    ? AviumMotionSpecs.DEFAULT_SPATIAL_STIFFNESS
                    : AviumMotionSpecs.FAST_SPATIAL_STIFFNESS;
            float damping = show
                    ? AviumMotionSpecs.DEFAULT_SPATIAL_DAMPING
                    : AviumMotionSpecs.FAST_SPATIAL_DAMPING;

            Workspace<?> workspace = mLauncher.getWorkspace();
            Hotseat hotseat = mLauncher.getHotseat();
            startScaleSprings(workspace, targetScale, stiffness, damping);
            startScaleSprings(hotseat, targetScale, stiffness, damping);
        }

        if (onEnd != null) {
            onEnd.run();
        }
    }

    private void startScaleSprings(View view, float targetScale, float stiffness, float damping) {
        if (view == null) return;
        if (view.getWidth() > 0 && view.getHeight() > 0) {
            view.setPivotX(view.getWidth() * 0.5f);
            view.setPivotY(view.getHeight() * 0.5f);
        }
        SpringAnimation sx = AviumMotionSpecs.createSpring(
                view, DynamicAnimation.SCALE_X, targetScale, stiffness, damping);
        SpringAnimation sy = AviumMotionSpecs.createSpring(
                view, DynamicAnimation.SCALE_Y, targetScale, stiffness, damping);
        mActiveSprings.add(sx);
        mActiveSprings.add(sy);
        sx.start();
        sy.start();
    }

    public void cancel() {
        cancelSprings();
        Workspace<?> workspace = mLauncher.getWorkspace();
        if (workspace != null) {
            workspace.setScaleX(1f);
            workspace.setScaleY(1f);
        }
        Hotseat hotseat = mLauncher.getHotseat();
        if (hotseat != null) {
            hotseat.setScaleX(1f);
            hotseat.setScaleY(1f);
        }
        BaseDepthController depthController = mLauncher.getDepthController();
        if (depthController != null) {
            depthController.setIndexOverlayBlurActive(false);
        }
    }

    private void cancelSprings() {
        for (int i = 0, n = mActiveSprings.size(); i < n; i++) {
            mActiveSprings.get(i).cancel();
        }
        mActiveSprings.clear();
    }
}
