package com.hoonyplus.macble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build

/**
 * BLE 중앙(Central) 역할.
 * - mac_server.py 가 광고하는 서비스 UUID 를 가진 기기를 스캔·표시
 * - 연결 후 서비스/캐릭터리스틱 검색, 알림(notify) 구독
 * - 텍스트를 UTF-8 로 쓰기 캐릭터리스틱에 전송(MTU 크기로 분할)
 * - 알림으로 받은 텍스트를 리스너로 전달
 */
class BleManager(context: Context, private val listener: Listener) {

    interface Listener {
        fun onScanStateChanged(scanning: Boolean, error: String? = null)
        fun onDeviceFound(name: String, address: String, rssi: Int)
        fun onConnectionStateChanged(state: ConnState, detail: String = "")
        fun onMessageReceived(text: String)
        fun onLog(message: String)
    }

    enum class ConnState { DISCONNECTED, CONNECTING, CONNECTED, READY }

    private val appContext = context.applicationContext

    private val adapter: BluetoothAdapter? =
        (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var notifyChar: BluetoothGattCharacteristic? = null

    private var scanning = false
    private val writeQueue = ArrayDeque<ByteArray>()
    private var writeBusy = false
    private var currentMtu = 23

    @SuppressLint("MissingPermission")
    fun startScan() {
        if (scanning) return
        val adapter = adapter
        if (adapter == null) {
            listener.onScanStateChanged(false, "이 기기에서 블루투스 어댑터를 찾지 못했습니다")
            return
        }
        if (!adapter.isEnabled) {
            listener.onScanStateChanged(false, "블루투스가 꺼져 있습니다. 블루투스를 켜 주세요")
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            listener.onScanStateChanged(false, "BLE 스캐너를 사용할 수 없습니다")
            return
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            // 하드웨어 필터 대신 전체 스캔 후 콜백에서 서비스 UUID/이름으로 거른다.
            // (오래된 안드로이드 기기에서 스캔 필터가 광고를 놓치는 경우가 있어서)
            scanner.startScan(null, settings, scanCallback)
            scanning = true
            listener.onScanStateChanged(true)
        } catch (e: SecurityException) {
            listener.onScanStateChanged(false, "블루투스 스캔 권한이 없습니다")
        } catch (e: IllegalStateException) {
            listener.onScanStateChanged(false, "스캔을 시작하지 못했습니다: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        if (!scanning) return
        val scanner = try {
            adapter?.bluetoothLeScanner
        } catch (_: SecurityException) {
            null
        }
        try {
            scanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
        scanning = false
        listener.onScanStateChanged(false)
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            try {
                val device = result.device
                val record = result.scanRecord
                val advertisedName = record?.deviceName
                val deviceName = try {
                    device.name
                } catch (_: SecurityException) {
                    null
                }
                val displayName = deviceName ?: advertisedName
                val uuids = record?.serviceUuids?.map { it.uuid } ?: emptyList()
                val matches = uuids.contains(BleConstants.SERVICE_UUID) ||
                    displayName == BleConstants.DEVICE_NAME
                if (!matches) return
                listener.onDeviceFound(displayName ?: "(이름 없음)", device.address, result.rssi)
            } catch (_: SecurityException) {
                // 권한이 아직 없을 때 들어온 결과는 무시한다.
            }
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            listener.onScanStateChanged(false, "스캔 실패 (코드 $errorCode)")
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(address: String) {
        val adapter = adapter ?: return
        val device: BluetoothDevice = try {
            adapter.getRemoteDevice(address)
        } catch (e: Exception) {
            listener.onLog("기기 주소를 읽지 못했습니다: $address")
            return
        }
        // 이전 연결이 있으면 조용히 정리(상태 알림 없이)
        if (gatt != null) {
            closeCurrentGatt()
        }
        writeQueue.clear()
        writeBusy = false
        currentMtu = 23
        writeChar = null
        notifyChar = null
        listener.onConnectionStateChanged(ConnState.CONNECTING, address)
        gatt = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(appContext, false, gattCallback)
            }
        } catch (e: SecurityException) {
            listener.onLog("블루투스 연결 권한이 없습니다")
            null
        }
        if (gatt == null) {
            listener.onConnectionStateChanged(ConnState.DISCONNECTED)
        }
    }

    @SuppressLint("MissingPermission")
    private fun closeCurrentGatt() {
        val g = gatt
        gatt = null
        writeChar = null
        notifyChar = null
        writeQueue.clear()
        writeBusy = false
        try {
            g?.disconnect()
        } catch (_: Exception) {
        }
        try {
            g?.close()
        } catch (_: Exception) {
        }
    }

    fun disconnect() {
        closeCurrentGatt()
        listener.onConnectionStateChanged(ConnState.DISCONNECTED)
    }

    fun close() {
        stopScan()
        if (gatt != null) disconnect()
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    if (g !== gatt) return
                    listener.onConnectionStateChanged(ConnState.CONNECTED, "서비스 확인 중")
                    try {
                        g.requestMtu(247)
                    } catch (_: SecurityException) {
                    }
                    try {
                        if (!g.discoverServices()) {
                            listener.onLog("서비스 검색 요청에 실패했습니다")
                        }
                    } catch (_: SecurityException) {
                        listener.onLog("서비스 검색 권한이 없습니다")
                    }
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (g === gatt) {
                        gatt = null
                        writeChar = null
                        notifyChar = null
                        writeQueue.clear()
                        writeBusy = false
                        try {
                            g.close()
                        } catch (_: Exception) {
                        }
                        val detail = if (status == BluetoothGatt.GATT_SUCCESS) "" else "상태 코드 $status"
                        listener.onConnectionStateChanged(ConnState.DISCONNECTED, detail)
                    }
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (g !== gatt) return
            if (status == BluetoothGatt.GATT_SUCCESS && mtu > 23) {
                currentMtu = mtu
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !== gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onLog("서비스 검색 실패 (상태 코드 $status)")
                listener.onConnectionStateChanged(ConnState.CONNECTED, "서비스 검색 실패")
                return
            }
            val service = g.getService(BleConstants.SERVICE_UUID)
            if (service == null) {
                listener.onLog("맥 서비스(${BleConstants.SERVICE_UUID})를 찾지 못했습니다")
                listener.onConnectionStateChanged(ConnState.CONNECTED, "서비스 없음")
                return
            }
            val wc = service.getCharacteristic(BleConstants.WRITE_CHAR_UUID)
            val nc = service.getCharacteristic(BleConstants.NOTIFY_CHAR_UUID)
            if (wc == null || nc == null) {
                listener.onLog("쓰기/알림 캐릭터리스틱을 찾지 못했습니다")
                listener.onConnectionStateChanged(ConnState.CONNECTED, "캐릭터리스틱 없음")
                return
            }
            writeChar = wc
            notifyChar = nc
            try {
                val ok = g.setCharacteristicNotification(nc, true)
                if (!ok) listener.onLog("알림 활성화 요청에 실패했습니다")
                val cccd = nc.getDescriptor(BleConstants.CCCD_UUID)
                if (cccd != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val code = g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                        if (code != BluetoothGatt.GATT_SUCCESS) {
                            listener.onLog("알림 구독 요청 실패 (코드 $code)")
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        @Suppress("DEPRECATION")
                        val ok2 = g.writeDescriptor(cccd)
                        if (!ok2) listener.onLog("알림 구독 요청에 실패했습니다")
                    }
                } else {
                    listener.onConnectionStateChanged(ConnState.READY, "알림 디스크립터 없음")
                }
            } catch (e: SecurityException) {
                listener.onLog("알림 구독 권한이 없습니다")
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (g !== gatt) return
            if (descriptor.uuid == BleConstants.CCCD_UUID) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    listener.onConnectionStateChanged(ConnState.READY, "알림 구독 완료")
                } else {
                    listener.onLog("알림 구독 실패 (상태 코드 $status)")
                    listener.onConnectionStateChanged(ConnState.CONNECTED, "알림 구독 실패")
                }
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (g !== gatt) return
            writeBusy = false
            if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onLog("메시지 쓰기 실패 (상태 코드 $status)")
                writeQueue.clear()
                return
            }
            drainWriteQueue()
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (g !== gatt) return
            @Suppress("DEPRECATION")
            val data = characteristic.value ?: return
            if (characteristic.uuid == BleConstants.NOTIFY_CHAR_UUID) handleNotification(data)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (g !== gatt) return
            if (characteristic.uuid == BleConstants.NOTIFY_CHAR_UUID) handleNotification(value)
        }
    }

    private fun handleNotification(data: ByteArray) {
        listener.onMessageReceived(String(data, Charsets.UTF_8))
    }

    fun sendMessage(text: String) {
        val char = writeChar
        val g = gatt
        if (char == null || g == null) {
            listener.onLog("먼저 기기에 연결하세요")
            return
        }
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty()) return
        val chunkSize = maxOf(1, currentMtu - 3).coerceAtMost(180)
        var offset = 0
        while (offset < bytes.size) {
            val end = minOf(offset + chunkSize, bytes.size)
            writeQueue.add(bytes.copyOfRange(offset, end))
            offset = end
        }
        drainWriteQueue()
    }

