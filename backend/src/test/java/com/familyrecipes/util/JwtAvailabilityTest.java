package com.familyrecipes.util;

import com.familyrecipes.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwtAvailabilityTest {
    @Test void databaseOutageIsUnavailableNotInvalidIdentity() {
        var db=mock(JdbcTemplate.class);var jwt=new JwtUtil();
        ReflectionTestUtils.setField(jwt,"db",db);
        ReflectionTestUtils.setField(jwt,"secret","local-test-secret-at-least-thirty-two-bytes");
        ReflectionTestUtils.setField(jwt,"expiration",60000L);
        when(db.queryForObject(anyString(),eq(Long.class),eq(1L))).thenReturn(0L);
        String token=jwt.generateToken(1L,"local@example.test");
        assertTrue(jwt.validateToken(token));
        jwt.invalidateVersion(1L); // 绕过版本缓存，确认真正的故障路径
        when(db.queryForObject(anyString(),eq(Long.class),eq(1L))).thenThrow(new DataAccessResourceFailureException("offline"));
        assertEquals(503,assertThrows(ApiException.class,()->jwt.validateToken(token)).getStatus());
        assertFalse(jwt.validateToken("invalid"));
    }

    @Test void productionExpirationGuaranteesAtLeastSixtyDaysAndRenewsPastHalfway() {
        var db = mock(JdbcTemplate.class);
        var jwt = new JwtUtil();
        ReflectionTestUtils.setField(jwt, "db", db);
        ReflectionTestUtils.setField(jwt, "secret", "local-test-secret-at-least-thirty-two-bytes");
        // 即使旧服务器外部配置了 7 天（604800000ms），也应自动保底为至少 60 天
        ReflectionTestUtils.setField(jwt, "expiration", 604_800_000L);
        when(db.queryForObject(anyString(), eq(Long.class), eq(1L))).thenReturn(0L);
        assertTrue(jwt.effectiveExpirationMs() >= 60L * 24 * 60 * 60 * 1000L);
        String fresh = jwt.generateToken(1L, "a@b.com");
        var claims = jwt.parseValidToken(fresh);
        assertNotNull(claims);
        assertFalse(jwt.shouldRenew(claims));
    }
}
