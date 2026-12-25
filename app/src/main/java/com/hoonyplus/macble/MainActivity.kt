package com.hoonyplus.macble

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private lateinit var container: AppContainer

    private var inputText by mutableStateOf("")
    private var appToken by mutableStateOf("")
    private var botToken by mutableStateOf("")
    private var channelId by mutableStateOf("")
    private var autoEnter by mutableStateOf(true)
    private var slackEnabled by mutableStateOf(false)
    private var keepScreenOn by mutableStateOf(true)
    private var btNameInput by mutableStateOf(AppPrefs.DEFAULT_BLUETOOTH_NAME)

    private var pendingAction: PendingAction? = null
    private var pendingConnectAddress: String? = null

    private enum class PendingAction { START_HID, DISCOVERABLE, START_SLACK, CONNECT_DEVICE, SAVE_NAME }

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
            PendingAction.CONNECT_DEVICE -> {
                val address = pendingConnectAddress
                pendingConnectAddress = null
                if (address != null) container.hid.connect(address)
            }
            PendingAction.SAVE_NAME -> applyBluetoothNameNow()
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
        keepScreenOn = container.prefs.loadKeepScreenOn()
        btNameInput = container.prefs.loadBluetoothName()

        // 첫 실행(기본값이 아직 없을 때)에는 블루투스 이름을 "MacBLE Keyboard" 로 한 번 자동 설정한다.
        // (폰 전체의 블루투스 이름이 바뀌며, 맥북 Bluetooth 목록에 이 이름으로 보이게 하는 것이 목표)
        if (!container.prefs.hasBluetoothName()) {
            if (container.hid.isBluetoothEnabled() && missingPermissions().isEmpty()) {
                val defaultName = AppPrefs.DEFAULT_BLUETOOTH_NAME
                if (container.hid.setAdapterName(defaultName)) {
                    container.prefs.saveBluetoothName(defaultName)
                }
            }
        }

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
        val bondedDevices by container.hid.bondedDevices.collectAsState()
        val adapterNameMessage by container.hid.adapterNameMessage.collectAsState()

        // 마지막 크래시 로그 파일(있으면 카드로 표시). IO 는 백그라운드 스레드에서.
        var crashFile by remember { mutableStateOf<CrashFileStore.CrashFile?>(null) }
        var crashExpanded by remember { mutableStateOf(false) }
        val crashScope = rememberCoroutineScope()
        LaunchedEffect(Unit) {
            crashFile = withContext(Dispatchers.IO) {
                CrashFileStore(applicationContext).read()
            }
        }

        LaunchedEffect(slackState.state) {
            if (slackState.state == SlackSocketManager.SlackState.STOPPED ||
                slackState.state == SlackSocketManager.SlackState.ERROR
            ) {
                slackEnabled = false
            }
        }

        // 페어링 직후 목록이 자동으로 갱신되도록 본딩 상태 변경을 받는다.
        DisposableEffect(Unit) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent?.action == BluetoothDevice.ACTION_BOND_STATE_CHANGED) {
                        container.hid.refreshBondedDevices()
                    }
                }
            }
            try {
                ContextCompat.registerReceiver(
                    this@MainActivity,
                    receiver,
                    IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
                    ContextCompat.RECEIVER_EXPORTED
                )
            } catch (_: Exception) {
            }
            container.hid.refreshBondedDevices()
            onDispose {
                try {
                    unregisterReceiver(receiver)
                } catch (_: Exception) {
                }
            }
        }

        // HID 나 Slack 이 켜져 있는 동안 화면 켜짐 유지 (토글 옵션, 기본 ON).
        val hidActive = hidState.state != HidState.STOPPED && hidState.state != HidState.ERROR
        val slackActive = slackState.state != SlackSocketManager.SlackState.STOPPED &&
            slackState.state != SlackSocketManager.SlackState.ERROR
        val keepScreen = keepScreenOn && (hidActive || slackActive)
        DisposableEffect(keepScreen) {
            if (keepScreen) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onDispose {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)
        ) {
            item {
                Column(modifier = Modifier.padding(top = 16.dp)) {
                    Text(
                        "MacBLE v0.2.3",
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

            // ── 마지막 크래시 로그 (파일이 있을 때만) ─────────────────
            val crash = crashFile
            if (crash != null) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFFFFF3E0),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                "마지막 크래시 로그",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFB3261E)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "등록 일시: ${CrashReport.parseTime(crash.text) ?: "알 수 없음"}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "원인: ${CrashReport.parseException(crash.text) ?: "알 수 없음"}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                "파일: ${crash.path}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { crashExpanded = !crashExpanded },
                                    modifier = Modifier.weight(1f)
                                ) { Text(if (crashExpanded) "스택 접기" else "스택 펼치기") }
                                OutlinedButton(
                                    onClick = {
                                        crashScope.launch {
                                            withContext(Dispatchers.IO) {
                                                CrashFileStore(applicationContext).clear()
                                            }
                                            crashFile = null
                                            crashExpanded = false
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text("지우기") }
                            }
                            if (crashExpanded) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    crash.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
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
                        Text(
                            if (hidState.isReconnecting) {
                                "자동 재연결: ${hidState.reconnectAttempt}/${hidState.reconnectMaxAttempts}회 시도 중"
                            } else {
                                "자동 재연결: 대기 (끊기면 ${HidKeyboardManager.RECONNECT_DELAY_MS / 1000}초 간격 최대 ${HidKeyboardManager.RECONNECT_MAX_ATTEMPTS}회)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (hidState.isReconnecting) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (hidState.isReconnecting) Color(0xFFB26A00) else Color.Gray
                        )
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
                        "연결 순서: 1) HID 시작 → 2) 폰 검색 가능하게 → 3) MacBook 시스템 설정 > Bluetooth에서 이 폰(예: Galaxy S7)을 선택해 페어링 → 4) 아래 '페어링된 기기' 목록에서 MacBook을 누르고 '연결'을 탭(폰에서 connect()) → 상태가 '연결됨'이 되면 맥북에 키가 입력됩니다. 맥북에서 건 연결이 잠깐 붙었다가 바로 끊기면 이 '연결' 버튼을 쓰세요.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            // ── 페어링된 기기 목록 + 수동 연결/해제 ─────────────────────
            item {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "페어링된 기기 (폰에 본딩됨)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { container.hid.refreshBondedDevices() }) {
                            Text("새로고침")
                        }
                    }
                    if (!hidState.isRegistered) {
                        Text(
                            "HID 시작 후 등록이 끝나면 페어링된 기기 목록이 나옵니다. 먼저 맥북 Bluetooth에서 이 폰을 페어링하세요.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else if (bondedDevices.isEmpty()) {
                        Text(
                            "페어링된 기기가 없습니다. 맥북 시스템 설정 > Bluetooth에서 이 폰을 페어링한 뒤 '새로고침'을 누르세요.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        bondedDevices.forEach { device ->
                            val connected = hidState.isConnected &&
                                hidState.deviceAddress.equals(device.address, ignoreCase = true)
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        device.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "${device.address} · ${if (connected) "연결됨" else "연결 안 됨"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (connected) Color(0xFF1B8A3A) else Color.Gray
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { connectDevice(device) },
                                            enabled = hidState.isRegistered && !connected,
                                            modifier = Modifier.weight(1f)
                                        ) { Text("연결") }
                                        OutlinedButton(
                                            onClick = { disconnectDevice(device) },
                                            enabled = connected,
                                            modifier = Modifier.weight(1f)
                                        ) { Text("연결 해제") }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "'연결'은 폰(HID Device) 쪽에서 BluetoothHidDevice.connect(device) 를 호출합니다. 결과는 로그에 남습니다. 끊기면 4초 간격으로 최대 10회 자동 재연결합니다.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // ── 블루투스 이름 (맥북 목록에 보이는 이름) ────────────────
            item {
                Column(modifier = Modifier.padding(top = 14.dp)) {
                    Text(
                        "블루투스 이름 (맥북 목록에 보이는 이름)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "폰 전체의 블루투스 기기 이름이 바뀝니다. 저장하면 BluetoothAdapter.setName() 이 호출되고, 맥북 Bluetooth 목록에서 이 이름(기본 MacBLE Keyboard)으로 보입니다. 맥북에 이미 페어링해 둔 기록이 있으면 맥북에서 기존 기기를 지우고 다시 페어링해야 새 이름이 반영됩니다.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = btNameInput,
                        onValueChange = { btNameInput = it.take(60) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("블루투스 이름 (기본 ${AppPrefs.DEFAULT_BLUETOOTH_NAME})") },
                        singleLine = true
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { applyBluetoothName() },
                            modifier = Modifier.weight(1f)
                        ) { Text("이름 저장") }
                        OutlinedButton(
                            onClick = { btNameInput = AppPrefs.DEFAULT_BLUETOOTH_NAME },
                            modifier = Modifier.weight(1f)
                        ) { Text("기본값 입력") }
                    }
                    if (adapterNameMessage.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "상태: $adapterNameMessage",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // ── 화면 켜짐 유지 토글 ──────────────────────────────────
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "화면 켜짐 유지 (HID/Slack 켜진 동안)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "켜 두면 앱 화면이 열려 있는 동안 화면이 꺼지지 않습니다(FLAG_KEEP_SCREEN_ON). 기본 ON. 꺼도 포그라운드 서비스는 그대로 유지됩니다.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = keepScreenOn,
                        onCheckedChange = { on ->
                            keepScreenOn = on
                            container.prefs.saveKeepScreenOn(on)
                        }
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
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                        ) { Text("Cmd+K", maxLines = 1, softWrap = false) }
                        OutlinedButton(
                            onClick = { manualShortcut("CMD+SPACE") },
                            enabled = hidState.isConnected,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                        ) { Text("Cmd+Space", maxLines = 1, softWrap = false) }
                        OutlinedButton(
                            onClick = { manualShortcut("CTRL+C") },
                            enabled = hidState.isConnected,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                        ) { Text("Ctrl+C", maxLines = 1, softWrap = false) }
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

    // ── 페어링된 기기 연결/해제 ─────────────────────────────────

    private fun connectDevice(device: BondedDeviceInfo) {
        val missing = missingPermissions()
        if (missing.isNotEmpty()) {
            pendingConnectAddress = device.address
            pendingAction = PendingAction.CONNECT_DEVICE
            permissionLauncher.launch(missing.toTypedArray())
            return
        }
        container.hid.connect(device.address)
    }

    private fun disconnectDevice(device: BondedDeviceInfo) {
        container.hid.disconnect(device.address)
    }

    // ── 블루투스 이름 ──────────────────────────────────────────

    private fun applyBluetoothName() {
        val missing = missingPermissions()
        if (missing.isNotEmpty()) {
            pendingAction = PendingAction.SAVE_NAME
            permissionLauncher.launch(missing.toTypedArray())
            return
        }
        applyBluetoothNameNow()
    }

    private fun applyBluetoothNameNow() {
        val name = btNameInput.trim()
        container.hid.setAdapterName(name)
        if (name.isNotEmpty()) {
            // setName() 이 거부돼도 사용자가 고른 이름은 저장한다(첫 실행 자동 설정이 덮어쓰지 않게).
            container.prefs.saveBluetoothName(name)
            btNameInput = name
        }
    }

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
