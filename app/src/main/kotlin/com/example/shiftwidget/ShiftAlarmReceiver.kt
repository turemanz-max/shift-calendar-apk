package com.example.shiftwidget

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat

class ShiftAlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_STOP_ALARM = "com.example.shiftwidget.ACTION_STOP_ALARM"
        const val ACTION_SNOOZE_ALARM = "com.example.shiftwidget.ACTION_SNOOZE_ALARM"
        const val ACTION_DISMISS_ALARM_UI = "com.example.shiftwidget.ACTION_DISMISS_ALARM_UI"
        private var alarmPlayer: MediaPlayer? = null
        private var wakeLock: PowerManager.WakeLock? = null

        fun stopAlarmSound() {
            try {
                alarmPlayer?.let {
                    if (it.isPlaying) it.stop()
                    it.release()
                }
            } catch (_: Exception) {}
            alarmPlayer = null
            try {
                wakeLock?.let { if (it.isHeld) it.release() }
            } catch (_: Exception) {}
            wakeLock = null
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_STOP_ALARM) {
            stopAlarmSound()
            val nid = intent.getIntExtra("notif_id", 2001)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(nid)
            context.sendBroadcast(Intent(ACTION_DISMISS_ALARM_UI).setPackage(context.packageName))
            return
        }

        if (intent.action == ACTION_SNOOZE_ALARM) {
            stopAlarmSound()
            val nid = intent.getIntExtra("notif_id", 2001)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(nid)
            context.sendBroadcast(Intent(ACTION_DISMISS_ALARM_UI).setPackage(context.packageName))

            val alarmTitle = intent.getStringExtra("alarm_title") ?: "교대근무 알람"
            val alarmBody = intent.getStringExtra("alarm_body") ?: "근무 일정을 확인하세요."
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val snoozeIntent = Intent(context, ShiftAlarmReceiver::class.java).apply {
                putExtra("alarm_title", alarmTitle)
                putExtra("alarm_body", alarmBody)
                putExtra("notif_id", nid)
            }
            val snoozePi = PendingIntent.getBroadcast(
                context, nid + 9000, snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val triggerAt = System.currentTimeMillis() + 5 * 60 * 1000L
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && canExact) {
                val showIntent = Intent(context, MainActivity::class.java)
                val showPi = PendingIntent.getActivity(
                    context, nid + 9500, showIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, showPi), snoozePi)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                if (canExact) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, snoozePi)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, snoozePi)
                }
            } else {
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAt, snoozePi)
            }
            return
        }

        val title = intent.getStringExtra("alarm_title") ?: "교대근무 알람"
        val body = intent.getStringExtra("alarm_body") ?: "근무 일정을 확인하세요."
        val notifId = intent.getIntExtra("notif_id", 2001)

        val prefs = context.getSharedPreferences("shift_prefs", Context.MODE_PRIVATE)
        val customUriStr = prefs.getString("alarm_sound_uri", "") ?: ""
        val alarmSound = if (customUriStr.isNotBlank()) {
            Uri.parse(customUriStr)
        } else {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        }

        val channelId = "shift_alarm_channel_v2"
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "교대근무 알람",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableVibration(true)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)
        }

        // Acquire short wake lock & play selected alarm music/ringtone via alarm stream (up to 45 seconds)
        stopAlarmSound()
        try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ShiftOn:AlarmWakeLock").apply {
                acquire(50000L)
            }
        } catch (_: Exception) {}
        try {
            alarmPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(context.applicationContext, alarmSound)
                isLooping = true
                prepare()
                start()
            }
            Handler(Looper.getMainLooper()).postDelayed({ stopAlarmSound() }, 45000L)
        } catch (_: Exception) {}

        val alarmUiIntent = Intent(context, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("alarm_title", title)
            putExtra("alarm_body", body)
            putExtra("notif_id", notifId)
        }
        val fullScreenPi = PendingIntent.getActivity(
            context, notifId + 1000, alarmUiIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(context, ShiftAlarmReceiver::class.java).apply {
            action = ACTION_STOP_ALARM
            putExtra("notif_id", notifId)
        }
        val stopPi = PendingIntent.getBroadcast(
            context, notifId + 5000, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeActionIntent = Intent(context, ShiftAlarmReceiver::class.java).apply {
            action = ACTION_SNOOZE_ALARM
            putExtra("notif_id", notifId)
            putExtra("alarm_title", title)
            putExtra("alarm_body", body)
        }
        val snoozeActionPi = PendingIntent.getBroadcast(
            context, notifId + 7000, snoozeActionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_shift)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setDeleteIntent(stopPi)
            .setFullScreenIntent(fullScreenPi, true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "알람 끄기", stopPi)
            .addAction(android.R.drawable.ic_popup_reminder, "5분 다시 알림", snoozeActionPi)
            .setContentIntent(fullScreenPi)
            .build()

        nm.notify(notifId, notif)
        ShiftAlarmScheduler.scheduleNextAlarms(context)
    }
}
