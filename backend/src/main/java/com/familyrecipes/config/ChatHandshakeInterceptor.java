package com.familyrecipes.config;

import com.familyrecipes.util.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.*;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import java.util.Map;

@Component
public class ChatHandshakeInterceptor implements HandshakeInterceptor {
    @Autowired private JwtUtil jwt;
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler handler, Map<String,Object> attributes) {
        String token = null;
        String auth = request.getHeaders().getFirst("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            token = auth.substring(7);
        } else if (request instanceof ServletServerHttpRequest servletRequest) {
            // PWA 浏览器端 WebSocket 握手：校验同源 Origin 后读取 Path=/ws/chat 的 SameSite=Strict Cookie
            String origin = request.getHeaders().getFirst("Origin");
            String reqHost = request.getURI().getHost();
            boolean sameOrigin = true;
            if (origin != null && !origin.isBlank() && reqHost != null) {
                try {
                    sameOrigin = reqHost.equalsIgnoreCase(java.net.URI.create(origin).getHost());
                } catch (Exception e) {
                    sameOrigin = false;
                }
            }
            var cookies = sameOrigin ? servletRequest.getServletRequest().getCookies() : null;
            if (cookies != null) {
                for (var c : cookies) {
                    if ("fr_ws_token".equals(c.getName()) && c.getValue() != null && !c.getValue().isBlank()) {
                        token = c.getValue();
                        break;
                    }
                }
            }
        }
        if (token == null || !jwt.validateToken(token)) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        attributes.put("userId", jwt.getUserIdFromToken(token));
        attributes.put("token", token);
        return true;
    }
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler handler, Exception exception) { }
}
