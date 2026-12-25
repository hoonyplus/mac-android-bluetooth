package com.hoonyplus.macble

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Slack Socket Mode 수신기.
 *
 * 1) POST https://slack.com/api/apps.connections.open (Authorization: Bearer xapp-...) → WSS URL
 * 2) OkHttp WebSocket 연결, 30초마다 {"type":"ping"}
 * 3) 모든 envelope 는 envelope_id 로 즉시 ACK
 * 4) events_api 의 message 이벤트 중 채널 일치·bot_id 없음·subtype 없음만 HID 키보드로 전달
 * 5) 끊기면 새 WSS URL 로 지수 백오프 재연결
 */
class SlackSocketManager(
    context: Context,
    private val logs: LogStore,
    private val prefs: AppPrefs,
    private val onMessage: (IncomingMessage) -> Unit
) {
    data class IncomingMessage(val channel: String, val user: String, val text: String, val ts: String)

    enum class SlackState { STOPPED, CONNECTING, CONNECTED, RECONNECTING, ERROR }

    data class SlackUiState(
        val state: SlackState = SlackState.STOPPED,
        val detail: String = "꺼짐",
        val lastMessageAt: String = ""
    ) {
        val isConnected: Boolean
            get() = state == SlackState.CONNECTED
    }

    private val _state = MutableStateFlow(SlackUiState())
    val state = _state.asStateFlow()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var running = false
    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var closeSignal: CompletableDeferred<Unit>? = null
    private var job: Job? = null

    private var appToken = ""
    private var botToken = ""
    private var channelId = ""

    // v0.2.6: 우리 봇 메시지도 HID 로 입력한다. 기본값은 관찰된 봇 ID, auth.test 성공 시 거기서 얻은 ID 도 더한다.
    @Volatile private var ownBotIds: Set<String> = setOf(SlackMessageFilter.OWN_BOT_ID)
    @Volatile private var ownUserIds: Set<String> = setOf(SlackMessageFilter.OWN_USER_ID)
    private var identityResolved = false

    private val seenEventIds = object : LinkedHashMap<String, Boolean>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > 200
    }
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    val isRunning: Boolean
        get() = running

    /** 설정을 확인하고 Socket Mode 연결을 시작한다. 즉시 시작할 수 없으면 false. */
    fun start(): Boolean {
        if (running) return true
        val cfg = prefs.loadSlack()
        val token = cfg.appToken.trim()
        val channel = cfg.channelId.trim()
        if (token.isEmpty()) {
            fail("App-Level Token(xapp-…)을 입력하세요")
            return false
        }
        if (!token.startsWith("xapp-")) {
            fail("App-Level Token은 xapp- 로 시작합니다")
            return false
        }
        if (channel.isEmpty()) {
            fail("Channel ID(C…)를 입력하세요")
            return false
        }
        appToken = token
        botToken = cfg.botToken.trim()
        channelId = channel
        ownBotIds = setOf(SlackMessageFilter.OWN_BOT_ID)
        ownUserIds = setOf(SlackMessageFilter.OWN_USER_ID)
        identityResolved = false
        running = true
        _state.value = SlackUiState(SlackState.CONNECTING, "연결 준비 중...")
        logs.add("Slack", "Socket Mode 시작 (채널 $channel)")
        job?.cancel()
        job = scope.launch { runLoop() }
        return true
    }

    fun stop() {
        val wasRunning = running
        running = false
        job?.cancel()
        job = null
        val ws = webSocket
        webSocket = null
        try {
            ws?.close(1000, "stop")
        } catch (_: Exception) {
        }
        closeSignal?.complete(Unit)
        closeSignal = null
        if (wasRunning) logs.add("Slack", "Socket Mode 중지")
        _state.value = SlackUiState(SlackState.STOPPED, "꺼짐")
    }

    private fun fail(message: String) {
        logs.add("Slack", message)
        _state.value = SlackUiState(SlackState.ERROR, message)
    }

    private suspend fun runLoop() {
        var attempt = 0
        while (running) {
            try {
                if (!identityResolved) {
                    identityResolved = true
                    resolveOwnIdentity()
                }
                if (attempt > 0) {
                    _state.value = _state.value.copy(state = SlackState.RECONNECTING, detail = "재연결 중...")
                }
                val url = openConnection()
                if (url == null) {
                    // 인증·설정 오류는 재시도하지 않는다.
                    running = false
                    break
                }
                attempt = 0
                connectWebSocket(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logs.add("Slack", "연결 오류: ${e.message ?: e.javaClass.simpleName}")
            }
            if (!running) break
            attempt++
            val waitMs = minOf(30_000L, 1_000L shl minOf(attempt - 1, 5))
            _state.value = SlackUiState(SlackState.RECONNECTING, "재연결 대기 ${waitMs / 1000}초")
            logs.add("Slack", "재연결을 ${waitMs / 1000}초 후 시도합니다")
            delay(waitMs)
        }
        if (_state.value.state != SlackState.ERROR) {
            _state.value = SlackUiState(SlackState.STOPPED, "꺼짐")
        }
    }

    /**
     * Bot Token 으로 `auth.test` 를 호출해 우리 봇의 bot_id/user_id 를 알아내 허용 목록에 더한다.
     * 토큰이 없거나 호출이 실패하면 [SlackMessageFilter] 의 기본 상수(폴백)로 동작한다.
     */
    private fun resolveOwnIdentity() {
        val token = botToken
        if (token.isEmpty()) {
            logs.add("Slack", "Bot Token 이 없어 기본 봇 ID(${SlackMessageFilter.OWN_BOT_ID}) 기준으로 우리 봇 메시지를 허용합니다")
            return
        }
        try {
            val request = Request.Builder()
                .url(AUTH_TEST_URL)
                .header("Authorization", "Bearer $token")
                .post("".toRequestBody(FORM_MEDIA_TYPE))
                .build()
            val apiClient = client.newBuilder()
                .readTimeout(15, TimeUnit.SECONDS)
                .callTimeout(20, TimeUnit.SECONDS)
                .build()
            apiClient.newCall(request).execute().use { response ->
                val json = try {
                    JSONObject(response.body?.string().orEmpty())
                } catch (_: Exception) {
                    null
                }
                if (json == null || !json.optBoolean("ok", false)) {
                    val error = json?.optString("error", "unknown_error") ?: "HTTP ${response.code}"
                    logs.add("Slack", "auth.test 실패($error) — 기본 봇 ID(${SlackMessageFilter.OWN_BOT_ID}) 기준으로 동작")
                    return
                }
                val botId = json.optString("bot_id", "")
                val userId = json.optString("user_id", "")
                if (botId.isNotBlank()) ownBotIds = ownBotIds + botId
                if (userId.isNotBlank()) ownUserIds = ownUserIds + userId
                logs.add(
                    "Slack",
                    "봇 신원 확인: bot_id=${botId.ifBlank { "-" }}, user_id=${userId.ifBlank { "-" }} — 우리 봇 메시지도 HID 로 입력합니다"
                )
            }
        } catch (e: Exception) {
            logs.add("Slack", "auth.test 오류: ${e.message ?: e.javaClass.simpleName} — 기본 봇 ID(${SlackMessageFilter.OWN_BOT_ID}) 기준으로 동작")
        }
    }

    /** apps.connections.open 호출. 재시도 가능한 오류는 IOException, 치명적 오류는 null. */
    private fun openConnection(): String? {
        val request = Request.Builder()
            .url(CONNECTIONS_OPEN_URL)
            .header("Authorization", "Bearer $appToken")
            .post("".toRequestBody(FORM_MEDIA_TYPE))
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val json = try {
                JSONObject(body)
            } catch (_: Exception) {
                throw IOException("apps.connections.open 응답을 해석하지 못했습니다 (HTTP ${response.code})")
            }
            if (!json.optBoolean("ok", false)) {
                val error = json.optString("error", "unknown_error")
                if (error == "ratelimited") throw IOException("Slack 요청 한도 초과(ratelimited)")
                val hint = when (error) {
                    "invalid_auth", "not_authed", "account_inactive" ->
                        "App-Level Token이 올바르지 않습니다 (xapp-…, connections:write 스코프)"
                    "missing_scope" -> "App-Level Token에 connections:write 스코프를 추가하세요"
                    else -> "Slack 오류: $error"
                }
                fail(hint)
                return null
            }
            val url = json.optString("url", "")
            if (url.isBlank()) {
                fail("Slack이 연결 URL을 주지 않았습니다")
                return null
            }
            return url
        }
    }

    private suspend fun connectWebSocket(url: String) {
        val closed = CompletableDeferred<Unit>()
        closeSignal = closed
        val listener = object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                webSocket = ws
                _state.value = SlackUiState(
                    SlackState.CONNECTED,
                    "연결됨 (채널 $channelId)",
                    _state.value.lastMessageAt
                )
                logs.add("Slack", "Socket Mode 연결됨 — 채널 $channelId 이벤트 대기")
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleText(ws, text)
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                try {
                    ws.close(1000, null)
                } catch (_: Exception) {
                }
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (running) logs.add("Slack", "WebSocket 닫힘 (코드 $code)")
                closed.complete(Unit)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (running) logs.add("Slack", "WebSocket 오류: ${t.message ?: t.javaClass.simpleName}")
                closed.complete(Unit)
            }
        }
        val ws = client.newWebSocket(Request.Builder().url(url).build(), listener)
        webSocket = ws
        val pingJob = scope.launch {
            while (isActive && running) {
                delay(PING_INTERVAL_MS)
                val current = webSocket ?: continue
                if (!current.send("{\"type\":\"ping\"}")) break
            }
        }
        try {
            closed.await()
        } finally {
            pingJob.cancel()
            try {
                ws.cancel()
            } catch (_: Exception) {
            }
            if (webSocket === ws) webSocket = null
            if (closeSignal === closed) closeSignal = null
        }
    }

    private fun handleText(ws: WebSocket, raw: String) {
        val json = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return
        }
        val type = json.optString("type")
        // 모든 envelope 는 3초 안에 ACK 해야 한다.
        val envelopeId = json.optString("envelope_id", "")
        if (envelopeId.isNotEmpty()) {
            ws.send(JSONObject().put("envelope_id", envelopeId).toString())
        }
        when (type) {
            "hello" -> logs.add("Slack", "hello 수신 — 이벤트 대기 시작")
            "pong" -> {
                if (json.optBoolean("refresh_requested", false)) {
                    logs.add("Slack", "Slack이 연결 갱신을 요청함 — 재연결")
                    closeSignal?.complete(Unit)
                    try {
                        ws.close(1000, "refresh")
                    } catch (_: Exception) {
                    }
                }
            }
            "disconnect" -> {
                val reason = json.optString("reason", "")
                logs.add("Slack", "Slack 연결 해제 요청 ($reason) — 재연결")
                closeSignal?.complete(Unit)
                try {
                    ws.close(1000, "disconnect")
                } catch (_: Exception) {
                }
            }
            "events_api" -> {
                val payload = json.optJSONObject("payload") ?: return
                val event = payload.optJSONObject("event") ?: return
                handleEvent(payload, event)
            }
        }
    }

    private fun handleEvent(payload: JSONObject, event: JSONObject) {
        if (event.optString("type") != "message") return
        // subtype 이벤트(편집·삭제·채널 입장 등)는 계속 무시한다.
        // bot_id 가 있더라도 우리 봇이 보낸 메시지는 통과시킨다 (v0.2.6 — 봇 로그·Slack CLI 테스트 메시지).
        val subtype = if (event.isNull("subtype")) "" else event.optString("subtype", "")
        val botId = if (event.isNull("bot_id")) "" else event.optString("bot_id", "")
        val user = event.optString("user", "unknown")
        if (!SlackMessageFilter.shouldAccept(subtype, botId, user, ownBotIds, ownUserIds)) return
        val channel = event.optString("channel", "")
        if (channel != channelId) return
        val text = event.optString("text", "")
        if (text.isBlank()) return
        val eventId = payload.optString("event_id", "")
        if (eventId.isNotEmpty() && !firstTime(eventId)) return
        val ts = event.optString("ts", "")
        val now = synchronized(timeFormat) { timeFormat.format(Date()) }
        _state.value = _state.value.copy(
            state = SlackState.CONNECTED,
            detail = "연결됨 · 마지막 메시지 $now",
            lastMessageAt = now
        )
        val preview = text.replace("\n", " ").take(60)
        val sender = if (botId.isNotBlank()) "봇 $botId" else user
        logs.add("Slack", "메시지 수신 ($sender): $preview${if (text.length > 60) "…" else ""}")
        onMessage(IncomingMessage(channel, user, text, ts))
    }

    private fun firstTime(eventId: String): Boolean = synchronized(seenEventIds) {
        seenEventIds.put(eventId, true) == null
    }

    companion object {
        private const val CONNECTIONS_OPEN_URL = "https://slack.com/api/apps.connections.open"
        private const val AUTH_TEST_URL = "https://slack.com/api/auth.test"
        private const val PING_INTERVAL_MS = 30_000L
        private val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded".toMediaType()
    }
}
