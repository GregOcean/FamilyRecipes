package com.familyrecipes.interceptor;

import com.familyrecipes.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class AuthInterceptor implements HandlerInterceptor {
    @Autowired private JwtUtil jwtUtil;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equals(request.getMethod())) return true;
        String path = request.getRequestURI().substring(request.getContextPath().length());
        boolean publicFeedbackSubmit = "POST".equals(request.getMethod()) && path.equals("/api/feedback");
        boolean mediaFileRead = "GET".equals(request.getMethod()) && path.startsWith("/api/upload/files/");
        String header = request.getHeader("Authorization");
        if (header != null) {
            if (header.startsWith("Bearer ")) {
                var claims = jwtUtil.parseValidToken(header.substring(7));
                if (claims != null) {
                    long uid = Long.parseLong(claims.getSubject());
                    request.setAttribute("userId", uid);
                    if (jwtUtil.shouldRenew(claims)) {
                        String email = claims.get("email", String.class);
                        response.setHeader("X-Renewed-Token", jwtUtil.generateToken(uid, email == null ? "" : email));
                    }
                    return true;
                }
            }
            if (!publicFeedbackSubmit && !mediaFileRead) return reject(response);
        } else if (mediaFileRead && request.getCookies() != null) {
            // PWA / Web 端 <img src="/api/upload/files/..."> 无法附带 Authorization 头，
            // 仅对只读图片资源接受同站 SameSite=Strict 的 fr_media_token Cookie 识别查看权限。
            for (var cookie : request.getCookies()) {
                if ("fr_media_token".equals(cookie.getName()) && cookie.getValue() != null) {
                    var claims = jwtUtil.parseValidToken(cookie.getValue());
                    if (claims != null) {
                        request.setAttribute("userId", Long.parseLong(claims.getSubject()));
                    }
                    break;
                }
            }
        }
        boolean publicMealShare = path.matches("/api/public/meals/[0-9a-f]{32}")
            || path.matches("/api/public/meals/[0-9a-f]{32}/check");
        boolean publicPreferenceShare = path.matches("/api/public/preferences/[0-9a-f]{32}");
        boolean publicStapleShare = path.matches("/api/public/staples/[0-9a-f]{32}")
            || path.matches("/api/public/staples/[0-9a-f]{32}/images/[0-9]+");
        boolean publicRecipeShare = "GET".equals(request.getMethod()) && (
            path.matches("/api/public/recipes/[0-9a-f]{32}")
            || path.matches("/api/public/recipes/[0-9a-f]{32}/cover")
            || path.matches("/api/public/recipes/[0-9a-f]{32}/steps/[0-9]+")
            || path.matches("/api/public/recipes/[0-9a-f]{32}/images/[0-9]+"));
        boolean publicRead = "GET".equals(request.getMethod()) && (
            path.equals("/api/recipes/cuisines/tree") || path.equals("/api/recipes/browse") || path.equals("/api/recipes/search") ||
            path.equals("/api/recipes/search-hints") || path.matches("/api/recipes/[0-9]+") ||
            path.equals("/api/recipes/recently-cooked") || path.startsWith("/api/recipes/tags/") ||
            path.matches("/api/recipes/[0-9]+/comments") ||
            path.equals("/api/catalog/sources") || path.equals("/api/search/global") || path.startsWith("/api/config/") ||
            path.startsWith("/api/upload/files/") || path.startsWith("/api/inventory/categories/"));
        return publicRead || publicFeedbackSubmit || publicMealShare || publicPreferenceShare || publicStapleShare
            || publicRecipeShare || reject(response);
    }

    private boolean reject(HttpServletResponse response) throws Exception {
        response.setStatus(401);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":401,\"message\":\"未登录或登录已过期\"}");
        return false;
    }
}
