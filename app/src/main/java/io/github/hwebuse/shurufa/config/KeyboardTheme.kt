package io.github.hwebuse.shurufa.config

import android.content.Context
import android.content.res.Configuration
import android.os.Build

enum class KeyboardThemePreset(val value: Int, val label: String) {
    DEFAULT(0, "默认"),
    WARM_PAPER(1, "素纸"),
    MIST_GRAY(2, "雾灰"),
    OLED_DARK(3, "纯黑"),
    MONET(4, "莫奈");

    companion object {
        fun fromValue(value: Int): KeyboardThemePreset =
            entries.firstOrNull { it.value == value } ?: DEFAULT
    }
}

/**
 * 原生 Canvas 键盘配色（支持 5 套素雅预设，默认跟随系统深浅色模式）。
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

        // 素纸米灰（温润低对比度，护眼耐看）
        private val WarmPaperLight = KeyboardPalette(
            isDark = false,
            keyboardBg = 0xFFECE9E2.toInt(),
            toolbarBg = 0xFFF5F3EE.toInt(),
            keyBg = 0xFFFDFCF9.toInt(),
            keyPressedBg = 0xFFE2DDD3.toInt(),
            keyShadow = 0x1D2B2720,
            funcKeyBg = 0xFFDBD6CC.toInt(),
            funcKeyPressedBg = 0xFFC8C1B4.toInt(),
            accentBg = 0xFF3E6B6B.toInt(),
            accentPressedBg = 0xFF2F5555.toInt(),
            accentText = 0xFFFFFFFF.toInt(),
            keyText = 0xFF272623.toInt(),
            hintText = 0xFF7B766C.toInt(),
            popupBg = 0xFFFDFCF9.toInt(),
            popupBorder = 0xFFD0C9BC.toInt(),
            divider = 0x1A2B2720,
            shieldBg = 0xFFE1EAE9.toInt(),
            shieldText = 0xFF2E5454.toInt(),
            undoBg = 0xFFF8EEDB.toInt(),
            undoText = 0xFF9A5B13.toInt()
        )

        private val WarmPaperDark = KeyboardPalette(
            isDark = true,
            keyboardBg = 0xFF1B1A18.toInt(),
            toolbarBg = 0xFF23211E.toInt(),
            keyBg = 0xFF2F2D29.toInt(),
            keyPressedBg = 0xFF423F39.toInt(),
            keyShadow = 0x44000000,
            funcKeyBg = 0xFF252320.toInt(),
            funcKeyPressedBg = 0xFF383530.toInt(),
            accentBg = 0xFF5D9290.toInt(),
            accentPressedBg = 0xFF4A7876.toInt(),
            accentText = 0xFFFFFFFF.toInt(),
            keyText = 0xFFEDEAE4.toInt(),
            hintText = 0xFFA29C92.toInt(),
            popupBg = 0xFF36342F.toInt(),
            popupBorder = 0xFF4F4B43.toInt(),
            divider = 0x24FFFFFF,
            shieldBg = 0xFF233232.toInt(),
            shieldText = 0xFF95C4C2.toInt(),
            undoBg = 0xFF382C18.toInt(),
            undoText = 0xFFF3C87B.toInt()
        )

        // 雾灰素雅（极简无彩色，专注打字）
        private val MistGrayLight = KeyboardPalette(
            isDark = false,
            keyboardBg = 0xFFE6E8EC.toInt(),
            toolbarBg = 0xFFF1F3F6.toInt(),
            keyBg = 0xFFFCFDFF.toInt(),
            keyPressedBg = 0xFFD7DCE3.toInt(),
            keyShadow = 0x1E000000,
            funcKeyBg = 0xFFD2D7DF.toInt(),
            funcKeyPressedBg = 0xFFBEC5D0.toInt(),
            accentBg = 0xFF4A5568.toInt(),
            accentPressedBg = 0xFF374151.toInt(),
            accentText = 0xFFFFFFFF.toInt(),
            keyText = 0xFF1F242B.toInt(),
            hintText = 0xFF6E7682.toInt(),
            popupBg = 0xFFFFFFFF.toInt(),
            popupBorder = 0xFFCAD0D8.toInt(),
            divider = 0x18000000,
            shieldBg = 0xFFE4E7EC.toInt(),
            shieldText = 0xFF374151.toInt(),
            undoBg = 0xFFF5EFE3.toInt(),
            undoText = 0xFF8C5A1E.toInt()
        )

        private val MistGrayDark = KeyboardPalette(
            isDark = true,
            keyboardBg = 0xFF17191C.toInt(),
            toolbarBg = 0xFF1F2227.toInt(),
            keyBg = 0xFF2C3036.toInt(),
            keyPressedBg = 0xFF3F454E.toInt(),
            keyShadow = 0x44000000,
            funcKeyBg = 0xFF23262C.toInt(),
            funcKeyPressedBg = 0xFF343942.toInt(),
            accentBg = 0xFF647082.toInt(),
            accentPressedBg = 0xFF515C6D.toInt(),
            accentText = 0xFFFFFFFF.toInt(),
            keyText = 0xFFE8ECEF.toInt(),
            hintText = 0xFF949CA6.toInt(),
            popupBg = 0xFF343941.toInt(),
            popupBorder = 0xFF4B525D.toInt(),
            divider = 0x24FFFFFF,
            shieldBg = 0xFF292E36.toInt(),
            shieldText = 0xFFCBD2DB.toInt(),
            undoBg = 0xFF362B19.toInt(),
            undoText = 0xFFECC682.toInt()
        )

        // 纯黑夜间（AMOLED 省电）
        private val OledBlack = KeyboardPalette(
            isDark = true,
            keyboardBg = 0xFF000000.toInt(),
            toolbarBg = 0xFF0A0B0E.toInt(),
            keyBg = 0xFF1A1D22.toInt(),
            keyPressedBg = 0xFF2C313A.toInt(),
            keyShadow = 0x00000000,
            funcKeyBg = 0xFF12151A.toInt(),
            funcKeyPressedBg = 0xFF252A33.toInt(),
            accentBg = 0xFF4C7BE8.toInt(),
            accentPressedBg = 0xFF3560C9.toInt(),
            accentText = 0xFFFFFFFF.toInt(),
            keyText = 0xFFECEFF4.toInt(),
            hintText = 0xFF838C9A.toInt(),
            popupBg = 0xFF232730.toInt(),
            popupBorder = 0xFF3B414E.toInt(),
            divider = 0x22FFFFFF,
            shieldBg = 0xFF152036.toInt(),
            shieldText = 0xFF93B5FC.toInt(),
            undoBg = 0xFF2B1F0E.toInt(),
            undoText = 0xFFF4C96E.toInt()
        )

        fun fromContext(context: Context, preset: KeyboardThemePreset = KeyboardThemePreset.DEFAULT): KeyboardPalette {
            val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val isDark = nightMask == Configuration.UI_MODE_NIGHT_YES
            return when (preset) {
                KeyboardThemePreset.DEFAULT -> if (isDark) Dark else Light
                KeyboardThemePreset.WARM_PAPER -> if (isDark) WarmPaperDark else WarmPaperLight
                KeyboardThemePreset.MIST_GRAY -> if (isDark) MistGrayDark else MistGrayLight
                KeyboardThemePreset.OLED_DARK -> OledBlack
                KeyboardThemePreset.MONET -> buildMonetOrFallback(context, isDark)
            }
        }

        private fun buildMonetOrFallback(context: Context, isDark: Boolean): KeyboardPalette {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                return if (isDark) Dark else Light
            }
            return runCatching {
                val res = context.resources
                val bg = res.getColor(
                    if (isDark) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_100,
                    context.theme
                )
                val toolbar = res.getColor(
                    if (isDark) android.R.color.system_neutral1_800 else android.R.color.system_neutral1_50,
                    context.theme
                )
                val key = res.getColor(
                    if (isDark) android.R.color.system_neutral1_700 else android.R.color.system_neutral1_0,
                    context.theme
                )
                val keyPress = res.getColor(
                    if (isDark) android.R.color.system_neutral1_600 else android.R.color.system_neutral2_100,
                    context.theme
                )
                val funcKey = res.getColor(
                    if (isDark) android.R.color.system_neutral2_800 else android.R.color.system_neutral2_200,
                    context.theme
                )
                val funcPress = res.getColor(
                    if (isDark) android.R.color.system_neutral2_600 else android.R.color.system_neutral2_300,
                    context.theme
                )
                val accent = res.getColor(
                    if (isDark) android.R.color.system_accent1_400 else android.R.color.system_accent1_600,
                    context.theme
                )
                val accentPress = res.getColor(
                    if (isDark) android.R.color.system_accent1_500 else android.R.color.system_accent1_700,
                    context.theme
                )
                val shieldBg = res.getColor(
                    if (isDark) android.R.color.system_accent1_900 else android.R.color.system_accent1_100,
                    context.theme
                )
                val shieldText = res.getColor(
                    if (isDark) android.R.color.system_accent1_200 else android.R.color.system_accent1_800,
                    context.theme
                )
                val base = if (isDark) Dark else Light
                base.copy(
                    keyboardBg = bg,
                    toolbarBg = toolbar,
                    keyBg = key,
                    keyPressedBg = keyPress,
                    funcKeyBg = funcKey,
                    funcKeyPressedBg = funcPress,
                    accentBg = accent,
                    accentPressedBg = accentPress,
                    accentText = if (isDark) 0xFF0E1217.toInt() else 0xFFFFFFFF.toInt(),
                    popupBg = key,
                    shieldBg = shieldBg,
                    shieldText = shieldText
                )
            }.getOrElse { if (isDark) Dark else Light }
        }
    }
}
