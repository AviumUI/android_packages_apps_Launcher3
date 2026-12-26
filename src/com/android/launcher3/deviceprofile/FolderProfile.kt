/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.launcher3.deviceprofile

import android.content.res.Resources
import android.graphics.Point
import android.util.DisplayMetrics
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.R
import com.android.launcher3.Utilities.pxFromSp
import com.android.launcher3.icons.IconNormalizer
import com.android.launcher3.responsive.CalculatedCellSpec
import com.android.launcher3.responsive.CalculatedResponsiveSpec
import com.android.launcher3.util.CellContentDimensions
import com.android.launcher3.util.IconSizeSteps
import kotlin.math.max

data class FolderProfile(
    val labelTextSizePx: Int,
    val childIconSizePx: Int,
    val childTextSizePx: Int,
    val maxChildTextLineCount: Int,
    val childDrawablePaddingPx: Int,
    val cellLayoutBorderSpacePx: Point,
    val contentPaddingLeftRight: Int,
    val contentPaddingTop: Int,
    val footerHeightPx: Int,
    val cellWidthPx: Int,
    val cellHeightPx: Int,
    val labelTextScale: Float,
    val numRows: Int,
    val numColumns: Int,
    var folderIconSizePx: Int,
    var folderIconOffsetYPx: Int,
) {
    companion object Factory {

        private const val MIN_FOLDER_TEXT_SIZE_SP: Float = 16f

        fun createFolderProfile(
            metrics: DisplayMetrics,
            inv: InvariantDeviceProfile,
            typeIndex: Int,
            res: Resources,
            responsiveFolderHeightSpec: CalculatedResponsiveSpec,
            responsiveWorkspaceCellSpec: CalculatedCellSpec,
            responsiveFolderWidthSpec: CalculatedResponsiveSpec,
            iconSizeSteps: IconSizeSteps,
            workspaceProfile: WorkspaceProfile,
        ): FolderProfile {
            val folderLabelTextScale = res.getFloat(R.dimen.folder_label_text_scale)
            val minLabelTextSize: Int = pxFromSp(MIN_FOLDER_TEXT_SIZE_SP, metrics, 1f)
            val density = metrics.density
            val numCols = max(1, inv.numFolderColumns[typeIndex])
            val numRows = max(1, inv.numFolderRows[typeIndex])

            // Generous expanded folder width (~20dp horizontal screen margins on phones,
            // capped at 420dp on tablets/landscape so large screens stay well-proportioned).
            val outerSideMarginPx = Math.round(20f * density)
            val maxCardWidthPx = Math.round(420f * density)
            val desiredCardWidthPx =
                kotlin.math.min(maxCardWidthPx, max(1, metrics.widthPixels - outerSideMarginPx * 2))
            val contentPadLR = max(responsiveFolderWidthSpec.startPaddingPx, Math.round(22f * density))
            val contentPadTop = max(responsiveFolderHeightSpec.startPaddingPx, Math.round(20f * density))
            val footerH = max(responsiveFolderHeightSpec.endPaddingPx, Math.round(24f * density))
            val gutterX = responsiveFolderWidthSpec.gutterPx
            val gutterY = max(responsiveFolderHeightSpec.gutterPx, Math.round(8f * density))

            val widenedCellWidthPx =
                (desiredCardWidthPx - contentPadLR * 2 - max(0, numCols - 1) * gutterX) / numCols
            val folderCellWidthPx = max(responsiveFolderWidthSpec.cellSizePx, widenedCellWidthPx)

            val userIconScale = inv.userIconScale
            var folderChildIconSizePx =
                Math.round(responsiveWorkspaceCellSpec.iconSize * userIconScale)
            var folderChildTextSizePx = responsiveWorkspaceCellSpec.iconTextSize
            val maxIconInCellW = max(1, folderCellWidthPx - Math.round(6f * density))
            if (folderChildIconSizePx > maxIconInCellW) {
                folderChildIconSizePx = maxIconInCellW
            }

            var folderChildDrawablePaddingPx = responsiveWorkspaceCellSpec.iconDrawablePadding
            val cellContentDimensions =
                CellContentDimensions(
                    folderChildIconSizePx,
                    folderChildDrawablePaddingPx,
                    folderChildTextSizePx,
                    responsiveWorkspaceCellSpec.iconTextMaxLineCount,
                )
            val minComfortableCellH =
                cellContentDimensions.getCellContentHeight() + Math.round(14f * density)
            val folderCellHeightPx =
                max(responsiveFolderHeightSpec.cellSizePx, minComfortableCellH)
            cellContentDimensions.resizeToFitCellHeight(folderCellHeightPx, iconSizeSteps)
            if (kotlin.math.abs(userIconScale - 1f) < 0.001f) {
                folderChildIconSizePx = cellContentDimensions.iconSizePx
            }
            folderChildDrawablePaddingPx = cellContentDimensions.iconDrawablePaddingPx
            folderChildTextSizePx = cellContentDimensions.iconTextSizePx
            val folderIconSizePx =
                Math.round(workspaceProfile.iconSizePx * IconNormalizer.ICON_VISIBLE_AREA_FACTOR)
            return FolderProfile(
                labelTextSizePx =
                    max(
                        minLabelTextSize,
                        (responsiveWorkspaceCellSpec.iconTextSize * folderLabelTextScale).toInt(),
                    ),
                childIconSizePx = folderChildIconSizePx,
                childTextSizePx = folderChildTextSizePx,
                maxChildTextLineCount = cellContentDimensions.maxLineCount,
                childDrawablePaddingPx = folderChildDrawablePaddingPx,
                cellLayoutBorderSpacePx = Point(gutterX, gutterY),
                contentPaddingLeftRight = contentPadLR,
                contentPaddingTop = contentPadTop,
                footerHeightPx = footerH,
                cellWidthPx = folderCellWidthPx,
                cellHeightPx = folderCellHeightPx,
                labelTextScale = folderLabelTextScale,
                numRows = numRows,
                numColumns = numCols,
                folderIconSizePx = folderIconSizePx,
                folderIconOffsetYPx = (workspaceProfile.iconSizePx - folderIconSizePx) / 2,
            )
        }
    }
}
