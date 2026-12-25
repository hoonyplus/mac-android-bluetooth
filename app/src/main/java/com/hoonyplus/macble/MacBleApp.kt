package com.hoonyplus.macble

import android.app.Application
import android.content.Context

class MacBleApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/**
 * 앱 공용 객체 묶음. Activity 가 닫혀도 포그라운드 서비스가 살아 있는 동안
 * HID 키보드 등록과 Slack Socket Mode 연결을 유지한다.
 */
class AppContainer(context: Context) {
    val prefs = AppPrefs(context)
    val logs = LogStore()
    val hid = HidKeyboardManager(context, logs) { prefs.loadBluetoothName() }
    val slack = SlackSocketManager(context, logs, prefs) { incoming ->
        // 자동 Enter 옵션은 메시지가 올 때의 저장값을 따른다.
        val autoEnter = prefs.loadSlack().autoEnter
        val sent = hid.sendText(incoming.text, enterAfter = autoEnter, source = "Slack")
        if (!sent) {
            logs.add("Slack", "MacBook이 연결되지 않아 Slack 메시지를 입력하지 못했습니다")
        }
    }
}
