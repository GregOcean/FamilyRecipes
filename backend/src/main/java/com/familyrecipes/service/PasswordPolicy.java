package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * 账号密码强度规则：至少 6 位（UTF-8 不超过 72 字节），且至少包含字母、数字、符号中的两类。
 * 拒绝常见弱密码与全重复/连续键盘串，避免 123456、password 这类无意义密码直接通过。
 */
public final class PasswordPolicy {
    private static final int MIN_LENGTH = 6;
    private static final int MAX_BYTES = 72;

    private static final Set<String> COMMON = Set.of(
            "123456", "1234567", "12345678", "123456789", "1234567890", "654321", "111111", "000000", "888888",
            "666666", "123123", "112233", "123321", "abc123", "abc12345", "abc123456", "abcd1234", "a123456", "aa123456", "1q2w3e",
            "1qaz2wsx", "qazwsx", "qwerty", "qwertyui", "asdfgh", "zxcvbn", "password", "passw0rd", "p@ssw0rd",
            "password1", "password123", "iloveyou", "woaini", "woaini1314", "5201314", "admin", "admin123",
            "administrator", "root", "letmein", "welcome", "monkey", "dragon", "test123", "test1234", "familyrecipes",
            "jiaoyao", "家肴"
    );

    private PasswordPolicy() { }

    /** 校验失败抛出 400，message 直接给客户端展示。 */
    public static void validate(String password) {
        if (password == null || password.isEmpty()) throw new ApiException(400, "请输入密码");
        if (password.strip().length() != password.length()) throw new ApiException(400, "密码首尾不能包含空格");
        if (password.chars().anyMatch(Character::isWhitespace)) throw new ApiException(400, "密码不能包含空格");
        if (password.length() < MIN_LENGTH) throw new ApiException(400, "密码至少" + MIN_LENGTH + "位");
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw new ApiException(400, "密码最多72字节");

        int categories = 0;
        boolean letter = false, digit = false, symbol = false;
        for (char c : password.toCharArray()) {
            if (Character.isLetter(c)) letter = true;
            else if (Character.isDigit(c)) digit = true;
            else symbol = true;
        }
        if (letter) categories++;
        if (digit) categories++;
        if (symbol) categories++;
        if (categories < 2) throw new ApiException(400, "密码需包含字母、数字、符号中的至少两类");

        String lower = password.toLowerCase(Locale.ROOT);
        if (COMMON.contains(lower)) throw new ApiException(400, "这个密码太常见，请换一个");
        if (isRepeated(password) || isSequential(lower)) throw new ApiException(400, "密码过于规律，请换一个");
    }

    /** 同一字符连续出现 5 次以上（如 aaaaaa、111111）。 */
    private static boolean isRepeated(String password) {
        int run = 1;
        for (int i = 1; i < password.length(); i++) {
            run = password.charAt(i) == password.charAt(i - 1) ? run + 1 : 1;
            if (run >= 5) return true;
        }
        return false;
    }

    /** 拦截 abcdef、123456 这类连续顺子（连续 5 位以上），避免只靠加一个字符绕过弱密码规则。 */
    private static boolean isSequential(String password) {
        int longest = 1, run = 1;
        for (int i = 1; i < password.length(); i++) {
            char prev = password.charAt(i - 1), cur = password.charAt(i);
            boolean sameStep = (cur - prev == 1 || cur - prev == -1)
                    && (Character.isDigit(prev) == Character.isDigit(cur))
                    && (Character.isLetter(prev) == Character.isLetter(cur));
            run = sameStep ? run + 1 : 1;
            longest = Math.max(longest, run);
        }
        return longest >= 5;
    }
}
