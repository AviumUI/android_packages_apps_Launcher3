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

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal

/**
 * Lightweight wrapper around Android's native [BiometricPrompt] (fingerprint / face / screen lock
 * credential fallback) with automatic graceful pass-through on unsecured devices.
 */
object AviumBiometricHelper {

    private const val ALLOWED_AUTHENTICATORS =
        BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

    @JvmStatic
    fun canAuthenticate(context: Context): Boolean {
        val bm = context.getSystemService(BiometricManager::class.java)
        if (bm != null) {
            val res = runCatching { bm.canAuthenticate(ALLOWED_AUTHENTICATORS) }.getOrDefault(-1)
            if (res == BiometricManager.BIOMETRIC_SUCCESS) return true
        }
        val km = context.getSystemService(KeyguardManager::class.java)
        return km?.isDeviceSecure == true
    }

    @JvmStatic
    fun authenticateIfRequired(
        context: Context,
        title: CharSequence,
        subtitle: CharSequence,
        requireAuth: Boolean,
        onSuccess: () -> Unit,
    ) {
        if (!requireAuth || !canAuthenticate(context)) {
            onSuccess()
            return
        }

        val prompt =
            runCatching {
                BiometricPrompt.Builder(context)
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
                    .build()
            }.getOrNull()

        if (prompt == null) {
            onSuccess()
            return
        }

        val cancellationSignal = CancellationSignal()
        prompt.authenticate(
            cancellationSignal,
            context.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    result: BiometricPrompt.AuthenticationResult?,
                ) {
                    onSuccess()
                }
            },
        )
    }
}
