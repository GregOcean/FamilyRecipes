package com.familyrecipes.android.util

import android.content.Context
import com.familyrecipes.android.R

object PasswordRules {
    enum class Error { REQUIRED, TOO_SHORT, TOO_LONG }

    /** 纯校验逻辑，便于单元测试；界面层再映射成可本地化的文案。 */
    fun validate(password: String): Error? = when {
        password.isBlank() -> Error.REQUIRED
        password.length < 8 -> Error.TOO_SHORT
        password.toByteArray(Charsets.UTF_8).size > 72 -> Error.TOO_LONG
        else -> null
    }

    fun registrationError(context: Context, password: String): String? =
        when (validate(password)) {
            Error.REQUIRED -> context.getString(R.string.password_required)
            Error.TOO_SHORT -> context.getString(R.string.password_too_short)
            Error.TOO_LONG -> context.getString(R.string.password_too_long)
            null -> null
        }
}
