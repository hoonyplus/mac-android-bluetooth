package com.hoonyplus.macble

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DeviceItem(val name: String, val address: String, val rssi: Int)

data class LogItem(val time: String, val from: String, val text: String)

class MainActivity : ComponentActivity() {

    private lateinit var ble: BleManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val devices = mutableStateListOf<DeviceItem>()
    private val logs = mutableStateListOf<LogItem>()

    private var scanStatus by mutableStateOf("대기 중")
    private var isScanning by mutableStateOf(false)
    private var connState by mutableStateOf(BleManager.ConnState.DISCONNECTED)
    private var connDetail by mutableStateOf("")
    private var connectedName by mutableStateOf("")
    private var statusLine by mutableStateOf("")
    private var inputText by mutableStateOf("")
    private var pendingConnectAddress: String? = null

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val denied = result.filterValues { !it }.keys.toList()
        if (denied.isNotEmpty()) {
            statusLine = "권한이 거부되었습니다: ${denied.joinToString()}"
            pendingConnectAddress = null
            return@registerForActivityResult
        }
        statusLine = "권한 승인됨"
        val pending = pendingConnectAddress
        pendingConnectAddress = null
        if (pending != null) {
            startConnection(pending)
        } else {
            startScanNow()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            statusLine = "이 기기는 BLE(Bluetooth Low Energy)를 지원하지 않습니다"
        }

        ble = BleManager(this, object : BleManager.Listener {
            override fun onScanStateChanged(scanning: Boolean, error: String?) {
                mainHandler.post {
                    isScanning = scanning
                    scanStatus = when {
                        error != null -> error
                        scanning -> "스캔 중... (MacBLE 를 찾는 중)"
                        else -> "스캔 중지됨"
                    }
                    if (error != null) statusLine = error
                }
            }

            override fun onDeviceFound(name: String, address: String, rssi: Int) {
                mainHandler.post {
                    val item = DeviceItem(name, address, rssi)
                    val idx = devices.indexOfFirst { it.address == address }
                    if (idx >= 0) devices[idx] = item else devices.add(item)
                }
            }

            override fun onConnectionStateChanged(state: BleManager.ConnState, detail: String) {
                mainHandler.post {
                    connState = state
                    connDetail = detail
                    if (state == BleManager.ConnState.DISCONNECTED) {
                        connectedName = ""
                        if (detail.isNotEmpty()) statusLine = "연결 해제: $detail"
                    }
                }
            }

            override fun onMessageReceived(text: String) {
                mainHandler.post {
                    logs.add(LogItem(timeFormat.format(Date()), "맥", text))
                }
            }

            override fun onLog(message: String) {
                mainHandler.post {
                    statusLine = message
                    logs.add(LogItem(timeFormat.format(Date()), "시스템", message))
                }
            }
        })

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
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text("MacBLE", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("맥북과 블루투스(BLE)로 메시지 주고받기", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Text("스캔: $scanStatus", style = MaterialTheme.typography.bodyMedium)

            val connText = when (connState) {
                BleManager.ConnState.DISCONNECTED -> "연결 안 됨"
                BleManager.ConnState.CONNECTING -> "연결 중... ($connectedName)"
                BleManager.ConnState.CONNECTED ->
                    "연결됨: $connectedName" + if (connDetail.isNotEmpty()) " — $connDetail" else ""
                BleManager.ConnState.READY -> "연결됨: $connectedName — 메시지 준비 완료"
            }
            Text(
                "상태: $connText",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (statusLine.isNotEmpty()) {
                Text(statusLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isScanning) {
                    OutlinedButton(onClick = { ble.stopScan() }) { Text("스캔 중지") }
                } else {
                    Button(onClick = { startScanWithPermission() }) { Text("스캔 시작") }
                }
                if (connState != BleManager.ConnState.DISCONNECTED) {
                    OutlinedButton(onClick = { ble.disconnect() }) { Text("연결 해제") }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("발견된 기기 (${devices.size}) — 누르면 연결", style = MaterialTheme.typography.labelLarge)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 140.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (devices.isEmpty()) {
                    Text(
                        "아직 발견된 기기가 없습니다. 맥에서 mac_server.py 를 실행한 뒤 스캔하세요.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                devices.forEach { d ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { connectTo(d) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            d.name,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${d.address}  RSSI ${d.rssi}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("보낼 메시지") },
                    singleLine = true
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { sendMessage() },
                    enabled = connState == BleManager.ConnState.READY
                ) {
                    Text("보내기")
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("메시지 기록", style = MaterialTheme.typography.labelLarge)
            val listState = rememberLazyListState()
            LaunchedEffect(logs.size) {
                if (logs.isNotEmpty()) listState.animateScrollToItem(logs.size - 1)
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 4.dp),
                state = listState
            ) {
                items(logs) { item ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(
                            "[${item.time}] ",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray
                        )
                        Text(
                            "${item.from}: ",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = when (item.from) {
                                "나" -> Color(0xFF1E64C8)
                                "맥" -> Color(0xFF1B8A3A)
                                else -> Color.Gray
                            }
                        )
                        Text(item.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }

    private fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun missingPermissions(): List<String> =
        requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

    private fun startScanWithPermission() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            statusLine = "이 기기는 BLE(Bluetooth Low Energy)를 지원하지 않습니다"
            return
        }
        val missing = missingPermissions()
        if (missing.isNotEmpty()) {
            pendingConnectAddress = null
            permissionLauncher.launch(missing.toTypedArray())
            return
        }
        // Android 11 이하는 위치 서비스가 켜져 있어야 BLE 스캔 결과가 들어온다.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val locationOn = try {
                lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
                    lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
            } catch (_: Exception) {
                true
            }
            if (!locationOn) {
                statusLine = "위치 서비스(GPS)를 켜야 블루투스 스캔이 됩니다. 설정 화면을 열었습니다."
                try {
                    startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                } catch (_: Exception) {
                }
                return
            }
        }
        devices.clear()
        startScanNow()
    }

    private fun startScanNow() {
        if (!isScanning) {
            ble.startScan()
        }
    }

    private fun connectTo(device: DeviceItem) {
        val missing = missingPermissions()
        if (missing.isNotEmpty()) {
            pendingConnectAddress = device.address
            permissionLauncher.launch(missing.toTypedArray())
            return
        }
        startConnection(device.address)
    }

    private fun startConnection(address: String) {
        ble.stopScan()
        connectedName = devices.firstOrNull { it.address == address }?.name ?: address
        ble.connect(address)
    }

    private fun sendMessage() {
        val text = inputText.trim()
        if (text.isEmpty()) return
        if (connState != BleManager.ConnState.READY) {
            statusLine = "연결이 준비되지 않았습니다"
            return
        }
        ble.sendMessage(text)
        logs.add(LogItem(timeFormat.format(Date()), "나", text))
        inputText = ""
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::ble.isInitialized) {
            ble.close()
        }
    }
}
