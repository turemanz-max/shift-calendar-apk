package com.example.shiftwidget

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    private val ringtonePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val pickedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            val uriStr = pickedUri?.toString() ?: ""
            val title = if (pickedUri != null) {
                RingtoneManager.getRingtone(this, pickedUri)?.getTitle(this) ?: "선택한 알람음"
            } else ""
            getSharedPreferences("shift_prefs", Context.MODE_PRIVATE)
                .edit().putString("alarm_sound_uri", uriStr).apply()
            val safeUri = uriStr.replace("'", "\\'")
            val safeTitle = title.replace("'", "\\'")
            webView.post {
                webView.evaluateJavascript("if(window.onAndroidRingtonePicked)window.onAndroidRingtonePicked('$safeUri','$safeTitle');", null)
            }
        }
    }

    inner class ShiftAndroidBridge {
        @JavascriptInterface
        fun saveAlarmSound(uriStr: String) {
            getSharedPreferences("shift_prefs", Context.MODE_PRIVATE)
                .edit().putString("alarm_sound_uri", uriStr).apply()
        }

        @JavascriptInterface
        fun pickAlarmRingtone(currentUriStr: String) {
            runOnUiThread {
                try {
                    val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        if (currentUriStr.isNotBlank()) {
                            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(currentUriStr))
                        }
                    }
                    ringtonePickerLauncher.launch(intent)
                } catch (_: Exception) {}
            }
        }

        @JavascriptInterface
        fun saveAlarmConfig(enabled: Boolean, dayTime: String, nightTime: String, eveTime: String) {
            getSharedPreferences("shift_prefs", Context.MODE_PRIVATE).edit()
                .putBoolean("alarm_enabled", enabled)
                .putString("alarm_day_time", dayTime)
                .putString("alarm_night_time", nightTime)
                .putString("alarm_eve_time", eveTime)
                .apply()
            ShiftAlarmScheduler.scheduleNextAlarms(this@MainActivity)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestAppPermissions()
        ShiftAlarmScheduler.scheduleNextAlarms(this)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            addJavascriptInterface(ShiftAndroidBridge(), "ShiftAndroid")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript(
                        "(function(){try{var s=JSON.parse(localStorage.getItem('shift4x2_alarm_app_v4')||'{}');return String(s.myTeam!=null?s.myTeam:1);}catch(e){return '1';}})()"
                    ) { res ->
                        val idx = res?.replace("\"", "")?.trim()?.toIntOrNull() ?: 1
                        val teamLetter = listOf("A", "B", "C", "D").getOrElse(idx) { "B" }
                        getSharedPreferences("shift_prefs", Context.MODE_PRIVATE)
                            .edit().putString("my_team", teamLetter).apply()
                        ShiftWidgetProvider.updateAllWidgets(this@MainActivity)
                    }
                }
            }
            loadUrl("file:///android_asset/shift_schedule.html")
        }

        setContentView(webView)
        ShiftWidgetProvider.updateAllWidgets(this)
    }

    private fun requestAppPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }
    }
}
