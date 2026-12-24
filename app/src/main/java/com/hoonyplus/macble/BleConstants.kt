package com.hoonyplus.macble

import java.util.UUID

/**
 * 맥북 쪽 mac_server.py 와 공유하는 고정 UUID.
 * 서비스 UUID 하나와, 쓰기(폰→맥) / 알림(맥→폰) 캐릭터리스틱 두 개를 쓴다.
 */
object BleConstants {
    val SERVICE_UUID: UUID = UUID.fromString("8F2D0001-6A4B-4C1E-9D3A-1B2C3D4E5F60")
    val WRITE_CHAR_UUID: UUID = UUID.fromString("8F2D0002-6A4B-4C1E-9D3A-1B2C3D4E5F60")
    val NOTIFY_CHAR_UUID: UUID = UUID.fromString("8F2D0003-6A4B-4C1E-9D3A-1B2C3D4E5F60")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")
    const val DEVICE_NAME: String = "MacBLE"
}
