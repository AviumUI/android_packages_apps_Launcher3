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

package org.avium.launcher.extras

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.Process
import com.android.launcher3.LauncherPrefs
import java.util.function.Supplier
import org.avium.launcher.module.R as AviumR

/**
 * Thin bridge connecting [LauncherPrefs.ICON_PACK_PACKAGE] and [com.android.launcher3.icons.LauncherIconProvider]
 * to [AviumIconPackManager].
 */
object AviumIconPackBridge {

    private val PREFERRED_PREVIEW_PACKAGES =
        listOf(
            "com.android.settings",
            "com.android.deskclock",
            "com.android.camera",
            "com.android.camera2",
            "org.lineageos.aperture",
            "com.android.contacts",
            "com.android.dialer",
            "com.android.gallery3d",
            "com.android.documentsui",
            "com.android.messaging",
        )

    @JvmStatic
    fun getSelectedPack(context: Context): String =
        LauncherPrefs.get(context).get(LauncherPrefs.ICON_PACK_PACKAGE).trim()

    @JvmStatic
    fun setSelectedPack(context: Context, packPackage: String) {
        val normalized = packPackage.trim()
        AviumIconPackManager.clearCache()
        LauncherPrefs.get(context).put(LauncherPrefs.ICON_PACK_PACKAGE, normalized)
    }

    @JvmStatic
    fun clearCache() {
        AviumIconPackManager.clearCache()
    }

    @JvmStatic
    fun getSelectedPackSummary(context: Context): String {
        val pkg = getSelectedPack(context)
        if (pkg.isEmpty()) {
            return context.getString(AviumR.string.avium_icon_pack_default_title)
        }
        return AviumIconPackManager.getPackLabel(context, pkg)
            ?: context.getString(AviumR.string.avium_icon_pack_default_title)
    }

    @JvmStatic
    fun getStateToken(context: Context): String =
        AviumIconPackManager.getStateToken(context, getSelectedPack(context))

    @JvmStatic
    fun resolveIcon(
        context: Context,
        componentName: ComponentName?,
        packageName: String?,
        iconDpi: Int,
        nativeFallback: Supplier<Drawable?>,
    ): Drawable? {
        val packPkg = getSelectedPack(context)
        if (packPkg.isEmpty()) return null
        return AviumIconPackManager.resolveIcon(
            context = context,
            packPackageName = packPkg,
            componentName = componentName,
            packageName = packageName,
            iconDpi = iconDpi,
            nativeFallbackSupplier = { nativeFallback.get() },
        )
    }

    @JvmStatic
    fun resolveActivityIcon(
        context: Context,
        activityInfo: LauncherActivityInfo,
        packPackage: String = getSelectedPack(context),
    ): Drawable? {
        val dpi = context.resources.configuration.densityDpi
        if (packPackage.isNotEmpty()) {
            val themed =
                AviumIconPackManager.resolveIcon(
                    context = context,
                    packPackageName = packPackage,
                    componentName = activityInfo.componentName,
                    packageName = activityInfo.applicationInfo.packageName,
                    iconDpi = dpi,
                    nativeFallbackSupplier = {
                        runCatching { activityInfo.getIcon(dpi) }.getOrNull()
                    },
                )
            if (themed != null) return themed
        }
        return runCatching { activityInfo.getIcon(dpi) }.getOrNull()
    }

    @JvmStatic
    fun buildPickerOptions(context: Context): List<AviumIconPackOption> {
        val defaultOption =
            AviumIconPackOption(
                packageName = "",
                label = context.getString(AviumR.string.avium_icon_pack_default_title),
                packIcon = null,
                mappedCount = 0,
                hasFallbackMask = false,
                isSystemDefault = true,
            )
        return listOf(defaultOption) + AviumIconPackManager.queryInstalledIconPacks(context)
    }

    @JvmStatic
    fun buildPreviewSamples(
        context: Context,
        packPackage: String,
    ): List<AviumIconPreviewSample> {
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
        val allActivities =
            runCatching { launcherApps.getActivityList(null, Process.myUserHandle()) }
                .getOrDefault(emptyList())
                .filter { it.applicationInfo.packageName != context.packageName }
        if (allActivities.isEmpty()) return emptyList()

        val chosen = ArrayList<LauncherActivityInfo>(4)
        val usedPackages = HashSet<String>()

        for (preferredPkg in PREFERRED_PREVIEW_PACKAGES) {
            if (chosen.size >= 4) break
            val found = allActivities.firstOrNull { it.applicationInfo.packageName == preferredPkg }
            if (found != null && usedPackages.add(preferredPkg)) {
                chosen.add(found)
            }
        }
        if (chosen.size < 4) {
            for (activity in allActivities) {
                if (chosen.size >= 4) break
                if (usedPackages.add(activity.applicationInfo.packageName)) {
                    chosen.add(activity)
                }
            }
        }

        return chosen.map { info ->
            AviumIconPreviewSample(
                label = info.label?.toString().orEmpty().ifBlank { info.applicationInfo.packageName },
                packageName = info.applicationInfo.packageName,
                className = info.componentName.className,
                drawable = resolveActivityIcon(context, info, packPackage),
            )
        }
    }
}
