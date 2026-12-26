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

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.LauncherSettings;
import com.android.launcher3.R;
import com.android.launcher3.model.IModelWriter;
import com.android.launcher3.model.data.FolderInfo;

public final class AviumFolderNameHelper {

    @NonNull
    public static String getDefaultFolderName(@NonNull Context context) {
        return context.getString(R.string.avium_default_folder_name);
    }

    @NonNull
    public static CharSequence ensureDefaultTitle(
            @NonNull Context context,
            @Nullable FolderInfo info,
            @Nullable IModelWriter writer) {
        String fallback = getDefaultFolderName(context);
        if (info == null) {
            return fallback;
        }
        if (info.title == null || TextUtils.getTrimmedLength(info.title) == 0) {
            info.title = fallback;
            if (writer != null && info.id != LauncherSettings.Favorites.ITEM_TYPE_NON_ACTIONABLE
                    && info.id >= 0) {
                writer.updateItemInDatabase(info);
            }
        }
        return info.title;
    }

    @NonNull
    public static String normalizeTitle(@NonNull Context context, @Nullable CharSequence raw) {
        if (raw == null || TextUtils.getTrimmedLength(raw) == 0) {
            return getDefaultFolderName(context);
        }
        return raw.toString().trim();
    }

    private AviumFolderNameHelper() {
    }
}
