package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PasswordPolicyTest {
    @Test
    void acceptsSixCharacterMixedPassword() {
        assertDoesNotThrow(() -> PasswordPolicy.validate("ab12cd"));
        assertDoesNotThrow(() -> PasswordPolicy.validate("abc!23"));
        assertDoesNotThrow(() -> PasswordPolicy.validate("做菜1234"));
    }

    @Test
    void rejectsTooShort() {
        ApiException e = assertThrows(ApiException.class, () -> PasswordPolicy.validate("a1"));
        assertEquals(400, e.getStatus());
    }

    @Test
    void rejectsSingleCharacterCategory() {
        assertThrows(ApiException.class, () -> PasswordPolicy.validate("abcdef"));
        assertThrows(ApiException.class, () -> PasswordPolicy.validate("123456789"));
        assertThrows(ApiException.class, () -> PasswordPolicy.validate("!!!!!!"));
    }

    @Test
    void rejectsCommonPasswords() {
        assertThrows(ApiException.class, () -> PasswordPolicy.validate("password"));
        assertThrows(ApiException.class, () -> PasswordPolicy.validate("admin123"));
        assertThrows(ApiException.class, () -> PasswordPolicy.validate("abc123456"));
        assertThrows(ApiException.class, () -> PasswordPolicy.validate("abc1234567"));
    }

    @Test
    void rejectsSequentialAndRepeated() {
        assertThrows(ApiException.class, () -> PasswordPolicy.validate("abcdef12"));
        assertThrows(ApiException.class, () -> PasswordPolicy.validate("654321a"));
        assertThrows(ApiException.class, () -> PasswordPolicy.validate("aaaaaa1"));
    }

    @Test
    void rejectsWhitespaceAndOverlong() {
        assertThrows(ApiException.class, () -> PasswordPolicy.validate("abc 123"));
        assertThrows(ApiException.class, () -> PasswordPolicy.validate(" abc123"));
        String longPassword = "做菜".repeat(40) + "a1";
        assertThrows(ApiException.class, () -> PasswordPolicy.validate(longPassword));
    }
}
