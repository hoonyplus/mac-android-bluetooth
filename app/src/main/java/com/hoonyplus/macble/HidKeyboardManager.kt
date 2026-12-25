package com.hoonyplus.macble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** HID 키보드 상수와 표준 USB HID 부트 키보드 리포트 디스크립터. */
object HidDescriptor {
    const val DEVICE_NAME = "MacBLE Keyboard"
    const val DESCRIPTION = "MacBLE Bluetooth HID Keyboard"
    const val PROVIDER = "hoonyplus / MacBLE"

    /** 리포트 디스크립터에 Report ID 가 없으므로 0 을 쓴다. */
    const val REPORT_ID = 0
    const val REPORT_SIZE = 8

    // 맥북이 키를 놓치지 않도록 key down → key up 사이와 키 사이에 짧은 간격을 둔다.
    const val KEY_DOWN_MS = 24L
    const val KEY_UP_MS = 12L
    const val KEY_GAP_MS = 8L

    /**
     * 표준 USB HID 키보드 디스크립터 (입력 8바이트: Modifier, Reserved, Key1~Key6).
     * LED 출력 리포트(1바이트)도 함께 정의한다.
     */
    val REPORT_DESCRIPTOR: ByteArray = bytes(
        0x05, 0x01,                    // Usage Page (Generic Desktop)
        0x09, 0x06,                    // Usage (Keyboard)
        0xA1, 0x01,                    // Collection (Application)
        0x05, 0x07,                    //   Usage Page (Key Codes)
        0x19, 0xE0,                    //   Usage Minimum (Left Control)
        0x29, 0xE7,                    //   Usage Maximum (Right GUI)
        0x15, 0x00,                    //   Logical Minimum (0)
        0x25, 0x01,                    //   Logical Maximum (1)
        0x75, 0x01,                    //   Report Size (1)
        0x95, 0x08,                    //   Report Count (8)
        0x81, 0x02,                    //   Input (Data, Variable)   -- Modifier 바이트
        0x95, 0x01,                    //   Report Count (1)
        0x75, 0x08,                    //   Report Size (8)
        0x81, 0x01,                    //   Input (Constant)         -- Reserved 바이트
        0x95, 0x06,                    //   Report Count (6)
        0x75, 0x08,                    //   Report Size (8)
        0x15, 0x00,                    //   Logical Minimum (0)
        0x25, 0x65,                    //   Logical Maximum (101)
        0x05, 0x07,                    //   Usage Page (Key Codes)
        0x19, 0x00,                    //   Usage Minimum (0)
        0x29, 0x65,                    //   Usage Maximum (101)
        0x81, 0x00,                    //   Input (Data, Array)      -- Key1~Key6 (6바이트)
        0x05, 0x08,                    //   Usage Page (LEDs)
        0x19, 0x01,                    //   Usage Minimum (Num Lock)
        0x29, 0x05,                    //   Usage Maximum (Kana)
        0x95, 0x05,                    //   Report Count (5)
        0x75, 0x01,                    //   Report Size (1)
        0x91, 0x02,                    //   Output (Data, Variable)  -- LED 상태
        0x95, 0x01,                    //   Report Count (1)
        0x75, 0x03,                    //   Report Size (3)
        0x91, 0x01,                    //   Output (Constant)        -- 패딩
        0xC0                           // End Collection
    )

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
}

enum class HidState { STOPPED, WAITING_PROXY, REGISTERING, WAITING_PAIRING, CONNECTED, ERROR }

data class HidUiState(
    val state: HidState = HidState.STOPPED,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val message: String = "꺼짐"
) {
    val isRegistered: Boolean
        get() = state == HidState.WAITING_PAIRING || state == HidState.CONNECTED

    val isConnected: Boolean
        get() = state == HidState.CONNECTED
}

