package com.familyrecipes.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/** AES-GCM at rest. The admin API never returns ciphertext or plaintext keys. */
@Component
public class AiSecretCipher {
    private static final String PREFIX = "v1:";
    private SecretKeySpec key;
    /** 旧版直接用 SHA-256(JWT_SECRET) 加密的数据仍能解开，避免升级后后台 AI 配置全部失效。 */
    private SecretKeySpec legacyKey;
    private final SecureRandom random = new SecureRandom();

    @Value("${app.ai.config-secret:}") private String dedicatedSecret;
    @Value("${jwt.secret:}") private String jwtSecret;

    public AiSecretCipher(@Value("${app.ai.config-secret:}") String secret) {
        if (secret != null && !secret.isBlank()) this.key = keyFrom(secret.getBytes(StandardCharsets.UTF_8));
    }

    @jakarta.annotation.PostConstruct
    public void initKey() {
        if (this.key != null) return; // 直接传入密钥的测试/工具场景
        this.key = keyFrom(com.familyrecipes.util.SecretKeys.material(dedicatedSecret, jwtSecret, "AI_CONFIG_SECRET"));
        if (jwtSecret != null && !jwtSecret.isBlank()) {
            this.legacyKey = keyFrom(jwtSecret.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static SecretKeySpec keyFrom(byte[] material) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(material);
            return new SecretKeySpec(digest, "AES");
        } catch (Exception e) {
            throw new IllegalStateException("Cannot initialize AI secret cipher", e);
        }
    }

    public String encrypt(String plain) {
        if (plain == null || plain.isBlank()) return "";
        try {
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] packed = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, packed, 0, iv.length);
            System.arraycopy(encrypted, 0, packed, iv.length, encrypted.length);
            return PREFIX + Base64.getEncoder().encodeToString(packed);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot encrypt AI credential", e);
        }
    }

    public String decrypt(String stored) {
        if (stored == null || stored.isBlank()) return "";
        if (!stored.startsWith(PREFIX)) throw new IllegalStateException("Unsupported AI credential format");
        byte[] packed = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
        byte[] iv = new byte[12];
        byte[] encrypted = new byte[packed.length - iv.length];
        System.arraycopy(packed, 0, iv, 0, iv.length);
        System.arraycopy(packed, iv.length, encrypted, 0, encrypted.length);
        for (SecretKeySpec candidate : new SecretKeySpec[]{key, legacyKey}) {
            if (candidate == null) continue;
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, candidate, new GCMParameterSpec(128, iv));
                return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
            } catch (java.security.GeneralSecurityException ignored) {
                // 换下一把历史密钥再试
            }
        }
        throw new IllegalStateException("Cannot decrypt AI credential");
    }
}
