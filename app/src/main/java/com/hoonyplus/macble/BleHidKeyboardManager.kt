package com.hoonyplus.macble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * BLE HID over GATT (HoG) 상수.
 *
 * Classic BT(`BluetoothHidDevice`) 는 Android 의 Class of Device 가 스마트폰(0x5A020C)으로 고정돼 있고
 * macOS·iOS 에서 `연결됨 → 즉시 해제` 가 반복된다. 이 모드는 Classic BT 를 완전히 우회해
 * `BluetoothGattServer`(peripheral) + `BluetoothLeAdvertiser` 로 HID Service(0x1812) 를 광고한다.
 *
 * 참고: kshoji/BLE-HID-Peripheral-for-Android(HidPeripheral.java), zhubinsheng/ble_hid,
 * Silicon Labs bluetooth_hid_keyboard 가이드(Report Map·Report Reference 는 iOS 호환을 위해 encrypted read).
 *
 * 모든 값은 순수 상수라 단위 테스트(BleHidDescriptorTest)에서 그대로 검증한다.
 */
object BleHidDescriptor {
    const val DEVICE_NAME = "MacBLE Keyboard"
    const val MANUFACTURER_NAME = "hoonyplus"
    const val MODEL_NUMBER = "MacBLE Keyboard"

    // ── 16-bit Bluetooth SIG UUID ────────────────────────────────
    const val SERVICE_GAP = 0x1800
    const val SERVICE_HID = 0x1812
    const val SERVICE_BATTERY = 0x180F
    const val SERVICE_DEVICE_INFO = 0x180A

    const val CHAR_DEVICE_NAME = 0x2A00
    const val CHAR_APPEARANCE = 0x2A01

    const val CHAR_HID_INFORMATION = 0x2A4A
    const val CHAR_REPORT_MAP = 0x2A4B
    const val CHAR_HID_CONTROL_POINT = 0x2A4C
    const val CHAR_REPORT = 0x2A4D
    const val CHAR_PROTOCOL_MODE = 0x2A4E
    const val CHAR_BOOT_KEYBOARD_INPUT_REPORT = 0x2A22
    const val CHAR_BATTERY_LEVEL = 0x2A19
    const val CHAR_PNP_ID = 0x2A50
    const val CHAR_MANUFACTURER_NAME = 0x2A29
    const val CHAR_MODEL_NUMBER = 0x2A24

    const val DESCRIPTOR_CCCD = 0x2902
    const val DESCRIPTOR_REPORT_REFERENCE = 0x2908

    /** 16-bit UUID → 128-bit Bluetooth base UUID (0000xxxx-0000-1000-8000-00805f9b34fb). */
    fun uuid16(short: Int): UUID = UUID.fromString(
        String.format(Locale.ROOT, "0000%04x-0000-1000-8000-00805f9b34fb", short and 0xFFFF)
    )

    /** 128-bit Bluetooth base UUID → 16-bit 값(아니면 -1). */
    fun shortUuid(uuid: UUID): Int {
        val s = uuid.toString().lowercase(Locale.ROOT)
        return if (s.endsWith("-0000-1000-8000-00805f9b34fb") && s.startsWith("0000")) {
            s.substring(4, 8).toIntOrNull(16) ?: -1
        } else if (s.endsWith("-0000-1000-8000-00805f9b34fb")) {
            s.substring(0, 8).toIntOrNull(16) ?: -1
        } else {
            -1
        }
    }

    // ── 서비스 UUID (128-bit) ────────────────────────────────────
    val SERVICE_GAP_UUID: UUID = uuid16(SERVICE_GAP)
    val SERVICE_HID_UUID: UUID = uuid16(SERVICE_HID)
    val SERVICE_BATTERY_UUID: UUID = uuid16(SERVICE_BATTERY)
    val SERVICE_DEVICE_INFO_UUID: UUID = uuid16(SERVICE_DEVICE_INFO)

    val CHAR_DEVICE_NAME_UUID: UUID = uuid16(CHAR_DEVICE_NAME)
    val CHAR_APPEARANCE_UUID: UUID = uuid16(CHAR_APPEARANCE)

    val CHAR_HID_INFORMATION_UUID: UUID = uuid16(CHAR_HID_INFORMATION)
    val CHAR_REPORT_MAP_UUID: UUID = uuid16(CHAR_REPORT_MAP)
    val CHAR_HID_CONTROL_POINT_UUID: UUID = uuid16(CHAR_HID_CONTROL_POINT)
    val CHAR_REPORT_UUID: UUID = uuid16(CHAR_REPORT)
    val CHAR_PROTOCOL_MODE_UUID: UUID = uuid16(CHAR_PROTOCOL_MODE)
    val CHAR_BOOT_KEYBOARD_INPUT_REPORT_UUID: UUID = uuid16(CHAR_BOOT_KEYBOARD_INPUT_REPORT)
    val CHAR_BATTERY_LEVEL_UUID: UUID = uuid16(CHAR_BATTERY_LEVEL)
    val CHAR_PNP_ID_UUID: UUID = uuid16(CHAR_PNP_ID)
    val CHAR_MANUFACTURER_NAME_UUID: UUID = uuid16(CHAR_MANUFACTURER_NAME)
    val CHAR_MODEL_NUMBER_UUID: UUID = uuid16(CHAR_MODEL_NUMBER)

    val DESCRIPTOR_CCCD_UUID: UUID = uuid16(DESCRIPTOR_CCCD)
    val DESCRIPTOR_REPORT_REFERENCE_UUID: UUID = uuid16(DESCRIPTOR_REPORT_REFERENCE)

    // ── 고정 값 ──────────────────────────────────────────────────

    /** HID Information (0x2A4A): bcdHID=0x0111 (v1.11), country=0x00, flags=0x02 (normally connectable). */
    val HID_INFORMATION_VALUE: ByteArray = byteArrayOf(0x01, 0x11, 0x00, 0x02)

    /** PnP ID (0x2A50): vendor source USB-IF(0x02), vendor ID 0x045E, product ID 0x0045, version 0x0100 (little-endian). */
    val PNP_ID_VALUE: ByteArray = byteArrayOf(0x02, 0x5E, 0x04, 0x45, 0x00, 0x01, 0x00)

    /** Report Reference (0x2908) — Report ID 1, Report Type 1(Input). [Report ID, Report Type] */
    val REPORT_REFERENCE_INPUT: ByteArray = byteArrayOf(HidDescriptor.REPORT_ID.toByte(), 0x01)

    /** Report Reference (0x2908) — Report ID 1, Report Type 2(Output). */
    val REPORT_REFERENCE_OUTPUT: ByteArray = byteArrayOf(HidDescriptor.REPORT_ID.toByte(), 0x02)

    /** Protocol Mode (0x2A4E) 기본값 0x01 = Report Protocol Mode. 0x00 = Boot Protocol Mode. */
    const val PROTOCOL_MODE_BOOT = 0x00
    const val PROTOCOL_MODE_REPORT = 0x01

    /** Battery Level (0x2A19) 기본 100%. */
    const val BATTERY_LEVEL_DEFAULT = 100

    /** HID Control Point (0x2A4C) 값: 0=Suspend, 1=Exit Suspend. */
    const val HID_CONTROL_SUSPEND = 0
    const val HID_CONTROL_EXIT_SUSPEND = 1