    @SuppressLint("MissingPermission")
    private fun drainWriteQueue() {
        if (writeBusy) return
        val char = writeChar ?: return
        val g = gatt ?: return
        val next = writeQueue.removeFirstOrNull() ?: return
        val canWriteWithResponse =
            (char.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
        writeBusy = true
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val type = if (canWriteWithResponse) {
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                } else {
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                }
                val code = g.writeCharacteristic(char, next, type)
                if (code != BluetoothGatt.GATT_SUCCESS) {
                    writeBusy = false
                    listener.onLog("메시지 쓰기 요청 실패 (코드 $code)")
                    return
                }
                if (!canWriteWithResponse) {
                    writeBusy = false
                    drainWriteQueue()
                }
            } else {
                @Suppress("DEPRECATION")
                char.value = next
                @Suppress("DEPRECATION")
                char.writeType = if (canWriteWithResponse) {
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                } else {
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                }
                @Suppress("DEPRECATION")
                val ok = g.writeCharacteristic(char)
                if (!ok) {
                    writeBusy = false
                    listener.onLog("메시지 쓰기 요청이 거부되었습니다")
                    return
                }
                if (!canWriteWithResponse) {
                    writeBusy = false
                    drainWriteQueue()
                }
            }
        } catch (e: SecurityException) {
            writeBusy = false
            listener.onLog("메시지 쓰기 권한이 없습니다")
        }
    }
}
