package com.familyrecipes.service;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** 注册验证码邮件按 App 语言出中/英两版。 */
class VerificationMailSenderTest {
    private SimpleMailMessage sent(String language) {
        JavaMailSender sender = mock(JavaMailSender.class);
        VerificationMailSender mail = new VerificationMailSender();
        ReflectionTestUtils.setField(mail, "sender", sender);
        ReflectionTestUtils.setField(mail, "from", "no-reply@familyrecipes.live");
        mail.send("user@example.com", "123456", language);
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender).send(captor.capture());
        return captor.getValue();
    }

    @Test
    void englishSubjectAndBody() {
        SimpleMailMessage message = sent("en");
        assertEquals("Family Recipes verification code", message.getSubject());
        assertTrue(message.getText().contains("123456"));
        assertTrue(message.getText().startsWith("Your Family Recipes verification code is:"));
        assertFalse(message.getText().contains("家肴"));
    }

    @Test
    void acceptsRegionTag() {
        SimpleMailMessage message = sent("en-US");
        assertEquals("Family Recipes verification code", message.getSubject());
    }

    @Test
    void chineseByDefault() {
        SimpleMailMessage message = sent("zh");
        assertEquals("家肴注册验证码", message.getSubject());
        assertTrue(message.getText().contains("你的家肴注册验证码是：123456"));
    }

    @Test
    void unknownLanguageFallsBackToChinese() {
        SimpleMailMessage message = sent("fr");
        assertEquals("家肴注册验证码", message.getSubject());
    }
}
