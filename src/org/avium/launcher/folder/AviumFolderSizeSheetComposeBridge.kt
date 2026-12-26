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

package org.avium.launcher.folder

import android.content.Context
import android.view.View
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.android.launcher3.R
import java.util.function.IntPredicate

/** Thin Launcher3 bridge forwarding to the standalone [AviumFolderSizeSheetScreen] in avium-launcher. */
object AviumFolderSizeSheetComposeBridge {

    @JvmStatic
    @Suppress("UNUSED_PARAMETER")
    fun createContentView(
        context: Context,
        spanXs: IntArray,
        spanYs: IntArray,
        selectedIndex: Int,
        maxSpanX: Int,
        maxSpanY: Int,
        onSelected: IntPredicate,
    ): View =
        ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            val title = context.getString(R.string.avium_folder_size_title)
            setContent {
                AviumFolderSizeSheetScreen(
                    title = title,
                    spanXs = spanXs,
                    spanYs = spanYs,
                    selectedIndex = selectedIndex,
                    onSelected = onSelected,
                )
            }
        }
}
