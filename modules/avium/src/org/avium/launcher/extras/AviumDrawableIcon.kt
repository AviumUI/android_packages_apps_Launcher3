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

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.avium.launcher.settings.AviumIconShapeData

private const val MAX_PREVIEW_ICON_PX = 144

internal class AviumNormalizedIconShape(private val sourcePath: Path) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val scaled = Path(sourcePath)
        val matrix = Matrix().apply { setScale(size.width / 100f, size.height / 100f) }
        scaled.transform(matrix)
        return Outline.Generic(scaled.asComposePath())
    }
}

@Composable
internal fun AviumDrawableIcon(
    drawable: Drawable?,
    contentDescription: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    iconShape: AviumIconShapeData? = null,
) {
    val density = LocalDensity.current
    val targetPx =
        with(density) { size.toPx().roundToInt().coerceIn(48, MAX_PREVIEW_ICON_PX) }

    val imageBitmap =
        remember(drawable, targetPx) {
            if (drawable == null) {
                null
            } else {
                runCatching {
                    val bmp = Bitmap.createBitmap(targetPx, targetPx, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    val oldBounds = Rect(drawable.bounds)
                    drawable.setBounds(0, 0, targetPx, targetPx)
                    drawable.draw(canvas)
                    drawable.bounds = oldBounds
                    bmp.asImageBitmap()
                }.getOrNull()
            }
        }

    val clipShape: Shape =
        remember(iconShape) {
            if (iconShape != null) AviumNormalizedIconShape(iconShape.path)
            else RoundedCornerShape(size * 0.24f)
        }

    if (imageBitmap != null) {
        Image(
            bitmap = imageBitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size).clip(clipShape),
        )
    } else {
        Box(
            modifier =
                modifier
                    .size(size)
                    .clip(clipShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Apps,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(size * 0.55f),
            )
        }
    }
}
