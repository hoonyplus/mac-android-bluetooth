package com.hoonyplus.macble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

    /**
     * 입력/출력 리포트의 Report ID.
     * v0.2.4: Apple(iOS·macOS) HID 호스트는 Report ID 가 없는 디스크립터를 거부하거나 Report 모드 전환 직후 연결을 끊는다.
     * 디스크립터에 `0x85, 0x01`(Report ID 1)을 선언하고 sendReport / replyReport 도 이 ID(1)를 쓴다.
     */
    const val REPORT_ID = 1

    /** 입력 리포트 길이(Report ID 제외): Modifier 1 + Reserved 1 + Key 6 = 8바이트. */
    const val REPORT_SIZE = 8

    /** LED 출력 리포트 길이(Report ID 제외): 1바이트. */
    const val OUTPUT_REPORT_SIZE = 1

    /**
     * HID SDP HIDDeviceSubclass 값 = SUBCLASS1_KEYBOARD(0x40).
     * 이 앱의 디스크립터는 키보드 단일 컬렉션이므로 마우스까지 표방하는 COMBO(0xC0)가 아니라 KEYBOARD(0x40)가 맞다
     * (HID 스펙: CoD Minor Class 와 HIDDeviceSubclass 가 같아야 하며, 키보드 전용 검증 사례 hid-barcode-scanner 도 0x40 사용).
     */
    const val SDP_SUBCLASS: Byte = 0x40

    /**
     * L2CAP QoS 표준값 — AOSP CtsVerifier(BluetoothHidDeviceBinderTest/QosSettingsTest)와
     * macOS·iOS 동작 사례(hid-barcode-scanner)가 쓰는 값:
     * SERVICE_BEST_EFFORT(1), tokenRate=800, tokenBucketSize=9, peakBandwidth=0, latency=11250, delayVariation=MAX(-1).
     */
    const val QOS_SERVICE_BEST_EFFORT = 1
    const val QOS_TOKEN_RATE = 800
    const val QOS_TOKEN_BUCKET_SIZE = 9
    const val QOS_PEAK_BANDWIDTH = 0
    const val QOS_LATENCY = 11250
    const val QOS_DELAY_VARIATION_MAX = -1

    // 맥북이 키를 놓치지 않도록 key down → key up 사이와 키 사이에 짧은 간격을 둔다.
    const val KEY_DOWN_MS = 24L
    const val KEY_UP_MS = 12L
    const val KEY_GAP_MS = 8L

    /**
     * 표준 USB HID 키보드 디스크립터 (v0.2.4, Apple 호환).
     * - Collection(Application) 바로 뒤에 Report ID 1 (`0x85, 0x01`).
     * - 입력 8바이트: Modifier(8x1bit), Reserved(1x8bit), Key1~Key6(6x8bit, Logical/Usage Max 0x65).
     * - LED 출력 1바이트(5x1bit + 3x1bit 패딩)를 Key 입력 앞에 둔다(iOS 검증 디스크립터 · btstack hid_keyboard_demo 순서).
     */
    val REPORT_DESCRIPTOR: ByteArray = bytes(
        0x05, 0x01,                    // Usage Page (Generic Desktop)
        0x09, 0x06,                    // Usage (Keyboard)
        0xA1, 0x01,                    // Collection (Application)
        0x85, 0x01,                    //   Report ID (1)            -- v0.2.4: Apple HID 호스트 필수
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
        0x05, 0x08,                    //   Usage Page (LEDs)
        0x19, 0x01,                    //   Usage Minimum (Num Lock)
        0x29, 0x05,                    //   Usage Maximum (Kana)
        0x95, 0x05,                    //   Report Count (5)
        0x75, 0x01,                    //   Report Size (1)
        0x91, 0x02,                    //   Output (Data, Variable)  -- LED 상태
        0x95, 0x01,                    //   Report Count (1)
        0x75, 0x03,                    //   Report Size (3)
        0x91, 0x01,                    //   Output (Constant)        -- 패딩
        0x95, 0x06,                    //   Report Count (6)
        0x75, 0x08,                    //   Report Size (8)
        0x15, 0x00,                    //   Logical Minimum (0)
        0x25, 0x65,                    //   Logical Maximum (101)
        0x05, 0x07,                    //   Usage Page (Key Codes)
        0x19, 0x00,                    //   Usage Minimum (0)
        0x29, 0x65,                    //   Usage Maximum (101)
        0x81, 0x00,                    //   Input (Data, Array)      -- Key1~Key6 (6바이트)
        0xC0                           // End Collection
    )

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
}

enum class HidState { STOPPED, WAITING_PROXY, REGISTERING, WAITING_PAIRING, CONNECTED, ERROR }

data class HidUiState(
    val state: HidState = HidState.STOPPED,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val message: String = "꺼짐",
    /** 자동 재연결 시도 중이면 현재 시도 번호(1부터), 아니면 0. */
    val reconnectAttempt: Int = 0,
    val reconnectMaxAttempts: Int = HidKeyboardManager.RECONNECT_MAX_ATTEMPTS
) {
    val isRegistered: Boolean
        get() = state == HidState.WAITING_PAIRING || state == HidState.CONNECTED

    val isConnected: Boolean
        get() = state == HidState.CONNECTED

    val isReconnecting: Boolean
        get() = reconnectAttempt > 0
}

