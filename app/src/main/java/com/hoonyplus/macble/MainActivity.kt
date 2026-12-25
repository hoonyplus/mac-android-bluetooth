package com.hoonyplus.macble

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {

    private lateinit var container: AppContainer

    private var inputText by mutableStateOf("")
    private var appToken by mutableStateOf("")
    private var botToken by mutableStateOf("")
    private var channelId by mutableStateOf("")
    private var autoEnter by mutableStateOf(true)
    private var slackEnabled by mutableStateOf(false)

    private var pendingAction: PendingAction? = null

    private enum class PendingAction { START_HID, DISCOVERABLE, START_SLACK }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val denied = result.filterValues { !it }.keys.toList()
        val action = pendingAction
        pendingAction = null
        if (denied.isNotEmpty()) {
            container.logs.add("권한", "거부됨: ${denied.joinToString()}")
            slackEnabled = false
            return@registerForActivityResult
        }
        when (action) {
            PendingAction.START_HID -> performStartHid()
            PendingAction.DISCOVERABLE -> launchDiscoverable()
            PendingAction.START_SLACK -> performStartSlack()
            null -> {
            }
        }
    }

    private val discoverableLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode > 0) {
            container.logs.add("HID", "폰이 검색 가능 상태가 되었습니다 (약 ${result.resultCode}초)")
        } else {
            container.logs.add("HID", "검색 가능 모드가 취소되었습니다")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        container = (application as MacBleApp).container
        val cfg = container.prefs.loadSlack()
        appToken = cfg.appToken
        botToken = cfg.botToken
        channelId = cfg.channelId
        autoEnter = cfg.autoEnter

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen()
                }
            }
        }
    }

    @Composable
    private fun MainScreen() {
        val hidState by container.hid.state.collectAsState()
        val slackState by container.slack.state.collectAsState()
        val logs by container.logs.logs.collectAsState()

        LaunchedEffect(slackState.state) {
            if (slackState.state == SlackSocketManager.SlackState.STOPPED ||
                slackState.state == SlackSocketManager.SlackState.ERROR
            ) {
                slackEnabled = false
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)
        ) {
            item {
                Column(modifier = Modifier.padding(top = 16.dp)) {
                    Text(
                        "MacBLE v0.2.0",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "순정 블루투스 HID 키보드 + Slack Socket Mode",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }

            // ── 연결 상태 ────────────────────────────────────────────
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            "연결 상태",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "HID 등록: ${hidStateLabel(hidState.state)}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "연결된 MacBook: ${hidState.deviceName ?: "없음"}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text("안내: ${hidState.message}", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Slack Socket Mode: ${slackStateLabel(slackState.state)} — ${slackState.detail}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // ── HID 시작/중지 + 페어링 안내 ──────────────────────────
            item {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (hidState.state == HidState.STOPPED || hidState.state == HidState.ERROR) {
                            Button(
                                onClick = { startHid() },
                                modifier = Modifier.weight(1f)
                            ) { Text("HID 시작") }
                        } else {
                            OutlinedButton(
                                onClick = { stopHid() },
                                modifier = Modifier.weight(1f)
                            ) { Text("HID 중지") }
                        }
                        OutlinedButton(
                            onClick = { requestDiscoverable() },
                            modifier = Modifier.weight(1f)
                        ) { Text("폰 검색 가능하게") }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "페어링: 1) HID 시작 → 2) 폰 검색 가능하게 → 3) MacBook 시스템 설정 > Bluetooth에서 이 폰(예: Galaxy S7)을 선택해 연결. 상태가 '연결됨'이 되면 맥북에 키가 입력됩니다.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            // ── 수동 전송 테스트 ─────────────────────────────────────
            item {
                Column(modifier = Modifier.padding(top = 14.dp)) {
                    Text(
                        "수동 전송 테스트",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "맥북 입력 소스를 영문(ABC)으로 둔 상태에서 영문·숫자·기호가 전송됩니다. 한글 등은 건너뜁니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFB26A00)
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("보낼 텍스트") }
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { manualSend(false) },
                            enabled = hidState.isConnected,
                            modifier = Modifier.weight(1f)
                        ) { Text("Send") }
                        Button(
                            onClick = { manualSend(true) },
                            enabled = hidState.isConnected,
                            modifier = Modifier.weight(1f)
                        ) { Text("Send + Enter") }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { manualKey(HidKeyMap.KEY_ENTER, "Enter") },
                            enabled = hidState.isConnected,
                            modifier = Modifier.weight(1f)
                        ) { Text("Enter") }
                        OutlinedButton(
                            onClick = { manualKey(HidKeyMap.KEY_BACKSPACE, "Backspace") },
                            enabled = hidState.isConnected,
                            modifier = Modifier.weight(1f)
                        ) { Text("Backspace") }
                        OutlinedButton(
                            onClick = { manualKey(HidKeyMap.KEY_ESC, "Esc") },
                            enabled = hidState.isConnected,
                            modifier = Modifier.weight(1f)
                        ) { Text("Esc") }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { manualShortcut("CMD+K") },
                            enabled = hidState.isConnected,
                            modifier = Modifier.weight(1f)
                        ) { Text("Cmd+K") }
                        OutlinedButton(
                            onClick = { manualShortcut("CMD+SPACE") },
                            enabled = hidState.isConnected,
                            modifier = Modifier.weight(1f)
                        ) { Text("Cmd+Space") }
                        OutlinedButton(
                            onClick = { manualShortcut("CTRL+C") },
                            enabled = hidState.isConnected,
                            modifier = Modifier.weight(1f)
                        ) { Text("Ctrl+C") }
                    }
                }
            }

            // ── Slack Socket Mode ────────────────────────────────────
            item {
                Column(modifier = Modifier.padding(top = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Slack Socket Mode 수신",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = slackEnabled,
                            onCheckedChange = { on -> toggleSlack(on) }
                        )
                    }
                    Text(
                        "ON이면 포그라운드 서비스로 화면이 꺼져도 유지됩니다. Slack 앱에서 Socket Mode를 켜고 App-Level Token(connections:write)을 만든 뒤, 봇을 채널에 초대하세요.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = appToken,
                        onValueChange = {
                            appToken = it
                            saveSlackPrefs()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("App-Level Token (xapp-...)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = botToken,
                        onValueChange = {
                            botToken = it
                            saveSlackPrefs()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Bot Token (xoxb-..., 저장만 함)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = channelId,
                        onValueChange = {
                            channelId = it
                            saveSlackPrefs()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Channel ID (C...)") },
                        singleLine = true
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = autoEnter,
                            onCheckedChange = {
                                autoEnter = it
                                saveSlackPrefs()
                            }
                        )
                        Text("수신 메시지 입력 후 자동 Enter", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // ── 로그 ────────────────────────────────────────────────
            item {
                Text(
                    "로그 (${logs.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)
                )
            }
            if (logs.isEmpty()) {
                item {
                    Text("아직 기록이 없습니다.", style = MaterialTheme.typography.bodySmall)
                }
            }
            items(logs, key = { it.id }) { entry ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                    Text("[${entry.time}] ", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    Text(
                        "${entry.source}: ",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = sourceColor(entry.source)
                    )
                    Text(entry.text, style = MaterialTheme.typography.bodySmall)
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    private fun hidStateLabel(state: HidState): String = when (state) {
        HidState.STOPPED -> "중지됨"
        HidState.WAITING_PROXY -> "준비 중..."
        HidState.REGISTERING -> "등록 중..."
        HidState.WAITING_PAIRING -> "등록됨 — 연결 대기"
        HidState.CONNECTED -> "등록됨 — 연결됨"
        HidState.ERROR -> "오류"
    }

    private fun slackStateLabel(state: SlackSocketManager.SlackState): String = when (state) {
        SlackSocketManager.SlackState.STOPPED -> "꺼짐"
        SlackSocketManager.SlackState.CONNECTING -> "연결 중..."
        SlackSocketManager.SlackState.CONNECTED -> "연결됨"
        SlackSocketManager.SlackState.RECONNECTING -> "재연결 중..."
        SlackSocketManager.SlackState.ERROR -> "오류"
    }

    private fun sourceColor(source: String): Color = when (source) {
        "HID" -> Color(0xFF1E64C8)
        "Slack" -> Color(0xFF1B8A3A)
        "수동" -> Color(0xFF7B3FA0)
        else -> Color.Gray
    }

    // ── 권한 ────────────────────────────────────────────────────────

    private fun requiredPermissions(): Array<String> {
        val list = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_CONNECT)
            list.add(Manifest.permission.BLUETOOTH_SCAN)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list.toTypedArray()
    }

    private fun missingPermissions(): List<String> =
        requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

    private fun requestThen(action: PendingAction): Boolean {
        val missing = missingPermissions()
        if (missing.isEmpty()) return true
        pendingAction = action
        permissionLauncher.launch(missing.toTypedArray())
        return false
    }

    // ── HID ────────────────────────────────────────────────────────

    private fun startHid() {
        if (!requestThen(PendingAction.START_HID)) return
        performStartHid()
    }

    private fun performStartHid() {
        if (!container.hid.isBluetoothEnabled()) {
            container.logs.add("HID", "블루투스가 꺼져 있어 블루투스 설정을 엽니다")
            try {
                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            } catch (_: Exception) {
            }
            return
        }
        container.hid.start()
        if (container.hid.state.value.state != HidState.ERROR) {
            MacBleService.start(this)
        }
    }

    private fun stopHid() {
        container.hid.stop()
        if (!container.slack.isRunning) {
            MacBleService.stop(this)
        }
    }

    private fun requestDiscoverable() {
        if (!requestThen(PendingAction.DISCOVERABLE)) return
        launchDiscoverable()
    }

    private fun launchDiscoverable() {
        try {
            val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
            discoverableLauncher.launch(intent)
        } catch (e: Exception) {
            container.logs.add("HID", "검색 가능 모드를 열지 못했습니다: ${e.message}")
        }
    }

    // ── 수동 전송 ───────────────────────────────────────────────────

    private fun manualSend(enterAfter: Boolean) {
        if (inputText.isEmpty() && !enterAfter) {
            container.logs.add("수동", "보낼 텍스트가 비어 있습니다")
            return
        }
        if (!container.hid.state.value.isConnected) {
            container.logs.add("수동", "MacBook이 연결되지 않았습니다")
            return
        }
        container.hid.sendText(inputText, enterAfter, "수동")
    }

    private fun manualKey(keyCode: Int, label: String) {
        if (!container.hid.state.value.isConnected) {
            container.logs.add("수동", "MacBook이 연결되지 않았습니다")
            return
        }
        container.hid.sendSpecial(keyCode, label, HidModifier.NONE, "수동")
    }

    private fun manualShortcut(spec: String) {
        if (!container.hid.state.value.isConnected) {
            container.logs.add("수동", "MacBook이 연결되지 않았습니다")
            return
        }
        container.hid.sendShortcut(spec, "수동")
    }

    // ── Slack Socket Mode ──────────────────────────────────────────

    private fun toggleSlack(on: Boolean) {
        if (on) {
            saveSlackPrefs()
            if (!requestThen(PendingAction.START_SLACK)) {
                slackEnabled = true
                return
            }
            performStartSlack()
        } else {
            container.slack.stop()
            slackEnabled = false
            if (container.hid.state.value.state == HidState.STOPPED ||
                container.hid.state.value.state == HidState.ERROR
            ) {
                MacBleService.stop(this)
            }
        }
    }

    private fun performStartSlack() {
        saveSlackPrefs()
        val ok = container.slack.start()
        if (ok) {
            slackEnabled = true
            MacBleService.start(this)
        } else {
            slackEnabled = false
        }
    }

    private fun saveSlackPrefs() {
        container.prefs.saveSlack(
            AppPrefs.SlackConfig(
                appToken = appToken.trim(),
                botToken = botToken.trim(),
                channelId = channelId.trim(),
                autoEnter = autoEnter
            )
        )
    }
}