/**
 * 순정 블루투스 HID 키보드 (BluetoothHidDevice, API 28+).
 * 맥북에 아무 프로그램도 설치하지 않고, 폰이 블루투스 키보드로 동작한다.
 *
 * 흐름: BluetoothProfile.HID_DEVICE 프록시 획득 → registerApp() →
 *       호스트(MacBook) 연결 대기 → sendReport() 로 8바이트 키 보고서 전송.
 */
class HidKeyboardManager(context: Context, private val logs: LogStore) {

    private val appContext = context.applicationContext
    private val adapter: BluetoothAdapter? =
        (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val _state = MutableStateFlow(HidUiState())
    val state = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sendMutex = Mutex()
    private val callbackExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    @Volatile private var wantRunning = false
    @Volatile private var proxy: BluetoothHidDevice? = null
    @Volatile private var registered = false
    @Volatile private var connectedDevice: BluetoothDevice? = null

    fun isBluetoothEnabled(): Boolean = try {
        adapter?.isEnabled == true
    } catch (_: SecurityException) {
        false
    }

    /** HID 프로필 요청 → 등록까지 시작한다. */
    fun start() {
        if (wantRunning) return
        if (adapter == null) {
            updateState(HidUiState(HidState.ERROR, message = "이 기기에서 블루투스를 찾지 못했습니다"))
            logs.add("HID", "블루투스 어댑터를 찾지 못했습니다")
            return
        }
        if (!isBluetoothEnabled()) {
            updateState(HidUiState(HidState.ERROR, message = "블루투스가 꺼져 있습니다. 블루투스를 켜 주세요"))
            logs.add("HID", "블루투스가 꺼져 있습니다")
            return
        }
        wantRunning = true
        val existing = proxy
        if (existing != null) {
            registerWithProxy(existing)
            return
        }
        updateState(HidUiState(HidState.WAITING_PROXY, message = "HID 프로필 준비 중..."))
        val ok = try {
            adapter?.getProfileProxy(appContext, serviceListener, BluetoothProfile.HID_DEVICE) == true
        } catch (e: SecurityException) {
            logs.add("HID", "블루투스 권한이 없습니다")
            false
        } catch (e: Exception) {
            logs.add("HID", "HID 프로필 연결 오류: ${e.message}")
            false
        }
        if (!ok) {
            wantRunning = false
            updateState(HidUiState(HidState.ERROR, message = "HID 프로필(HID_DEVICE)을 시작하지 못했습니다"))
            logs.add("HID", "BluetoothProfile.HID_DEVICE 프록시를 얻지 못했습니다")
        }
    }

    /** HID 앱 등록을 해제하고 프로필 프록시를 반납한다. */
    @SuppressLint("MissingPermission")
    fun stop() {
        wantRunning = false
        val p = proxy
        registered = false
        connectedDevice = null
        try {
            p?.unregisterApp()
        } catch (_: Exception) {
        }
        try {
            if (p != null) adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, p)
        } catch (_: Exception) {
        }
        proxy = null
        updateState(HidUiState(HidState.STOPPED, message = "꺼짐"))
        logs.add("HID", "HID 키보드 중지")
    }

