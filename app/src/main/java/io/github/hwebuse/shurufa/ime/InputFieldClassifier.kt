package io.github.hwebuse.shurufa.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * 输入框类型与回车动作分类器（纯 Kotlin，零 Android 运行时依赖，便于单元测试）。
 */
object InputFieldClassifier {

    enum class LayoutMode {
        QWERTY,
        NUMERIC
    }

    data class FieldProfile(
        val isPassword: Boolean,
        val initialLayout: LayoutMode,
        val actionId: Int,
        val actionLabel: String,
        val performsEditorAction: Boolean
    )

    fun classify(editorInfo: EditorInfo?): FieldProfile {
        if (editorInfo == null) {
            return FieldProfile(
                isPassword = false,
                initialLayout = LayoutMode.QWERTY,
                actionId = EditorInfo.IME_ACTION_UNSPECIFIED,
                actionLabel = "换行",
                performsEditorAction = false
            )
        }
        return classify(
            inputType = editorInfo.inputType,
            imeOptions = editorInfo.imeOptions,
            actionLabelOverride = editorInfo.actionLabel?.toString()
        )
    }

    fun classify(
        inputType: Int,
        imeOptions: Int,
        actionLabelOverride: String? = null
    ): FieldProfile {
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION

        val isPassword = when (inputClass) {
            InputType.TYPE_CLASS_TEXT -> {
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            }
            InputType.TYPE_CLASS_NUMBER -> {
                variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            }
            else -> false
        }

        val initialLayout = when (inputClass) {
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_CLASS_PHONE,
            InputType.TYPE_CLASS_DATETIME -> LayoutMode.NUMERIC
            else -> LayoutMode.QWERTY
        }

        val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val maskedAction = imeOptions and EditorInfo.IME_MASK_ACTION
        val isMultiLineText = inputClass == InputType.TYPE_CLASS_TEXT &&
            (inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0

        val performsAction = !noEnterAction && when (maskedAction) {
            EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_SEARCH,
            EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_NEXT,
            EditorInfo.IME_ACTION_DONE,
            EditorInfo.IME_ACTION_PREVIOUS -> true
            else -> false
        } && !(isMultiLineText && maskedAction == EditorInfo.IME_ACTION_NONE)

        val label = if (!actionLabelOverride.isNullOrBlank() && performsAction) {
            actionLabelOverride.take(4)
        } else if (!performsAction) {
            "换行"
        } else {
            when (maskedAction) {
                EditorInfo.IME_ACTION_SEND -> "发送"
                EditorInfo.IME_ACTION_SEARCH -> "搜索"
                EditorInfo.IME_ACTION_GO -> "前往"
                EditorInfo.IME_ACTION_NEXT -> "下一项"
                EditorInfo.IME_ACTION_DONE -> "完成"
                EditorInfo.IME_ACTION_PREVIOUS -> "上一项"
                else -> "换行"
            }
        }

        return FieldProfile(
            isPassword = isPassword,
            initialLayout = initialLayout,
            actionId = if (performsAction) maskedAction else EditorInfo.IME_ACTION_NONE,
            actionLabel = label,
            performsEditorAction = performsAction
        )
    }
}
