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
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import android.util.LruCache
import android.util.Xml
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt
import org.xmlpull.v1.XmlPullParser

/**
 * Third-party icon pack discovery, `appfilter.xml` caching, dynamic calendar lookup, and
 * `iconback`/`iconmask`/`iconupon` fallback compositor.
 *
 * Thread-safe for concurrent calls from Launcher3's background `IconCache` worker threads and the
 * Settings picker UI.
 */
object AviumIconPackManager {

    private const val TAG = "AviumIconPackManager"
    private const val MAX_TEMPLATE_BITMAP_SIZE_PX = 256
    private const val DEFAULT_FALLBACK_CANVAS_PX = 192

    private val ICON_PACK_INTENT_ACTIONS =
        listOf(
            "org.adw.launcher.THEMES",
            "com.novalauncher.THEME",
            "com.gau.go.launcherex.theme",
            "com.teslacoilsw.launcher.THEME",
            "com.anddoes.launcher.THEME",
        )

    private data class LoadedIconPack(
        val packageName: String,
        val versionStamp: Long,
        val resources: Resources,
        val filter: AviumParsedAppFilter,
    )

    private val lock = Any()
    @Volatile private var cachedPack: LoadedIconPack? = null

    /** Bounded LRU cache for decoded `iconback`/`iconmask`/`iconupon` bitmaps (<= ~4 MiB). */
    private val templateBitmapCache =
        object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
        }

    /**
     * Scans all installed third-party icon packs supporting ADW / Nova / GO / Apex / Tesla
     * launcher theme intents. Excludes system default (the UI prepends the system default entry).
     */
    @JvmStatic
    fun queryInstalledIconPacks(context: Context): List<AviumIconPackOption> {
        val pm = context.packageManager
        val discoveredPackages = LinkedHashMap<String, android.content.pm.ResolveInfo>()

        for (action in ICON_PACK_INTENT_ACTIONS) {
            val resolved =
                runCatching { pm.queryIntentActivities(Intent(action), PackageManager.MATCH_ALL) }
                    .getOrDefault(emptyList())
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg == context.packageName) continue
                discoveredPackages.putIfAbsent(pkg, info)
            }
        }

        val options = ArrayList<AviumIconPackOption>(discoveredPackages.size)
        for ((pkg, resolveInfo) in discoveredPackages) {
            val loaded = loadPackInternal(context, pkg) ?: continue
            if (loaded.filter.mappedCount == 0 && !loaded.filter.hasFallbackComposition) {
                continue
            }
            val label =
                runCatching {
                    val appInfo = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(appInfo).toString()
                }.getOrElse {
                    resolveInfo.loadLabel(pm)?.toString().orEmpty().ifBlank { pkg }
                }
            val icon =
                runCatching { pm.getApplicationIcon(pkg) }
                    .getOrElse { runCatching { resolveInfo.loadIcon(pm) }.getOrNull() }

            options.add(
                AviumIconPackOption(
                    packageName = pkg,
                    label = label,
                    packIcon = icon,
                    mappedCount = loaded.filter.mappedCount,
                    hasFallbackMask = loaded.filter.hasFallbackComposition,
                    isSystemDefault = false,
                )
            )
        }

        options.sortBy { it.label.lowercase() }
        return options
    }

    /**
     * Returns a stable cache-busting stamp (`avium_pack:<pkg>:<stamp>`) for
     * [com.android.launcher3.icons.PersistedItemState], or `""` when using system default or when
     * the configured icon pack was uninstalled.
     */
    @JvmStatic
    fun getStateToken(context: Context, packPackageName: String?): String {
        val pkg = packPackageName?.trim().orEmpty()
        if (pkg.isEmpty()) return ""
        val stamp = readPackageVersionStamp(context.packageManager, pkg) ?: return ""
        return "avium_pack:$pkg:$stamp"
    }

    /**
     * Resolves a human-readable label for the selected icon pack package, or `null` if unavailable.
     */
    @JvmStatic
    fun getPackLabel(context: Context, packPackageName: String?): String? {
        val pkg = packPackageName?.trim().orEmpty()
        if (pkg.isEmpty()) return null
        return runCatching {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(appInfo).toString()
        }.getOrNull()
    }

    /**
     * Resolves a themed [Drawable] from [packPackageName] for `(componentName, packageName)`.
     *
     * Resolution order:
     * 1. Dynamic `<calendar>` prefix match (`prefix + dayOfMonth`)
     * 2. Exact `ComponentInfo{pkg/cls}` match in `appfilter.xml`
     * 3. Package-level fallback match in `appfilter.xml`
     * 4. `iconback` + scaled & `iconmask`-clipped (`DST_OUT`) native icon + `iconupon` composition
     * 5. `null` (caller falls back 100% to native AOSP / Monet icon loading)
     */
    @JvmStatic
    fun resolveIcon(
        context: Context,
        packPackageName: String?,
        componentName: ComponentName?,
        packageName: String?,
        iconDpi: Int,
        nativeFallbackSupplier: () -> Drawable?,
    ): Drawable? {
        val packPkg = packPackageName?.trim().orEmpty()
        if (packPkg.isEmpty()) return null

        val targetPkg = componentName?.packageName ?: packageName ?: return null
        val targetCls = componentName?.className
        val loaded = getOrLoadPack(context, packPkg) ?: return null
        val filter = loaded.filter

        // 1. Dynamic calendar icon (`prefix + 1..31`)
        val fullKey = if (!targetCls.isNullOrBlank()) "$targetPkg/$targetCls" else null
        val calPrefix =
            (if (fullKey != null) filter.calendarComponentPrefixes[fullKey] else null)
                ?: filter.calendarPackagePrefixes[targetPkg]
        if (!calPrefix.isNullOrBlank()) {
            val day = Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
            loadPackDrawable(loaded.resources, packPkg, "$calPrefix$day", iconDpi)?.let {
                return it
            }
        }

        // 2. Exact component match
        if (fullKey != null) {
            filter.componentDrawables[fullKey]?.let { drawableName ->
                loadPackDrawable(loaded.resources, packPkg, drawableName, iconDpi)?.let {
                    return it
                }
            }
        }

        // 3. Package-level fallback match (covers multi-entry / alias activities)
        filter.packageDrawables[targetPkg]?.let { drawableName ->
            loadPackDrawable(loaded.resources, packPkg, drawableName, iconDpi)?.let {
                return it
            }
        }

        // 4. Fallback masking (`iconback` / `iconmask` / `iconupon`) for unmapped apps
        if (filter.hasFallbackComposition) {
            val nativeIcon = nativeFallbackSupplier()
            if (nativeIcon != null) {
                composeFallbackDrawable(
                    hostContext = context,
                    loaded = loaded,
                    seedKey = fullKey ?: targetPkg,
                    nativeIcon = nativeIcon,
                    iconDpi = iconDpi,
                )?.let { return it }
            }
        }

        return null
    }

    /** Clears in-memory pack metadata and template bitmaps (e.g. on pack uninstall or trim). */
    @JvmStatic
    fun clearCache() {
        synchronized(lock) {
            cachedPack = null
            templateBitmapCache.evictAll()
        }
    }

    private fun getOrLoadPack(context: Context, packPkg: String): LoadedIconPack? {
        val currentStamp = readPackageVersionStamp(context.packageManager, packPkg)
        if (currentStamp == null) {
            synchronized(lock) {
                if (cachedPack?.packageName == packPkg) {
                    cachedPack = null
                    templateBitmapCache.evictAll()
                }
            }
            return null
        }

        val existing = cachedPack
        if (existing != null && existing.packageName == packPkg && existing.versionStamp == currentStamp) {
            return existing
        }

        val fresh = loadPackInternal(context, packPkg, currentStamp) ?: return null
        synchronized(lock) {
            if (cachedPack?.packageName != packPkg || cachedPack?.versionStamp != currentStamp) {
                templateBitmapCache.evictAll()
            }
            cachedPack = fresh
        }
        return fresh
    }

    private fun loadPackInternal(
        context: Context,
        packPkg: String,
        knownStamp: Long? = null,
    ): LoadedIconPack? {
        val pm = context.packageManager
        val stamp = knownStamp ?: readPackageVersionStamp(pm, packPkg) ?: return null
        val packRes =
            runCatching { pm.getResourcesForApplication(packPkg) }
                .getOrNull() ?: return null
        val parsed = parseAppFilter(packRes, packPkg)
        return LoadedIconPack(
            packageName = packPkg,
            versionStamp = stamp,
            resources = packRes,
            filter = parsed,
        )
    }

    private fun readPackageVersionStamp(pm: PackageManager, pkg: String): Long? {
        return runCatching {
            val pi = pm.getPackageInfo(pkg, 0)
            (pi.longVersionCode * 31L) xor pi.lastUpdateTime
        }.getOrNull()
    }

    private fun parseAppFilter(packRes: Resources, packPkg: String): AviumParsedAppFilter {
        // 1. Preferred: res/xml/appfilter.xml
        val xmlId = packRes.getIdentifier("appfilter", "xml", packPkg)
        if (xmlId != 0) {
            runCatching {
                packRes.getXml(xmlId).use { xmlParser ->
                    return AviumIconPackParser.parse(xmlParser)
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed parsing res/xml/appfilter.xml for $packPkg", err)
            }
        }

        // 2. Fallback: assets/appfilter.xml
        runCatching {
            packRes.assets.open("appfilter.xml").use { stream ->
                val parser: XmlPullParser = Xml.newPullParser()
                parser.setInput(stream, "UTF-8")
                return AviumIconPackParser.parse(parser)
            }
        }.onFailure {
            // Silently return EMPTY if pack does not bundle assets/appfilter.xml
        }

        return AviumParsedAppFilter.EMPTY
    }

    private fun loadPackDrawable(
        packRes: Resources,
        packPkg: String,
        drawableName: String,
        iconDpi: Int,
    ): Drawable? {
        val resId = packRes.getIdentifier(drawableName, "drawable", packPkg)
        if (resId == 0) return null
        return runCatching {
            if (iconDpi > 0) {
                packRes.getDrawableForDensity(resId, iconDpi, null)
            } else {
                packRes.getDrawable(resId, null)
            }
        }.getOrNull()
    }

    private fun loadTemplateBitmap(
        loaded: LoadedIconPack,
        drawableName: String,
        iconDpi: Int,
    ): Bitmap? {
        val cacheKey = "${loaded.packageName}:${loaded.versionStamp}:$drawableName"
        synchronized(lock) {
            templateBitmapCache.get(cacheKey)?.let { cached ->
                if (!cached.isRecycled) return cached
            }
        }
        val drawable = loadPackDrawable(loaded.resources, loaded.packageName, drawableName, iconDpi)
            ?: return null
        val targetW =
            drawable.intrinsicWidth
                .takeIf { it > 0 }
                ?.coerceAtMost(MAX_TEMPLATE_BITMAP_SIZE_PX)
                ?: DEFAULT_FALLBACK_CANVAS_PX
        val targetH =
            drawable.intrinsicHeight
                .takeIf { it > 0 }
                ?.coerceAtMost(MAX_TEMPLATE_BITMAP_SIZE_PX)
                ?: DEFAULT_FALLBACK_CANVAS_PX
        val size = maxOf(targetW, targetH).coerceIn(96, MAX_TEMPLATE_BITMAP_SIZE_PX)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        synchronized(lock) {
            templateBitmapCache.put(cacheKey, bmp)
        }
        return bmp
    }

    private fun composeFallbackDrawable(
        hostContext: Context,
        loaded: LoadedIconPack,
        seedKey: String,
        nativeIcon: Drawable,
        iconDpi: Int,
    ): Drawable? {
        val filter = loaded.filter
        val hash = abs(seedKey.hashCode())
        val backBmp =
            filter.iconBacks
                .takeIf { it.isNotEmpty() }
                ?.let { loadTemplateBitmap(loaded, it[hash % it.size], iconDpi) }
        val maskBmp =
            filter.iconMasks
                .takeIf { it.isNotEmpty() }
                ?.let { loadTemplateBitmap(loaded, it[hash % it.size], iconDpi) }
        val uponBmp =
            filter.iconUpons
                .takeIf { it.isNotEmpty() }
                ?.let { loadTemplateBitmap(loaded, it[hash % it.size], iconDpi) }

        if (backBmp == null && maskBmp == null && uponBmp == null) return null

        val size =
            (backBmp?.width ?: maskBmp?.width ?: uponBmp?.width ?: DEFAULT_FALLBACK_CANVAS_PX)
                .coerceIn(96, MAX_TEMPLATE_BITMAP_SIZE_PX)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val fullRect = Rect(0, 0, size, size)
        val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // 1. Background layer (iconback)
        if (backBmp != null && !backBmp.isRecycled) {
            canvas.drawBitmap(backBmp, null, fullRect, drawPaint)
        }

        // 2. Scaled native icon layer clipped by iconmask (ADW/Nova/Lawnchair DST_OUT convention)
        val iconLayerSave = canvas.saveLayer(0f, 0f, size.toFloat(), size.toFloat(), null)
        val scaledSize = (size * filter.scaleFactor).roundToInt().coerceIn(1, size)
        val inset = (size - scaledSize) / 2
        val origBounds = Rect(nativeIcon.bounds)
        nativeIcon.setBounds(inset, inset, inset + scaledSize, inset + scaledSize)
        nativeIcon.draw(canvas)
        nativeIcon.bounds = origBounds

        if (maskBmp != null && !maskBmp.isRecycled) {
            val maskPaint =
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                }
            canvas.drawBitmap(maskBmp, null, fullRect, maskPaint)
        }
        canvas.restoreToCount(iconLayerSave)

        // 3. Foreground gloss/frame layer (iconupon)
        if (uponBmp != null && !uponBmp.isRecycled) {
            canvas.drawBitmap(uponBmp, null, fullRect, drawPaint)
        }

        return BitmapDrawable(hostContext.resources, out)
    }
}
