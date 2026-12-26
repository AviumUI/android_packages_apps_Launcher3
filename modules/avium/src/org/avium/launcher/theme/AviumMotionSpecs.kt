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

package org.avium.launcher.theme

import android.view.View
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce

object AviumMotionSpecs {
    const val FAST_SPATIAL_DAMPING = 0.6f
    const val FAST_SPATIAL_STIFFNESS = 800f

    const val DEFAULT_SPATIAL_DAMPING = 0.8f
    const val DEFAULT_SPATIAL_STIFFNESS = 380f

    const val SLOW_SPATIAL_DAMPING = 0.8f
    const val SLOW_SPATIAL_STIFFNESS = 200f

    const val DEFAULT_EFFECTS_DAMPING = 1.0f
    const val DEFAULT_EFFECTS_STIFFNESS = 1600f

    @JvmStatic
    fun fastSpatialForce(finalPosition: Float = 0f): SpringForce =
        SpringForce(finalPosition)
            .setDampingRatio(FAST_SPATIAL_DAMPING)
            .setStiffness(FAST_SPATIAL_STIFFNESS)

    @JvmStatic
    fun defaultSpatialForce(finalPosition: Float = 0f): SpringForce =
        SpringForce(finalPosition)
            .setDampingRatio(DEFAULT_SPATIAL_DAMPING)
            .setStiffness(DEFAULT_SPATIAL_STIFFNESS)

    @JvmStatic
    fun slowSpatialForce(finalPosition: Float = 0f): SpringForce =
        SpringForce(finalPosition)
            .setDampingRatio(SLOW_SPATIAL_DAMPING)
            .setStiffness(SLOW_SPATIAL_STIFFNESS)

    @JvmStatic
    fun defaultEffectsForce(finalPosition: Float = 0f): SpringForce =
        SpringForce(finalPosition)
            .setDampingRatio(DEFAULT_EFFECTS_DAMPING)
            .setStiffness(DEFAULT_EFFECTS_STIFFNESS)

    @JvmStatic
    fun createSpatialSpring(
        view: View,
        property: DynamicAnimation.ViewProperty,
        targetValue: Float,
        fast: Boolean = false,
    ): SpringAnimation =
        SpringAnimation(view, property).apply {
            spring = if (fast) fastSpatialForce(targetValue) else defaultSpatialForce(targetValue)
        }

    @JvmStatic
    fun createSpring(
        view: View,
        property: DynamicAnimation.ViewProperty,
        targetValue: Float,
        stiffness: Float,
        dampingRatio: Float,
    ): SpringAnimation =
        SpringAnimation(view, property).apply {
            spring =
                SpringForce(targetValue)
                    .setStiffness(stiffness)
                    .setDampingRatio(dampingRatio)
        }
}
