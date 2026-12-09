package com.familyrecipes.controller;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 注册验证码邮件语言由 Accept-Language 决定，默认中文。 */
class AuthControllerLanguageTest {
    @Test
    void englishWhenEnglishIsPreferred() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept-Language", "en-US,en;q=0.9");
        assertEquals("en", AuthController.requestLanguage(request));
    }

    @Test
    void chineseWhenChineseIsPreferred() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
        assertEquals("zh", AuthController.requestLanguage(request));
    }

    @Test
    void defaultsToChineseWithoutHeader() {
        assertEquals("zh", AuthController.requestLanguage(new MockHttpServletRequest()));
    }

    @Test
    void emptyHeaderFallsBackToChinese() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept-Language", " ");
        assertEquals("zh", AuthController.requestLanguage(request));
    }
}
