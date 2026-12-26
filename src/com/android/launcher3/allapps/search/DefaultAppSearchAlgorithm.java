/*
 * Copyright (C) 2015 The Android Open Source Project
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

import static com.android.launcher3.allapps.BaseAllAppsAdapter.VIEW_TYPE_EMPTY_SEARCH;

import android.content.Context;
import android.os.Handler;
import android.os.UserManager;

import androidx.annotation.AnyThread;

import com.android.launcher3.LauncherAppState;
import com.android.launcher3.allapps.BaseAllAppsAdapter.AdapterItem;
import com.android.launcher3.model.data.AppInfo;
import com.android.launcher3.search.SearchAlgorithm;
import com.android.launcher3.search.SearchCallback;
import com.android.launcher3.search.StringMatcherUtility;
import com.android.launcher3.util.LooperExecutor;

import org.avium.launcher.search.AviumPinyinSearchMatcher;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The default search implementation with Chinese Pinyin full/initials matching and highlighting.
 */
public class DefaultAppSearchAlgorithm implements SearchAlgorithm<AdapterItem> {

    private static final int MAX_RESULTS_COUNT = 16;

    private final LauncherAppState mAppState;
    private final Handler mResultHandler;
    private final boolean mAddNoResultsMessage;

    private static final class ScoredMatch {
        final AppInfo info;
        final int score;
        final int[] highlightRanges;

        ScoredMatch(AppInfo info, int score, int[] highlightRanges) {
            this.info = info;
            this.score = score;
            this.highlightRanges = highlightRanges;
        }
    }

    public DefaultAppSearchAlgorithm(Context context, LooperExecutor uiExecutor) {
        this(context, uiExecutor, false);
    }

    public DefaultAppSearchAlgorithm(
            Context context, LooperExecutor uiExecutor, boolean addNoResultsMessage) {
        mAppState = LauncherAppState.getInstance(context);
        mResultHandler = new Handler(uiExecutor.getLooper());
        mAddNoResultsMessage = addNoResultsMessage;
    }

    @Override
    public void cancel(boolean interruptActiveRequests) {
        if (interruptActiveRequests) {
            mResultHandler.removeCallbacksAndMessages(null);
        }
    }

    @Override
    public void doSearch(String query, SearchCallback<AdapterItem> callback) {
        mAppState.getModel().enqueueModelUpdateTask((taskController, dataModel, apps) ->  {
            ArrayList<AdapterItem> result = getTitleMatchResult(mAppState.getContext(), apps.data,
                    query);
            if (mAddNoResultsMessage && result.isEmpty()) {
                result.add(getEmptyMessageAdapterItem(query));
            }
            mResultHandler.post(() -> callback.onSearchResult(query, result));
        });
    }

    private static AdapterItem getEmptyMessageAdapterItem(String query) {
        AdapterItem item = new AdapterItem(VIEW_TYPE_EMPTY_SEARCH);
        // Add a place holder info to propagate the query
        AppInfo placeHolder = new AppInfo();
        placeHolder.title = query;
        item.itemInfo = placeHolder;
        return item;
    }

    /**
     * Filters and ranks {@link AppInfo}s matching specified query (direct, Chinese Pinyin full &
     * initials, and fallback locale string matching).
     */
    @AnyThread
    public static ArrayList<AdapterItem> getTitleMatchResult(Context context, List<AppInfo> apps,
            String query) {
        final String queryTextLower = query.toLowerCase();
        final ArrayList<ScoredMatch> scored = new ArrayList<>();
        StringMatcherUtility.StringMatcher fallbackMatcher =
                StringMatcherUtility.StringMatcher.getInstance();

        int total = apps.size();
        UserManager userManager = UserManager.get(context);
        for (int i = 0; i < total; i++) {
            AppInfo info = apps.get(i);
            if (info.title == null || userManager.isQuietModeEnabled(info.user)
                    || org.avium.launcher.extras.AviumHiddenAppsStore.isHidden(context, info)) {
                continue;
            }
            AviumPinyinSearchMatcher.MatchResult pinyinMatch =
                    AviumPinyinSearchMatcher.match(query, info.title);
            if (pinyinMatch != null) {
                scored.add(new ScoredMatch(info, pinyinMatch.score, pinyinMatch.highlightRanges));
            } else if (StringMatcherUtility.matches(
                    queryTextLower, info.title.toString(), fallbackMatcher)) {
                scored.add(new ScoredMatch(info, 100, null));
            }
        }

        scored.sort(Comparator
                .comparingInt((ScoredMatch m) -> m.score).reversed()
                .thenComparingInt(m -> m.info.title.length())
                .thenComparing(m -> m.info.title.toString(), String.CASE_INSENSITIVE_ORDER));

        final int limit = Math.min(scored.size(), MAX_RESULTS_COUNT);
        final ArrayList<AdapterItem> result = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            ScoredMatch match = scored.get(i);
            AdapterItem item = AdapterItem.asApp(match.info);
            item.aviumHighlightRanges = match.highlightRanges;
            result.add(item);
        }
        return result;
    }
}
