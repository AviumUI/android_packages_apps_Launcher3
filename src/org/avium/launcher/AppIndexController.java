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
package org.avium.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.os.Vibrator;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.android.launcher3.Launcher;
import com.android.launcher3.LauncherState;
import com.android.launcher3.lineage.trust.db.TrustDatabaseHelper;
import com.android.launcher3.model.data.AppInfo;
import com.android.launcher3.statemanager.StateManager.StateListener;

import org.avium.launcher.anim.OverlayAnimator;
import org.avium.launcher.anim.WorkspaceAnimator;
import org.avium.launcher.data.AppCategorizer;

import java.util.Collections;
import java.util.List;
import java.util.TreeMap;

public class AppIndexController {

    private static final int APP_GRID_WIDTH_DP = 300;
    private static final int APP_GRID_HEIGHT_DP = 360;

    private final Launcher mLauncher;
    private final Vibrator mVibrator;
    private final AppCategorizer mCategorizer;
    private final WorkspaceAnimator mWorkspaceAnimator;
    private final OverlayAnimator mOverlayAnimator;

    private AppIndexOverlay mOverlay;
    private TreeMap<String, List<AppInfo>> mAppsMap = new TreeMap<>();
    private List<String> mLetters = Collections.emptyList();

    private boolean mIsShowing;
    private boolean mIsLeftEdge;
    private int mSelectedLetterIndex;
    private int mSelectedAppIndex;
    private AppInfo mSelectedApp;

    public AppIndexController(Launcher launcher) {
        mLauncher = launcher;
        mVibrator = (Vibrator) launcher.getSystemService(Context.VIBRATOR_SERVICE);
        mCategorizer = new AppCategorizer();
        mWorkspaceAnimator = new WorkspaceAnimator(launcher);
        mOverlayAnimator = new OverlayAnimator();
    }

    private final com.android.launcher3.LauncherPrefChangeListener mHiddenAppsListener =
            key -> onAppsChanged();

    public void init() {
        loadApps();
        com.android.launcher3.LauncherPrefs.get(mLauncher)
                .addListener(mHiddenAppsListener, com.android.launcher3.LauncherPrefs.HIDDEN_APPS);
        mLauncher.getStateManager().addStateListener(new StateListener<LauncherState>() {
            @Override
            public void onStateTransitionStart(LauncherState toState) {
                if (toState != LauncherState.NORMAL) {
                    cancelImmediate();
                }
            }

            @Override
            public void onStateTransitionComplete(LauncherState finalState) {
                if (finalState != LauncherState.NORMAL) {
                    cancelImmediate();
                }
            }
        });
    }

    public void onAppsChanged() {
        loadApps();
        if (mLetters.isEmpty()) {
            mSelectedLetterIndex = -1;
            mSelectedAppIndex = -1;
            mSelectedApp = null;
        } else if (mSelectedLetterIndex < 0 || mSelectedLetterIndex >= mLetters.size()) {
            mSelectedLetterIndex = 0;
            mSelectedAppIndex = -1;
            mSelectedApp = null;
        }
        if (mOverlay != null) {
            mOverlay.setLetters(mLetters);
            if (mIsShowing) {
                if (mLetters.isEmpty()) {
                    mOverlay.setApps(Collections.emptyList());
                    mOverlay.clearAppSelection();
                } else {
                    updateLetterApps();
                }
            }
        }
    }

    private void loadApps() {
        if (mLauncher.getAppsView() == null) return;
        AppInfo[] rawApps = mLauncher.getAppsView().getAppsStore().getApps();
        if (rawApps == null) {
            mAppsMap = new TreeMap<>();
            mLetters = Collections.emptyList();
            return;
        }
        java.util.ArrayList<AppInfo> visibleApps = new java.util.ArrayList<>(rawApps.length);
        for (AppInfo app : rawApps) {
            if (!org.avium.launcher.extras.AviumHiddenAppsStore.isHidden(mLauncher, app)) {
                visibleApps.add(app);
            }
        }
        AppCategorizer.CategorizedApps result =
                mCategorizer.categorize(visibleApps.toArray(new AppInfo[0]));
        mAppsMap = result.appsMap;
        mLetters = result.letters;
    }

    private void performHapticFeedback() {
        if (mVibrator != null && mVibrator.hasVibrator()) {
            mVibrator.vibrate(10);
        }
    }

    public void start(boolean isLeftEdge) {
        if (mIsShowing) return;
        if (mLetters.isEmpty()) {
            loadApps();
        }
        mIsShowing = true;
        mIsLeftEdge = isLeftEdge;
        mSelectedLetterIndex = mLetters.isEmpty() ? -1 : 0;
        mSelectedAppIndex = -1;
        mSelectedApp = null;

        if (mOverlay == null) {
            createOverlay();
        }

        mOverlay.setLetters(mLetters);
        mOverlay.setEdgeSide(isLeftEdge);
        mOverlay.setVisibility(View.VISIBLE);
        mOverlay.bringToFront();
        mOverlay.requestLayout();
        mOverlay.invalidate();

        mOverlayAnimator.animate(mOverlay, true, isLeftEdge, null);
        mWorkspaceAnimator.animate(true, null);
        updateLetterApps();
    }