    /** GAP Appearance: Keyboard (0x03C1). 광고에는 공개 API 로 넣을 수 없어(AdvertiseData.Builder 에 Appearance 없음) v0.3.2 부터 GATT GAP 서비스(0x1800)의 Appearance characteristic(0x2A01)로 노출을 시도한다. */
    const val APPEARANCE_KEYBOARD = 0x03C1

    /** Appearance 16-bit little-endian: [0xC1, 0x03]. */
    val APPEARANCE_BYTES: ByteArray = byteArrayOf(
        (APPEARANCE_KEYBOARD and 0xFF).toByte(),
        ((APPEARANCE_KEYBOARD shr 8) and 0xFF).toByte()
    )

    /** Device Name(0x2A00) 값 UTF-8 바이트. */
    fun gapDeviceNameBytes(deviceName: String = DEVICE_NAME): ByteArray = deviceName.toByteArray(Charsets.UTF_8)

    /**
     * v0.3.2: GATT GAP Service(0x1800) characteristic read 응답 값(순수 함수, 단위 테스트 대상).
     * - Appearance(0x2A01): [0xC1, 0x03] (0x03C1 Keyboard, little-endian)
     * - Device Name(0x2A00): UTF-8 이름(기본 "MacBLE Keyboard")
     * GAP characteristic 이 아니면 null.
     */
    fun gapCharacteristicValue(uuid16: Int, deviceName: String = DEVICE_NAME): ByteArray? = when (uuid16) {
        CHAR_APPEARANCE -> APPEARANCE_BYTES.copyOf()
        CHAR_DEVICE_NAME -> gapDeviceNameBytes(deviceName)
        else -> null
    }

    /** GAP 서비스(0x1800) 등록 시도 결과 분류 — Android 11 스택이 GAP 을 거부·무시해도 HID(0x1812)는 계속 진행한다. */
    enum class GapRegistration { ADDED, REJECTED, FAILED, NO_CALLBACK }

    /**
     * [accepted]=addService 반환값, [status]=onServiceAdded 의 status(콜백 없으면 null, GATT_SUCCESS=0).
     * - accepted=false → REJECTED, accepted=true & status 없음 → NO_CALLBACK, status=0 → ADDED, 그 외 → FAILED
     */
    fun classifyGapRegistration(accepted: Boolean, status: Int?): GapRegistration = when {
        !accepted -> GapRegistration.REJECTED
        status == null -> GapRegistration.NO_CALLBACK
        status == 0 -> GapRegistration.ADDED
        else -> GapRegistration.FAILED
    }

    // ── 광고 패킷(31바이트) 계산 ─────────────────────────────────

    /** BLE 레거시 광고 PDU 최대 페이로드. */
    const val AD_MAX_BYTES = 31

    /** Flags AD 구조: Len(1) + Type(1) + Flags(3) = 5바이트. */
    const val AD_FLAGS_STRUCTURE_BYTES = 5

    /** 16-bit Service UUID 목록 AD 구조 크기: Len(1) + Type(1) + 2×UUID 개수. */
    fun serviceUuidListSize(uuidCount: Int): Int = 2 + 2 * uuidCount

    /** Local Name AD 구조 크기: Len(1) + Type(1) + UTF-8 이름 길이. */
    fun localNameSize(nameBytes: Int): Int = 2 + nameBytes

    /** ADV(또는 Scan Response) 페이로드 크기 합계. Flags 는 스택이 자동으로 넣는다. */
    fun advertisePayloadSize(serviceUuidCount: Int, deviceNameBytes: Int, includeFlags: Boolean = true): Int {
        val flags = if (includeFlags) AD_FLAGS_STRUCTURE_BYTES else 0
        val uuids = if (serviceUuidCount > 0) serviceUuidListSize(serviceUuidCount) else 0
        val name = if (deviceNameBytes > 0) localNameSize(deviceNameBytes) else 0
        return flags + uuids + name
    }

    /** 31바이트 제한에 맞는지. */
    fun fitsAdvertising(size: Int): Boolean = size in 1..AD_MAX_BYTES

    /** 광고 ADV 크기(서비스 UUID 0x1812 1개 + 디바이스 이름). 기본 계획: 26바이트. */
    fun mainAdvertisingSize(deviceName: String): Int =
        advertisePayloadSize(serviceUuidCount = 1, deviceNameBytes = deviceName.toByteArray(Charsets.UTF_8).size)
}

/** BLE HID 모드의 화면 상태. [HidState] 를 그대로 써서 UI 가 Classic 과 같은 라벨을 쓴다. */
data class BleHidUiState(
    val state: HidState = HidState.STOPPED,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val message: String = "꺼짐",
    val advertising: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val mtu: Int = 0
) {
    val isRegistered: Boolean
        get() = state == HidState.WAITING_PAIRING || state == HidState.CONNECTED

    val isConnected: Boolean
        get() = state == HidState.CONNECTED
}

/**
 * BLE HID over GATT (HoG) 키보드 — `BluetoothGattServer`(peripheral) + `BluetoothLeAdvertiser`.
 *
 * 등록 서비스:
 *  - HID Service (0x1812): HID Information(2A4A), Report Map(2A4B, READ_ENCRYPTED),
 *    HID Control Point(2A4C), Protocol Mode(2A4E), Boot Keyboard Input Report(2A22),
 *    Input Report(2A4D, READ_ENCRYPTED|NOTIFY + CCCD + Report Reference [1,1]),
 *    Output Report(2A4D, READ_ENCRYPTED|WRITE|WRITE_NO_RESPONSE + Report Reference [1,2]).
 *  - Battery Service (0x180F): Battery Level(2A19, 100%).
 *  - Device Information Service (0x180A): PnP ID(2A50), Manufacturer Name(2A29), Model Number(2A24).
 *  - GAP Service (0x1800, v0.3.2): Device Name(2A00, READ), Appearance(2A01, READ = [0xC1, 0x03] Keyboard).
 *    마지막에 추가하고, Android 11 스택이 거부·무시·무응답이어도 GAP 없이 HID(0x1812) 등록·광고를 그대로 진행한다.
 *
 * HoG 규칙: Report Map 디스크립터에는 Report ID 1 (`0x85 0x01`)이 있지만,
 * Report Characteristic 값(notification)에는 Report ID 바이트를 **빼고** 8바이트만 보낸다
 * (Report ID 는 Report Reference Descriptor 가 나릅니다).
 */
