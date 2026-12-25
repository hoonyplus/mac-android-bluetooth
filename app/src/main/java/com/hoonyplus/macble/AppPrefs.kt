package com.hoonyplus.macble

import android.content.Context

/** HID 연결 방식. CLASSIC = BluetoothHidDevice(Classic BT), BLE = HID over GATT(BluetoothGattServer + BLE 광고). 기본값 BLE. */
enum class HidMode { CLASSIC, BLE }

/**
 * 앱 내부 저장소(SharedPreferences, MODE_PRIVATE)에 Slack 설정을 저장한다.
 * 토큰은 로그·화면·커밋에 출력하지 않는다. (android:allowBackup="false" 로 백업 제외)
 */
class AppPrefs(context: Context) : InputSourceStore {

    data class SlackConfig(
        val appToken: String = "",
        val botToken: String = "",
        val channelId: String = "",
        val autoEnter: Boolean = true
    )

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSlack(): SlackConfig = SlackConfig(
        appToken = prefs.getString(KEY_APP_TOKEN, "").orEmpty(),
        botToken = prefs.getString(KEY_BOT_TOKEN, "").orEmpty(),
        channelId = prefs.getString(KEY_CHANNEL_ID, "").orEmpty(),
        autoEnter = prefs.getBoolean(KEY_AUTO_ENTER, true)
    )

    fun saveSlack(config: SlackConfig) {
        prefs.edit()
            .putString(KEY_APP_TOKEN, config.appToken)
            .putString(KEY_BOT_TOKEN, config.botToken)
            .putString(KEY_CHANNEL_ID, config.channelId)
            .putBoolean(KEY_AUTO_ENTER, config.autoEnter)
            .apply()
    }

    /** HID/Slack 이 켜진 동안 화면 켜짐 유지(FLAG_KEEP_SCREEN_ON) 옵션. 기본 ON. */
    fun loadKeepScreenOn(): Boolean = prefs.getBoolean(KEY_KEEP_SCREEN_ON, true)

    fun saveKeepScreenOn(enabled: Boolean) {
        prefs.edit()
            .putBoolean(KEY_KEEP_SCREEN_ON, enabled)
            .apply()
    }

    /** 폰의 블루투스 어댑터 이름(전체 기기 이름). 저장값이 없으면 기본값 "MacBLE Keyboard". */
    fun loadBluetoothName(): String =
        prefs.getString(KEY_BLUETOOTH_NAME, "").orEmpty().ifBlank { DEFAULT_BLUETOOTH_NAME }

    /** 사용자가 한 번이라도 이름을 저장했는지 — 첫 실행 자동 설정 여부 판단용. */
    fun hasBluetoothName(): Boolean = prefs.contains(KEY_BLUETOOTH_NAME)

    fun saveBluetoothName(name: String) {
        prefs.edit()
            .putString(KEY_BLUETOOTH_NAME, name.trim())
            .apply()
    }

    /** HID 모드 선택값. 저장값이 없으면 BLE HID(기본값). */
    fun loadHidMode(): HidMode =
        if (prefs.getString(KEY_HID_MODE, MODE_BLE) == MODE_CLASSIC) HidMode.CLASSIC else HidMode.BLE

    fun saveHidMode(mode: HidMode) {
        prefs.edit()
            .putString(KEY_HID_MODE, if (mode == HidMode.BLE) MODE_BLE else MODE_CLASSIC)
            .apply()
    }

    // ── 한/영 입력 소스 자동 전환 (v0.2.7) ──────────────────────────

    /** 공용 설정 `auto_input_switch` — 글자 종류가 바뀔 때 Ctrl+Space 로 입력 소스를 전환. 기본 켜짐(true). */
    override fun isAutoInputSwitchEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_INPUT_SWITCH, true)

    fun saveAutoInputSwitch(enabled: Boolean) {
        prefs.edit()
            .putBoolean(KEY_AUTO_INPUT_SWITCH, enabled)
            .apply()
    }

    /** 마지막으로 타이핑한 구간 종류 = 지금 맥북 입력 소스라고 가정하는 값. 저장값이 없으면 null. */
    override fun lastInputSource(): InputSourceKind? =
        when (prefs.getString(KEY_LAST_INPUT_SOURCE, "")) {
            InputSourceKind.HANGUL.storageValue -> InputSourceKind.HANGUL
            InputSourceKind.ASCII.storageValue -> InputSourceKind.ASCII
            else -> null
        }

    /** 입력 소스 추정값 저장(null 이면 지움). 앱 재시작에도 유지된다. */
    override fun saveLastInputSource(kind: InputSourceKind?) {
        prefs.edit()
            .putString(KEY_LAST_INPUT_SOURCE, kind?.storageValue ?: "")
            .apply()
    }

    companion object {
        /** 블루투스 어댑터 이름 기본값 — 맥북 Bluetooth 목록에 키보드 이름처럼 보이게. */
        const val DEFAULT_BLUETOOTH_NAME = "MacBLE Keyboard"

        const val MODE_BLE = "ble"
        const val MODE_CLASSIC = "classic"

        /** SharedPreferences 파일명: /data/data/com.hoonyplus.macble/shared_prefs/macble_prefs.xml */
        private const val PREFS_NAME = "macble_prefs"
        private const val KEY_APP_TOKEN = "slack_app_token"
        private const val KEY_BOT_TOKEN = "slack_bot_token"
        private const val KEY_CHANNEL_ID = "slack_channel_id"
        private const val KEY_AUTO_ENTER = "slack_auto_enter"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_BLUETOOTH_NAME = "bluetooth_name"
        private const val KEY_HID_MODE = "hid_mode"
        private const val KEY_AUTO_INPUT_SWITCH = "auto_input_switch"
        private const val KEY_LAST_INPUT_SOURCE = "last_input_source"
    }
}