    private void createOverlay() {
        mOverlay = new AppIndexOverlay(mLauncher);
        mOverlay.setOnWindowHiddenListener(this::cancelImmediate);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        mOverlay.setLayoutParams(params);
        mLauncher.getDragLayer().addView(mOverlay);
    }

    public boolean isShowing() {
        return mIsShowing;
    }

    public void destroy() {
        com.android.launcher3.LauncherPrefs.get(mLauncher)
                .removeListener(mHiddenAppsListener, com.android.launcher3.LauncherPrefs.HIDDEN_APPS);
    }

    public void cancelImmediate() {
        boolean wasVisible =
                mIsShowing || (mOverlay != null && mOverlay.getVisibility() == View.VISIBLE);
        mIsShowing = false;
        mSelectedAppIndex = -1;
        mSelectedApp = null;
        mOverlayAnimator.cancel();
        if (mOverlay != null) {
            mOverlay.clearAppSelection();
            mOverlay.setVisibility(View.GONE);
            mOverlay.setAlpha(0f);
            mOverlay.setTranslationX(0f);
            mOverlay.setScaleX(1f);
            mOverlay.setScaleY(1f);
        }
        if (wasVisible) {
            mWorkspaceAnimator.cancel();
        }
    }

    public void onTouchMove(float x, float y) {
        if (!mIsShowing || mOverlay == null) return;

        boolean inLetterArea = mOverlay.isInLetterArea(x);

        if (inLetterArea) {
            int index = mOverlay.getLetterIndexAtY(y);
            if (index >= 0 && index < mLetters.size() && index != mSelectedLetterIndex) {
                mSelectedLetterIndex = index;
                mSelectedAppIndex = -1;
                mSelectedApp = null;
                mOverlay.clearAppSelection();
                performHapticFeedback();
                updateLetterApps();
            }
        } else {
            List<AppInfo> apps = getCurrentLetterApps();
            if (!apps.isEmpty() && mOverlay.isInAppArea(x, y)) {
                int index = mOverlay.getAppIndexAt(x, y);
                if (index >= 0 && index < apps.size() && index != mSelectedAppIndex) {
                    mSelectedAppIndex = index;
                    mSelectedApp = apps.get(index);
                    mOverlay.setSelectedAppIndex(index);
                    performHapticFeedback();
                } else if (index < 0 && (mSelectedAppIndex != -1 || mSelectedApp != null)) {
                    mSelectedAppIndex = -1;
                    mSelectedApp = null;
                    mOverlay.clearAppSelection();
                }
            } else {
                if (mSelectedAppIndex != -1 || mSelectedApp != null) {
                    mSelectedAppIndex = -1;
                    mSelectedApp = null;
                    mOverlay.clearAppSelection();
                }
            }
        }
    }

    public void onTouchUp() {
        if (!mIsShowing) return;
        mIsShowing = false;

        if (mSelectedApp != null && mSelectedAppIndex != -1) {
            ComponentName cn = mSelectedApp.getTargetComponent();
            boolean isProtected = cn != null
                    && TrustDatabaseHelper.getInstance(mLauncher)
                            .isPackageProtected(cn.getPackageName());
            if (isProtected) {
                mLauncher.startActivitySafelyAuth(null, mSelectedApp.getIntent(), mSelectedApp);
            } else {
                mLauncher.startActivitySafely(null, mSelectedApp.getIntent(), mSelectedApp);
            }
        }

        mSelectedAppIndex = -1;
        mSelectedApp = null;
        if (mOverlay != null) {
            mOverlay.clearAppSelection();
            mOverlayAnimator.animate(mOverlay, false, mIsLeftEdge, null);
        }
        mWorkspaceAnimator.animate(false, null);
    }

    private void updateLetterApps() {
        if (mOverlay == null || mLetters == null || mLetters.isEmpty()) return;
        if (mSelectedLetterIndex < 0 || mSelectedLetterIndex >= mLetters.size()) {
            mSelectedLetterIndex = 0;
        }
        String letter = mLetters.get(mSelectedLetterIndex);
        List<AppInfo> apps = mAppsMap.getOrDefault(letter, Collections.emptyList());
        mOverlay.setCurrentLetter(letter);
        mOverlay.setApps(apps);
        mOverlay.setSelectedLetterIndex(mSelectedLetterIndex);
        mSelectedAppIndex = -1;
        mSelectedApp = null;
    }

    private List<AppInfo> getCurrentLetterApps() {
        if (mLetters == null || mLetters.isEmpty()
                || mSelectedLetterIndex < 0 || mSelectedLetterIndex >= mLetters.size()) {
            return Collections.emptyList();
        }
        String letter = mLetters.get(mSelectedLetterIndex);
        return mAppsMap.getOrDefault(letter, Collections.emptyList());
    }
}
