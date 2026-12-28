package com.hoonyplus.macble

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** v0.2.5: BLE HID over GATT (HoG) 상수·광고 패킷·Report Reference 검증. */
class BleHidDescriptorTest {

    @Test
    fun serviceAndCharacteristicUuidsAreBluetoothBaseUuids() {
        assertEquals(UUID.fromString("00001812-0000-1000-8000-00805f9b34fb"), BleHidDescriptor.SERVICE_HID_UUID)
        assertEquals(UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb"), BleHidDescriptor.SERVICE_BATTERY_UUID)
        assertEquals(UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb"), BleHidDescriptor.SERVICE_DEVICE_INFO_UUID)
        assertEquals(0x1812, BleHidDescriptor.shortUuid(BleHidDescriptor.SERVICE_HID_UUID))
        assertEquals(0x2A4B, BleHidDescriptor.shortUuid(BleHidDescriptor.CHAR_REPORT_MAP_UUID))
        assertEquals(0x2A4D, BleHidDescriptor.shortUuid(BleHidDescriptor.CHAR_REPORT_UUID))
        assertEquals(0x2A4E, BleHidDescriptor.shortUuid(BleHidDescriptor.CHAR_PROTOCOL_MODE_UUID))
        assertEquals(0x2A22, BleHidDescriptor.shortUuid(BleHidDescriptor.CHAR_BOOT_KEYBOARD_INPUT_REPORT_UUID))
        assertEquals(0x2A19, BleHidDescriptor.shortUuid(BleHidDescriptor.CHAR_BATTERY_LEVEL_UUID))
        assertEquals(0x2902, BleHidDescriptor.shortUuid(BleHidDescriptor.DESCRIPTOR_CCCD_UUID))
        assertEquals(0x2908, BleHidDescriptor.shortUuid(BleHidDescriptor.DESCRIPTOR_REPORT_REFERENCE_UUID))
        // HoG 상수 값 자체
        assertEquals(0x1812, BleHidDescriptor.SERVICE_HID)
        assertEquals(0x180F, BleHidDescriptor.SERVICE_BATTERY)
        assertEquals(0x180A, BleHidDescriptor.SERVICE_DEVICE_INFO)
        assertEquals(0x2A4A, BleHidDescriptor.CHAR_HID_INFORMATION)
        assertEquals(0x2A4C, BleHidDescriptor.CHAR_HID_CONTROL_POINT)
        assertEquals(0x2A50, BleHidDescriptor.CHAR_PNP_ID)
        assertEquals(0x2A29, BleHidDescriptor.CHAR_MANUFACTURER_NAME)
        assertEquals(0x2A24, BleHidDescriptor.CHAR_MODEL_NUMBER)
    }

    @Test
    fun hidInformationMatchesHogV111NormallyConnectable() {
        // HID v1.11(0x0111 little-endian), country 0x00, flags 0x02 = Normally Connectable
        assertArrayEquals(byteArrayOf(0x01, 0x11, 0x00, 0x02), BleHidDescriptor.HID_INFORMATION_VALUE)
    }

    @Test
    fun pnpIdMatchesUsbIfExample() {
        assertArrayEquals(
            byteArrayOf(0x02, 0x5E, 0x04, 0x45, 0x00, 0x01, 0x00),
            BleHidDescriptor.PNP_ID_VALUE
        )
        assertEquals(7, BleHidDescriptor.PNP_ID_VALUE.size)
    }

    @Test
    fun reportReferenceBytesCarryReportId1AndType() {
        // Report Reference Descriptor = [Report ID, Report Type]: Input=1, Output=2
        assertArrayEquals(byteArrayOf(0x01, 0x01), BleHidDescriptor.REPORT_REFERENCE_INPUT)
        assertArrayEquals(byteArrayOf(0x01, 0x02), BleHidDescriptor.REPORT_REFERENCE_OUTPUT)
        assertEquals(HidDescriptor.REPORT_ID, BleHidDescriptor.REPORT_REFERENCE_INPUT[0].toInt())
        assertEquals(HidDescriptor.REPORT_ID, BleHidDescriptor.REPORT_REFERENCE_OUTPUT[0].toInt())
        assertEquals(1, BleHidDescriptor.REPORT_REFERENCE_INPUT[1].toInt())   // Input Report
        assertEquals(2, BleHidDescriptor.REPORT_REFERENCE_OUTPUT[1].toInt())  // Output Report
    }

    @Test
    fun reportMapReusesDescriptorWithReportId1() {
        val d = HidDescriptor.REPORT_DESCRIPTOR
        // Report ID 1 (0x85, 0x01) 이 디스크립터에 정확히 한 번 선언돼 있다
        var count = 0
        var i = 0
        while (i < d.size - 1) {
            if ((d[i].toInt() and 0xFF) == 0x85) {
                count++
                assertEquals(0x01, d[i + 1].toInt() and 0xFF)
                i += 2
            } else {
                i++
            }
        }
        assertEquals(1, count)
        assertEquals(1, HidDescriptor.REPORT_ID)
    }

    @Test
    fun inputReportPayloadExcludesReportIdByte() {
        // HoG: Report Characteristic 값에는 Report ID 바이트를 빼고 8바이트만 보낸다
        val payload = HidKeyMap.reportFor(HidModifier.SHIFT, 0x04)
        assertEquals(HidDescriptor.REPORT_SIZE, payload.size)
        assertEquals(8, payload.size)
        assertArrayEquals(byteArrayOf(0x02, 0x00, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00), payload)
        // release report (all zero) 도 같은 8바이트
        assertEquals(8, ByteArray(HidDescriptor.REPORT_SIZE).size)
        assertEquals(1, HidDescriptor.REPORT_ID)
        assertEquals(8, BleHidKeyboardManager.INPUT_REPORT_PAYLOAD_BYTES)
    }

    @Test
    fun appearanceIsKeyboard0x03C1LittleEndian() {
        assertEquals(0x03C1, BleHidDescriptor.APPEARANCE_KEYBOARD)
        assertArrayEquals(byteArrayOf(0xC1.toByte(), 0x03), BleHidDescriptor.APPEARANCE_BYTES)
    }

    // ── v0.3.2: GATT GAP Service (0x1800) + Appearance (0x2A01) / Device Name (0x2A00) ──

    @Test
    fun gapServiceAndCharacteristicUuidsAreBluetoothBaseUuids() {
        assertEquals(0x1800, BleHidDescriptor.SERVICE_GAP)
        assertEquals(0x2A00, BleHidDescriptor.CHAR_DEVICE_NAME)
        assertEquals(0x2A01, BleHidDescriptor.CHAR_APPEARANCE)
        assertEquals(UUID.fromString("00001800-0000-1000-8000-00805f9b34fb"), BleHidDescriptor.SERVICE_GAP_UUID)
        assertEquals(UUID.fromString("00002a00-0000-1000-8000-00805f9b34fb"), BleHidDescriptor.CHAR_DEVICE_NAME_UUID)
        assertEquals(UUID.fromString("00002a01-0000-1000-8000-00805f9b34fb"), BleHidDescriptor.CHAR_APPEARANCE_UUID)
        assertEquals(0x1800, BleHidDescriptor.shortUuid(BleHidDescriptor.SERVICE_GAP_UUID))
        assertEquals(0x2A00, BleHidDescriptor.shortUuid(BleHidDescriptor.CHAR_DEVICE_NAME_UUID))
        assertEquals(0x2A01, BleHidDescriptor.shortUuid(BleHidDescriptor.CHAR_APPEARANCE_UUID))
        // 기존 HoG 서비스 UUID 와 겹치지 않는다
        assertTrue(BleHidDescriptor.SERVICE_GAP_UUID != BleHidDescriptor.SERVICE_HID_UUID)
        assertTrue(BleHidDescriptor.CHAR_APPEARANCE_UUID != BleHidDescriptor.CHAR_DEVICE_NAME_UUID)
    }

    @Test
    fun gapAppearanceReadReturnsKeyboard0x03C1LittleEndian() {
        // 0x2A01 READ 응답 = [0xC1, 0x03] (0x03C1 = Keyboard, little-endian)
        val appearance = BleHidDescriptor.gapCharacteristicValue(BleHidDescriptor.CHAR_APPEARANCE)
        assertNotNull(appearance)
        assertArrayEquals(byteArrayOf(0xC1.toByte(), 0x03), appearance)
        assertEquals(2, appearance!!.size)
        assertEquals(0x03C1, (appearance[0].toInt() and 0xFF) or ((appearance[1].toInt() and 0xFF) shl 8))
        // 복사본을 돌려주므로 상수 APPEARANCE_BYTES 는 변하지 않는다
        appearance[0] = 0x00
        assertArrayEquals(byteArrayOf(0xC1.toByte(), 0x03), BleHidDescriptor.APPEARANCE_BYTES)
    }

    @Test
    fun gapDeviceNameReadReturnsUtf8MacBleKeyboard() {
        val name = BleHidDescriptor.gapCharacteristicValue(BleHidDescriptor.CHAR_DEVICE_NAME)
        assertNotNull(name)
        assertEquals("MacBLE Keyboard", String(name!!, Charsets.UTF_8))
        assertEquals(15, name.size)
        assertArrayEquals(BleHidDescriptor.gapDeviceNameBytes("MacBLE Keyboard"), name)
        // 사용자 지정 이름도 UTF-8 그대로
        val custom = BleHidDescriptor.gapCharacteristicValue(BleHidDescriptor.CHAR_DEVICE_NAME, "S7 Keyboard")
        assertEquals("S7 Keyboard", String(custom!!, Charsets.UTF_8))
        assertEquals(11, custom.size)
    }

    @Test
    fun gapReadHelperReturnsNullForNonGapCharacteristics() {
        assertNull(BleHidDescriptor.gapCharacteristicValue(BleHidDescriptor.CHAR_REPORT_MAP))
        assertNull(BleHidDescriptor.gapCharacteristicValue(BleHidDescriptor.CHAR_BATTERY_LEVEL))
        assertNull(BleHidDescriptor.gapCharacteristicValue(BleHidDescriptor.CHAR_HID_INFORMATION))
        assertNull(BleHidDescriptor.gapCharacteristicValue(BleHidDescriptor.SERVICE_GAP))
    }

    @Test
    fun gapRegistrationOutcomeKeepsHidWhenGapRejectedOrSilent() {
        val added = BleHidDescriptor.GapRegistration.ADDED
        val rejected = BleHidDescriptor.GapRegistration.REJECTED
        val failed = BleHidDescriptor.GapRegistration.FAILED
        val noCallback = BleHidDescriptor.GapRegistration.NO_CALLBACK
        assertEquals(added, BleHidDescriptor.classifyGapRegistration(true, 0))        // addService=true, GATT_SUCCESS
        assertEquals(rejected, BleHidDescriptor.classifyGapRegistration(false, null))  // addService()=false → 즉시 GAP 없이 진행
        assertEquals(rejected, BleHidDescriptor.classifyGapRegistration(false, 0))
        assertEquals(noCallback, BleHidDescriptor.classifyGapRegistration(true, null)) // 콜백 없음 → 타임아웃 후 진행
        assertEquals(failed, BleHidDescriptor.classifyGapRegistration(true, 133))      // onServiceAdded 실패 → 재시도 없이 진행
        assertTrue(BleHidKeyboardManager.GAP_ADD_TIMEOUT_MS > 0)
        assertEquals(1000L, BleHidKeyboardManager.GAP_ADD_TIMEOUT_MS)
    }

    @Test
    fun protocolModeAndBatteryDefaults() {
        assertEquals(0x01, BleHidDescriptor.PROTOCOL_MODE_REPORT) // Report Protocol Mode
        assertEquals(0x00, BleHidDescriptor.PROTOCOL_MODE_BOOT)   // Boot Protocol Mode
        assertEquals(100, BleHidDescriptor.BATTERY_LEVEL_DEFAULT)
        assertEquals("MacBLE Keyboard", BleHidDescriptor.DEVICE_NAME)
        assertEquals("hoonyplus", BleHidDescriptor.MANUFACTURER_NAME)
        assertEquals("MacBLE Keyboard", BleHidDescriptor.MODEL_NUMBER)
    }

    @Test
    fun advertisingPacketSizeFits31ByteLimit() {
        val nameBytes = "MacBLE Keyboard".toByteArray(Charsets.UTF_8).size
        assertEquals(15, nameBytes)
        // Flags 5 + 16-bit UUID 4 + 이름 17 = 26 <= 31
        assertEquals(5, BleHidDescriptor.AD_FLAGS_STRUCTURE_BYTES)
        assertEquals(4, BleHidDescriptor.serviceUuidListSize(1))
        assertEquals(17, BleHidDescriptor.localNameSize(nameBytes))
        val main = BleHidDescriptor.mainAdvertisingSize("MacBLE Keyboard")
        assertEquals(26, main)
        assertTrue(BleHidDescriptor.fitsAdvertising(main))
        assertEquals(31, BleHidDescriptor.AD_MAX_BYTES)

        // 배터리 서비스 UUID 까지 하나 더 넣어도 28 <= 31
        val withBattery = BleHidDescriptor.advertisePayloadSize(serviceUuidCount = 2, deviceNameBytes = nameBytes)
        assertEquals(28, withBattery)
        assertTrue(BleHidDescriptor.fitsAdvertising(withBattery))

        // 이름이 길면 ADV 31바이트를 넘는다 → Scan Response 로 분리해야 한다
        val longName = 30
        val overflow = BleHidDescriptor.advertisePayloadSize(serviceUuidCount = 1, deviceNameBytes = longName)
        assertFalse(BleHidDescriptor.fitsAdvertising(overflow))
        // 축소 ADV: Flags + UUID(이름 없음) = 9 <= 31
        val reducedAdv = BleHidDescriptor.advertisePayloadSize(serviceUuidCount = 1, deviceNameBytes = 0)
        assertEquals(9, reducedAdv)
        assertTrue(BleHidDescriptor.fitsAdvertising(reducedAdv))
        // Scan Response: UUID(0x180F) + 이름 (Flags 없음) — 이름 15바이트면 21 <= 31
        val scan = BleHidDescriptor.advertisePayloadSize(
            serviceUuidCount = 1, deviceNameBytes = nameBytes, includeFlags = false
        )
        assertEquals(21, scan)
        assertTrue(BleHidDescriptor.fitsAdvertising(scan))
        // 29바이트 이름까지 Scan Response 한도(31) 안에 든다 (4 + 2 + 29 = 35? 아니면 확인)
        val maxScanName = BleHidDescriptor.AD_MAX_BYTES - BleHidDescriptor.serviceUuidListSize(1) - 2
        assertEquals(25, maxScanName)
        assertTrue(BleHidDescriptor.fitsAdvertising(BleHidDescriptor.advertisePayloadSize(1, maxScanName, includeFlags = false)))
        assertFalse(BleHidDescriptor.fitsAdvertising(BleHidDescriptor.advertisePayloadSize(1, maxScanName + 1, includeFlags = false)))
    }
}
