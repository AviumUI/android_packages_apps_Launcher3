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
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.pm.UserCache
import java.util.Locale

/**
 * Thin Launcher3 bridge for persisting and checking hidden apps across App Drawer, Search, Edge
 * Letter Index, Hidden Space, and Home Settings.
 */
object AviumHiddenAppsStore {

    @JvmStatic
    fun getHiddenKeys(context: Context): Set<String> =
        HashSet(LauncherPrefs.get(context).get(LauncherPrefs.HIDDEN_APPS))

    @JvmStatic
    fun getHiddenCount(context: Context): Int =
        LauncherPrefs.get(context).get(LauncherPrefs.HIDDEN_APPS).size

    @JvmStatic
    fun isAuthEnabled(context: Context): Boolean =
        LauncherPrefs.get(context).get(LauncherPrefs.HIDDEN_APPS_AUTH_ENABLED)

    @JvmStatic
    fun setAuthEnabled(context: Context, enabled: Boolean) {
        LauncherPrefs.get(context).put(LauncherPrefs.HIDDEN_APPS_AUTH_ENABLED, enabled)
    }

    @JvmStatic
    fun setHidden(context: Context, storageKey: String, hidden: Boolean) {
        val prefs = LauncherPrefs.get(context)
        val updated = LinkedHashSet(prefs.get(LauncherPrefs.HIDDEN_APPS))
        val changed = if (hidden) updated.add(storageKey) else updated.remove(storageKey)
        if (changed) {
            prefs.put(LauncherPrefs.HIDDEN_APPS, updated)
        }
    }

    @JvmStatic
    fun isHidden(context: Context, info: AppInfo?): Boolean {
        if (info == null) return false
        val hiddenKeys = LauncherPrefs.get(context).get(LauncherPrefs.HIDDEN_APPS)
        if (hiddenKeys.isEmpty()) return false
        val component = info.targetComponent ?: info.componentName ?: return false
        val user = info.user ?: Process.myUserHandle()
        val serial = UserCache.getInstance(context).getSerialNumberForUser(user)
        return AviumHiddenAppKeyCodec.matches(hiddenKeys, component, serial)
    }

    @JvmStatic
    fun loadAllLaunchableApps(context: Context): List<AviumHiddenAppEntry> {
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
        val userManager = context.getSystemService(UserManager::class.java)
        val userCache = UserCache.getInstance(context)
        val hiddenKeys = getHiddenKeys(context)
        val selectedPack = AviumIconPackBridge.getSelectedPack(context)
        val entries = ArrayList<AviumHiddenAppEntry>(64)
        val installedKeys = HashSet<String>(64)

        val profiles: List<UserHandle> =
            userCache.userProfiles.ifEmpty { listOf(Process.myUserHandle()) }
        for (user in profiles) {
            if (userManager != null && userManager.isQuietModeEnabled(user)) continue
            val serial = userCache.getSerialNumberForUser(user)
            val activities =
                runCatching { launcherApps.getActivityList(null, user) }.getOrDefault(emptyList())
            for (activity in activities) {
                val pkg = activity.applicationInfo.packageName
                if (pkg == context.packageName) continue
                val cls = activity.componentName.className
                val key = AviumHiddenAppKeyCodec.encode(pkg, cls, serial)
                installedKeys.add(key)
                val label = activity.label?.toString().orEmpty().ifBlank { pkg }
                val icon = AviumIconPackBridge.resolveActivityIcon(context, activity, selectedPack)
                entries.add(
                    AviumHiddenAppEntry(
                        storageKey = key,
                        packageName = pkg,
                        className = cls,
                        userSerial = serial,
                        label = label,
                        icon = icon,
                        isHidden = AviumHiddenAppKeyCodec.matches(hiddenKeys, activity.componentName, serial),
                    )
                )
            }
        }

        // Prune uninstalled entries opportunistically so hidden badge count stays accurate.
        if (hiddenKeys.isNotEmpty() && installedKeys.isNotEmpty()) {
            val pruned = AviumHiddenAppKeyCodec.pruneUninstalled(hiddenKeys, installedKeys)
            if (pruned.size != hiddenKeys.size) {
                LauncherPrefs.get(context).put(LauncherPrefs.HIDDEN_APPS, pruned)
            }
        }

        entries.sortWith(
            compareByDescending<AviumHiddenAppEntry> { it.isHidden }
                .thenBy { it.label.lowercase(Locale.getDefault()) }
        )
        return entries
    }

    @JvmStatic
    fun loadHiddenApps(context: Context): List<AviumHiddenAppEntry> {
        val hiddenKeys = getHiddenKeys(context)
        if (hiddenKeys.isEmpty()) return emptyList()
        return loadAllLaunchableApps(context).filter { it.isHidden }
    }

    @JvmStatic
    fun launchEntry(context: Context, entry: AviumHiddenAppEntry): Boolean {
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return false
        val userCache = UserCache.getInstance(context)
        val targetUser =
            runCatching { userCache.getUserForSerialNumber(entry.userSerial) }.getOrElse { Process.myUserHandle() }
        val component = ComponentName(entry.packageName, entry.className)
        return runCatching {
            launcherApps.startMainActivity(component, targetUser, null, null)
            true
        }.getOrDefault(false)
    }
}
