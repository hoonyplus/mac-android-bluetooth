package com.hoonyplus.macble

import android.content.Context

/**
 * 앱 내부 저장소(SharedPreferences, MODE_PRIVATE)에 Slack 설정을 저장한다.
 * 토큰은 로그·화면·커밋에 출력하지 않는다. (android:allowBackup="false" 로 백업 제외)
 */
class AppPrefs(context: Context) {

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

    companion object {
        private const val PREFS_NAME = "macble_prefs"
        private const val KEY_APP_TOKEN = "slack_app_token"
        private const val KEY_BOT_TOKEN = "slack_bot_token"
        private const val KEY_CHANNEL_ID = "slack_channel_id"
        private const val KEY_AUTO_ENTER = "slack_auto_enter"
    }
}
