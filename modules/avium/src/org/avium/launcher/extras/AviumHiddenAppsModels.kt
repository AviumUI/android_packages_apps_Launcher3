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
import android.graphics.drawable.Drawable

/**
 * UI entry representing a launchable app in Hidden Apps Manager or Hidden Space.
 */
data class AviumHiddenAppEntry(
    val storageKey: String,
    val packageName: String,
    val className: String,
    val userSerial: Long,
    val label: String,
    val icon: Drawable?,
    val isHidden: Boolean,
)

/**
 * Metadata for an installed third-party icon pack (or system default when [packageName] is empty).
 */
data class AviumIconPackOption(
    val packageName: String,
    val label: String,
    val packIcon: Drawable?,
    val mappedCount: Int,
    val hasFallbackMask: Boolean,
    val isSystemDefault: Boolean = packageName.isEmpty(),
)

/**
 * One preview sample app icon rendered inside the Icon Pack picker header card.
 */
data class AviumIconPreviewSample(
    val label: String,
    val packageName: String,
    val className: String,
    val drawable: Drawable?,
)

/**
 * Key formatting utilities for persisting hidden app entries across multi-user / dual-app profiles.
 * Format: `<packageName>/<className>#<userSerialNumber>`
 */
object AviumHiddenAppKeyCodec {

    @JvmStatic
    fun encode(componentName: ComponentName, userSerial: Long): String =
        "${componentName.packageName}/${componentName.className}#$userSerial"

    @JvmStatic
    fun encode(packageName: String, className: String, userSerial: Long): String =
        "$packageName/$className#$userSerial"

    @JvmStatic
    fun matches(
        hiddenKeys: Set<String>,
        componentName: ComponentName?,
        userSerial: Long,
    ): Boolean {
        if (hiddenKeys.isEmpty() || componentName == null) return false
        val exact = encode(componentName, userSerial)
        if (exact in hiddenKeys) return true
        return componentName.packageName in hiddenKeys
    }

    @JvmStatic
    fun pruneUninstalled(
        hiddenKeys: Set<String>,
        installedKeys: Set<String>,
    ): Set<String> {
        if (hiddenKeys.isEmpty()) return emptySet()
        return hiddenKeys.filterTo(LinkedHashSet()) { it in installedKeys }
    }
}
