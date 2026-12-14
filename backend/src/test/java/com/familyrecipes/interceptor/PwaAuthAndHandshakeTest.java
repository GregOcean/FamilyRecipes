package com.familyrecipes.interceptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.familyrecipes.config.ChatHandshakeInterceptor;
import com.familyrecipes.util.JwtUtil;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.Cookie;
import java.util.HashMap;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.WebSocketHandler;

class PwaAuthAndHandshakeTest {

  @Test
  void mediaCookieGrantsUserIdOnlyOnReadOnlyMediaEndpointAndNeverOnApiMutations() throws Exception {
    JwtUtil jwt = mock(JwtUtil.class);
    Claims claims = mock(Claims.class);
    when(claims.getSubject()).thenReturn("42");
    when(jwt.parseValidToken("valid-pwa-jwt")).thenReturn(claims);

    AuthInterceptor interceptor = new AuthInterceptor();
    ReflectionTestUtils.setField(interceptor, "jwtUtil", jwt);

    // 1. GET /api/upload/files/abc.png 携带 fr_media_token -> 正常识别 userId=42
    MockHttpServletRequest mediaReq = new MockHttpServletRequest("GET", "/api/upload/files/abc.png");
    mediaReq.setCookies(new Cookie("fr_media_token", "valid-pwa-jwt"));
    MockHttpServletResponse mediaRes = new MockHttpServletResponse();
    assertTrue(interceptor.preHandle(mediaReq, mediaRes, new Object()));
    assertEquals(42L, mediaReq.getAttribute("userId"));

    // 2. POST /api/recipes 即使带了 fr_media_token 但无 Authorization 头 -> 严格 401 拒绝（防 CSRF）
    MockHttpServletRequest mutateReq = new MockHttpServletRequest("POST", "/api/recipes");
    mutateReq.setCookies(new Cookie("fr_media_token", "valid-pwa-jwt"));
    MockHttpServletResponse mutateRes = new MockHttpServletResponse();
    assertFalse(interceptor.preHandle(mutateReq, mutateRes, new Object()));
    assertEquals(401, mutateRes.getStatus());
  }

  @Test
  void wsHandshakeAcceptsSameOriginCookieAndRejectsCrossOriginCookie() {
    JwtUtil jwt = mock(JwtUtil.class);
    when(jwt.validateToken("ws-jwt")).thenReturn(true);
    when(jwt.getUserIdFromToken("ws-jwt")).thenReturn(77L);

    ChatHandshakeInterceptor wsInterceptor = new ChatHandshakeInterceptor();
    ReflectionTestUtils.setField(wsInterceptor, "jwt", jwt);

    // 同源 Origin + fr_ws_token -> 握手通过
    MockHttpServletRequest okServlet = new MockHttpServletRequest("GET", "/ws/chat");
    okServlet.setServerName("familyrecipes.live");
    okServlet.addHeader("Origin", "https://familyrecipes.live");
    okServlet.setCookies(new Cookie("fr_ws_token", "ws-jwt"));
    var attrs = new HashMap<String, Object>();
    assertTrue(
        wsInterceptor.beforeHandshake(
            new ServletServerHttpRequest(okServlet),
            new ServletServerHttpResponse(new MockHttpServletResponse()),
            mock(WebSocketHandler.class),
            attrs));
    assertEquals(77L, attrs.get("userId"));

    // 跨源 Origin + fr_ws_token -> 拒绝握手
    MockHttpServletRequest evilServlet = new MockHttpServletRequest("GET", "/ws/chat");
    evilServlet.setServerName("familyrecipes.live");
    evilServlet.addHeader("Origin", "https://evil.example.com");
    evilServlet.setCookies(new Cookie("fr_ws_token", "ws-jwt"));
    assertFalse(
        wsInterceptor.beforeHandshake(
            new ServletServerHttpRequest(evilServlet),
            new ServletServerHttpResponse(new MockHttpServletResponse()),
            mock(WebSocketHandler.class),
            new HashMap<>()));
  }
}
