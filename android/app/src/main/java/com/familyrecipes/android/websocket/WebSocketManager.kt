package com.familyrecipes.android.websocket

import android.util.Log
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.Message
import com.google.gson.Gson
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * WebSocket 实时消息通道管理器：
 * - 共享单一带 25 秒心跳（pingInterval）的 OkHttpClient，防止 Nginx / 移动网络 60 秒空闲断连导致收消息变慢；
 * - 意外断线时在活跃聊天页内自动指数退避重连。
 */
class WebSocketManager private constructor() {

    private var webSocket: WebSocket? = null
    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val wsClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()
    }

    private val _messageFlow = MutableSharedFlow<Message>(replay = 0, extraBufferCapacity = 32)
    val messageFlow: SharedFlow<Message> = _messageFlow

    private val _connectionState = MutableSharedFlow<ConnectionState>(replay = 1)
    val connectionState: SharedFlow<ConnectionState> = _connectionState

    @Volatile private var generation = 0
    @Volatile private var connecting = false
    @Volatile private var connected = false
    @Volatile private var shouldStayConnected = false
    @Volatile private var currentGroupId: Long? = null
    @Volatile private var currentUserId: Long? = null
    private var reconnectJob: Job? = null
    private var reconnectAttempt = 0

    companion object {
        private const val TAG = "WebSocketManager"

        @Volatile
        private var instance: WebSocketManager? = null

        fun getInstance(): WebSocketManager {
            return instance ?: synchronized(this) {
                instance ?: WebSocketManager().also { instance = it }
            }
        }
    }

    @Synchronized
    fun connect(groupId: Long, userId: Long) {
        shouldStayConnected = true
        if (webSocket != null && currentGroupId == groupId && currentUserId == userId && (connected || connecting)) {
            return
        }
        reconnectJob?.cancel()
        generation++
        connecting = true
        connected = false
        webSocket?.close(1000, "Switching connection")
        webSocket = null

        val attempt = generation
        currentGroupId = groupId
        currentUserId = userId

        val token = PreferenceManager.authToken
        if (token == null) {
            connecting = false
            return
        }
        val base = PreferenceManager.baseUrl.toHttpUrl()
        val endpoint = base.newBuilder().encodedPath("/ws/chat").query(null).build().toString()
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        val request = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $token")
            .build()

        webSocket = wsClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (attempt != generation) {
                    webSocket.close(1000, "Stale connection")
                    return
                }
                connecting = false
                connected = true
                reconnectAttempt = 0
                scope.launch { _connectionState.emit(ConnectionState.Connected) }
                subscribeToGroup(groupId)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (attempt == generation) handleMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (attempt != generation) return
                connecting = false
                connected = false
                Log.w(TAG, "WebSocket disconnected: ${t.message}")
                scope.launch { _connectionState.emit(ConnectionState.Disconnected(t.message)) }
                scheduleReconnect(attempt, groupId, userId)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (attempt != generation) return
                connecting = false
                connected = false
                scope.launch { _connectionState.emit(ConnectionState.Disconnected(reason)) }
                if (code != 1000) scheduleReconnect(attempt, groupId, userId)
            }
        })
    }

    private fun scheduleReconnect(expectedGen: Int, groupId: Long, userId: Long) {
        if (!shouldStayConnected || expectedGen != generation) return
        reconnectJob?.cancel()
        val delayMs = minOf(1200L * (1 shl reconnectAttempt.coerceAtMost(3)), 8000L)
        reconnectAttempt++
        reconnectJob = scope.launch {
            delay(delayMs)
            if (shouldStayConnected && expectedGen == generation && PreferenceManager.isLoggedIn()) {
                connect(groupId, userId)
            }
        }
    }

    private fun subscribeToGroup(groupId: Long) {
        val subscribeMsg = JSONObject().apply {
            put("command", "SUBSCRIBE")
            put("destination", "/topic/group/$groupId")
            put("id", "sub-$groupId")
        }
        webSocket?.send(subscribeMsg.toString())
    }

    fun sendMessage(groupId: Long, userId: Long, content: String): Boolean {
        if (!connected) return false
        val message = JSONObject().apply {
            put("command", "SEND")
            put("destination", "/app/chat.sendMessage")
            put("body", JSONObject().apply {
                put("groupId", groupId)
                put("content", content)
                put("messageType", "text")
            })
        }
        return webSocket?.send(message.toString()) == true
    }

    private fun handleMessage(text: String) {
        try {
            val json = JSONObject(text)
            if (json.optString("command") == "MESSAGE" && json.has("body")) {
                val body = json.getJSONObject("body").toString()
                val message = gson.fromJson(body, Message::class.java)
                _messageFlow.tryEmit(message)
            }
        } catch (e: Exception) {
            Log.e(TAG, "解析消息失败", e)
        }
    }

    @Synchronized
    fun disconnect() {
        shouldStayConnected = false
        reconnectJob?.cancel()
        generation++
        connecting = false
        connected = false
        webSocket?.close(1000, "Client disconnect")
        webSocket = null
        currentGroupId = null
        currentUserId = null
    }

    sealed class ConnectionState {
        object Connected : ConnectionState()
        data class Disconnected(val reason: String?) : ConnectionState()
        object Connecting : ConnectionState()
    }
}
