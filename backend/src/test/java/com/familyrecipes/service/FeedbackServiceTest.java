package com.familyrecipes.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.familyrecipes.common.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.util.ReflectionTestUtils;

class FeedbackServiceTest {
  @Test
  void validatesFeedbackSubmissionAndRateLimitsAbuse() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    when(db.update(any(PreparedStatementCreator.class), any(KeyHolder.class))).thenReturn(1);

    FeedbackService svc = new FeedbackService();
    ReflectionTestUtils.setField(svc, "db", db);
    ReflectionTestUtils.setField(svc, "json", new ObjectMapper());

    // 太短的内容拦截
    assertThrows(
        ApiException.class,
        () -> svc.submit(null, "1.2.3.4", new FeedbackService.SubmitInput("bug", "坏了", null, "", "1.2.0", "Pixel")));

    // 正常提交（支持未登录访客或已登录用户，过滤非法外链图片）
    var res =
        svc.submit(
            5L,
            "1.2.3.4",
            new FeedbackService.SubmitInput(
                "bug",
                "在冰箱页面点右下角贴纸时偶发键盘遮挡底部按钮",
                List.of("/api/upload/files/abc.jpg", "javascript:alert(1)"),
                "test@example.com",
                "1.2.0 (89)",
                "Pixel 8 · Android 14"));
    assertEquals("open", res.get("status"));

    // 连续高频刷接口触发 429 保护
    for (int i = 0; i < 8; i++) {
      svc.submit(null, "9.9.9.9", new FeedbackService.SubmitInput("other", "测试频率限制问题反馈 " + i, null, null, "1.2.0", ""));
    }
    ApiException rateEx =
        assertThrows(
            ApiException.class,
            () -> svc.submit(null, "9.9.9.9", new FeedbackService.SubmitInput("other", "第9次提交应被限流", null, null, "1.2.0", "")));
    assertEquals(429, rateEx.getStatus());
  }
}