/** 폰에 페어링(본딩)된 기기 — 화면의 '페어링된 기기' 목록에 표시한다. */
data class BondedDeviceInfo(
    val name: String,
    val address: String
)

/**
 * 순정 블루투스 HID 키보드 (BluetoothHidDevice, API 28+).
 * 맥북에 아무 프로그램도 설치하지 않고, 폰이 블루투스 키보드로 동작한다.
 *
 * 흐름: BluetoothProfile.HID_DEVICE 프록시 획득 → registerApp() →
 *       (맥북에서 연결) 또는 폰에서 connect(bondedDevice) → sendReport() 로 8바이트 키 보고서 전송.
 *
 * v0.2.1: 폰 쪽 connect()/disconnect() 버튼, 끊기면 4초 간격 최대 10회 자동 재연결,
 *         onConnectionStateChanged 진단 로그(연결 중/연결됨/해제 중/해제됨).
 */
class HidKeyboardManager(
    context: Context,
    private val logs: LogStore,
    /** registerApp() 의 SDP 레코드 이름으로 쓸 표시 이름(기본 HidDescriptor.DEVICE_NAME). */
    private val deviceNameProvider: () -> String = { HidDescriptor.DEVICE_NAME },
    /** 한/영 입력 소스 자동 전환 설정·상태(v0.2.7). null 이면 자동 전환을 하지 않는다. */
    private val inputSourceStore: InputSourceStore? = null
) {

    private val appContext = context.applicationContext
    private val adapter: BluetoothAdapter? =
        (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val _state = MutableStateFlow(HidUiState())
    val state = _state.asStateFlow()

    private val _bondedDevices = MutableStateFlow<List<BondedDeviceInfo>>(emptyList())
    val bondedDevices = _bondedDevices.asStateFlow()

    private val _adapterNameMessage = MutableStateFlow("")
    val adapterNameMessage = _adapterNameMessage.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sendMutex = Mutex()
    private val callbackExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    @Volatile private var wantRunning = false
    @Volatile private var proxy: BluetoothHidDevice? = null
    @Volatile private var registered = false
    @Volatile private var connectedDevice: BluetoothDevice? = null

    /**
     * 마지막으로 연결됐거나 연결 시도(CONNECTING)가 들어온 기기의 주소.
     * 이 기기가 끊기면 자동 재연결을 건다. 사용자가 '연결 해제'를 누르거나 HID 를 중지하면 지운다.
     */
    @Volatile private var lastDeviceAddress: String? = null

    private val reconnectLock = Any()
    private var reconnectJob: Job? = null

    /** 연결이 시작된 시각(elapsedRealtime). 해제 진단 로그에 유지 시간을 적기 위해 쓴다. */
    @Volatile private var connectedAtMs = 0L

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
        refreshBondedDevices()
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

    /** HID 앱 등록을 해제하고 프로필 프록시를 반납한다. 자동 재연결도 멈춘다. */
    @SuppressLint("MissingPermission")
    fun stop() {
        wantRunning = false
        cancelReconnect(resetUi = true)
        lastDeviceAddress = null
        connectedAtMs = 0L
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
            cancelReconnect(resetUi = true)
            lastDeviceAddress = null
            connectedAtMs = 0L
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
        val sdpName = sdpNameFor(deviceNameProvider())
        val sdp = BluetoothHidDeviceAppSdpSettings(
            sdpName,
            HidDescriptor.DESCRIPTION,
            HidDescriptor.PROVIDER,
            HidDescriptor.SDP_SUBCLASS,   // SUBCLASS1_KEYBOARD(0x40)
            HidDescriptor.REPORT_DESCRIPTOR
        )
        // v0.2.4: L2CAP QoS 표준값을 outQos 로 전달한다(예전에는 null). inQos 는 받지 않으므로 null.
        val outQos = BluetoothHidDeviceAppQosSettings(
            HidDescriptor.QOS_SERVICE_BEST_EFFORT,
            HidDescriptor.QOS_TOKEN_RATE,
            HidDescriptor.QOS_TOKEN_BUCKET_SIZE,
            HidDescriptor.QOS_PEAK_BANDWIDTH,
            HidDescriptor.QOS_LATENCY,
            HidDescriptor.QOS_DELAY_VARIATION_MAX
        )
        val ok = try {
            p.registerApp(sdp, null, outQos, callbackExecutor, hidCallback)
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
            logs.add(
                "HID",
                "HID 앱 등록 요청 (SDP 이름: $sdpName, subclass=0x40(SUBCLASS1_KEYBOARD), " +
                    "descriptor=${HidDescriptor.REPORT_DESCRIPTOR.size}바이트/ReportID=${HidDescriptor.REPORT_ID}, " +
                    "inQos=null, outQos=[serviceType=BEST_EFFORT(${HidDescriptor.QOS_SERVICE_BEST_EFFORT}), " +
                    "tokenRate=${HidDescriptor.QOS_TOKEN_RATE}, tokenBucketSize=${HidDescriptor.QOS_TOKEN_BUCKET_SIZE}, " +
                    "peakBandwidth=${HidDescriptor.QOS_PEAK_BANDWIDTH}, latency=${HidDescriptor.QOS_LATENCY}, " +
                    "delayVariation=MAX(${HidDescriptor.QOS_DELAY_VARIATION_MAX})])"
            )
        }
    }

    // ── 블루투스 이름 설정 ───────────────────────────────────────

    /**
     * 폰 전체의 블루투스 어댑터 이름을 바꾼다(BluetoothAdapter.setName).
     * 이 이름은 원격 블루투스 기기(맥북)에 보이는 이름이다. 결과를 로그와 상태 메시지로 남긴다.
     */
    fun setAdapterName(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            reportAdapterName("이름이 비어 있어 바꾸지 않았습니다", "블루투스 이름이 비어 있어 바꾸지 않았습니다")
            return false
        }
        val byteLength = trimmed.toByteArray(Charsets.UTF_8).size
        if (byteLength > MAX_BLUETOOTH_NAME_BYTES) {
            reportAdapterName(
                "이름이 너무 깁니다(${byteLength}바이트) — 최대 ${MAX_BLUETOOTH_NAME_BYTES}바이트(UTF-8, 한글은 글자당 3바이트)입니다",
                "블루투스 이름이 너무 깁니다: ${byteLength}바이트 (최대 ${MAX_BLUETOOTH_NAME_BYTES})"
            )
            return false
        }
        val a = adapter
        if (a == null) {
            reportAdapterName("이 기기에서 블루투스를 찾지 못했습니다", "블루투스 어댑터를 찾지 못해 이름을 바꾸지 못했습니다")
            return false
        }
        val ok = try {
            a.setName(trimmed)
        } catch (e: SecurityException) {
            reportAdapterName(
                "권한이 없어 이름을 바꾸지 못했습니다 (BLUETOOTH_ADMIN/BLUETOOTH_CONNECT)",
                "블루투스 이름 변경 권한이 없습니다 — setName(\"$trimmed\") SecurityException"
            )
            return false
        } catch (e: Exception) {
            reportAdapterName("이름 변경 오류: ${e.message}", "블루투스 이름 변경 오류: ${e.message}")
            return false
        }
        val currentName = try {
            a.name
        } catch (_: SecurityException) {
            null
        }
        if (ok) {
            reportAdapterName(
                "이름 변경됨: \"${currentName ?: trimmed}\" (setName=true)",
                "블루투스 이름 변경 setName(\"$trimmed\") → true, 현재 어댑터 이름: \"${currentName ?: "?"}\""
            )
        } else {
            reportAdapterName(
                "이름 변경 실패(setName=false) — 블루투스가 켜져 있는지 확인하세요",
                "블루투스 이름 변경 setName(\"$trimmed\") → false (블루투스가 STATE_ON 이 아니거나 거부됨)"
            )
        }
        return ok
    }

    private fun reportAdapterName(status: String, log: String) {
        _adapterNameMessage.value = status
        logs.add("HID", log)
    }

    /** SDP 레코드 이름은 최대 50바이트(UTF-8)이므로 넘치지 않게 자른다. */
    private fun sdpNameFor(raw: String): String {
        val base = raw.trim().ifEmpty { HidDescriptor.DEVICE_NAME }
        var bytes = 0
        val sb = StringBuilder()
        for (ch in base) {
            val len = ch.toString().toByteArray(Charsets.UTF_8).size
            if (bytes + len > MAX_SDP_NAME_BYTES) break
            sb.append(ch)
            bytes += len
        }
        return sb.toString().ifEmpty { HidDescriptor.DEVICE_NAME }
    }

    // ── 페어링된 기기 목록 / 수동 연결·해제 ──────────────────────────

    /** 폰에 페어링(본딩)된 기기 목록을 다시 읽는다. */
    @SuppressLint("MissingPermission")
    fun refreshBondedDevices() {
        val list = try {
            adapter?.bondedDevices?.map {
                BondedDeviceInfo(name = safeName(it), address = it.address)
            }.orEmpty()
        } catch (e: SecurityException) {
            logs.add("HID", "블루투스 권한이 없어 페어링된 기기 목록을 읽지 못했습니다")
            emptyList()
        }
        _bondedDevices.value = list.sortedBy { it.name.lowercase() }
    }

    /**
     * 화면의 '연결' 버튼 — 폰(HID Device) 쪽에서 BluetoothHidDevice.connect(device) 로 연결을 건다.
     * 맥북(호스트)이 먼저 건 연결이 곧바로 끊기는 경우 이 경로로 연결하면 유지되는 경우가 많다.
     */
    fun connect(address: String): Boolean {
        cancelReconnect(resetUi = true)
        lastDeviceAddress = address
        val ok = requestConnect(address)
        if (!ok && lastDeviceAddress == address) {
            // 호출 자체가 거부(false/예외)된 수동 연결은 자동 재연결 대상으로 남기지 않는다.
            lastDeviceAddress = null
        }
        return ok
    }

    /** 화면의 '연결 해제' 버튼 — 자동 재연결 없이 끊는다. */
    @SuppressLint("MissingPermission")
    fun disconnect(address: String): Boolean {
        if (lastDeviceAddress == address) lastDeviceAddress = null
        cancelReconnect(resetUi = true)
        val p = proxy
        if (p == null) {
            logs.add("HID", "HID 프로필이 준비되지 않아 연결을 해제하지 못했습니다")
            return false
        }
        val device = remoteDevice(address)
        if (device == null) {
            logs.add("HID", "기기 주소를 해석하지 못했습니다: $address")
            return false
        }
        val name = safeName(device)
        val ok = try {
            p.disconnect(device)
        } catch (e: SecurityException) {
            logs.add("HID", "블루투스 권한이 없어 disconnect($name) 를 호출하지 못했습니다")
            false
        } catch (e: Exception) {
            logs.add("HID", "disconnect($name) 오류: ${e.message}")
            false
        }
        logs.add("HID", "disconnect($name) 요청 → $ok")
        if (ok) {
            if (connectedDevice?.address == address) connectedDevice = null
            val current = _state.value
            updateState(
                current.copy(
                    state = if (current.state == HidState.CONNECTED) HidState.WAITING_PAIRING else current.state,
                    deviceName = null,
                    deviceAddress = null,
                    message = "$name 연결 해제 요청",
                    reconnectAttempt = 0
                )
            )
        }
        return ok
    }

    @SuppressLint("MissingPermission")
    private fun requestConnect(address: String): Boolean {
        val p = proxy
        if (p == null || !registered) {
            logs.add("HID", "HID 프로필이 준비되지 않아 connect() 를 호출하지 못했습니다")
            updateState(_state.value.copy(message = "HID 등록이 끝난 뒤 연결하세요"))
            return false
        }
        val device = remoteDevice(address)
        if (device == null) {
            logs.add("HID", "기기 주소를 해석하지 못했습니다: $address")
            return false
        }
        val name = safeName(device)
        val ok = try {
            p.connect(device)
        } catch (e: SecurityException) {
            logs.add("HID", "블루투스 권한이 없어 connect($name) 를 호출하지 못했습니다")
            updateState(_state.value.copy(message = "블루투스 권한이 없어 연결할 수 없습니다"))
            return false
        } catch (e: Exception) {
            logs.add("HID", "connect($name) 오류: ${e.message}")
            updateState(_state.value.copy(message = "connect() 오류: ${e.message}"))
            return false
        }
        if (ok) {
            logs.add("HID", "connect($name) 요청 → true (연결을 기다리는 중)")
            val current = _state.value
            updateState(
                current.copy(
                    state = if (current.state == HidState.CONNECTED) HidState.CONNECTED else HidState.WAITING_PAIRING,
                    message = "$name 연결 요청 중..."
                )
            )
        } else {
            logs.add("HID", "connect($name) → false (거부됨) — 페어링 상태를 확인하세요")
            updateState(_state.value.copy(message = "$name 연결 요청 거부(false)"))
        }
        return ok
    }

    // ── 자동 재연결 ────────────────────────────────────────────────

    /**
     * 끊긴 기기로 4초 간격 최대 10회 connect() 를 다시 건다.
     * 이미 시도 중이거나 HID 가 꺼져 있으면 아무 것도 하지 않는다.
     */
    private fun startAutoReconnect(address: String) {
        if (!wantRunning) return
        synchronized(reconnectLock) {
            if (reconnectJob?.isActive == true) return
            reconnectJob = scope.launch {
                var connected = false
                for (attempt in 1..RECONNECT_MAX_ATTEMPTS) {
                    if (!wantRunning || lastDeviceAddress != address) break
                    if (connectedDevice?.address == address) {
                        connected = true
                        break
                    }
                    updateState(
                        HidUiState(
                            state = HidState.WAITING_PAIRING,
                            message = "자동 재연결 준비 ${attempt}/${RECONNECT_MAX_ATTEMPTS} — ${RECONNECT_DELAY_MS / 1000}초 후 connect()",
                            reconnectAttempt = attempt,
                            reconnectMaxAttempts = RECONNECT_MAX_ATTEMPTS
                        )
                    )
                    delay(RECONNECT_DELAY_MS)
                    if (!wantRunning || lastDeviceAddress != address) break
                    if (connectedDevice?.address == address) {
                        connected = true
                        break
                    }
                    logs.add("HID", "자동 재연결 시도 ${attempt}/${RECONNECT_MAX_ATTEMPTS}")
                    val requested = requestConnect(address)
                    if (requested) {
                        // connect() 결과는 콜백으로 비동기로 온다 — 최대 6초 기다린다.
                        var waited = 0L
                        while (waited < RECONNECT_WAIT_MS) {
                            delay(200)
                            waited += 200
                            if (!wantRunning || lastDeviceAddress != address) break
                            if (connectedDevice?.address == address) {
                                connected = true
                                break
                            }
                        }
                    }
                    if (connected) break
                }
                if (connected) {
                    logs.add("HID", "자동 재연결 성공")
                } else if (wantRunning && lastDeviceAddress == address) {
                    logs.add("HID", "자동 재연결 ${RECONNECT_MAX_ATTEMPTS}회 시도 후 중지 — 페어링된 기기 목록에서 직접 연결하세요")
                    updateState(
                        HidUiState(
                            state = HidState.WAITING_PAIRING,
                            message = "자동 재연결 ${RECONNECT_MAX_ATTEMPTS}회 시도 후 중지 — 페어링된 기기 목록에서 직접 연결하세요",
                            reconnectAttempt = 0,
                            reconnectMaxAttempts = RECONNECT_MAX_ATTEMPTS
                        )
                    )
                }
            }
        }
    }

    private fun cancelReconnect(resetUi: Boolean) {
        val job = synchronized(reconnectLock) {
            val j = reconnectJob
            reconnectJob = null
            j
        }
        job?.cancel()
        if (resetUi) {
            val current = _state.value
            if (current.reconnectAttempt != 0) {
                _state.value = current.copy(reconnectAttempt = 0)
            }
        }
    }

    // ── 호스트(BluetoothHidDevice) 콜백 ─────────────────────────────

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        @SuppressLint("MissingPermission")
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            this@HidKeyboardManager.registered = registered
            if (registered) {
                refreshBondedDevices()
                if (pluggedDevice != null) {
                    cancelReconnect(resetUi = false)
                    connectedDevice = pluggedDevice
                    lastDeviceAddress = pluggedDevice.address
                    markConnected(pluggedDevice)
                } else {
                    updateState(HidUiState(HidState.WAITING_PAIRING, message = "HID 등록 완료 — MacBook 연결을 기다리는 중"))
                    logs.add("HID", "HID 앱 등록됨 — 페어링된 기기 목록에서 MacBook을 눌러 연결하거나, MacBook 시스템 설정 > 블루투스에서 이 폰을 연결하세요")
                }
            } else {
                cancelReconnect(resetUi = true)
                connectedDevice = null
                lastDeviceAddress = null
                if (wantRunning) {
                    updateState(HidUiState(HidState.WAITING_PROXY, message = "HID 등록이 해제됨 — 다시 시작하세요"))
                    wantRunning = false
                } else {
                    updateState(HidUiState(HidState.STOPPED, message = "꺼짐"))
                }
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            val name = safeName(device)
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    if (wantRunning) lastDeviceAddress = device.address
                    if (connectedAtMs == 0L) connectedAtMs = SystemClock.elapsedRealtime()
                    cancelReconnect(resetUi = false)
                    connectedDevice = device
                    markConnected(device)
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    // 맥북이 먼저 걸어온 연결도 여기로 들어온다. 곧바로 끊겨도 폰에서 다시 걸 수 있게 주소를 기억한다.
                    if (wantRunning) lastDeviceAddress = device.address
                    connectedAtMs = SystemClock.elapsedRealtime()
                    logs.add("HID", "연결 상태: 연결 중 ($name, ${device.address})")
                    updateState(
                        _state.value.copy(
                            state = HidState.WAITING_PAIRING,
                            message = "$name 연결 중..."
                        )
                    )
                }
                BluetoothProfile.STATE_DISCONNECTING -> {
                    logs.add("HID", "연결 상태: 해제 중 ($name)")
                    updateState(
                        _state.value.copy(
                            state = HidState.WAITING_PAIRING,
                            message = "$name 연결 해제 중..."
                        )
                    )
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    logs.add("HID", "연결 상태: 해제됨 ($name, ${device.address})")
                    handleDisconnected(device, "onConnectionStateChanged")
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufSize: Int) {
            val idInt = id.toInt() and 0xFF
            logs.add(
                "HID",
                "GET_REPORT 요청: device=${safeName(device)}, type=$type(${reportTypeName(type)}), id=$idInt, bufSize=$bufSize"
            )
            val p = proxy
            if (p == null) {
                logs.add("HID", "GET_REPORT 응답 불가: HID 프록시 없음")
                return
            }
            try {
                when {
                    type == BluetoothHidDevice.REPORT_TYPE_INPUT &&
                        (idInt == HidDescriptor.REPORT_ID || idInt == 0) -> {
                        val size = maxOf(bufSize, HidDescriptor.REPORT_SIZE).coerceAtMost(MAX_REPORT_REPLY_BYTES)
                        val ok = p.replyReport(device, type, id, ByteArray(size))
                        logs.add("HID", "GET_REPORT 응답: replyReport(INPUT, id=$idInt, ${size}바이트 0) → $ok")
                    }
                    type == BluetoothHidDevice.REPORT_TYPE_OUTPUT &&
                        (idInt == HidDescriptor.REPORT_ID || idInt == 0) -> {
                        val size = maxOf(bufSize, HidDescriptor.OUTPUT_REPORT_SIZE).coerceAtMost(MAX_REPORT_REPLY_BYTES)
                        val ok = p.replyReport(device, type, id, ByteArray(size))
                        logs.add("HID", "GET_REPORT 응답: replyReport(OUTPUT/LED, id=$idInt, ${size}바이트 0) → $ok")
                    }
                    idInt != HidDescriptor.REPORT_ID && idInt != 0 -> {
                        val ok = p.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)
                        logs.add("HID", "GET_REPORT 응답: 알 수 없는 Report ID $idInt → reportError(INVALID_RPT_ID) → $ok")
                    }
                    else -> {
                        val ok = p.reportError(device, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ)
                        logs.add("HID", "GET_REPORT 응답: 지원하지 않는 type=$type → reportError(UNSUPPORTED_REQ) → $ok")
                    }
                }
            } catch (e: Exception) {
                logs.add("HID", "GET_REPORT 응답 오류: ${e.message}")
            }
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            val idInt = id.toInt() and 0xFF
            logs.add(
                "HID",
                "SET_REPORT 요청: device=${safeName(device)}, type=$type(${reportTypeName(type)}), id=$idInt, " +
                    "len=${data.size}, data=[${hexPreview(data)}]"
            )
            try {
                val ok = proxy?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
                logs.add("HID", "SET_REPORT 응답: reportError(SUCCESS) → $ok")
            } catch (e: Exception) {
                logs.add("HID", "SET_REPORT 응답 오류: ${e.message}")
            }
        }

        override fun onSetProtocol(device: BluetoothDevice, protocol: Byte) {
            val label = if (protocol == BluetoothHidDevice.PROTOCOL_BOOT_MODE) "Boot" else "Report"
            logs.add("HID", "프로토콜 모드: $label (protocol=$protocol, device=${safeName(device)})")
            // AOSP HID Device 스택(hidd_conn.cc)이 SET_PROTOCOL 에 HANDSHAKE(SUCCESS) 를 자동 응답한다.
            // reportError() 는 SET_REPORT 응답 전용(BluetoothHidDevice 문서)이므로 여기서 호출하지 않는다.
        }

        override fun onInterruptData(device: BluetoothDevice, reportId: Byte, data: ByteArray) {
            // 키보드 → 호스트 방향 데이터는 사용하지 않지만, 호스트가 LED 등 Output 리포트를 보내면 기록한다.
            logs.add(
                "HID",
                "INTERRUPT DATA(OUTPUT): device=${safeName(device)}, reportId=${reportId.toInt() and 0xFF}, " +
                    "len=${data.size}, data=[${hexPreview(data)}]"
            )
        }

        override fun onVirtualCableUnplug(device: BluetoothDevice) {
            logs.add("HID", "가상 케이블 해제 (${safeName(device)})")
            handleDisconnected(device, "onVirtualCableUnplug")
        }
    }

    /** STATE_DISCONNECTED / onVirtualCableUnplug 공통 처리. */
    private fun handleDisconnected(device: BluetoothDevice, source: String) {
        val address = device.address
        val name = safeName(device)
        if (connectedDevice?.address == address) connectedDevice = null
        val diagnostics = disconnectDiagnostics(device, source)
        connectedAtMs = 0L
        logs.add("HID", diagnostics)
        if (!wantRunning) return
        if (lastDeviceAddress == address) {
            updateState(
                HidUiState(
                    state = HidState.WAITING_PAIRING,
                    message = "$name 연결 해제됨 — 자동 재연결 시도 (최대 ${RECONNECT_MAX_ATTEMPTS}회)"
                )
            )
            startAutoReconnect(address)
        } else {
            updateState(
                HidUiState(
                    state = HidState.WAITING_PAIRING,
                    message = "연결 해제됨 — 페어링된 기기 목록에서 다시 연결하세요"
                )
            )
        }
    }

    /**
     * STATE_DISCONNECTED / onVirtualCableUnplug 순간의 진단 정보를 한 줄로 만든다.
     * Android 11 의 공개 API(BluetoothHidDevice.Callback.onConnectionStateChanged(device, state), 
     * ACTION_CONNECTION_STATE_CHANGED 방송)에는 스택의 해제 사유 코드가 전달되지 않으므로,
     * 공개 API 로 알 수 있는 값(본딩 상태·기기 타입·어댑터 상태·HID 프로필 상태·유지 시간)과 해제 경로를 남긴다.
     * 스택 사유 코드가 필요하면 adb logcat 의 bta_hd / BluetoothHidDevice 로그를 봐야 한다.
     */
    @SuppressLint("MissingPermission")
    private fun disconnectDiagnostics(device: BluetoothDevice, source: String): String {
        val bond = try {
            when (device.bondState) {
                BluetoothDevice.BOND_BONDED -> "BONDED(12)"
                BluetoothDevice.BOND_BONDING -> "BONDING(11)"
                BluetoothDevice.BOND_NONE -> "NONE(10)"
                else -> device.bondState.toString()
            }
        } catch (_: SecurityException) {
            "?"
        }
        val type = try {
            when (device.type) {
                BluetoothDevice.DEVICE_TYPE_CLASSIC -> "CLASSIC(1)"
                BluetoothDevice.DEVICE_TYPE_LE -> "LE(2)"
                BluetoothDevice.DEVICE_TYPE_DUAL -> "DUAL(3)"
                else -> "UNKNOWN(0)"
            }
        } catch (_: SecurityException) {
            "?"
        }
        val adapterOn = try {
            adapter?.isEnabled == true
        } catch (_: SecurityException) {
            false
        }
        val profileState = hidProfileState(device)
        val heldMs = connectedAtMs.takeIf { it > 0L }?.let { SystemClock.elapsedRealtime() - it }
        val guess = when {
            bond == "NONE(10)" -> "본딩 해제됨 — 다시 페어링 필요"
            !adapterOn -> "블루투스 꺼짐"
            source == "onVirtualCableUnplug" -> "호스트가 HID 가상 케이블 해제"
            else -> "호스트(맥북) 측에서 해제 — 스택 사유 코드는 공개 API 에 없음(adb logcat bta_hd 참고)"
        }
        return "해제 진단[$source]: $guess | bond=$bond, type=$type, adapterOn=$adapterOn, " +
            "hidProfileState=$profileState, 유지시간=${heldMs?.let { "${it}ms" } ?: "?"}"
    }

    /**
     * HID 프로필의 현재 연결 상태를 [BluetoothHidDevice] 프록시에서 읽는다.
     *
     * v0.2.3: 예전에는 BluetoothManager.getConnectionState(device, BluetoothProfile.HID_DEVICE) 를 썼는데,
     * BluetoothManager.getConnectionState() 는 공개 API 상 GATT(7)/GATT_SERVER(8) 만 지원하므로
     * HID_DEVICE(19) 를 넘기면 IllegalArgumentException("Profile not supported: 19") 로 앱이 죽었다.
     * 프록시(BluetoothHidDevice)의 getConnectionState(device) 를 쓰고, 예외는 모두 "?" 로 처리한다.
     */
    @SuppressLint("MissingPermission")
    private fun hidProfileState(device: BluetoothDevice): String {
        val p = proxy ?: return "?"
        return try {
            p.getConnectionState(device).toString()
        } catch (_: SecurityException) {
            "?"
        } catch (_: IllegalArgumentException) {
            "?"
        } catch (_: Exception) {
            "?"
        }
    }

    @SuppressLint("MissingPermission")
    private fun safeName(device: BluetoothDevice): String = try {
        device.name ?: device.address
    } catch (_: SecurityException) {
        device.address
    }

    private fun remoteDevice(address: String): BluetoothDevice? = try {
        adapter?.getRemoteDevice(address)
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: SecurityException) {
        null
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
        logs.add("HID", "연결 상태: 연결됨 — $name (${device.address})")
    }

    /**
     * 문자열을 HID 키로 전송한다. 연결돼 있지 않으면 false.
     *
     * v0.2.7: `auto_input_switch` 가 켜져 있으면 텍스트를 한글/ASCII 연속 구간으로 나누고,
     * 구간 종류가 바뀔 때마다 Ctrl+Space(이전 입력 소스로 전환)를 보낸 뒤 짧게 기다렸다가 다음 구간을 입력한다.
     * 모든 구간을 끝까지 입력했을 때만 마지막 구간 종류를 맥북 입력 소스 추정값으로 저장한다(중간 실패 시 확정하지 않음).
     */
    fun sendText(
        text: String,
        enterAfter: Boolean = false,
        source: String = "수동",
        onFinished: (() -> Unit)? = null
    ): Boolean {
        if (text.isEmpty() && !enterAfter) return false
        val device = connectedDevice
        if (!registered || device == null) {
            logs.add(source, "MacBook이 연결되지 않아 전송하지 못했습니다")
            return false
        }
        // 입력할 문자가 하나도 없으면(이모지만 있는 텍스트 등) 예전처럼 false.
        val probe = HidKeyMap.textToStrokes(text)
        if (probe.strokes.isEmpty() && !enterAfter) return false
        scope.launch {
            var success = true
            var plan: InputSourcePlan? = null
            sendMutex.withLock {
                val store = inputSourceStore
                val autoSwitch = store?.isAutoInputSwitchEnabled() ?: false
                val current = store?.lastInputSource()
                val p = InputSourceSegmenter.plan(text, current, autoSwitch)
                plan = p
                // 구간별 키 입력 열과 건너뛴 문자를 합산한다.
                val runPlans = p.steps.map { HidKeyMap.textToStrokes(it.run.text) }
                val totalStrokes = p.steps.indices.sumOf { i -> runPlans[i].strokes.size } +
                    p.switchCount + if (enterAfter) 1 else 0
                val skippedCount = runPlans.sumOf { it.skippedCount }
                val skippedChars = runPlans.joinToString("") { it.skippedChars }.take(24)
                if (skippedCount > 0) {
                    logs.add(
                        source,
                        "HID로 보낼 수 없는 문자 ${skippedCount}개를 건너뜀 (${skippedChars}) — 한글은 맥북 입력 소스를 한국어 두벌식, 영문·기호는 영문(ABC)으로 두세요"
                    )
                }
                val preview = text.replace("\n", "\\n").take(60)
                logs.add(
                    source,
                    "전송(${totalStrokes}타${if (enterAfter) ", Enter" else ""}${if (p.switchCount > 0) ", 입력 소스 전환 ${p.switchCount}회" else ""}): $preview"
                )
                for (i in p.steps.indices) {
                    val step = p.steps[i]
                    if (step.switchBefore) {
                        if (!sendStroke(device, InputSourceSegmenter.SWITCH_STROKE)) {
                            success = false
                            break
                        }
                        // IME 가 입력 소스 전환을 인식할 시간을 준다.
                        delay(InputSourceSegmenter.SWITCH_DELAY_MS)
                    }
                    for (stroke in runPlans[i].strokes) {
                        if (!sendStroke(device, stroke)) {
                            success = false
                            break
                        }
                    }
                    if (!success) break
                }
                if (success && enterAfter) {
                    success = sendStroke(device, KeyStroke(HidModifier.NONE, HidKeyMap.KEY_ENTER))
                }
            }
            val finishedPlan = plan
            if (success) {
                val store = inputSourceStore
                val resulting = finishedPlan?.resultingSource
                // auto_input_switch 가 켜져 있을 때만(plan.resultingSource 가 null 이 아닐 때) 상태를 확정한다.
                if (store != null && resulting != null && store.isAutoInputSwitchEnabled()) {
                    store.saveLastInputSource(resulting)
                }
                if (finishedPlan != null && finishedPlan.switchCount > 0) {
                    logs.add(
                        source,
                        "입력 소스 자동 전환 ${finishedPlan.switchCount}회(Ctrl+Space) — 현재 추정: ${resulting?.label ?: "?"}"
                    )
                }
            } else if (finishedPlan != null && finishedPlan.switchCount > 0) {
                logs.add(source, "전송 실패 — 입력 소스 상태를 확정하지 않았습니다")
            }
            onFinished?.invoke()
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

    /**
     * v0.3.0 `!unlock`: Left Shift 탭 → [UnlockSequence.wakeToTypeDelayMs] 대기 → ASCII 직접 매핑 키 → Enter.
     *
     * sendText 일반 경로를 타지 않으므로 입력 소스 자동 전환(Ctrl+Space)이 끼어들지 않고 에코 가드에도 기록하지 않는다.
     * 원문 암호는 로그에 남기지 않는다(키 수만). 끝나면 [onFinished] 를 성공 여부와 함께 부른다.
     */
    fun sendUnlockSequence(
        sequence: UnlockSequence,
        source: String = "Slack",
        onFinished: (Boolean) -> Unit = {}
    ): Boolean {
        val device = connectedDevice
        if (!registered || device == null) {
            logs.add(source, "MacBook이 연결되지 않아 전송하지 못했습니다")
            return false
        }
        logs.add(
            source,
            "잠금해제 시퀀스 전송(Classic): Shift → ${sequence.wakeToTypeDelayMs}ms → ${sequence.length}타 → Enter"
        )
        scope.launch {
            var success = true
            sendMutex.withLock {
                if (!sendStroke(device, sequence.wakeStroke)) success = false
                if (success) delay(sequence.wakeToTypeDelayMs)
                if (success) {
                    for (stroke in sequence.passwordStrokes) {
                        if (!sendStroke(device, stroke)) {
                            success = false
                            break
                        }
                    }
                }
                if (success) success = sendStroke(device, sequence.enterStroke)
            }
            onFinished(success)
        }
        return true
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

    companion object {
        /** BluetoothAdapter.setName() 이 받는 최대 길이(UTF-8 바이트) — Android 문서 기준. */
        const val MAX_BLUETOOTH_NAME_BYTES = 248

        /** BluetoothHidDeviceAppSdpSettings 의 name 최대 길이(UTF-8 바이트) — Android 문서 기준. */
        const val MAX_SDP_NAME_BYTES = 50

        /** 자동 재연결 최대 시도 횟수. */
        const val RECONNECT_MAX_ATTEMPTS = 10

        /** 자동 재연결 간격(3~5초). */
        const val RECONNECT_DELAY_MS = 4_000L

        /** connect() 호출 후 STATE_CONNECTED 콜백을 기다리는 최대 시간. */
        const val RECONNECT_WAIT_MS = 6_000L

        /** GET_REPORT 응답으로 되돌려 주는 데이터의 최대 길이. */
        const val MAX_REPORT_REPLY_BYTES = 64

        /** HID 리포트 type 숫자를 로그용 이름으로. */
        fun reportTypeName(type: Byte): String = when (type) {
            BluetoothHidDevice.REPORT_TYPE_INPUT -> "INPUT"
            BluetoothHidDevice.REPORT_TYPE_OUTPUT -> "OUTPUT"
            BluetoothHidDevice.REPORT_TYPE_FEATURE -> "FEATURE"
            else -> "?"
        }

        /** 데이터 앞 16바이트를 16진수로. */
        fun hexPreview(data: ByteArray): String {
            val shown = data.take(16).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
            return if (data.size > 16) "$shown …" else shown
        }
    }
}
