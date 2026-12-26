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

import org.xmlpull.v1.XmlPullParser

/**
 * Immutable parsed representation of a third-party icon pack's `appfilter.xml`.
 */
data class AviumParsedAppFilter(
    /** Exact `packageName/fullClassName` -> drawable resource name. */
    val componentDrawables: Map<String, String>,
    /** Fallback `packageName` -> first mapped drawable resource name. */
    val packageDrawables: Map<String, String>,
    /** Exact `packageName/fullClassName` -> dynamic calendar drawable prefix (e.g. `calendar_`). */
    val calendarComponentPrefixes: Map<String, String>,
    /** Fallback `packageName` -> dynamic calendar drawable prefix. */
    val calendarPackagePrefixes: Map<String, String>,
    val iconBacks: List<String>,
    val iconMasks: List<String>,
    val iconUpons: List<String>,
    val scaleFactor: Float,
) {
    val mappedCount: Int
        get() = componentDrawables.size + calendarComponentPrefixes.size

    val hasFallbackComposition: Boolean
        get() = iconBacks.isNotEmpty() || iconMasks.isNotEmpty() || iconUpons.isNotEmpty()

    companion object {
        val EMPTY =
            AviumParsedAppFilter(
                componentDrawables = emptyMap(),
                packageDrawables = emptyMap(),
                calendarComponentPrefixes = emptyMap(),
                calendarPackagePrefixes = emptyMap(),
                iconBacks = emptyList(),
                iconMasks = emptyList(),
                iconUpons = emptyList(),
                scaleFactor = 1.0f,
            )
    }
}

/**
 * Pure XmlPullParser-based `appfilter.xml` parser supporting ADW, Nova, GO, CandyBar, and
 * Blueprint icon pack schemas (`<item>`, `<calendar>`, `<iconback>`, `<iconmask>`, `<iconupon>`,
 * `<scale>`).
 */
object AviumIconPackParser {

    private const val COMPONENT_PREFIX = "ComponentInfo{"
    private const val MIN_SCALE = 0.45f
    private const val MAX_SCALE = 1.25f

    @JvmStatic
    fun parse(parser: XmlPullParser): AviumParsedAppFilter {
        val componentDrawables = LinkedHashMap<String, String>(256)
        val packageDrawables = LinkedHashMap<String, String>(256)
        val calendarComponentPrefixes = LinkedHashMap<String, String>(16)
        val calendarPackagePrefixes = LinkedHashMap<String, String>(16)
        val iconBacks = ArrayList<String>(4)
        val iconMasks = ArrayList<String>(2)
        val iconUpons = ArrayList<String>(2)
        var scaleFactor = 1.0f

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG) {
                when (parser.name?.lowercase()) {
                    "item" -> {
                        val rawComponent = parser.getAttributeValue(null, "component")
                        val drawable = parser.getAttributeValue(null, "drawable")?.trim()
                        if (!rawComponent.isNullOrBlank() && !drawable.isNullOrBlank()) {
                            val parsed = parseComponentInfo(rawComponent)
                            if (parsed != null) {
                                val (pkg, cls) = parsed
                                val fullKey = "$pkg/$cls"
                                componentDrawables.putIfAbsent(fullKey, drawable)
                                packageDrawables.putIfAbsent(pkg, drawable)
                            }
                        }
                    }

                    "calendar" -> {
                        val rawComponent = parser.getAttributeValue(null, "component")
                        val prefix = parser.getAttributeValue(null, "prefix")?.trim()
                        if (!rawComponent.isNullOrBlank() && !prefix.isNullOrBlank()) {
                            val parsed = parseComponentInfo(rawComponent)
                            if (parsed != null) {
                                val (pkg, cls) = parsed
                                val fullKey = "$pkg/$cls"
                                calendarComponentPrefixes.putIfAbsent(fullKey, prefix)
                                calendarPackagePrefixes.putIfAbsent(pkg, prefix)
                            }
                        }
                    }

                    "iconback" -> collectImageAttributes(parser, iconBacks)
                    "iconmask" -> collectImageAttributes(parser, iconMasks)
                    "iconupon" -> collectImageAttributes(parser, iconUpons)

                    "scale" -> {
                        val rawFactor = parser.getAttributeValue(null, "factor")?.trim()
                        val parsedFactor = rawFactor?.toFloatOrNull()
                        if (parsedFactor != null && parsedFactor.isFinite()) {
                            scaleFactor = parsedFactor.coerceIn(MIN_SCALE, MAX_SCALE)
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        return AviumParsedAppFilter(
            componentDrawables = componentDrawables,
            packageDrawables = packageDrawables,
            calendarComponentPrefixes = calendarComponentPrefixes,
            calendarPackagePrefixes = calendarPackagePrefixes,
            iconBacks = iconBacks,
            iconMasks = iconMasks,
            iconUpons = iconUpons,
            scaleFactor = scaleFactor,
        )
    }

    /**
     * Parses `ComponentInfo{pkg/cls}` (or plain `pkg/cls`) into `(pkg, fullClassName)`.
     */
    @JvmStatic
    fun parseComponentInfo(raw: String): Pair<String, String>? {
        var trimmed = raw.trim()
        if (trimmed.startsWith(COMPONENT_PREFIX) && trimmed.endsWith("}")) {
            trimmed = trimmed.substring(COMPONENT_PREFIX.length, trimmed.length - 1).trim()
        }
        val slash = trimmed.indexOf('/')
        if (slash <= 0 || slash >= trimmed.length - 1) return null
        val pkg = trimmed.substring(0, slash).trim()
        var cls = trimmed.substring(slash + 1).trim()
        if (pkg.isEmpty() || cls.isEmpty()) return null
        if (cls.startsWith(".")) {
            cls = pkg + cls
        }
        return pkg to cls
    }

    private fun collectImageAttributes(parser: XmlPullParser, out: MutableList<String>) {
        val count = parser.attributeCount
        for (i in 0 until count) {
            val attrName = parser.getAttributeName(i)?.lowercase() ?: continue
            if (attrName.startsWith("img")) {
                val value = parser.getAttributeValue(i)?.trim()
                if (!value.isNullOrBlank()) {
                    out.add(value)
                }
            }
        }
    }
}
