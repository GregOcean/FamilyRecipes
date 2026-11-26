package com.familyrecipes.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AiSecretCipherTest {
    @Test void roundTripsAndRejectsTampering() {
        var cipher = new AiSecretCipher("test-secret-long-enough-for-aes");
        String stored = cipher.encrypt("sk-live-secret");
        assertTrue(stored.startsWith("v1:"));
        assertEquals("sk-live-secret", cipher.decrypt(stored));
        assertThrows(IllegalStateException.class, () -> cipher.decrypt(stored.substring(0, stored.length() - 2) + "AA"));
    }
}
