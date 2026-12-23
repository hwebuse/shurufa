package io.github.hwebuse.shurufa.ime

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * 线性马达触感反馈助手（兼容 Redmi Note 9 Pro / MIUI 14 / Android 12+）。
 * 区分普通字符键与功能键震感，并支持毫秒级自定义强度（5ms ~ 30ms）。
 */
class HapticHelper(context: Context) {

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        manager?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun performKeyTap(enabled: Boolean, baseDurationMs: Int, isFunctionKey: Boolean = false) {
        if (!enabled) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val duration = if (isFunctionKey) {
            (baseDurationMs + 4).coerceIn(5, 34).toLong()
        } else {
            baseDurationMs.coerceIn(5, 30).toLong()
        }
        val amplitude = if (v.hasAmplitudeControl()) {
            if (isFunctionKey) 175 else 120
        } else {
            VibrationEffect.DEFAULT_AMPLITUDE
        }
        runCatching {
            v.vibrate(VibrationEffect.createOneShot(duration, amplitude))
        }
    }

    fun performTick(enabled: Boolean, baseDurationMs: Int) {
        if (!enabled) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val duration = (baseDurationMs / 2).coerceIn(4, 12).toLong()
        val amplitude = if (v.hasAmplitudeControl()) 75 else VibrationEffect.DEFAULT_AMPLITUDE
        runCatching {
            v.vibrate(VibrationEffect.createOneShot(duration, amplitude))
        }
    }
}
