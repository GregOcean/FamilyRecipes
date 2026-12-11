package com.familyrecipes.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 各用途密钥的解析规则：优先用专用环境变量；没配就用 JWT_SECRET 按用途标签派生，
 * 保证不同用途拿到不同密钥，且绝不会出现空密钥。
 */
public final class SecretKeys {
    private SecretKeys() { }

    public static byte[] material(String dedicated, String fallback, String label) {
        if (dedicated != null && !dedicated.isBlank()) {
            if (dedicated.length() < 16) throw new IllegalStateException(label + " 密钥太短，至少 16 个字符");
            return dedicated.getBytes(StandardCharsets.UTF_8);
        }
        if (fallback == null || fallback.isBlank()) {
            throw new IllegalStateException("缺少密钥：请设置 " + label + " 专用环境变量，或设置 JWT_SECRET 供派生");
        }
        try {
            return MessageDigest.getInstance("SHA-256")
                .digest((fallback + "|purpose:" + label).getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("无法初始化密钥派生", e);
        }
    }
}
