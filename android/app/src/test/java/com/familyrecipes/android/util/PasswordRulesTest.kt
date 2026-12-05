package com.familyrecipes.android.util

import org.junit.Assert.*
import org.junit.Test

class PasswordRulesTest {
    @Test fun rejectsShortPasswordsBeforeSendingRequest() {
        assertEquals(PasswordRules.Error.TOO_SHORT, PasswordRules.validate("123"))
        assertEquals(PasswordRules.Error.REQUIRED, PasswordRules.validate("       "))
        assertNull(PasswordRules.validate("local-test-123"))
    }

    @Test fun respectsBcryptUtf8ByteLimit() {
        assertNull(PasswordRules.validate("中".repeat(24)))
        assertEquals(PasswordRules.Error.TOO_LONG, PasswordRules.validate("中".repeat(25)))
        assertEquals(PasswordRules.Error.TOO_LONG, PasswordRules.validate("a".repeat(73)))
    }
}
