package com.wusui.androidautoclick.engine

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import com.wusui.androidautoclick.data.AppStore

/**
 * Platform vibrator for a successful injected click. No sound, no notification.
 * Honors the system haptic-feedback setting (available since well before minSdk 26).
 */
object ClickHaptic {

    fun onSuccessfulInject() {
        if (!AppStore.clickHaptic.value) return
        val ctx = AppStore.appContext ?: return
        tick(ctx)
    }

    fun tick(context: Context) {
        try {
            if (!systemHapticEnabled(context)) return
            val vibrator = vibrator(context) ?: return
            if (!vibrator.hasVibrator()) return
            val effect = VibrationEffect.createOneShot(
                ClickHapticPolicy.TICK_MS,
                VibrationEffect.DEFAULT_AMPLITUDE
            )
            if (Build.VERSION.SDK_INT >= 33) {
                vibrator.vibrate(
                    effect,
                    VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_TOUCH)
                        .build()
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect)
            }
        } catch (_: Exception) {
        }
    }

    private fun systemHapticEnabled(context: Context): Boolean {
        return try {
            // Present since API 1; still the minSdk-26 way to honor the system haptic toggle.
            @Suppress("DEPRECATION")
            Settings.System.getInt(
                context.contentResolver,
                Settings.System.HAPTIC_FEEDBACK_ENABLED,
                1
            ) != 0
        } catch (_: Exception) {
            true
        }
    }

    private fun vibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
    }
}
