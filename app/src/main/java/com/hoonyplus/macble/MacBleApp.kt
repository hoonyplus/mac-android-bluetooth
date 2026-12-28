package com.hoonyplus.macble

import android.app.Application
import android.content.Context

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
    /** v0.3.0: 맥북 잠금해제 암호 — Android Keystore AES-GCM 암호화 저장(원문은 로그·Slack 미전송). */
    val unlock = UnlockSecretStore(context)

    /**
     * 화면 로그. v0.3.3: 날짜별 파일(`filesDir/logs/YYYY-MM-DD.log`, 최근 30일 보관, 하루 최대 2,000줄)에
     * 비동기로 저장하고 앱 시작 시 오늘 로그를 복원한다. 예전 `filesDir/macble-log.txt` 는 자동 마이그레이션.
     */
    val logs = LogStore(LogFilePersistence(appContext.filesDir))
    val hid = HidKeyboardManager(context, logs, { prefs.loadBluetoothName() }, prefs)
    /** BLE HID over GATT 모드 (v0.2.5). Classic BT 를 우회한다. */
    val ble = BleHidKeyboardManager(context, logs, { prefs.loadBluetoothName() }, prefs)
    private val echoGuard = SlackEchoGuard()
    val slack = SlackSocketManager(context, logs, prefs) { incoming ->
        // 단축키 명령 (v0.2.6): `!log` → ⌃⌥E(v0.2.9 원복), `!teams` → ⌃⌥T(v0.3.1), `!cont` → ⌃⌥Z, `!wake` → Shift 단독(v0.2.9). 텍스트는 입력하지 않는다.
        val command = SlackCommands.parse(incoming.text)
        if (command != null) {
            val mode = prefs.loadHidMode()
            val modeLabel = if (mode == HidMode.BLE) "BLE HID" else "Classic HID"
            if (command == SlackCommands.UNLOCK) {
                // v0.3.0: `!unlock` — 기기에 암호화 저장한 맥북 잠금해제 암호를 전용 시퀀스로 보낸다.
                // 원문은 어떤 로그에도 남기지 않고 글자 수만 기록한다. 텍스트 일반 경로·에코 가드도 타지 않는다.
                when (val resolution = UnlockCommand.resolve(unlock.loadPassword())) {
                    is UnlockCommand.Resolution.NotConfigured ->
                        logs.add("Slack", UnlockCommand.NOT_CONFIGURED_LOG)
                    is UnlockCommand.Resolution.Invalid ->
                        logs.add("Slack", UnlockCommand.INVALID_LOG)
                    is UnlockCommand.Resolution.Send -> {
                        val sequence = resolution.sequence
                        val onFinished: (Boolean) -> Unit = { ok ->
                            logs.add(
                                "Slack",
                                if (ok) UnlockCommand.completionLog(sequence.length)
                                else UnlockCommand.failureLog(sequence.length)
                            )
                        }
                        val sent = if (mode == HidMode.BLE) {
                            ble.sendUnlockSequence(sequence, source = "Slack", onFinished = onFinished)
                        } else {
                            hid.sendUnlockSequence(sequence, source = "Slack", onFinished = onFinished)
                        }
                        if (!sent) {
                            logs.add("Slack", "$modeLabel 기기가 연결되지 않아 단축키 ${command.command} 를 보내지 못했습니다")
                        }
                    }
                }
                return@SlackSocketManager
            }
            val sent = if (mode == HidMode.BLE) {
                ble.sendShortcut(command.spec, source = "Slack")
            } else {
                hid.sendShortcut(command.spec, source = "Slack")
            }
            if (sent) {
                logs.add("Slack", "단축키 명령 ${command.command} → ${command.spec} ($modeLabel)")
            } else {
                logs.add("Slack", "$modeLabel 기기가 연결되지 않아 단축키 ${command.command} 를 보내지 못했습니다")
            }
            return@SlackSocketManager
        }
        // 맥북 Slack 창이 앞에 있으면 입력한 글이 Slack 으로 다시 전송되어 에코로 돌아온다.
        if (echoGuard.isEcho(incoming.text, System.currentTimeMillis())) {
            logs.add("Slack", "에코 무시: 방금 입력한 글과 같아 다시 입력하지 않았습니다")
            return@SlackSocketManager
        }
        // 자동 Enter 옵션은 메시지가 올 때의 저장값을 따른다.
        val autoEnter = prefs.loadSlack().autoEnter
        // 현재 선택된 HID 모드(BLE/Classic)로 자동 라우팅한다.
        val mode = prefs.loadHidMode()
        // 에코 판정 창은 다 타이핑을 마친 시점부터 센다(긴 글은 입력에 수십 초가 걸린다).
        val onTyped: () -> Unit = { echoGuard.record(incoming.text, System.currentTimeMillis()) }
        val sent = if (mode == HidMode.BLE) {
            ble.sendText(incoming.text, enterAfter = autoEnter, source = "Slack", onFinished = onTyped)
        } else {
            hid.sendText(incoming.text, enterAfter = autoEnter, source = "Slack", onFinished = onTyped)
        }
        if (!sent) {
            val modeLabel = if (mode == HidMode.BLE) "BLE HID" else "Classic HID"
            logs.add("Slack", "$modeLabel 기기가 연결되지 않아 Slack 메시지를 입력하지 못했습니다")
        }
    }
}
