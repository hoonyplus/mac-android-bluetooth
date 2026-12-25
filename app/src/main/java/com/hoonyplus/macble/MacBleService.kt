package com.hoonyplus.macble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * 화면이 꺼지거나 앱이 백그라운드에 있어도 HID 등록과 Slack Socket Mode 연결을
 * 유지하기 위한 포그라운드 서비스. (foregroundServiceType: connectedDevice)
 */
class MacBleService : Service() {

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
        } catch (e: Exception) {
            (application as? MacBleApp)?.container?.logs?.add("서비스", "포그라운드 서비스 시작 실패: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val pending = if (launch != null) {
            PendingIntent.getActivity(
                this,
                0,
                launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            null
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("MacBLE 실행 중")
            .setContentText("HID 키보드 · Slack Socket Mode 대기")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (pending != null) builder.setContentIntent(pending)
        return builder.build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "MacBLE 백그라운드 연결",
                NotificationManager.IMPORTANCE_LOW
            )
            channel.description = "HID 키보드와 Slack Socket Mode 수신을 유지합니다"
            manager?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "macble_service"
        const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, MacBleService::class.java))
            } catch (_: Exception) {
                // 백그라운드 시작 제한 등으로 실패해도 앱 화면은 계속 동작한다.
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, MacBleService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}
