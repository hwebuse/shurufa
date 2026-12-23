package io.github.hwebuse.shurufa.config

import android.content.Context
import android.content.res.Configuration

/**
 * 原生 Canvas 键盘配色（自动跟随系统深浅色模式）。
 */
data class KeyboardPalette(
    val isDark: Boolean,
    val keyboardBg: Int,
    val toolbarBg: Int,
    val keyBg: Int,
    val keyPressedBg: Int,
    val keyShadow: Int,
    val funcKeyBg: Int,
    val funcKeyPressedBg: Int,
    val accentBg: Int,
    val accentPressedBg: Int,
    val accentText: Int,
    val keyText: Int,
    val hintText: Int,
    val popupBg: Int,
    val popupBorder: Int,
    val divider: Int,
    val shieldBg: Int,
    val shieldText: Int,
    val undoBg: Int,
    val undoText: Int
) {
    companion object {
        private val Light = KeyboardPalette(
            isDark = false,
            keyboardBg = 0xFFE9EEF5.toInt(),
            toolbarBg = 0xFFF3F6FA.toInt(),
            keyBg = 0xFFFFFFFF.toInt(),
            keyPressedBg = 0xFFD9E4F5.toInt(),
            keyShadow = 0x22000000,
            funcKeyBg = 0xFFD5DCE6.toInt(),
            funcKeyPressedBg = 0xFFBAC6D6.toInt(),
            accentBg = 0xFF2F6BFF.toInt(),
            accentPressedBg = 0xFF1F54D6.toInt(),
            accentText = 0xFFFFFFFF.toInt(),
            keyText = 0xFF1B2330.toInt(),
            hintText = 0xFF6B778C.toInt(),
            popupBg = 0xFFFFFFFF.toInt(),
            popupBorder = 0xFFCBD5E1.toInt(),
            divider = 0x1A000000,
            shieldBg = 0xFFE7F0FF.toInt(),
            shieldText = 0xFF1E4FD6.toInt(),
            undoBg = 0xFFFFF3E0.toInt(),
            undoText = 0xFFB45309.toInt()
        )

        private val Dark = KeyboardPalette(
            isDark = true,
            keyboardBg = 0xFF14181F.toInt(),
            toolbarBg = 0xFF1C222B.toInt(),
            keyBg = 0xFF2A323F.toInt(),
            keyPressedBg = 0xFF3E4A5C.toInt(),
            keyShadow = 0x44000000,
            funcKeyBg = 0xFF202733.toInt(),
            funcKeyPressedBg = 0xFF344052.toInt(),
            accentBg = 0xFF4C82FF.toInt(),
            accentPressedBg = 0xFF3366E6.toInt(),
            accentText = 0xFFFFFFFF.toInt(),
            keyText = 0xFFF1F5F9.toInt(),
            hintText = 0xFF94A3B8.toInt(),
            popupBg = 0xFF333D4D.toInt(),
            popupBorder = 0xFF4B586E.toInt(),
            divider = 0x26FFFFFF,
            shieldBg = 0xFF1D2C47.toInt(),
            shieldText = 0xFF93C5FD.toInt(),
            undoBg = 0xFF3B2A14.toInt(),
            undoText = 0xFFFCD34D.toInt()
        )

        fun fromContext(context: Context): KeyboardPalette {
            val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return if (nightMask == Configuration.UI_MODE_NIGHT_YES) Dark else Light
        }
    }
}
