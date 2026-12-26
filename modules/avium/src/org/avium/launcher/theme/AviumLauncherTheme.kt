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

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.avium.launcher.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Corner and spacing tokens aligned with Android 17 SettingsLib Spa expressive specifications.
 */
object AviumCorners {
    // Matches SettingsRadius.large2 (20dp) / SettingsRadius.extraSmall2 (4dp) / SettingsSpace.extraSmall1 (2dp)
    val GroupOuter: Dp = 24.dp
    val GroupInner: Dp = 4.dp
    // Matches IllustrationPreference protection_background (28dp)
    val IllustrationOuter: Dp = 28.dp
    val InnerControl: Dp = 16.dp
    val FloatingBar: Dp = 32.dp
    val SegmentedGap: Dp = 2.dp
}

object AviumCardShapes {
    fun forPosition(index: Int, count: Int): Shape {
        if (count <= 1) return RoundedCornerShape(AviumCorners.GroupOuter)
        return when (index) {
            0 ->
                RoundedCornerShape(
                    topStart = AviumCorners.GroupOuter,
                    topEnd = AviumCorners.GroupOuter,
                    bottomStart = AviumCorners.GroupInner,
                    bottomEnd = AviumCorners.GroupInner,
                )
            count - 1 ->
                RoundedCornerShape(
                    topStart = AviumCorners.GroupInner,
                    topEnd = AviumCorners.GroupInner,
                    bottomStart = AviumCorners.GroupOuter,
                    bottomEnd = AviumCorners.GroupOuter,
                )
            else -> RoundedCornerShape(AviumCorners.GroupInner)
        }
    }
}

@Composable
fun AviumLauncherTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val colorScheme =
        remember(context, darkTheme, configuration) {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
