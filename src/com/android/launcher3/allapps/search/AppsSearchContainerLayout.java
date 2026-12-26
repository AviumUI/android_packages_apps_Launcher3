/*
 * Copyright (C) 2017 The Android Open Source Project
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
package com.android.launcher3.allapps.search;

import static android.view.View.MeasureSpec.EXACTLY;
import static android.view.View.MeasureSpec.getSize;
import static android.view.View.MeasureSpec.makeMeasureSpec;

import static com.android.launcher3.icons.IconNormalizer.ICON_VISIBLE_AREA_FACTOR;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.Selection;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.method.TextKeyListener;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup.MarginLayoutParams;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.android.launcher3.DeviceProfile;
import com.android.launcher3.ExtendedEditText;
import com.android.launcher3.Insettable;
import com.android.launcher3.R;
import com.android.launcher3.Utilities;
import com.android.launcher3.allapps.ActivityAllAppsContainerView;
import com.android.launcher3.allapps.AllAppsStore;
import com.android.launcher3.allapps.BaseAllAppsAdapter.AdapterItem;
import com.android.launcher3.allapps.PrivateProfileManager;
import com.android.launcher3.allapps.SearchUiManager;
import com.android.launcher3.search.SearchCallback;
import com.android.launcher3.util.ApiWrapper;
import com.android.launcher3.util.SafeCloseable;
import com.android.launcher3.util.Themes;
import com.android.launcher3.views.ActivityContext;

import org.avium.launcher.ui.AviumCapsuleBlurHelper;
import org.avium.motion.blur.AviumBlurFocusCurve;
import org.avium.motion.blur.AviumBlurPresets;
import org.avium.motion.blur.AviumChoreographerBlurDriver;

import java.util.ArrayList;

/**
 * Layout to contain the All-apps search UI.
 */
