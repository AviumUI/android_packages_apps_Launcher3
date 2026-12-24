/*
 * Copyright (C) 2016 The Android Open Source Project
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

package com.android.launcher3.uioverrides;

import android.app.Activity;
import android.app.Application;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.DeviceProfile;
import com.android.launcher3.Launcher;
import com.android.launcher3.LauncherPrefs;
import com.android.systemui.plugins.shared.LauncherOverlayManager;
import com.android.systemui.plugins.shared.LauncherOverlayManager.LauncherOverlay;
import com.android.systemui.plugins.shared.LauncherOverlayManager.LauncherOverlayCallbacks;

import com.google.android.libraries.gsa.launcherclient.LauncherClient;
import com.google.android.libraries.gsa.launcherclient.LauncherClientCallbacks;

import java.io.PrintWriter;

/**
 * Implements {@link LauncherOverlay} and passes all the corresponding events to {@link
 * LauncherClient}.
 *
 * <p>Implements {@link LauncherClientCallbacks} and sends all the corresponding callbacks to {@link
 * Launcher}.
 */
@SuppressWarnings("deprecation")
public class OverlayCallbackImpl
        implements LauncherOverlay, LauncherClientCallbacks, LauncherOverlayManager,
        SharedPreferences.OnSharedPreferenceChangeListener,
        Application.ActivityLifecycleCallbacks,
        View.OnAttachStateChangeListener,
        DeviceProfile.OnDeviceProfileChangeListener {

    private static final String KEY_ENABLE_MINUS_ONE = "pref_enable_minus_one";

    private final Launcher mLauncher;
    private final SharedPreferences mPrefs;
    private final LauncherClient mClient;
    @Nullable
    private final View mDecorView;

    private LauncherOverlayCallbacks mLauncherOverlayCallbacks;
    private boolean mWasOverlayAttached = false;
    private boolean mDestroyed = false;

    public OverlayCallbackImpl(Launcher launcher) {
        mLauncher = launcher;
        mPrefs = LauncherPrefs.getPrefs(launcher);
        mClient = new LauncherClient(mLauncher, this, getClientOptions(mPrefs));
        mPrefs.registerOnSharedPreferenceChangeListener(this);
        mLauncher.registerActivityLifecycleCallbacks(this);
        mLauncher.addOnDeviceProfileChangeListener(this);
        mDecorView = mLauncher.getWindow() != null ? mLauncher.getWindow().getDecorView() : null;
        if (mDecorView != null) {
            mDecorView.addOnAttachStateChangeListener(this);
            if (mDecorView.isAttachedToWindow()) {
                mClient.onAttachedToWindow();
            }
        }
        if (mLauncher.isStarted()) {
            mClient.onStart();
        }
        if (mLauncher.hasBeenResumed()) {
            mClient.onResume();
        }
    }

    @Override
    public void onDeviceProvideChanged() {
        if (!mDestroyed) {
            mClient.reattachOverlay();
        }
    }

    @Override
    public void onDeviceProfileChanged(DeviceProfile dp) {
        if (!mDestroyed) {
            mClient.reattachOverlay();
        }
    }

    @Override
    public void onAttachedToWindow() {
        if (!mDestroyed) {
            mClient.onAttachedToWindow();
        }
    }

    @Override
    public void onDetachedFromWindow() {
        if (!mDestroyed) {
            mClient.onDetachedFromWindow();
        }
    }

    @Override
    public void onViewAttachedToWindow(@NonNull View v) {
        if (!mDestroyed) {
            onAttachedToWindow();
        }
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull View v) {
        if (!mDestroyed) {
            onDetachedFromWindow();
        }
    }

    @Override
    public void dump(String prefix, PrintWriter w) {
        mClient.dump(prefix, w);
    }

    @Override
    public void openOverlay() {
        if (!mDestroyed) {
            mClient.showOverlay(true);
        }
    }

    @Override
    public void hideOverlay(boolean animate) {
        if (!mDestroyed) {
            mClient.hideOverlay(animate);
        }
    }

    @Override
    public void hideOverlay(int duration) {
        if (!mDestroyed) {
            mClient.hideOverlay(duration);
        }
    }

    @Override
    public void onActivityStarted() {
        if (!mDestroyed) {
            mClient.onStart();
        }
    }

    @Override
    public void onActivityResumed() {
        if (!mDestroyed) {
            mClient.onResume();
        }
    }

    @Override
    public void onActivityPaused() {
        if (!mDestroyed) {
            mClient.onPause();
        }
    }

    @Override
    public void onActivityStopped() {
        if (!mDestroyed) {
            mClient.onStop();
        }
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
    }

    @Override
    public void onActivityStarted(@NonNull Activity activity) {
        if (activity == mLauncher && !mDestroyed) {
            onActivityStarted();
        }
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {
        if (activity == mLauncher && !mDestroyed) {
            onActivityResumed();
        }
    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {
        if (activity == mLauncher && !mDestroyed) {
            onActivityPaused();
        }
    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {
        if (activity == mLauncher && !mDestroyed) {
            onActivityStopped();
        }
    }

    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
    }

    @Override
    public void onActivityDestroyed(@NonNull Activity activity) {
        if (activity == mLauncher) {
            onActivityDestroyed();
        }
    }

    @Override
    public void onActivityDestroyed() {
        if (mDestroyed) {
            return;
        }
        mDestroyed = true;
        mLauncher.unregisterActivityLifecycleCallbacks(this);
        mLauncher.removeOnDeviceProfileChangeListener(this);
        if (mDecorView != null) {
            mDecorView.removeOnAttachStateChangeListener(this);
        }
        mPrefs.unregisterOnSharedPreferenceChangeListener(this);
        mClient.onDestroy();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (KEY_ENABLE_MINUS_ONE.equals(key) && !mDestroyed) {
            mClient.setClientOptions(getClientOptions(prefs));
        }
    }

    @Override
    public void onServiceStateChanged(boolean overlayAttached, boolean hotwordActive) {
        if (overlayAttached != mWasOverlayAttached) {
            mWasOverlayAttached = overlayAttached;
            mLauncher.setLauncherOverlay(overlayAttached ? this : null);
        }
    }

    @Override
    public void onOverlayScrollChanged(float progress) {
        if (mLauncherOverlayCallbacks != null) {
            mLauncherOverlayCallbacks.onOverlayScrollChanged(progress);
        }
    }

    @Override
    public void onScrollInteractionBegin() {
        if (!mDestroyed) {
            mClient.startMove();
        }
    }

    @Override
    public void onScrollInteractionEnd() {
        if (!mDestroyed) {
            mClient.endMove();
        }
    }

    @Override
    public void onScrollChange(float progress, boolean rtl) {
        if (!mDestroyed) {
            mClient.updateMove(progress);
        }
    }

    @Override
    public void setOverlayCallbacks(LauncherOverlayCallbacks callbacks) {
        mLauncherOverlayCallbacks = callbacks;
    }

    private LauncherClient.ClientOptions getClientOptions(SharedPreferences prefs) {
        return new LauncherClient.ClientOptions(
                prefs.getBoolean(KEY_ENABLE_MINUS_ONE, true),
                true, /* enableHotword */
                true /* enablePrewarming */
        );
    }
}