class BleHidKeyboardManager(
    context: Context,
    private val logs: LogStore,
    /** 광고/표시 이름. 기본값 "MacBLE Keyboard". */
    private val deviceNameProvider: () -> String = { BleHidDescriptor.DEVICE_NAME },
    /** 한/영 입력 소스 자동 전환 설정·상태(v0.2.7). null 이면 자동 전환을 하지 않는다. */
    private val inputSourceStore: InputSourceStore? = null
) {

    private val appContext = context.applicationContext
    private val bluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val _state = MutableStateFlow(BleHidUiState())
    val state = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sendMutex = Mutex()
    private val handler = Handler(Looper.getMainLooper())

    @Volatile private var wantRunning = false
    @Volatile private var advertiser: BluetoothLeAdvertiser? = null
    @Volatile private var gattServer: BluetoothGattServer? = null
    @Volatile private var connectedDevice: BluetoothDevice? = null
    @Volatile private var inputReportCharacteristic: BluetoothGattCharacteristic? = null
    @Volatile private var lastInputReport: ByteArray = ByteArray(HidDescriptor.REPORT_SIZE)
    @Volatile private var lastOutputReport: ByteArray = ByteArray(HidDescriptor.OUTPUT_REPORT_SIZE)
    @Volatile private var protocolMode: Byte = BleHidDescriptor.PROTOCOL_MODE_REPORT.toByte()
    @Volatile private var notificationsEnabled = false
    @Volatile private var connectedAtMs = 0L
    @Volatile private var reducedAdvertiseData = false
    @Volatile private var servicesReady = false
    @Volatile private var advertisingStarted = false
    @Volatile private var gapCallbackPending = false

    private val pendingServices = ConcurrentLinkedQueue<BluetoothGattService>()

    private val bondReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
            val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
            val stateInt = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)
            logs.add(
                "BLE",
                "본딩 상태 변경: ${device?.address ?: "?"} → ${bondName(stateInt)}"
            )
        }
    }

    fun isBluetoothEnabled(): Boolean = try {
        adapter?.isEnabled == true
    } catch (_: SecurityException) {
        false
    }

    /** GATT 서버·서비스 등록·BLE 광고를 시작한다. */
    @SuppressLint("MissingPermission")
    fun start() {
        if (wantRunning) return
        val a = adapter
        if (a == null) {
            updateState(BleHidUiState(HidState.ERROR, message = "이 기기에서 블루투스를 찾지 못했습니다"))
            logs.add("BLE", "블루투스 어댑터를 찾지 못했습니다")
            return
        }
        if (!isBluetoothEnabled()) {
            updateState(BleHidUiState(HidState.ERROR, message = "블루투스가 꺼져 있습니다. 블루투스를 켜 주세요"))
            logs.add("BLE", "블루투스가 꺼져 있습니다")
            return
        }
        val multiAdv = try {
            a.isMultipleAdvertisementSupported
        } catch (_: Exception) {
            false
        }
        if (!multiAdv) {
            updateState(BleHidUiState(HidState.ERROR, message = "이 기기는 BLE 광고(peripheral)를 지원하지 않습니다 — Classic HID 모드를 쓰세요"))
            logs.add("BLE", "isMultipleAdvertisementSupported=false — BLE 광고를 지원하지 않아 BLE HID 를 시작할 수 없습니다")
            return
        }
        val adv = try {
            a.bluetoothLeAdvertiser
        } catch (e: SecurityException) {
            logs.add("BLE", "BLE 광고 권한이 없습니다 (BLUETOOTH_ADVERTISE/BLUETOOTH_ADMIN)")
            null
        } catch (e: Exception) {
            logs.add("BLE", "BluetoothLeAdvertiser 오류: ${e.message}")
            null
        }
        if (adv == null) {
            updateState(BleHidUiState(HidState.ERROR, message = "이 기기에서 BLE 광고를 시작할 수 없습니다"))
            logs.add("BLE", "BluetoothLeAdvertiser=null — BLE 광고를 시작할 수 없습니다")
            return
        }

        wantRunning = true
        advertiser = adv
        reducedAdvertiseData = false
        servicesReady = false
        advertisingStarted = false
        gapCallbackPending = false
        protocolMode = BleHidDescriptor.PROTOCOL_MODE_REPORT.toByte()
        notificationsEnabled = false
        connectedDevice = null
        connectedAtMs = 0L
        lastInputReport = ByteArray(HidDescriptor.REPORT_SIZE)
        lastOutputReport = ByteArray(HidDescriptor.OUTPUT_REPORT_SIZE)

        registerBondReceiver()

        updateState(BleHidUiState(HidState.REGISTERING, message = "GATT 서버 준비 중..."))
        logs.add(
            "BLE",
            "BLE HID 시작 — isMultipleAdvertisementSupported=true, a.name=${try { a.name } catch (_: SecurityException) { "?" }}, " +
                "advertiser=${adv.javaClass.simpleName}"
        )

        val server = try {
            bluetoothManager?.openGattServer(appContext, gattCallback)
        } catch (e: SecurityException) {
            logs.add("BLE", "GATT 서버를 열 권한이 없습니다")
            null
        } catch (e: Exception) {
            logs.add("BLE", "GATT 서버 열기 오류: ${e.message}")
            null
        }
        if (server == null) {
            wantRunning = false
            updateState(BleHidUiState(HidState.ERROR, message = "GATT 서버를 열지 못했습니다"))
            logs.add("BLE", "openGattServer() → null")
            return
        }
        gattServer = server
        pendingServices.clear()
        pendingServices.offer(buildHidService())
        pendingServices.offer(buildBatteryService())
        pendingServices.offer(buildDeviceInformationService())
        // v0.3.2: GAP 서비스(0x1800)는 맨 마지막에 추가하며 실패·거부·무응답이어도 HID(0x1812) 등록·광고는 그대로 진행한다.
        pendingServices.offer(buildGapService())
        addNextService()
    }

    /** 광고 중지·GATT 서버 닫기. */
    @SuppressLint("MissingPermission")
    fun stop() {
        wantRunning = false
        servicesReady = false
        advertisingStarted = false
        gapCallbackPending = false
        handler.removeCallbacksAndMessages(null)
        unregisterBondReceiver()
        try {
            advertiser?.stopAdvertising(advertiseCallback)
        } catch (_: Exception) {
        }
        val server = gattServer
        gattServer = null
        connectedDevice = null
        connectedAtMs = 0L
        notificationsEnabled = false
        if (server != null) {
            try {
                server.connectedDevices?.forEach { try { server.cancelConnection(it) } catch (_: Exception) {} }
                server.clearServices()
            } catch (_: Exception) {
            }
            try {
                server.close()
            } catch (_: Exception) {
            }
        }
        pendingServices.clear()
        updateState(BleHidUiState(HidState.STOPPED, message = "꺼짐"))
        logs.add("BLE", "BLE HID 중지")
    }

    private fun registerBondReceiver() {
        try {
            ContextCompat.registerReceiver(
                appContext,
                bondReceiver,
                IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (_: Exception) {
        }
    }

    private fun unregisterBondReceiver() {
        try {
            appContext.unregisterReceiver(bondReceiver)
        } catch (_: Exception) {
        }
    }

    // ── GATT 서비스 구성 ─────────────────────────────────────────

    private fun buildHidService(): BluetoothGattService {
        val service = BluetoothGattService(
            BleHidDescriptor.SERVICE_HID_UUID,
            BluetoothGattService.SERVICE_TYPE_PRIMARY
        )

        // HID Information (0x2A4A) — READ, v1.11 / normally connectable
        val hidInfo = BluetoothGattCharacteristic(
            BleHidDescriptor.CHAR_HID_INFORMATION_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        ).apply { value = BleHidDescriptor.HID_INFORMATION_VALUE }
        service.addCharacteristic(hidInfo)

        // Report Map (0x2A4B) — READ_ENCRYPTED (iOS 호환: Silicon Labs 가이드)
        val reportMap = BluetoothGattCharacteristic(
            BleHidDescriptor.CHAR_REPORT_MAP_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED
        ).apply { value = HidDescriptor.REPORT_DESCRIPTOR }
        service.addCharacteristic(reportMap)

        // HID Control Point (0x2A4C) — WRITE_NO_RESPONSE
        val controlPoint = BluetoothGattCharacteristic(
            BleHidDescriptor.CHAR_HID_CONTROL_POINT_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED
        )
        service.addCharacteristic(controlPoint)

        // Protocol Mode (0x2A4E) — READ | WRITE_NO_RESPONSE, 기본 0x01 Report
        val protocolModeChar = BluetoothGattCharacteristic(
            BleHidDescriptor.CHAR_PROTOCOL_MODE_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED or BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED
        ).apply { value = byteArrayOf(BleHidDescriptor.PROTOCOL_MODE_REPORT.toByte()) }
        service.addCharacteristic(protocolModeChar)

        // Boot Keyboard Input Report (0x2A22) — READ_ENCRYPTED | NOTIFY + CCCD
        val bootInput = BluetoothGattCharacteristic(
            BleHidDescriptor.CHAR_BOOT_KEYBOARD_INPUT_REPORT_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED
        ).apply {
            value = ByteArray(HidDescriptor.REPORT_SIZE)
            addDescriptor(
                BluetoothGattDescriptor(
                    BleHidDescriptor.DESCRIPTOR_CCCD_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
                ).apply { value = BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE }
            )
        }
        service.addCharacteristic(bootInput)

        // Input Report (0x2A4D) — READ_ENCRYPTED | NOTIFY + CCCD(WRITE_ENCRYPTED) + Report Reference [1,1] (READ_ENCRYPTED)
        val inputReport = BluetoothGattCharacteristic(
            BleHidDescriptor.CHAR_REPORT_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED
        ).apply {
            value = ByteArray(HidDescriptor.REPORT_SIZE)
            addDescriptor(
                BluetoothGattDescriptor(
                    BleHidDescriptor.DESCRIPTOR_CCCD_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED or BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED
                ).apply { value = BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE }
            )
            addDescriptor(
                BluetoothGattDescriptor(
                    BleHidDescriptor.DESCRIPTOR_REPORT_REFERENCE_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED
                ).apply { value = BleHidDescriptor.REPORT_REFERENCE_INPUT }
            )
        }
        service.addCharacteristic(inputReport)
        inputReportCharacteristic = inputReport

        // Output Report (0x2A4D) — READ_ENCRYPTED | WRITE | WRITE_NO_RESPONSE + Report Reference [1,2] (READ_ENCRYPTED)
        val outputReport = BluetoothGattCharacteristic(
            BleHidDescriptor.CHAR_REPORT_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_WRITE or
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED or BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED
        ).apply {
            value = ByteArray(HidDescriptor.OUTPUT_REPORT_SIZE)
            addDescriptor(
                BluetoothGattDescriptor(
                    BleHidDescriptor.DESCRIPTOR_REPORT_REFERENCE_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED
                ).apply { value = BleHidDescriptor.REPORT_REFERENCE_OUTPUT }
            )
        }
        service.addCharacteristic(outputReport)

        logs.add(
            "BLE",
            "HID 서비스 구성: 0x1812, characteristic 7개, Report Map=${HidDescriptor.REPORT_DESCRIPTOR.size}바이트" +
                "(Report ID ${HidDescriptor.REPORT_ID}), Input Report Ref=[${hex(BleHidDescriptor.REPORT_REFERENCE_INPUT)}], " +
                "Output Report Ref=[${hex(BleHidDescriptor.REPORT_REFERENCE_OUTPUT)}]"
        )
        return service
    }

    private fun buildBatteryService(): BluetoothGattService {
        val service = BluetoothGattService(
            BleHidDescriptor.SERVICE_BATTERY_UUID,
            BluetoothGattService.SERVICE_TYPE_PRIMARY
        )
        val batteryLevel = BluetoothGattCharacteristic(
            BleHidDescriptor.CHAR_BATTERY_LEVEL_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ
        ).apply {
            value = byteArrayOf(BleHidDescriptor.BATTERY_LEVEL_DEFAULT.toByte())
            addDescriptor(
                BluetoothGattDescriptor(
                    BleHidDescriptor.DESCRIPTOR_CCCD_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
                ).apply { value = BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE }
            )
        }
        service.addCharacteristic(batteryLevel)
        return service
    }

    private fun buildDeviceInformationService(): BluetoothGattService {
        val service = BluetoothGattService(
            BleHidDescriptor.SERVICE_DEVICE_INFO_UUID,
            BluetoothGattService.SERVICE_TYPE_PRIMARY
        )
        val pnp = BluetoothGattCharacteristic(
            BleHidDescriptor.CHAR_PNP_ID_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        ).apply { value = BleHidDescriptor.PNP_ID_VALUE }
        val manufacturer = BluetoothGattCharacteristic(
            BleHidDescriptor.CHAR_MANUFACTURER_NAME_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        ).apply { value = BleHidDescriptor.MANUFACTURER_NAME.toByteArray(Charsets.UTF_8) }
        val model = BluetoothGattCharacteristic(
            BleHidDescriptor.CHAR_MODEL_NUMBER_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        ).apply { value = BleHidDescriptor.MODEL_NUMBER.toByteArray(Charsets.UTF_8) }
        service.addCharacteristic(pnp)
        service.addCharacteristic(manufacturer)
        service.addCharacteristic(model)
        return service
    }

    /**
     * v0.3.2: GATT GAP Service(0x1800) — macOS Bluetooth 설정이 기기를 Keyboard 로 분류하도록 Appearance(0x2A01)를 노출한다.
     * 페어링 전에 호스트가 읽으므로 두 characteristic 모두 비암호화 READ. Android 11 스택이 이 서비스를 거부·무시해도
     * [addNextService] 가 GAP 없이 다음 단계(HID 0x1812 그대로)로 넘어간다.
     */
    private fun buildGapService(): BluetoothGattService {
        val service = BluetoothGattService(
            BleHidDescriptor.SERVICE_GAP_UUID,
            BluetoothGattService.SERVICE_TYPE_PRIMARY
        )
        val deviceName = BluetoothGattCharacteristic(
            BleHidDescriptor.CHAR_DEVICE_NAME_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        ).apply { value = BleHidDescriptor.gapDeviceNameBytes(currentDeviceName()) }
        val appearance = BluetoothGattCharacteristic(
            BleHidDescriptor.CHAR_APPEARANCE_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        ).apply { value = BleHidDescriptor.APPEARANCE_BYTES }
        service.addCharacteristic(deviceName)
        service.addCharacteristic(appearance)
        logs.add(
            "BLE",
            "GAP 서비스 구성(v0.3.2): 0x1800, Device Name 0x2A00=\"${currentDeviceName()}\"(${BleHidDescriptor.gapDeviceNameBytes(currentDeviceName()).size}바이트), " +
                "Appearance 0x2A01=[${hex(BleHidDescriptor.APPEARANCE_BYTES)}](Keyboard 0x03C1) — 등록 시도 예정"
        )
        return service
    }

    /** GATT 서비스는 하나씩 순서대로 addService 하고 onServiceAdded 에서 다음 것을 넣는다(Android 스택에서 안정적). */
    private fun addNextService() {
        val server = gattServer ?: return
        val next = pendingServices.poll()
        if (next == null) {
            servicesReady = true
            logs.add("BLE", "GATT 서비스 등록 완료 — BLE 광고를 시작합니다")
            handler.post { if (wantRunning) startAdvertising() }
            return
        }
        val uuid16 = BleHidDescriptor.shortUuid(next.uuid)
        val isGap = uuid16 == BleHidDescriptor.SERVICE_GAP
        var threw = false
        val accepted = try {
            server.addService(next)
        } catch (e: Exception) {
            threw = true
            logs.add("BLE", "addService 오류: ${e.message}")
            false
        }
        logs.add("BLE", "GATT 서비스 추가 요청: ${shortName(next.uuid)} (0x${String.format(Locale.ROOT, "%04X", uuid16)}) → $accepted")
        if (isGap) {
            // v0.3.2: Android 11 스택은 GAP(0x1800)을 예약·무시하거나 거부할 수 있다.
            // 거부·오류·무응답이어도 HID(0x1812) 등록·광고는 그대로 진행한다(무응답 대비 타임아웃 워치독).
            if (BleHidDescriptor.classifyGapRegistration(accepted, null) == BleHidDescriptor.GapRegistration.REJECTED) {
                logs.add(
                    "BLE",
                    "GAP 서비스(0x1800) 추가 거부(result=$accepted${if (threw) ", 예외" else ""}) — GAP 없이 BLE HID(0x1812)만으로 계속 진행"
                )
                handler.post { if (wantRunning) addNextService() }
            } else {
                gapCallbackPending = true
                handler.postDelayed({
                    if (wantRunning && gapCallbackPending) {
                        gapCallbackPending = false
                        logs.add(
                            "BLE",
                            "GAP 서비스(0x1800) onServiceAdded 응답 없음(타임아웃 ${GAP_ADD_TIMEOUT_MS}ms) — GAP 없이 BLE HID(0x1812)만으로 계속 진행"
                        )
                        addNextService()
                    }
                }, GAP_ADD_TIMEOUT_MS)
            }
            return
        }
        if (!accepted) {
            pendingServices.offer(next)
            handler.postDelayed({ if (wantRunning) addNextService() }, 300)
        }
    }

    // ── BLE 광고 ─────────────────────────────────────────────────

    private fun currentDeviceName(): String {
        val configured = deviceNameProvider().trim().ifEmpty { BleHidDescriptor.DEVICE_NAME }
        return configured
    }

    @SuppressLint("MissingPermission")
    private fun startAdvertising() {
        val adv = advertiser ?: return
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .setTimeout(0)
            .build()

        // 실제 광고 이름은 Android 가 어댑터 이름(BluetoothAdapter.name)을 쓴다. 기본 "MacBLE Keyboard".
        val adapterName = try {
            adapter?.name ?: HidDescriptor.DEVICE_NAME
        } catch (_: SecurityException) {
            HidDescriptor.DEVICE_NAME
        }
        val nameForAdvertise = adapterName.ifBlank { currentDeviceName() }
        val nameBytes = nameForAdvertise.toByteArray(Charsets.UTF_8).size
        val mainSize = BleHidDescriptor.advertisePayloadSize(serviceUuidCount = 1, deviceNameBytes = nameBytes)
        val reduced = reducedAdvertiseData || !BleHidDescriptor.fitsAdvertising(mainSize)

        val advBuilder = AdvertiseData.Builder()
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(ParcelUuid(BleHidDescriptor.SERVICE_HID_UUID))
        val scanBuilder = AdvertiseData.Builder()
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(ParcelUuid(BleHidDescriptor.SERVICE_BATTERY_UUID))

        if (reduced) {
            // 이름이 길어 ADV(31B)를 넘으면 이름을 Scan Response 로 옮긴다.
            advBuilder.setIncludeDeviceName(false)
            scanBuilder.setIncludeDeviceName(true)
            val scanSize = BleHidDescriptor.advertisePayloadSize(
                serviceUuidCount = 1, deviceNameBytes = nameBytes, includeFlags = false
            )
            logs.add(
                "BLE",
                "광고 데이터(축소): ADV=0x1812(${BleHidDescriptor.advertisePayloadSize(1, 0)}B) / " +
                    "SCAN=0x180F+이름(${scanSize}B) — 이름 ${nameBytes}바이트"
            )
        } else {
            advBuilder.setIncludeDeviceName(true)
            scanBuilder.setIncludeDeviceName(false)
            logs.add(
                "BLE",
                "광고 데이터: ADV = Flags(3B)+0x1812 16-bit UUID(4B)+이름 \"$nameForAdvertise\"(${nameBytes}B) = " +
                    "${mainSize}/${BleHidDescriptor.AD_MAX_BYTES}바이트 (한도 이내), SCAN = 0x180F"
            )
        }

        logs.add(
            "BLE",
            "광고 설정: LOW_LATENCY, connectable=true, timeout=0, txPower=HIGH, " +
                "Appearance=0x${String.format(Locale.ROOT, "%04X", BleHidDescriptor.APPEARANCE_KEYBOARD)}(Keyboard — " +
                "광고 AD 로는 공개 API 에 없어 못 넣고 GATT GAP 0x1800/0x2A01 로 노출 시도, 결과는 GAP 서비스 로그 참고)"
        )
        try {
            adv.stopAdvertising(advertiseCallback)
        } catch (_: Exception) {
        }
        try {
            adv.startAdvertising(settings, advBuilder.build(), scanBuilder.build(), advertiseCallback)
            logs.add("BLE", "startAdvertising() 호출 완료")
        } catch (e: Exception) {
            logs.add("BLE", "startAdvertising() 오류: ${e.message}")
            updateState(_state.value.copy(state = HidState.ERROR, message = "BLE 광고 시작 오류: ${e.message}"))
        }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            advertisingStarted = true
            logs.add(
                "BLE",
                "BLE 광고 시작됨 — mode=${settingsInEffect?.mode}, txPower=${settingsInEffect?.txPowerLevel}, " +
                    "connectable=${settingsInEffect?.isConnectable}, timeout=${settingsInEffect?.timeout}"
            )
            if (wantRunning) {
                updateState(
                    _state.value.copy(
                        state = HidState.WAITING_PAIRING,
                        message = "BLE 광고 중 — 아이폰/맥북 Bluetooth에서 '${currentDeviceName()}'(으)로 새 페어링하세요",
                        advertising = true
                    )
                )
            }
        }

        override fun onStartFailure(errorCode: Int) {
            advertisingStarted = false
            val label = advertiseErrorName(errorCode)
            logs.add("BLE", "BLE 광고 실패: $label (code=$errorCode)")
            if (!wantRunning) return
            if (errorCode == ADVERTISE_FAILED_DATA_TOO_LARGE && !reducedAdvertiseData) {
                reducedAdvertiseData = true
                logs.add("BLE", "광고 데이터가 31바이트를 넘음 — 디바이스 이름을 Scan Response 로 옮겨 재시도")
                handler.postDelayed({ if (wantRunning && servicesReady) startAdvertising() }, 200)
                return
            }
            if (errorCode == ADVERTISE_FAILED_ALREADY_STARTED) {
                handler.postDelayed({ if (wantRunning && servicesReady) startAdvertising() }, 300)
                return
            }
            updateState(
                _state.value.copy(
                    state = HidState.ERROR,
                    advertising = false,
                    message = "BLE 광고 실패: $label (code=$errorCode)"
                )
            )
        }
    }

    // ── GATT 서버 콜백 ───────────────────────────────────────────

    private val gattCallback = object : BluetoothGattServerCallback() {

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            val name = safeName(device)
            val bond = bondName(bondStateOf(device))
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectedDevice = device
                    connectedAtMs = SystemClock.elapsedRealtime()
                    notificationsEnabled = false
                    logs.add(
                        "BLE",
                        "연결 상태: 연결됨 — $name (${device.address}), status=$status, bond=$bond"
                    )
                    // HoG 는 암호화(본딩) 링크가 필수 — 아직 본딩 전이면 폰에서 페어링을 시작한다.
                    if (bondStateOf(device) == BluetoothDevice.BOND_NONE) {
                        try {
                            val asked = device.createBond()
                            logs.add("BLE", "본딩 요청 createBond($name) → $asked (폰에 페어링 확인 창이 뜰 수 있음)")
                        } catch (e: SecurityException) {
                            logs.add("BLE", "createBond 권한 없음: ${e.message}")
                        } catch (e: Exception) {
                            logs.add("BLE", "createBond 오류: ${e.message}")
                        }
                    }
                    // MTU 교환은 중앙(호스트)이 요청한다 — GATT 서버에는 requestMtu 가 없고 onMtuChanged 로 받는다.
                    logs.add("BLE", "MTU 교환은 호스트가 요청합니다 (onMtuChanged 로 기록)")
                    updateState(
                        _state.value.copy(
                            state = HidState.CONNECTED,
                            deviceName = name,
                            deviceAddress = device.address,
                            advertising = false,
                            notificationsEnabled = false,
                            message = "$name 연결됨 — CCCD(알림) 구독 대기"
                        )
                    )
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    val heldMs = if (connectedAtMs > 0L) SystemClock.elapsedRealtime() - connectedAtMs else -1L
                    logs.add(
                        "BLE",
                        "연결 상태: 해제됨 — $name (${device.address}), status=$status, bond=$bond, " +
                            "유지시간=${if (heldMs >= 0) "${heldMs}ms" else "?"}"
                    )
                    if (connectedDevice?.address == device.address) connectedDevice = null
                    connectedAtMs = 0L
                    notificationsEnabled = false
                    if (wantRunning) {
                        updateState(
                            _state.value.copy(
                                state = HidState.WAITING_PAIRING,
                                deviceName = null,
                                deviceAddress = null,
                                notificationsEnabled = false,
                                message = "연결 해제됨 — BLE 광고를 다시 시작합니다"
                            )
                        )
                        // 레거시 광고는 연결되면 스택이 멈추므로, 끊기면 다시 광고한다.
                        handler.postDelayed({
                            if (wantRunning && servicesReady) {
                                logs.add("BLE", "연결 해제 후 BLE 광고 재시작")
                                startAdvertising()
                            }
                        }, 400)
                    } else {
                        updateState(_state.value.copy(state = HidState.STOPPED, message = "꺼짐"))
                    }
                }
                else -> {
                    logs.add("BLE", "연결 상태 변경: newState=$newState, status=$status, $name ($bond)")
                }
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            logs.add("BLE", "MTU 변경: ${safeName(device)} → $mtu")
            updateState(_state.value.copy(mtu = mtu))
        }

        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            val name = shortName(service.uuid)
            val isGap = BleHidDescriptor.shortUuid(service.uuid) == BleHidDescriptor.SERVICE_GAP
            logs.add(
                "BLE",
                "onServiceAdded: $name, status=$status" +
                    when {
                        status == BluetoothGatt.GATT_SUCCESS -> ""
                        isGap -> " (GAP 실패 — GAP 없이 계속)"
                        else -> " (실패 — 재시도)"
                    }
            )
            if (isGap) {
                val wasPending = gapCallbackPending
                gapCallbackPending = false
                when (BleHidDescriptor.classifyGapRegistration(true, status)) {
                    BleHidDescriptor.GapRegistration.ADDED -> logs.add(
                        "BLE",
                        "GAP 서비스(0x1800) 등록됨(status=0) — Appearance 0x2A01=[${hex(BleHidDescriptor.APPEARANCE_BYTES)}]" +
                            "(Keyboard 0x03C1), Device Name 0x2A00=\"${currentDeviceName()}\" 노출"
                    )
                    else -> logs.add(
                        "BLE",
                        "GAP 서비스(0x1800) 등록 실패(status=$status) — GAP 없이 BLE HID(0x1812)만으로 계속 진행"
                    )
                }
                if (servicesReady) {
                    // 타임아웃으로 이미 광고를 시작한 뒤 늦게 도착한 콜백 — 추가 작업 없음.
                    if (!wasPending) logs.add("BLE", "GAP 서비스(0x1800) 콜백이 타임아웃 뒤 도착함")
                    return
                }
                if (wantRunning) addNextService()
                return
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                pendingServices.offer(service)
                handler.postDelayed({ if (wantRunning) addNextService() }, 300)
                return
            }
            if (wantRunning) addNextService()
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic
        ) {
            val label = characteristicLabel(characteristic)
            val full = valueForCharacteristic(characteristic)
            val out = if (offset >= full.size) ByteArray(0) else full.copyOfRange(offset, full.size)
            logs.add(
                "BLE",
                "CHAR READ 요청: $label (${uuidHex(characteristic.uuid)}), offset=$offset → " +
                    "응답 ${out.size}바이트 [${hexPreview(out)}]"
            )
            respond(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, out)
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray
        ) {
            val label = characteristicLabel(characteristic)
            val uuid16 = BleHidDescriptor.shortUuid(characteristic.uuid)
            logs.add(
                "BLE",
                "CHAR WRITE 요청: $label (${uuidHex(characteristic.uuid)}), len=${value.size}, " +
                    "data=[${hexPreview(value)}], responseNeeded=$responseNeeded, preparedWrite=$preparedWrite"
            )
            when (uuid16) {
                BleHidDescriptor.CHAR_PROTOCOL_MODE -> {
                    if (value.isNotEmpty()) {
                        protocolMode = value[0]
                        val modeLabel = if (protocolMode == BleHidDescriptor.PROTOCOL_MODE_BOOT.toByte()) "Boot" else "Report"
                        logs.add("BLE", "Protocol Mode → $modeLabel (0x${hex(value)})")
                    }
                }
                BleHidDescriptor.CHAR_HID_CONTROL_POINT -> {
                    val cmd = value.firstOrNull()?.toInt()?.and(0xFF)
                    val cmdLabel = when (cmd) {
                        BleHidDescriptor.HID_CONTROL_SUSPEND -> "Suspend"
                        BleHidDescriptor.HID_CONTROL_EXIT_SUSPEND -> "Exit Suspend"
                        else -> "?"
                    }
                    logs.add("BLE", "HID Control Point: $cmdLabel (0x${hex(value)})")
                }
                BleHidDescriptor.CHAR_REPORT -> {
                    if (!isInputReport(characteristic)) {
                        lastOutputReport = value.copyOf()
                        logs.add("BLE", "Output Report(LED) 수신: [${hexPreview(value)}]")
                    } else {
                        logs.add("BLE", "Input Report 에 대한 쓰기 수신(무시): [${hexPreview(value)}]")
                    }
                }
            }
            if (responseNeeded) respond(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, ByteArray(0))
        }

        override fun onDescriptorReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            descriptor: BluetoothGattDescriptor
        ) {
            val uuid16 = BleHidDescriptor.shortUuid(descriptor.uuid)
            val owner = descriptorLabel(descriptor)
            val full: ByteArray = when (uuid16) {
                BleHidDescriptor.DESCRIPTOR_REPORT_REFERENCE -> {
                    if (isInputReport(descriptor.characteristic)) {
                        BleHidDescriptor.REPORT_REFERENCE_INPUT
                    } else {
                        BleHidDescriptor.REPORT_REFERENCE_OUTPUT
                    }
                }
                BleHidDescriptor.DESCRIPTOR_CCCD -> {
                    if (notificationsEnabled && isInputReport(descriptor.characteristic)) {
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    } else {
                        BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
                    }
                }
                else -> ByteArray(0)
            }
            val out = if (offset >= full.size) ByteArray(0) else full.copyOfRange(offset, full.size)
            logs.add(
                "BLE",
                "DESC READ 요청: $owner ${descriptorName(uuid16)} (${uuidHex(descriptor.uuid)}), offset=$offset → [${hexPreview(out)}]"
            )
            respond(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, out)
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray
        ) {
            val uuid16 = BleHidDescriptor.shortUuid(descriptor.uuid)
            val owner = descriptorLabel(descriptor)
            logs.add(
                "BLE",
                "DESC WRITE 요청: $owner ${descriptorName(uuid16)} (${uuidHex(descriptor.uuid)}), " +
                    "value=[${hexPreview(value)}], responseNeeded=$responseNeeded, preparedWrite=$preparedWrite"
            )
            try {
                descriptor.value = value
            } catch (_: Exception) {
            }
            if (uuid16 == BleHidDescriptor.DESCRIPTOR_CCCD) {
                val enabled = value.isNotEmpty() && (value[0].toInt() and 0x01) == 0x01
                when {
                    isInputReport(descriptor.characteristic) -> {
                        notificationsEnabled = enabled
                        logs.add(
                            "BLE",
                            "CCCD 구독 ${if (enabled) "활성화" else "해제"} — Input Report(${safeName(device)})"
                        )
                        if (enabled && wantRunning) {
                            updateState(
                                _state.value.copy(
                                    state = HidState.CONNECTED,
                                    notificationsEnabled = true,
                                    deviceName = _state.value.deviceName ?: safeName(device),
                                    deviceAddress = _state.value.deviceAddress ?: device.address,
                                    message = "${safeName(device)} 연결됨 — 알림 구독됨"
                                )
                            )
                        }
                    }
                    BleHidDescriptor.shortUuid(descriptor.characteristic.uuid) ==
                        BleHidDescriptor.CHAR_BOOT_KEYBOARD_INPUT_REPORT -> {
                        logs.add("BLE", "CCCD(Boot Keyboard Input Report) ${if (enabled) "활성화" else "해제"}")
                    }
                    else -> {
                        logs.add("BLE", "CCCD(${characteristicName(descriptor.characteristic)}) ${if (enabled) "활성화" else "해제"}")
                    }
                }
            }
            if (responseNeeded) respond(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, ByteArray(0))
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                logs.add("BLE", "알림 전송 콜백: status=$status (${safeName(device)})")
            }
        }
    }

    // ── GATT 응답 헬퍼 ───────────────────────────────────────────

    private fun respond(device: BluetoothDevice, requestId: Int, status: Int, offset: Int, value: ByteArray) {
        try {
            gattServer?.sendResponse(device, requestId, status, offset, value)
        } catch (e: Exception) {
            logs.add("BLE", "sendResponse 오류: ${e.message}")
        }
    }

    private fun valueForCharacteristic(characteristic: BluetoothGattCharacteristic): ByteArray {
        return when (BleHidDescriptor.shortUuid(characteristic.uuid)) {
            BleHidDescriptor.CHAR_HID_INFORMATION -> BleHidDescriptor.HID_INFORMATION_VALUE
            BleHidDescriptor.CHAR_REPORT_MAP -> HidDescriptor.REPORT_DESCRIPTOR
            BleHidDescriptor.CHAR_HID_CONTROL_POINT -> byteArrayOf(0)
            BleHidDescriptor.CHAR_PROTOCOL_MODE -> byteArrayOf(protocolMode)
            BleHidDescriptor.CHAR_BOOT_KEYBOARD_INPUT_REPORT -> lastInputReport
            BleHidDescriptor.CHAR_REPORT ->
                if (isInputReport(characteristic)) lastInputReport else lastOutputReport
            BleHidDescriptor.CHAR_BATTERY_LEVEL -> byteArrayOf(BleHidDescriptor.BATTERY_LEVEL_DEFAULT.toByte())
            BleHidDescriptor.CHAR_PNP_ID -> BleHidDescriptor.PNP_ID_VALUE
            BleHidDescriptor.CHAR_MANUFACTURER_NAME -> BleHidDescriptor.MANUFACTURER_NAME.toByteArray(Charsets.UTF_8)
            BleHidDescriptor.CHAR_MODEL_NUMBER -> BleHidDescriptor.MODEL_NUMBER.toByteArray(Charsets.UTF_8)
            // v0.3.2 GAP 서비스(0x1800): Appearance [0xC1, 0x03] · Device Name UTF-8
            BleHidDescriptor.CHAR_APPEARANCE -> BleHidDescriptor.gapCharacteristicValue(BleHidDescriptor.CHAR_APPEARANCE) ?: ByteArray(0)
            BleHidDescriptor.CHAR_DEVICE_NAME -> BleHidDescriptor.gapCharacteristicValue(BleHidDescriptor.CHAR_DEVICE_NAME, currentDeviceName()) ?: ByteArray(0)
            else -> characteristic.value ?: ByteArray(0)
        }
    }

    private fun isInputReport(characteristic: BluetoothGattCharacteristic): Boolean =
        BleHidDescriptor.shortUuid(characteristic.uuid) == BleHidDescriptor.CHAR_REPORT &&
            (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0

    private fun characteristicName(characteristic: BluetoothGattCharacteristic): String {
        return when (BleHidDescriptor.shortUuid(characteristic.uuid)) {
            BleHidDescriptor.CHAR_HID_INFORMATION -> "HID Information"
            BleHidDescriptor.CHAR_REPORT_MAP -> "Report Map"
            BleHidDescriptor.CHAR_HID_CONTROL_POINT -> "HID Control Point"
            BleHidDescriptor.CHAR_REPORT ->
                if (isInputReport(characteristic)) "Input Report(id=${HidDescriptor.REPORT_ID})"
                else "Output Report(id=${HidDescriptor.REPORT_ID})"
            BleHidDescriptor.CHAR_PROTOCOL_MODE -> "Protocol Mode"
            BleHidDescriptor.CHAR_BOOT_KEYBOARD_INPUT_REPORT -> "Boot Keyboard Input Report"
            BleHidDescriptor.CHAR_BATTERY_LEVEL -> "Battery Level"
            BleHidDescriptor.CHAR_PNP_ID -> "PnP ID"
            BleHidDescriptor.CHAR_MANUFACTURER_NAME -> "Manufacturer Name"
            BleHidDescriptor.CHAR_MODEL_NUMBER -> "Model Number"
            BleHidDescriptor.CHAR_APPEARANCE -> "Appearance(GAP)"
            BleHidDescriptor.CHAR_DEVICE_NAME -> "Device Name(GAP)"
            else -> "Unknown"
        }
    }

    private fun characteristicLabel(characteristic: BluetoothGattCharacteristic): String =
        characteristicName(characteristic)

    private fun descriptorLabel(descriptor: BluetoothGattDescriptor): String =
        "[${characteristicName(descriptor.characteristic)}]"

    private fun descriptorName(uuid16: Int): String = when (uuid16) {
        BleHidDescriptor.DESCRIPTOR_CCCD -> "CCCD"
        BleHidDescriptor.DESCRIPTOR_REPORT_REFERENCE -> "Report Reference"
        else -> "Descriptor"
    }

    private fun shortName(uuid: UUID): String = when (BleHidDescriptor.shortUuid(uuid)) {
        BleHidDescriptor.SERVICE_GAP -> "GAP Service(0x1800)"
        BleHidDescriptor.SERVICE_HID -> "HID Service(0x1812)"
        BleHidDescriptor.SERVICE_BATTERY -> "Battery Service(0x180F)"
        BleHidDescriptor.SERVICE_DEVICE_INFO -> "Device Information Service(0x180A)"
        else -> uuid.toString()
    }

    // ── 알림 전송 (Report ID 바이트 제외 8바이트) ─────────────────

    @SuppressLint("MissingPermission")
    private fun notifyInputReport(device: BluetoothDevice, payload: ByteArray): Boolean {
        val server = gattServer ?: return false
        val characteristic = inputReportCharacteristic ?: return false
        return try {
            lastInputReport = payload.copyOf()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val status = server.notifyCharacteristicChanged(device, characteristic, false, payload)
                if (status != BluetoothStatusCodes.SUCCESS) {
                    logs.add("BLE", "알림 전송 실패: status=$status (CCCD 구독=$notificationsEnabled)")
                    false
                } else {
                    true
                }
            } else {
                @Suppress("DEPRECATION")
                characteristic.value = payload
                @Suppress("DEPRECATION")
                val ok = server.notifyCharacteristicChanged(device, characteristic, false)
                if (!ok) {
                    logs.add("BLE", "알림 전송 실패: notifyCharacteristicChanged=false (CCCD 구독=$notificationsEnabled)")
                }
                ok
            }
        } catch (e: SecurityException) {
            logs.add("BLE", "알림 전송 권한 오류: ${e.message}")
            false
        } catch (e: Exception) {
            logs.add("BLE", "알림 전송 오류: ${e.message}")
            false
        }
    }

    // ── 문자열·키 전송 (HidKeyboardManager 와 같은 공개 API) ────

    /**
     * 문자열을 HID 키로 전송한다(BLE 알림, Report ID 제외 8바이트). 연결돼 있지 않으면 false.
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
        if (gattServer == null || device == null) {
            logs.add(source, "BLE HID 기기가 연결되지 않아 전송하지 못했습니다")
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
                    "전송(BLE, ${totalStrokes}타${if (enterAfter) ", Enter" else ""}${if (p.switchCount > 0) ", 입력 소스 전환 ${p.switchCount}회" else ""}): $preview"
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
        if (gattServer == null || device == null) {
            logs.add(source, "BLE HID 기기가 연결되지 않아 전송하지 못했습니다")
            return false
        }
        logs.add(source, "키 전송(BLE): $label")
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
        if (gattServer == null || device == null) {
            logs.add(source, "BLE HID 기기가 연결되지 않아 전송하지 못했습니다")
            return false
        }
        logs.add(
            source,
            "잠금해제 시퀀스 전송(BLE): Shift → ${sequence.wakeToTypeDelayMs}ms → ${sequence.length}타 → Enter"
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
        val down = HidKeyMap.reportFor(stroke.modifier, stroke.keyCode) // 8바이트, Report ID 제외
        if (!notifyInputReport(device, down)) {
            return false
        }
        delay(HidDescriptor.KEY_DOWN_MS)
        // 키를 떼는 보고서(모두 0)를 반드시 보낸다.
        notifyInputReport(device, ByteArray(HidDescriptor.REPORT_SIZE))
        delay(HidDescriptor.KEY_UP_MS + HidDescriptor.KEY_GAP_MS)
        return true
    }

    // ── 유틸 ────────────────────────────────────────────────────

    private fun updateState(newState: BleHidUiState) {
        _state.value = newState
    }

    @SuppressLint("MissingPermission")
    private fun safeName(device: BluetoothDevice): String = try {
        device.name ?: device.address
    } catch (_: SecurityException) {
        device.address
    }

    @SuppressLint("MissingPermission")
    private fun bondStateOf(device: BluetoothDevice): Int = try {
        device.bondState
    } catch (_: SecurityException) {
        -1
    }

    private fun bondName(state: Int): String = when (state) {
        BluetoothDevice.BOND_BONDED -> "BONDED(12)"
        BluetoothDevice.BOND_BONDING -> "BONDING(11)"
        BluetoothDevice.BOND_NONE -> "NONE(10)"
        else -> state.toString()
    }

    private fun advertiseErrorName(code: Int): String = when (code) {
        AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE -> "DATA_TOO_LARGE(1)"
        AdvertiseCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "TOO_MANY_ADVERTISERS(2)"
        AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED -> "ALREADY_STARTED(3)"
        AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR -> "INTERNAL_ERROR(4)"
        AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "FEATURE_UNSUPPORTED(5)"
        else -> "UNKNOWN($code)"
    }

    private fun uuidHex(uuid: UUID): String {
        val s = BleHidDescriptor.shortUuid(uuid)
        return if (s >= 0) String.format(Locale.ROOT, "0x%04X", s) else uuid.toString()
    }

    private fun hex(data: ByteArray): String =
        data.joinToString(" ") { String.format(Locale.ROOT, "%02X", it.toInt() and 0xFF) }

    private fun hexPreview(data: ByteArray): String {
        val shown = data.take(16).joinToString(" ") { String.format(Locale.ROOT, "%02X", it.toInt() and 0xFF) }
        return if (data.size > 16) "$shown …" else shown
    }

    companion object {
        /** 연결 시 요청하는 ATT MTU. */
        const val REQUEST_MTU = 185

        /** BLE 알림 1건의 최대 크기 확인용. */
        const val INPUT_REPORT_PAYLOAD_BYTES = HidDescriptor.REPORT_SIZE

        /** v0.3.2: GAP 서비스(0x1800) addService 후 onServiceAdded 를 기다리는 최대 시간. 지나면 GAP 없이 진행. */
        const val GAP_ADD_TIMEOUT_MS = 1000L
    }
}
