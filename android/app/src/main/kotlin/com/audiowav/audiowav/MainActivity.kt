package com.audiowav.audiowav

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.projection.MediaProjectionManager
import android.media.projection.MediaProjectionConfig
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import org.json.JSONObject

class MainActivity : FlutterActivity() {
    private var pickerResult: MethodChannel.Result? = null
    private var panelRequested = false
    private var probeResult: MethodChannel.Result? = null
    private var probeTarget: String? = null
    private var probeDsp = false

    override fun onCreate(savedInstanceState: Bundle?) {
        panelRequested = intent?.action == AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL
        super.onCreate(savedInstanceState)
        openEffectPanel(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openEffectPanel(intent)
    }

    private fun openEffectPanel(intent: Intent?) {
        if (intent?.action != AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL) return
        panelRequested = true
        val prefs = getSharedPreferences("studio", MODE_PRIVATE)
        val saved = JSONObject(prefs.getString("settings", "{}") ?: "{}")
        saved.put("enabled", true)
        prefs.edit().putString("settings", saved.toString()).apply()
        startEngine(Intent(this, AudioService::class.java).apply {
            action = AudioService.OPEN_SESSION
            putExtra(AudioEffect.EXTRA_AUDIO_SESSION, intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1))
        })
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "audiowav/audio")
            .setMethodCallHandler { call, result ->
                try {
                    when (call.method) {
                        "initialize" -> {
                            if (AudioService.instance == null && !panelRequested) {
                                val prefs = getSharedPreferences("studio", MODE_PRIVATE)
                                val saved = JSONObject(prefs.getString("settings", "{}") ?: "{}")
                                saved.put("enabled", false)
                                prefs.edit().putString("settings", saved.toString()).apply()
                            }
                            result.success(snapshot())
                        }
                        "snapshot" -> result.success(snapshot())
                        "selectCaptureTarget" -> {
                            saveCaptureTarget(call.arguments as String)
                            result.success(null)
                        }
                        "startCaptureProbe" -> beginProbe(call.arguments as String, result)
                        "startExternalDsp" -> beginProbe(call.arguments as String, result, dsp = true)
                        "stopCaptureProbe" -> {
                            if (CaptureProbeService.busy()) startService(Intent(this, CaptureProbeService::class.java).setAction(CaptureProbeService.STOP))
                            result.success(null)
                        }
                        "configure" -> {
                            val config = JSONObject(call.arguments as Map<*, *>).toString()
                            getSharedPreferences("studio", MODE_PRIVATE).edit().putString("settings", config).apply()
                            if (AudioService.instance != null) {
                                AudioService.instance?.configure()
                            } else if (JSONObject(config).optBoolean("enabled")) {
                                startEngine(Intent(this, AudioService::class.java))
                            }
                            if (Build.VERSION.SDK_INT >= 29) CaptureProbeService.configure()
                            result.success(null)
                        }
                        "openFile" -> {
                            if (pickerResult != null) { result.error("PICKER_BUSY", "Ya hay un selector de archivos abierto.", null) }
                            else {
                                pickerResult = result
                                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                    type = "audio/*"
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                startActivityForResult(intent, 42)
                            }
                        }
                        "togglePlayback" -> { AudioService.instance?.togglePlayback(); result.success(null) }
                        "seek" -> { AudioService.instance?.seek((call.arguments as Number).toInt()); result.success(null) }
                        "volume" -> {
                            val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                            val value = (call.arguments as Number).toDouble().coerceIn(0.0, 1.0)
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (value * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).toInt(), 0)
                            result.success(null)
                        }
                        "stop" -> {
                            stopService(Intent(this, AudioService::class.java))
                            stopService(Intent(this, CaptureProbeService::class.java))
                            result.success(null)
                        }
                        else -> result.notImplemented()
                    }
                } catch (error: Exception) {
                    pickerResult = null
                    result.error("AUDIO_ERROR", error.localizedMessage ?: "No se pudo acceder al audio.", null)
                }
            }
    }

    private fun startEngine(intent: Intent) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 43)
        }
        startForegroundService(intent)
    }

    private fun beginProbe(target: String, result: MethodChannel.Result, dsp: Boolean = false) {
        if (Build.VERSION.SDK_INT < 29) { result.error("UNSUPPORTED", "La prueba requiere Android 10 o posterior.", null); return }
        if (probeResult != null || CaptureProbeService.busy()) { result.error("PROBE_BUSY", "Ya hay una prueba en curso.", null); return }
        saveCaptureTarget(target)
        probeResult = result; probeTarget = target; probeDsp = dsp
        try {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 44)
            } else requestProjection()
        } catch (failure: Exception) { failProbe(failure.localizedMessage ?: "No se pudo solicitar la autorización.") }
    }

    private fun saveCaptureTarget(target: String) {
        check(Build.VERSION.SDK_INT >= 29) { "La captura requiere Android 10 o posterior." }
        CaptureProbeService.targetUid(this, target)
        val prefs = getSharedPreferences("studio", MODE_PRIVATE)
        val saved = JSONObject(prefs.getString("settings", "{}") ?: "{}")
        saved.put("captureTarget", target)
        prefs.edit().putString("settings", saved.toString()).apply()
    }

    private fun requestProjection() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        val request = if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else manager.createScreenCaptureIntent()
        startActivityForResult(request, 45)
    }

    private fun failProbe(message: String) {
        probeResult?.error("CAPTURE_PERMISSION", message, null)
        probeResult = null; probeTarget = null
        probeDsp = false
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 44 || probeResult == null) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            try { requestProjection() } catch (failure: Exception) { failProbe(failure.localizedMessage ?: "No se pudo pedir la captura.") }
        } else failProbe("Prueba cancelada: no se autorizó el permiso de audio. Puedes intentarlo de nuevo cuando quieras.")
    }

    private fun snapshot(): Map<String, Any?> {
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        val data = (AudioService.instance?.snapshot() ?: mapOf("running" to false,
            "advancedDetection" to (checkSelfPermission("android.permission.DUMP") == PackageManager.PERMISSION_GRANTED),
            "capabilities" to mapOf("equalizer" to false, "bass" to false, "gain" to false, "reverb" to false))).toMutableMap()
        data["volume"] = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toDouble() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val saved = JSONObject(getSharedPreferences("studio", MODE_PRIVATE).getString("settings", "{}") ?: "{}")
        data["settings"] = channelValue(saved)
        data["captureSupported"] = Build.VERSION.SDK_INT >= 29
        data["captureProbe"] = if (Build.VERSION.SDK_INT >= 29) CaptureProbeService.snapshot() else mapOf("status" to "idle", "active" to false)
        data["captureTargets"] = if (Build.VERSION.SDK_INT >= 29) CaptureProbeService.availableTargets(this) else emptyList<Map<String, String>>()
        return data
    }

    private fun channelValue(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> value.keys().asSequence().associateWith { channelValue(value.opt(it)) }
        is org.json.JSONArray -> List(value.length()) { channelValue(value.opt(it)) }
        else -> value
    }

    @Deprecated("Uses the platform document picker callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 45) {
            val callback = probeResult
            val target = probeTarget
            val dsp = probeDsp
            probeResult = null; probeTarget = null; probeDsp = false
            if (callback == null || target == null) return
            if (resultCode != RESULT_OK || data == null) {
                callback.error("CAPTURE_CANCELLED", "Prueba cancelada: Android no recibió autorización para capturar audio.", null)
            } else {
                try {
                    if (dsp) {
                        val prefs = getSharedPreferences("studio", MODE_PRIVATE)
                        val settings = JSONObject(prefs.getString("settings", "{}") ?: "{}").put("enabled", true)
                        prefs.edit().putString("settings", settings.toString()).apply()
                        startEngine(Intent(this, AudioService::class.java))
                    }
                    startForegroundService(Intent(this, CaptureProbeService::class.java).apply {
                        action = CaptureProbeService.START
                        putExtra("target", target); putExtra("resultCode", resultCode); putExtra("token", data)
                        putExtra("dsp", dsp)
                    })
                    callback.success(null)
                } catch (failure: Exception) { callback.error("CAPTURE_START", failure.localizedMessage, null) }
            }
            return
        }
        if (requestCode != 42) return
        val callback = pickerResult
        pickerResult = null
        try {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) {
                if (Build.VERSION.SDK_INT >= 29) stopService(Intent(this, CaptureProbeService::class.java))
                var title = "Archivo de audio"
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) title = cursor.getString(0) ?: title
                }
                startEngine(Intent(this, AudioService::class.java).apply {
                    action = AudioService.OPEN_FILE
                    putExtra("uri", uri.toString())
                    putExtra("title", title)
                })
            }
            callback?.success(resultCode == RESULT_OK && uri != null)
        } catch (error: Exception) { callback?.error("FILE_ERROR", error.localizedMessage, null) }
    }

    override fun onDestroy() {
        failProbe("La pantalla se cerró antes de iniciar la prueba.")
        pickerResult?.error("CANCELLED", "El selector se cerró.", null)
        pickerResult = null
        super.onDestroy()
    }
}
