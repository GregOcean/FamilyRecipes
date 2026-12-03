package com.familyrecipes.android.util

import android.content.Context
import com.familyrecipes.android.R

object PasswordRules {
    fun registrationError(context: Context, password: String): String? = when {
        password.isBlank() -> context.getString(R.string.password_required)
        password.length < 8 -> context.getString(R.string.password_too_short)
        password.toByteArray(Charsets.UTF_8).size > 72 -> context.getString(R.string.password_too_long)
        else -> null
    }
}
