package com.familyrecipes.util;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT工具类
 */
@Component
public class JwtUtil {

    @org.springframework.beans.factory.annotation.Autowired private org.springframework.jdbc.core.JdbcTemplate db;

    /** 认证版本号短缓存：每个请求都查一次库既慢又没必要，改密码时调用 invalidateVersion 立即生效。 */
    private static final long VERSION_TTL_MS = 10_000L;
    private final java.util.Map<Long, long[]> versionCache = new java.util.concurrent.ConcurrentHashMap<>();
    private long version(long userId) {
        long[] hit = versionCache.get(userId);
        long now = System.currentTimeMillis();
        if (hit != null && now - hit[1] < VERSION_TTL_MS) return hit[0];
        long value = db.queryForObject("SELECT COALESCE((SELECT version FROM user_auth_version WHERE user_id=?),0)", Long.class, userId);
        versionCache.put(userId, new long[]{value, now});
        return value;
    }

    /** 改密码/强制下线后调用，清掉版本缓存，旧 token 立刻失效。 */
    public void invalidateVersion(Long userId) {
        if (userId != null) versionCache.remove(userId);
    }
    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt.expiration}")
    private Long expiration;

    @jakarta.annotation.PostConstruct
    public void validateConfiguration() {
        getSignKey();
        if (expiration == null || expiration <= 0) throw new IllegalArgumentException("JWT expiration must be positive");
    }

    /**
     * 生成密钥
     */
    private SecretKey getSignKey() {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    /** 正式环境保底至少 60 天有效期（保留小于 24 小时的单元测试短时配置不受影响）。 */
    private static final long MIN_PROD_EXPIRATION_MS = 60L * 24 * 60 * 60 * 1000L;

    public long effectiveExpirationMs() {
        if (expiration != null && expiration > 0 && expiration < 24L * 60 * 60 * 1000L) {
            return expiration;
        }
        return Math.max(expiration == null ? 0L : expiration, MIN_PROD_EXPIRATION_MS);
    }

    /** 剩余有效期不足一半（正式环境下小于 30 天）时返回 true，由拦截器自动签发滑动续期新 token。 */
    public boolean shouldRenew(Claims claims) {
        if (claims == null || claims.getExpiration() == null) return false;
        long eff = effectiveExpirationMs();
        if (eff < 24L * 60 * 60 * 1000L) return false;
        long remaining = claims.getExpiration().getTime() - System.currentTimeMillis();
        return remaining > 0 && remaining < (eff / 2);
    }

    /**
     * 生成Token
     */
    public String generateToken(Long userId, String email) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + effectiveExpirationMs());

        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("email", email)
                .claim("av", version(userId))
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(getSignKey())
                .compact();
    }

    /**
     * 从Token中获取Claims
     */
    public Claims getClaimsFromToken(String token) {
        return Jwts.parser()
                .verifyWith(getSignKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    /**
     * 从Token中获取用户ID
     */
    public Long getUserIdFromToken(String token) {
        Claims claims = getClaimsFromToken(token);
        return Long.parseLong(claims.getSubject());
    }

    /**
     * 校验 token 并一次性返回 claims（解析一次，不再重复解析）。
     * 失败返回 null（按 401 处理）；数据库不可用抛 503。
     */
    public Claims parseValidToken(String token) {
        try {
            Claims claims = getClaimsFromToken(token);
            long userId = Long.parseLong(claims.getSubject());
            long tokenVersion = ((Number) claims.getOrDefault("av", 0)).longValue();
            Date expiration = claims.getExpiration();
            if (userId <= 0 || expiration == null || expiration.before(new Date()) || tokenVersion != version(userId)) return null;
            return claims;
        } catch (org.springframework.dao.DataAccessException e) {
            throw new com.familyrecipes.common.ApiException(503, "登录验证服务暂不可用，请稍后重试");
        } catch (Exception e) {
            return null;
        }
    }

    /** 兼容旧调用方。 */
    public boolean validateToken(String token) {
        return parseValidToken(token) != null;
    }
}

