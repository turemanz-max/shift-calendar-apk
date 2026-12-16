package com.example.shiftwidget

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.app.AlarmManager
import android.os.Build
import android.provider.Settings
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var previewPlayer: MediaPlayer? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = filePathCallback
        filePathCallback = null
        if (cb == null) return@registerForActivityResult
        val uris = mutableListOf<Uri>()
        if (result.resultCode == RESULT_OK && result.data != null) {
            result.data?.data?.let { uris.add(it) }
        }
        cb.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
    }

    private fun stopPreviewPlayer() {
        try {
            previewPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (_: Exception) {}
        previewPlayer = null
    }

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
            val safeUri = uriStr.replace("\\", "\\\\").replace("'", "\\'")
            val safeTitle = title.replace("\\", "\\\\").replace("'", "\\'")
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
        fun getSystemAlarmTones(): String {
            val arr = JSONArray()
            try {
                val rm = RingtoneManager(this@MainActivity)
                rm.setType(RingtoneManager.TYPE_ALARM)
                val cursor = rm.cursor
                while (cursor.moveToNext()) {
                    val title = cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX) ?: continue
                    val uri = rm.getRingtoneUri(cursor.position)?.toString() ?: continue
                    arr.put(JSONObject().put("title", title).put("uri", uri))
                    if (arr.length() >= 30) break
                }
            } catch (_: Exception) {}
            return arr.toString()
        }

        @JavascriptInterface
        fun previewAlarmSound(uriStr: String) {
            runOnUiThread {
                stopPreviewPlayer()
                try {
                    val soundUri = if (uriStr.isNotBlank()) {
                        Uri.parse(uriStr)
                    } else {
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    }
                    previewPlayer = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        setDataSource(this@MainActivity, soundUri)
                        prepare()
                        start()
                    }
                } catch (_: Exception) {}
            }
        }

        @JavascriptInterface
        fun extractXlsxXmlJson(b64: String): String {
            return try {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                val out = JSONObject()
                ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        if (!entry.isDirectory && (name == "xl/sharedStrings.xml" || name.matches(Regex("xl/worksheets/sheet\\d+\\.xml")))) {
                            val txt = zis.bufferedReader(Charsets.UTF_8).readText()
                            out.put(name, txt)
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                out.toString()
            } catch (_: Exception) {
                "{}"
            }
        }

        @JavascriptInterface
        fun openExternalUrl(url: String) {
            runOnUiThread {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: Exception) {}
            }
        }

        @JavascriptInterface
        fun stopPreviewAlarmSound() {
            runOnUiThread { stopPreviewPlayer() }
        }

        @JavascriptInterface
        fun pickAlarmRingtone(currentUriStr: String) {
            runOnUiThread {
                stopPreviewPlayer()
                try {
                    val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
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

        ShiftAlarmReceiver.stopAlarmSound()
        (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancelAll()

        requestAppPermissions()
        ShiftAlarmScheduler.scheduleNextAlarms(this)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            addJavascriptInterface(ShiftAndroidBridge(), "ShiftAndroid")
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    this@MainActivity.filePathCallback?.onReceiveValue(null)
                    this@MainActivity.filePathCallback = filePathCallback
                    return try {
                        val accept = fileChooserParams?.acceptTypes?.joinToString(",")?.lowercase() ?: ""
                        val isExcel = accept.contains(".xlsx") || accept.contains(".xls") || accept.contains(".csv") || accept.contains("spreadsheet")
                        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            if (isExcel) {
                                type = "*/*"
                                putExtra(
                                    Intent.EXTRA_MIME_TYPES,
                                    arrayOf(
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "application/vnd.ms-excel",
                                        "text/csv",
                                        "text/comma-separated-values",
                                        "application/csv",
                                        "application/excel"
                                    )
                                )
                            } else {
                                type = "image/*"
                            }
                        }
                        val title = if (isExcel) "근무표 엑셀 파일 선택" else "근무표 사진 선택"
                        fileChooserLauncher.launch(Intent.createChooser(intent, title))
                        true
                    } catch (_: Exception) {
                        this@MainActivity.filePathCallback = null
                        false
                    }
                }
            }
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        ShiftAlarmReceiver.stopAlarmSound()
        (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancelAll()
    }

    override fun onDestroy() {
        stopPreviewPlayer()
        super.onDestroy()
    }

    private fun requestAppPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!am.canScheduleExactAlarms()) {
                try {
                    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(intent)
                } catch (_: Exception) {}
            }
        }
    }
}
