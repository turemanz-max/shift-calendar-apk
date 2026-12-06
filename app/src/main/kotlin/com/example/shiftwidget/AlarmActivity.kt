package com.example.shiftwidget

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class AlarmActivity : AppCompatActivity() {

    private var notifId: Int = 2001
    private var alarmTitle: String = "교대근무 알람"
    private var alarmBody: String = "출근 시간을 확인하세요."

    private val dismissReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            km?.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        notifId = intent.getIntExtra("notif_id", 2001)
        alarmTitle = intent.getStringExtra("alarm_title") ?: "교대근무 알람"
        alarmBody = intent.getStringExtra("alarm_body") ?: "출근 시간을 확인하세요."

        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0F172A"))
            setPadding(px(28), px(48), px(28), px(48))
        }

        val iconView = TextView(this).apply {
            text = "⏰"
            textSize = 52f
            gravity = Gravity.CENTER
        }
        val timeView = TextView(this).apply {
            text = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            textSize = 56f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, px(10), 0, px(6))
        }
        val titleView = TextView(this).apply {
            text = alarmTitle
            textSize = 22f
            setTextColor(Color.parseColor("#E2E8F0"))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, px(8), 0, px(6))
        }
        val bodyView = TextView(this).apply {
            text = alarmBody
            textSize = 16f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, px(40))
        }

        val stopBg = GradientDrawable().apply {
            setColor(Color.parseColor("#EF4444"))
            cornerRadius = px(32).toFloat()
        }
        val stopBtn = Button(this).apply {
            text = "알람 끄기"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = stopBg
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                px(64)
            ).apply { bottomMargin = px(16) }
            setOnClickListener { stopAndClose() }
        }

        val snoozeBg = GradientDrawable().apply {
            setColor(Color.parseColor("#1E293B"))
            cornerRadius = px(26).toFloat()
            setStroke(px(1), Color.parseColor("#475569"))
        }
        val snoozeBtn = Button(this).apply {
            text = "5분 뒤 다시 알림"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#E2E8F0"))
            background = snoozeBg
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                px(52)
            ).apply { bottomMargin = px(20) }
            setOnClickListener { snoozeAndClose() }
        }

        val hintView = TextView(this).apply {
            text = "볼륨 버튼을 눌러도 알람이 꺼집니다"
            textSize = 12f
            setTextColor(Color.parseColor("#64748B"))
            gravity = Gravity.CENTER
        }

        root.addView(iconView)
        root.addView(timeView)
        root.addView(titleView)
        root.addView(bodyView)
        root.addView(stopBtn)
        root.addView(snoozeBtn)
        root.addView(hintView)

        setContentView(root)

        val filter = IntentFilter(ShiftAlarmReceiver.ACTION_DISMISS_ALARM_UI)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(dismissReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(dismissReceiver, filter)
        }
    }

    private fun stopAndClose() {
        ShiftAlarmReceiver.stopAlarmSound()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(notifId)
        finish()
    }

    private fun snoozeAndClose() {
        ShiftAlarmReceiver.stopAlarmSound()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(notifId)
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(this, ShiftAlarmReceiver::class.java).apply {
            putExtra("alarm_title", alarmTitle)
            putExtra("alarm_body", alarmBody)
            putExtra("notif_id", notifId)
        }
        val pi = PendingIntent.getBroadcast(
            this, notifId + 9000, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = System.currentTimeMillis() + 5 * 60 * 1000L
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else true
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } else {
            alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
        finish()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_BACK
        ) {
            stopAndClose()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        try { unregisterReceiver(dismissReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }
}
