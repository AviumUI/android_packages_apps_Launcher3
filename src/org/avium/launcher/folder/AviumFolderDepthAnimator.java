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

import android.animation.AnimatorSet;
import android.content.res.Resources;

import com.android.launcher3.views.ActivityContext;

import org.avium.launcher.FolderDepthController;

public final class AviumFolderDepthAnimator {

    public static void addAnimator(
            AnimatorSet animatorSet, ActivityContext activityContext, Resources resources,
            boolean isOpening) {
        FolderDepthController folderDepthController = getFolderDepthController(activityContext);
        if (folderDepthController == null) {
            return;
        }
        // Set the destination folder overlay blur state immediately on frame 0 so
        // BaseDepthControllerImpl's 120Hz AviumChoreographerBlurDriver (BLUR_IN / BLUR_OUT +
        // AviumBlurFocusCurve) owns the smooth focus transition without ValueAnimator delay or
        // racing with state transitions (e.g. Folder drag-exit -> SPRING_LOADED).
        folderDepthController.animateFolderBlur(isOpening);
    }

    public static void setDepth(ActivityContext activityContext, float depth) {
        FolderDepthController folderDepthController = getFolderDepthController(activityContext);
        if (folderDepthController == null) {
            return;
        }
        boolean active = depth > 0f;
        folderDepthController.animateFolderBlur(active);
        if (!active) {
            folderDepthController.getFolderDepthProperty().setValue(0f);
        }
    }

    private static FolderDepthController getFolderDepthController(ActivityContext activityContext) {
        if (activityContext instanceof FolderDepthController controller) {
            return controller;
        }
        return null;
    }

    private AviumFolderDepthAnimator() {
    }
}
