package com.hoonyplus.macble

import android.app.Application
import android.content.Context
import java.io.File

class MacBleApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // 잡지 못한 예외가 앱을 죽일 때 스택 + 최근 로그를 파일로 남긴다.
        CrashHandler.install(this, container.logs)
    }
}

/**
 * 앱 공용 객체 묶음. Activity 가 닫혀도 포그라운드 서비스가 살아 있는 동안
 * HID 키보드 등록과 Slack Socket Mode 연결을 유지한다.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val prefs = AppPrefs(context)

    /** 화면 로그(최근 300줄). `filesDir/macble-log.txt` 에 비동기로 저장하고 앱 시작 시 복원한다. */
    val logs = LogStore(LogFilePersistence(File(appContext.filesDir, "macble-log.txt")))
    val hid = HidKeyboardManager(context, logs) { prefs.loadBluetoothName() }
    /** BLE HID over GATT 모드 (v0.2.5). Classic BT 를 우회한다. */
    val ble = BleHidKeyboardManager(context, logs) { prefs.loadBluetoothName() }
    val slack = SlackSocketManager(context, logs, prefs) { incoming ->
        // 자동 Enter 옵션은 메시지가 올 때의 저장값을 따른다.
        val autoEnter = prefs.loadSlack().autoEnter
        // 현재 선택된 HID 모드(BLE/Classic)로 자동 라우팅한다.
        val mode = prefs.loadHidMode()
        val sent = if (mode == HidMode.BLE) {
            ble.sendText(incoming.text, enterAfter = autoEnter, source = "Slack")
        } else {
            hid.sendText(incoming.text, enterAfter = autoEnter, source = "Slack")
        }
        if (!sent) {
            val modeLabel = if (mode == HidMode.BLE) "BLE HID" else "Classic HID"
            logs.add("Slack", "$modeLabel 기기가 연결되지 않아 Slack 메시지를 입력하지 못했습니다")
        }
    }
}