    private val serviceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, serviceProxy: BluetoothProfile) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            val hidProxy = serviceProxy as BluetoothHidDevice
            proxy = hidProxy
            logs.add("HID", "HID 프로필 연결됨")
            if (wantRunning) registerWithProxy(hidProxy)
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            proxy = null
            registered = false
            connectedDevice = null
            logs.add("HID", "HID 프로필 연결이 끊어졌습니다")
            if (wantRunning) {
                wantRunning = false
                updateState(HidUiState(HidState.ERROR, message = "HID 프로필이 끊어졌습니다. 다시 시작하세요"))
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerWithProxy(p: BluetoothHidDevice) {
        if (registered) return
        updateState(HidUiState(HidState.REGISTERING, message = "HID 키보드 등록 중..."))
        val sdp = BluetoothHidDeviceAppSdpSettings(
            HidDescriptor.DEVICE_NAME,
            HidDescriptor.DESCRIPTION,
            HidDescriptor.PROVIDER,
            BluetoothHidDevice.SUBCLASS1_KEYBOARD,
            HidDescriptor.REPORT_DESCRIPTOR
        )
        val ok = try {
            p.registerApp(sdp, null, null, callbackExecutor, hidCallback)
        } catch (e: SecurityException) {
            logs.add("HID", "블루투스 권한이 없어 HID 등록을 할 수 없습니다")
            false
        } catch (e: Exception) {
            logs.add("HID", "HID 등록 오류: ${e.message}")
            false
        }
        if (!ok) {
            wantRunning = false
            updateState(HidUiState(HidState.ERROR, message = "HID 앱 등록 요청이 거부되었습니다"))
            logs.add("HID", "registerApp() 이 false 를 반환했습니다")
        } else {
            logs.add("HID", "HID 앱 등록 요청 (${HidDescriptor.DEVICE_NAME})")
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        @SuppressLint("MissingPermission")
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            this@HidKeyboardManager.registered = registered
            if (registered) {
                if (pluggedDevice != null) {
                    connectedDevice = pluggedDevice
                    markConnected(pluggedDevice)
                } else {
                    updateState(HidUiState(HidState.WAITING_PAIRING, message = "HID 등록 완료 — MacBook 연결을 기다리는 중"))
                    logs.add("HID", "HID 앱 등록됨 — MacBook 시스템 설정 > 블루투스에서 이 폰을 연결하세요")
                }
            } else {
                connectedDevice = null
                if (wantRunning) {
                    updateState(HidUiState(HidState.WAITING_PROXY, message = "HID 등록이 해제됨 — 다시 시작하세요"))
                    wantRunning = false
                } else {
                    updateState(HidUiState(HidState.STOPPED, message = "꺼짐"))
                }
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectedDevice = device
                    markConnected(device)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (connectedDevice === device) connectedDevice = null
                    if (wantRunning) {
                        updateState(HidUiState(HidState.WAITING_PAIRING, message = "연결 해제됨 — MacBook에서 다시 연결하세요"))
                        logs.add("HID", "MacBook 연결 해제됨 (${safeName(device)})")
                    }
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    updateState(HidUiState(HidState.WAITING_PAIRING, message = "${safeName(device)} 연결 중..."))
                }
                BluetoothProfile.STATE_DISCONNECTING -> {
                    updateState(HidUiState(HidState.WAITING_PAIRING, message = "${safeName(device)} 연결 해제 중..."))
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufSize: Int) {
            val p = proxy ?: return
            try {
                if (type == BluetoothHidDevice.REPORT_TYPE_INPUT) {
                    p.replyReport(device, type, id, ByteArray(HidDescriptor.REPORT_SIZE))
                } else {
                    p.reportError(device, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ)
                }
            } catch (_: Exception) {
            }
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            try {
                proxy?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
            } catch (_: Exception) {
            }
        }

        override fun onSetProtocol(device: BluetoothDevice, protocol: Byte) {
            logs.add(
                "HID",
                "프로토콜 모드: " + if (protocol == BluetoothHidDevice.PROTOCOL_BOOT_MODE) "Boot" else "Report"
            )
        }

        override fun onInterruptData(device: BluetoothDevice, reportId: Byte, data: ByteArray) {
            // 키보드 → 호스트 방향 데이터는 사용하지 않는다.
        }

        override fun onVirtualCableUnplug(device: BluetoothDevice) {
            if (connectedDevice === device) connectedDevice = null
            if (wantRunning) {
                updateState(HidUiState(HidState.WAITING_PAIRING, message = "MacBook과의 연결이 해제됨 — 다시 연결하세요"))
                logs.add("HID", "가상 케이블 해제 (${safeName(device)})")
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun safeName(device: BluetoothDevice): String = try {
        device.name ?: device.address
    } catch (_: SecurityException) {
        device.address
    }

    private fun markConnected(device: BluetoothDevice) {
        val name = safeName(device)
        updateState(
            HidUiState(
                state = HidState.CONNECTED,
                deviceName = name,
                deviceAddress = device.address,
                message = "$name 연결됨"
            )
        )
        logs.add("HID", "MacBook 연결됨: $name (${device.address})")
    }

    /** 문자열을 HID 키로 전송한다. 연결돼 있지 않으면 false. */
    fun sendText(text: String, enterAfter: Boolean = false, source: String = "수동"): Boolean {
        if (text.isEmpty() && !enterAfter) return false
        val device = connectedDevice
        if (!registered || device == null) {
            logs.add(source, "MacBook이 연결되지 않아 전송하지 못했습니다")
            return false
        }
        val plan = HidKeyMap.textToStrokes(text)
        val strokes = ArrayList<KeyStroke>(plan.strokes.size + 1)
        strokes.addAll(plan.strokes)
        if (enterAfter) strokes.add(KeyStroke(HidModifier.NONE, HidKeyMap.KEY_ENTER))
        if (plan.skippedCount > 0) {
            logs.add(
                source,
                "HID로 보낼 수 없는 문자 ${plan.skippedCount}개를 건너뜀 (${plan.skippedChars}) — 맥북 입력 소스를 영문(ABC)으로 두세요"
            )
        }
        if (strokes.isEmpty()) return false
        val preview = text.replace("\n", "\\n").take(60)
        logs.add(source, "전송(${strokes.size}타${if (enterAfter) ", Enter" else ""}): $preview")
        scope.launch {
            sendMutex.withLock {
                for (stroke in strokes) {
                    if (!sendStroke(device, stroke)) break
                }
            }
        }
        return true
    }

    /** Enter/Backspace/Esc 같은 단일 키를 전송한다. */
    fun sendSpecial(keyCode: Int, label: String, modifier: Int = HidModifier.NONE, source: String = "수동"): Boolean {
        val device = connectedDevice
        if (!registered || device == null) {
            logs.add(source, "MacBook이 연결되지 않아 전송하지 못했습니다")
            return false
        }
        logs.add(source, "키 전송: $label")
        scope.launch {
            sendMutex.withLock { sendStroke(device, KeyStroke(modifier, keyCode)) }
        }
        return true
    }

    /** "CMD+K", "CTRL+C", "CMD+SPACE" 같은 단축키를 전송한다. */
    fun sendShortcut(spec: String, source: String = "수동"): Boolean {
        val stroke = HidKeyMap.parseShortcut(spec)
        if (stroke == null) {
            logs.add(source, "알 수 없는 단축키: $spec")
            return false
        }
        return sendSpecial(stroke.keyCode, spec, stroke.modifier, source)
    }

    private suspend fun sendStroke(device: BluetoothDevice, stroke: KeyStroke): Boolean {
        val p = proxy ?: return false
        val down = HidKeyMap.reportFor(stroke.modifier, stroke.keyCode)
        val sent = try {
            p.sendReport(device, HidDescriptor.REPORT_ID, down)
        } catch (e: SecurityException) {
            false
        } catch (e: Exception) {
            false
        }
        if (!sent) {
            logs.add("HID", "키 보고서 전송 실패 — MacBook 연결 상태를 확인하세요")
            return false
        }
        delay(HidDescriptor.KEY_DOWN_MS)
        try {
            // 키를 떼는 보고서(모두 0)를 반드시 보낸다.
            p.sendReport(device, HidDescriptor.REPORT_ID, ByteArray(HidDescriptor.REPORT_SIZE))
        } catch (_: Exception) {
        }
        delay(HidDescriptor.KEY_UP_MS + HidDescriptor.KEY_GAP_MS)
        return true
    }

    private fun updateState(newState: HidUiState) {
        _state.value = newState
    }
}
