package com.example.forground_app

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // After an install/update Android can leave the listener bound but silent; nudge it.
        if (notificationAccessOn()) rebindListener()
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "child/native")
            .setMethodCallHandler { call, result ->
                try {
                    when (call.method) {
                        "deviceId" -> result.success(StatusStore.deviceId(this))
                        "openNotificationAccess" -> {
                            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            result.success(null)
                        }
                        "batteryUnrestricted" -> {
                            val pm = getSystemService(POWER_SERVICE) as PowerManager
                            result.success(pm.isIgnoringBatteryOptimizations(packageName))
                        }
                        "requestBatteryUnrestricted" -> {
                            @Suppress("BatteryLife")
                            startActivity(
                                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                    .setData(Uri.parse("package:$packageName"))
                            )
                            result.success(null)
                        }
                        "reload" -> {
                            RulesSync.restart(applicationContext)
                            if (notificationAccessOn()) rebindListener()
                            result.success(null)
                        }
                        "status" -> {
                            val s = StatusStore.read(this).toMutableMap()
                            s["notificationAccess"] = notificationAccessOn()
                            result.success(s)
                        }
                        else -> result.notImplemented()
                    }
                } catch (e: Exception) {
                    result.error("native_error", e.message, null)
                }
            }
    }

    private fun notificationAccessOn(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?: return false
        val me = ComponentName(this, CaptureListener::class.java).flattenToString()
        return enabled.split(":").any { it == me }
    }

    private fun rebindListener() {
        try {
            NotificationListenerService.requestRebind(ComponentName(this, CaptureListener::class.java))
        } catch (_: Exception) {
        }
    }
}