public class AppsSearchContainerLayout extends ExtendedEditText
        implements SearchUiManager, SearchCallback<AdapterItem>,
        AllAppsStore.OnUpdateListener, Insettable {

    private static final float CAPSULE_MAX_BLUR_SIGMA_DP = 18f;
    private static final float GLASS_ACTIVE_FILL_ALPHA = 0.50f;
    private static final float GLASS_FALLBACK_FILL_ALPHA = 0.92f;
    private static final float GLASS_RIM_ALPHA = 0.38f;
    private static final float GLASS_RIM_WIDTH_DP = 1f;

    private final ActivityContext mLauncher;
    private final AllAppsSearchBarController mSearchBarController;
    private final SpannableStringBuilder mSearchQueryBuilder;

    private ActivityAllAppsContainerView<?> mAppsView;

    // The amount of pixels to shift down and overlap with the rest of the content.
    private final int mContentOverlap;
    private Drawable mStartSearchDrawable;
    private Drawable mClearQueryDrawable;
    private boolean mClearDrawableVisible;
    private boolean mTrackingClearTap;

    private final AviumCapsuleBlurHelper mCapsuleBlurHelper;
    private final AviumChoreographerBlurDriver mBlurDriver;
    private final Path mCapsuleClipPath = new Path();
    private final Path mCapsuleRimPath = new Path();
    private final RectF mCapsuleBounds = new RectF();
    private final RectF mCapsuleRimBounds = new RectF();
    private final float mMaxBlurSigmaPx;
    private final float mRimWidthPx;

    private float mCurrentShapedSigmaPx = 0f;
    private boolean mWindowBlurEnabled = false;
    @Nullable private SafeCloseable mBlurStateCloseable;
    @Nullable private RecyclerView mObservedActiveRv;
    @Nullable private RecyclerView mObservedSearchRv;

    private final RecyclerView.OnScrollListener mBackdropScrollListener =
            new RecyclerView.OnScrollListener() {
                @Override
                public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                    syncCapsuleBlurTarget();
                    invalidate();
                }
            };

    public AppsSearchContainerLayout(Context context) {
        this(context, null);
    }

    public AppsSearchContainerLayout(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public AppsSearchContainerLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);

        mLauncher = ActivityContext.lookupContext(context);
        mSearchBarController = new AllAppsSearchBarController();

        mSearchQueryBuilder = new SpannableStringBuilder();
        Selection.setSelection(mSearchQueryBuilder, 0);

        mContentOverlap =
                getResources().getDimensionPixelSize(R.dimen.all_apps_search_bar_content_overlap);

        float density = context.getResources().getDisplayMetrics().density;
        mMaxBlurSigmaPx = CAPSULE_MAX_BLUR_SIGMA_DP * density;
        mRimWidthPx = GLASS_RIM_WIDTH_DP * density;
        mCapsuleBlurHelper = new AviumCapsuleBlurHelper(this, "AviumSearchCapsuleBlur");
        mWindowBlurEnabled = AviumCapsuleBlurHelper.isWindowBlurEnabled(context);
        mBlurDriver = new AviumChoreographerBlurDriver(
                AviumBlurPresets.BLUR_IN,
                AviumBlurPresets.BLUR_OUT,
                AviumBlurPresets.SCRIM_IN,
                AviumBlurPresets.SCRIM_OUT,
                (radiusPx, scrimAlpha, isChasing) -> {
                    mCurrentShapedSigmaPx =
                            AviumBlurFocusCurve.mapWindowBlurRadius(radiusPx, mMaxBlurSigmaPx);
                    if (mCurrentShapedSigmaPx < 0.6f && !isChasing) {
                        mCapsuleBlurHelper.discardDisplayList();
                    }
                    invalidate();
                });

        super.setBackground(null);
        setWillNotDraw(false);
        initClearDrawable(context);
    }

    @Override
    public void setBackground(Drawable background) {
        // Suppress the default opaque background drawable; custom frosted capsule glass is rendered
        // directly in onDraw(Canvas) ahead of crisp text and icons.
        super.setBackground(null);
    }

    private void initClearDrawable(Context context) {
        Drawable base = context.getDrawable(R.drawable.ic_gm_close_24);
        if (base != null) {
            mClearQueryDrawable = base.mutate();
            mClearQueryDrawable.setTint(Themes.getAttrColor(context, R.attr.allAppsSearchTextColor));
            int sizePx = Utilities.dpToPx(20);
            mClearQueryDrawable.setBounds(0, 0, sizePx, sizePx);
        }
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        Drawable[] drawables = getCompoundDrawablesRelative();
        mStartSearchDrawable = drawables[0];
        if (mStartSearchDrawable != null) {
            int sizePx = Utilities.dpToPx(20);
            mStartSearchDrawable = mStartSearchDrawable.mutate();
            mStartSearchDrawable.setBounds(0, 0, sizePx, sizePx);
        }
        updateClearDrawableVisibility(!TextUtils.isEmpty(getText()));
    }

    @Override
    protected void onTextChanged(CharSequence text, int start, int lengthBefore, int lengthAfter) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter);
        updateClearDrawableVisibility(!TextUtils.isEmpty(text));
    }

    private void updateClearDrawableVisibility(boolean showClear) {
        if (mClearQueryDrawable == null) {
            return;
        }
        if (mClearDrawableVisible == showClear
                && getCompoundDrawablesRelative()[0] == mStartSearchDrawable) {
            return;
        }
        mClearDrawableVisible = showClear;
        setCompoundDrawablesRelative(
                mStartSearchDrawable, null, showClear ? mClearQueryDrawable : null, null);
    }

    private boolean isTouchInClearArea(float x) {
        if (!mClearDrawableVisible || mClearQueryDrawable == null) {
            return false;
        }
        int hitWidth = Math.max(Utilities.dpToPx(44),
                getPaddingEnd() + mClearQueryDrawable.getBounds().width() + Utilities.dpToPx(12));
        if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) {
            return x <= hitWidth;
        }
        return x >= getWidth() - hitWidth;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (mClearDrawableVisible) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (isTouchInClearArea(event.getX())) {
                        mTrackingClearTap = true;
                        return true;
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (mTrackingClearTap && !isTouchInClearArea(event.getX())) {
                        mTrackingClearTap = false;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (mTrackingClearTap) {
                        mTrackingClearTap = false;
                        if (isTouchInClearArea(event.getX())) {
                            setText("");
                            playSoundEffect(SoundEffectConstants.CLICK);
                            return true;
                        }
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    mTrackingClearTap = false;
                    break;
            }
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (mAppsView != null) {
            mAppsView.getAppsStore().addUpdateListener(this);
        }
        mWindowBlurEnabled = AviumCapsuleBlurHelper.isWindowBlurEnabled(getContext());
        mBlurDriver.attachHostView(this);
        if (mBlurStateCloseable != null) {
            mBlurStateCloseable.close();
        }
        mBlurStateCloseable = AviumCapsuleBlurHelper.observeWindowBlurState(
                getContext(),
                () -> {
                    boolean enabled = AviumCapsuleBlurHelper.isWindowBlurEnabled(getContext());
                    if (mWindowBlurEnabled != enabled) {
                        mWindowBlurEnabled = enabled;
                        syncCapsuleBlurTarget();
                        invalidate();
                    }
                });
        attachBackdropScrollListeners();
        syncCapsuleBlurTarget();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (mAppsView != null) {
            mAppsView.getAppsStore().removeUpdateListener(this);
        }
        if (mBlurStateCloseable != null) {
            mBlurStateCloseable.close();
            mBlurStateCloseable = null;
        }
        detachBackdropScrollListeners();
        mBlurDriver.release();
        mCapsuleBlurHelper.release();
        mCurrentShapedSigmaPx = 0f;
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        syncCapsuleBlurTarget();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateCapsulePaths(w, h);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // Update the width to match the grid padding
        DeviceProfile dp = mLauncher.getDeviceProfile();
        int myRequestedWidth = getSize(widthMeasureSpec);
        int rowWidth = myRequestedWidth - mAppsView.getActiveRecyclerView().getPaddingLeft()
                - mAppsView.getActiveRecyclerView().getPaddingRight();

        int cellWidth = DeviceProfile.calculateCellWidth(rowWidth,
                dp.getWorkspaceProfile().getCellLayoutBorderSpacePx().x,
                dp.getHotseatProfile().getNumShownIcons());
        int iconVisibleSize =
                Math.round(ICON_VISIBLE_AREA_FACTOR * dp.getWorkspaceProfile().getIconSizePx());
        int iconPadding = cellWidth - iconVisibleSize;

        int myWidth = rowWidth - iconPadding + getPaddingLeft() + getPaddingRight();
        super.onMeasure(makeMeasureSpec(myWidth, EXACTLY), heightMeasureSpec);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);

        // Shift the widget horizontally so that its centered in the parent (b/63428078)
        View parent = (View) getParent();
        int availableWidth = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
        int myWidth = right - left;
        int expectedLeft = parent.getPaddingLeft() + (availableWidth - myWidth) / 2;
        int shift = expectedLeft - left;
        setTranslationX(shift);

        offsetTopAndBottom(mContentOverlap);
        attachBackdropScrollListeners();
    }

    @Override
    public void draw(Canvas canvas) {
        if (mCapsuleBlurHelper != null && mCapsuleBlurHelper.isCapturing()) {
            return;
        }
        super.draw(canvas);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (mCapsuleBlurHelper.isCapturing()) {
            return;
        }
        attachBackdropScrollListeners();
        syncCapsuleBlurTarget();

        int w = getWidth();
        int h = getHeight();
        if (w > 0 && h > 0) {
            if (mCapsuleBounds.width() != w || mCapsuleBounds.height() != h) {
                updateCapsulePaths(w, h);
            }
            View backdropRv = mAppsView != null ? mAppsView.getActiveRecyclerView() : null;
            int save = canvas.save();
            canvas.translate(getScrollX(), getScrollY());
            mCapsuleBlurHelper.drawFrostedCapsule(
                    canvas,
                    mCapsuleClipPath,
                    mCapsuleRimPath,
                    mCapsuleBounds,
                    backdropRv,
                    mCurrentShapedSigmaPx,
                    mMaxBlurSigmaPx,
                    mWindowBlurEnabled,
                    GLASS_ACTIVE_FILL_ALPHA,
                    GLASS_FALLBACK_FILL_ALPHA,
                    GLASS_RIM_ALPHA,
                    mRimWidthPx);
            canvas.restoreToCount(save);
        }
        super.onDraw(canvas);
    }

    private void updateCapsulePaths(int w, int h) {
        mCapsuleClipPath.reset();
        mCapsuleRimPath.reset();
        if (w <= 0 || h <= 0) {
            mCapsuleBounds.setEmpty();
            mCapsuleRimBounds.setEmpty();
            return;
        }
        mCapsuleBounds.set(0f, 0f, w, h);
        float radius = h / 2f;
        mCapsuleClipPath.addRoundRect(mCapsuleBounds, radius, radius, Path.Direction.CW);

        float halfRim = mRimWidthPx * 0.5f;
        mCapsuleRimBounds.set(
                halfRim,
                halfRim,
                Math.max(halfRim, w - halfRim),
                Math.max(halfRim, h - halfRim));
        float rimRadius = Math.max(0f, radius - halfRim);
        mCapsuleRimPath.addRoundRect(mCapsuleRimBounds, rimRadius, rimRadius, Path.Direction.CW);
    }

    private void attachBackdropScrollListeners() {
        if (mAppsView == null) {
            return;
        }
        RecyclerView activeRv = mAppsView.getActiveRecyclerView();
        if (activeRv != mObservedActiveRv) {
            if (mObservedActiveRv != null) {
                mObservedActiveRv.removeOnScrollListener(mBackdropScrollListener);
            }
            mObservedActiveRv = activeRv;
            if (mObservedActiveRv != null) {
                mObservedActiveRv.removeOnScrollListener(mBackdropScrollListener);
                mObservedActiveRv.addOnScrollListener(mBackdropScrollListener);
            }
        }
        RecyclerView searchRv = mAppsView.getSearchRecyclerView();
        if (searchRv != mObservedSearchRv) {
            if (mObservedSearchRv != null && mObservedSearchRv != mObservedActiveRv) {
                mObservedSearchRv.removeOnScrollListener(mBackdropScrollListener);
            }
            mObservedSearchRv = searchRv;
            if (mObservedSearchRv != null && mObservedSearchRv != mObservedActiveRv) {
                mObservedSearchRv.removeOnScrollListener(mBackdropScrollListener);
                mObservedSearchRv.addOnScrollListener(mBackdropScrollListener);
            }
        }
    }

    private void detachBackdropScrollListeners() {
        if (mObservedActiveRv != null) {
            mObservedActiveRv.removeOnScrollListener(mBackdropScrollListener);
            mObservedActiveRv = null;
        }
        if (mObservedSearchRv != null) {
            mObservedSearchRv.removeOnScrollListener(mBackdropScrollListener);
            mObservedSearchRv = null;
        }
    }

    private void syncCapsuleBlurTarget() {
        boolean visibleInAllApps = isAttachedToWindow()
                && isShown()
                && (mAppsView == null
                        || (mAppsView.getVisibility() == VISIBLE && mAppsView.getAlpha() > 0.02f));
        if (mWindowBlurEnabled && visibleInAllApps) {
            mBlurDriver.attachHostView(this);
            mBlurDriver.setTargets(mMaxBlurSigmaPx, 1f);
        } else if (!mWindowBlurEnabled) {
            mBlurDriver.snapSilently(0f, 0f);
            mCurrentShapedSigmaPx = 0f;
            mCapsuleBlurHelper.discardDisplayList();
        } else {
            mBlurDriver.setTargets(0f, 0f);
        }
    }

    @Override
    public void setBackgroundVisibility(boolean visible, float maxAlpha) {
        attachBackdropScrollListeners();
        syncCapsuleBlurTarget();
        invalidate();
    }

    @Override
    public boolean getBackgroundVisibility() {
        return true;
    }

    /**
     * Fills {@code outPath} (in {@code mAppsView} coordinates) with this search capsule's pill
     * clip path whenever frosted backdrop blur is actively rendering, allowing
     * {@link ActivityAllAppsContainerView} to punch out unblurred scrolling icons underneath.
     */
    public boolean getActiveFrostedClipPath(@NonNull Path outPath) {
        outPath.reset();
        if (!mWindowBlurEnabled
                || mCurrentShapedSigmaPx < 0.6f
                || getVisibility() != VISIBLE
                || getAlpha() <= 0.02f
                || getWidth() <= 0
                || getHeight() <= 0) {
            return false;
        }
        float left = getLeft() + getTranslationX();
        float top = getTop() + getTranslationY();
        float w = getWidth();
        float h = getHeight();
        float radius = h * 0.5f;
        outPath.addRoundRect(left, top, left + w, top + h, radius, radius, Path.Direction.CW);
        return true;
    }

    @Override
    public void initializeSearch(ActivityAllAppsContainerView<?> appsView) {
        mAppsView = appsView;
        mSearchBarController.initialize(
                new DefaultAppSearchAlgorithm(getContext(), mLauncher.getUiExecutor(), true),
                this, mLauncher, this);
        attachBackdropScrollListeners();
        syncCapsuleBlurTarget();
    }

    @Override
    public void onAppsUpdated() {
        mSearchBarController.refreshSearchResult();
        invalidate();
    }

    @Override
    public void resetSearch() {
        mSearchBarController.reset();
        attachBackdropScrollListeners();
        invalidate();
    }

    @Override
    public void focusSearchField() {
        mSearchBarController.focusSearchField();
    }

    @Override
    public boolean isSearchQueryEmpty() {
        String query = Utilities.trim(getEditableText().toString());
        return query.isEmpty();
    }

    @Override
    public void preDispatchKeyEvent(KeyEvent event) {
        // Determine if the key event was actual text, if so, focus the search bar and then dispatch
        // the key normally so that it can process this key event
        if (!mSearchBarController.isSearchFieldFocused() &&
                event.getAction() == KeyEvent.ACTION_DOWN) {
            final int unicodeChar = event.getUnicodeChar();
            final boolean isKeyNotWhitespace = unicodeChar > 0 &&
                    !Character.isWhitespace(unicodeChar) && !Character.isSpaceChar(unicodeChar);
            if (isKeyNotWhitespace) {
                boolean gotKey = TextKeyListener.getInstance().onKeyDown(this, mSearchQueryBuilder,
                        event.getKeyCode(), event);
                if (gotKey && mSearchQueryBuilder.length() > 0) {
                    mSearchBarController.focusSearchField();
                }
            }
        }
    }

    @Override
    public void onSearchResult(String query, ArrayList<AdapterItem> items) {
        if (query.equalsIgnoreCase(getContext().getString(R.string.private_space_label))) {
            privateSpaceQuery();
            return;
        }
        if (items != null) {
            mAppsView.setSearchResults(items, /* shouldScrollToTopOnChange */ true);
            attachBackdropScrollListeners();
            invalidate();
        }
    }

    @Override
    public void clearSearchResult() {
        // Clear the search query
        mSearchQueryBuilder.clear();
        mSearchQueryBuilder.clearSpans();
        Selection.setSelection(mSearchQueryBuilder, 0);
        mAppsView.onClearSearchResult();
        attachBackdropScrollListeners();
        invalidate();
    }

    @Override
    public void setInsets(Rect insets) {
        MarginLayoutParams mlp = (MarginLayoutParams) getLayoutParams();
        if (mAppsView.getSearchUiDelegate().isSearchBarFloating()
                || mLauncher.getDeviceProfile().getDeviceProperties().isLargeScreen()) {
            mlp.topMargin = insets.top;
        }
        requestLayout();
    }

    @Override
    public ExtendedEditText getEditText() {
        return this;
    }

    private void privateSpaceQuery() {
        PrivateProfileManager privateProfileManager = mAppsView.getPrivateProfileManager();
        if (privateProfileManager.isPrivateSpaceHidden()) {
            privateProfileManager.setQuietMode(false);
        } else if (!mAppsView.hasPrivateProfile()) {
            final Intent privateSpaceSettingsIntent =
                    ApiWrapper.INSTANCE.get(getContext()).getPrivateSpaceSettingsIntent();
            if (privateSpaceSettingsIntent != null) {
                mLauncher.startActivitySafely(mAppsView, privateSpaceSettingsIntent, null);
            }
        }
    }
}
