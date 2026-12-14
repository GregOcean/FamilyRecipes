package com.familyrecipes.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.familyrecipes.model.Message;
import com.familyrecipes.service.MessageService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import jakarta.annotation.PreDestroy;

/**
 * WebSocket处理器 - 处理原始WebSocket连接
 */
@Slf4j
public class ChatWebSocketHandler extends TextWebSocketHandler {

    @Autowired
    private MessageService messageService;

    @Autowired private ObjectMapper objectMapper;
    @Autowired private com.familyrecipes.mapper.GroupChatMapper groups;
    @Autowired private com.familyrecipes.util.JwtUtil jwt;

    // 群组ID -> WebSocket会话集合
    private final Map<Long, CopyOnWriteArraySet<WebSocketSession>> groupSessions = new ConcurrentHashMap<>();

    /**
     * 广播不能占用消息发送请求线程。有界队列满时丢弃广播，消息已落库，客户端可重新拉取。
     */
    private final ExecutorService broadcastExecutor = new ThreadPoolExecutor(
        2, 2, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(256),
        runnable -> {
            Thread thread = new Thread(runnable, "chat-broadcast");
            thread.setDaemon(true);
            return thread;
        },
        new ThreadPoolExecutor.AbortPolicy());

    @PreDestroy
    public void shutdown() {
        broadcastExecutor.shutdownNow();
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        log.info("WebSocket连接建立: {}", session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String payload = message.getPayload();
        if (!jwt.validateToken((String) session.getAttributes().get("token"))) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }

        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> data = objectMapper.readValue(payload, Map.class);
            String command = (String) data.get("command");

            if ("SUBSCRIBE".equals(command)) {
                handleSubscribe(session, data);
            } else if ("SEND".equals(command)) {
                handleSendMessage(session, data);
            } else if ("UNSUBSCRIBE".equals(command)) {
                handleUnsubscribe(session, data);
            }
        } catch (Exception e) {
            log.error("处理WebSocket消息失败", e);
            sendError(session, "处理消息失败: " + e.getMessage());
        }
    }

    /**
     * 处理订阅群组
     */
    private void handleSubscribe(WebSocketSession session, Map<String, Object> data) {
        Object destinationObj = data.get("destination");
        if (destinationObj == null && data.get("groupId") != null) {
            destinationObj = "/topic/group/" + data.get("groupId");
        }
        if (destinationObj != null) {
            String destination = destinationObj.toString();
            // 提取群组ID: /topic/group/1 -> 1
            String[] parts = destination.split("/");
            if (parts.length >= 3) {
                try {
                    Long groupId = Long.parseLong(parts[parts.length - 1]);
                    
                    if (!groups.isGroupMember(groupId, (Long) session.getAttributes().get("userId"))) {
                        sendError(session, "无权访问群组");
                        return;
                    }
                    handleUnsubscribe(session, null);
                    // 将会话添加到群组
                    groupSessions.computeIfAbsent(groupId, k -> new CopyOnWriteArraySet<>()).add(session);
                    
                    // 在会话属性中保存群组ID
                    session.getAttributes().put("groupId", groupId);
                    
                    log.info("会话 {} 订阅了群组 {}", session.getId(), groupId);
                    
                    // 发送确认消息
                    sendAck(session, "订阅成功: " + destination);
                } catch (NumberFormatException e) {
                    log.error("无效的群组ID", e);
                    sendError(session, "无效的群组ID");
                }
            }
        }
    }

    /**
     * 处理取消订阅
     */
    private void handleUnsubscribe(WebSocketSession session, Map<String, Object> data) {
        Long groupId = (Long) session.getAttributes().get("groupId");
        if (groupId != null) {
            CopyOnWriteArraySet<WebSocketSession> sessions = groupSessions.get(groupId);
            if (sessions != null) {
                sessions.remove(session);
                if (sessions.isEmpty()) {
                    groupSessions.remove(groupId);
                }
            }
            session.getAttributes().remove("groupId");
            log.info("会话 {} 取消订阅群组 {}", session.getId(), groupId);
        }
    }

    /**
     * 处理发送消息
     */
    private void handleSendMessage(WebSocketSession session, Map<String, Object> data) throws Exception {
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) data.get("body");
        
        if (body != null) {
            Long groupId = getLongValue(body.get("groupId"));
            Long senderId = (Long) session.getAttributes().get("userId");
            String content = (String) body.get("content");
            String messageType = (String) body.getOrDefault("messageType", "text");

            // 保存消息到数据库
            Message savedMessage = messageService.sendMessage(
                groupId,
                senderId,
                content,
                Message.MessageType.valueOf(messageType)
            );

            // 广播消息到群组所有成员
            // Broadcast follows the committed database event.
            
            log.info("消息已发送并广播到群组 {}", groupId);
        }
    }

    /**
     * 广播消息到群组所有成员
     */
    @org.springframework.transaction.event.TransactionalEventListener(phase=org.springframework.transaction.event.TransactionPhase.AFTER_COMMIT, fallbackExecution=true)
    public void onMessage(Message message) {
        try {
            broadcastExecutor.execute(() -> broadcastToGroup(message.getGroupId(), message));
        } catch (RejectedExecutionException e) {
            log.warn("广播队列已满，跳过本次推送 groupId={} messageId={}", message.getGroupId(), message.getId());
        }
    }

    private void broadcastToGroup(Long groupId, Message message) {
        CopyOnWriteArraySet<WebSocketSession> sessions = groupSessions.get(groupId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        String messageJson;
        try {
            Map<String, Object> messageData = Map.of(
                "command", "MESSAGE",
                "destination", "/topic/group/" + groupId,
                "body", message
            );
            messageJson = objectMapper.writeValueAsString(messageData);
        } catch (Exception e) {
            log.error("序列化消息失败", e);
            return;
        }

        // 一次查出群成员，避免每个会话执行一次 isGroupMember。
        Set<Long> memberIds = new HashSet<>(groups.findMemberIds(groupId));
        TextMessage textMessage = new TextMessage(messageJson);
        for (WebSocketSession session : sessions) {
            Long userId = (Long) session.getAttributes().get("userId");
            if (session.isOpen() && userId != null && memberIds.contains(userId)
                    && jwt.validateToken((String) session.getAttributes().get("token"))) {
                try {
                    synchronized (session) { session.sendMessage(textMessage); }
                } catch (IOException e) {
                    log.error("发送消息到会话 {} 失败", session.getId(), e);
                }
            }
        }
    }

    /**
     * 发送确认消息
     */
    private void sendAck(WebSocketSession session, String message) {
        try {
            Map<String, Object> ack = Map.of(
                "command", "ACK",
                "message", message
            );
            synchronized (session) { session.sendMessage(new TextMessage(objectMapper.writeValueAsString(ack))); }
        } catch (Exception e) {
            log.error("发送ACK失败", e);
        }
    }

    /**
     * 发送错误消息
     */
    private void sendError(WebSocketSession session, String error) {
        try {
            Map<String, Object> errorMsg = Map.of(
                "command", "ERROR",
                "message", error
            );
            synchronized (session) { session.sendMessage(new TextMessage(objectMapper.writeValueAsString(errorMsg))); }
        } catch (Exception e) {
            log.error("发送错误消息失败", e);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        log.info("WebSocket连接关闭: {}, status: {}", session.getId(), status);
        
        // 从所有群组中移除该会话
        Long groupId = (Long) session.getAttributes().get("groupId");
        if (groupId != null) {
            handleUnsubscribe(session, null);
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
        log.error("WebSocket传输错误: {}", session.getId(), exception);
    }

    /**
     * 获取Long值 (处理Integer和Long类型)
     */
    private Long getLongValue(Object value) {
        if (value instanceof Integer) {
            return ((Integer) value).longValue();
        } else if (value instanceof Long) {
            return (Long) value;
        } else if (value instanceof String) {
            return Long.parseLong((String) value);
        }
        return null;
    }
}

