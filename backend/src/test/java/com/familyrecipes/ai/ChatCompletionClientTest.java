package com.familyrecipes.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ChatCompletionClientTest {
    private HttpServer server;

    @AfterEach void stop() {
        if (server != null) server.stop(0);
    }

    @Test void visionDisablesThinkingWithoutChangingTranslationRoute() throws Exception {
        var json=new ObjectMapper();var captured=new AtomicReference<String>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat",exchange->{
            captured.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            byte[] bytes="{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"[]\"}}]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
        });server.start();
        try {
            var routes=new AiRoutes();var vision=routes.route(AiRoutes.VISION);
            vision.setUrl("http://127.0.0.1:"+server.getAddress().getPort()+"/chat");
            vision.setKey("test-only");vision.setModel("glm-4.6v-flash");vision.setThinkingType("disabled");vision.setMaxTokens(2048);vision.setTimeoutSeconds(45);
            assertEquals("[]",new ChatCompletionClient(routes,json).complete(AiRoutes.VISION,List.of(Map.of("role","user","content","receipt"))));
            var request=json.readTree(captured.get());
            assertEquals("disabled",request.path("thinking").path("type").asText());
            assertEquals(2048,request.path("max_tokens").asInt());
            assertEquals("",routes.route(AiRoutes.TRANSLATION).getThinkingType());
        }finally{server.stop(0);}
    }

    @Test void fallsBackOn429AndCoolsThePrimary() throws Exception {
        AtomicInteger primary = new AtomicInteger(), fallback = new AtomicInteger();
        String base = start(primary, fallback, 429, "{}", ok("[]"));
        var client = new ChatCompletionClient(new AiRoutes(), new ObjectMapper());
        var chain = List.of(
                route("p", "Primary", base + "/primary", "m1"),
                route("f", "Fallback", base + "/fallback", "m2"));

        var result = client.completeChain(chain, List.of(Map.of("role", "user", "content", "x")), s -> s);
        assertEquals("[]", result.value());
        assertEquals("Fallback", result.provider());
        assertEquals(1, primary.get());
        assertEquals(1, fallback.get());
        assertEquals(2, result.attempts().size());

        client.completeChain(chain, List.of(Map.of("role", "user", "content", "x")), s -> s);
        assertEquals(1, primary.get(), "429 provider should be cooling down");
        assertEquals(2, fallback.get());
    }

    @Test void doesNotFallbackOn400() throws Exception {
        AtomicInteger primary = new AtomicInteger(), fallback = new AtomicInteger();
        String base = start(primary, fallback, 400, "{}", ok("[]"));
        var client = new ChatCompletionClient(new AiRoutes(), new ObjectMapper());
        var chain = List.of(
                route("p", "Primary", base + "/primary", "m1"),
                route("f", "Fallback", base + "/fallback", "m2"));

        assertThrows(ChatCompletionClient.AiProviderException.class,
                () -> client.completeChain(chain, List.of(Map.of("role", "user", "content", "x")), s -> s));
        assertEquals(1, primary.get());
        assertEquals(0, fallback.get());
    }

    @Test void fallsBackWhenThePrimaryReturnsInvalidJson() throws Exception {
        AtomicInteger primary = new AtomicInteger(), fallback = new AtomicInteger();
        String base = start(primary, fallback, 200, ok("not-json"), ok("[]"));
        var client = new ChatCompletionClient(new AiRoutes(), new ObjectMapper());
        var chain = List.of(
                route("p", "Primary", base + "/primary", "m1"),
                route("f", "Fallback", base + "/fallback", "m2"));

        var result = client.completeChain(chain, List.of(Map.of("role", "user", "content", "x")), s -> {
            if (!s.equals("[]")) throw new IllegalArgumentException("not json array");
            return s;
        });
        assertEquals("[]", result.value());
        assertEquals(2, result.attempts().size());
        assertEquals(1, fallback.get());
    }

    private static AiModelRoute route(String id, String name, String url, String model) {
        return new AiModelRoute(id, name, url, "k", model, 2, 16, "", "");
    }

    private static String ok(String content) {
        return "{\"choices\":[{\"message\":{\"content\":\"" + content.replace("\"", "\\\"") + "\"},\"finish_reason\":\"stop\"}]}";
    }

    private String start(AtomicInteger primaryCalls, AtomicInteger fallbackCalls,
                                int primaryStatus, String primaryBody, String fallbackBody) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/primary", exchange -> {
            primaryCalls.incrementAndGet();
            byte[] body = primaryBody.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(primaryStatus, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/fallback", exchange -> {
            fallbackCalls.incrementAndGet();
            byte[] body = fallbackBody.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        // JUnit will stop the JVM; tests are short-lived and each server binds an ephemeral port.
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }
}
