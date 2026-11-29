package com.example.forground_app

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import android.util.Log

/**
 * Records what the capture pipeline is doing so the Child screen can show it.
 * Every failure lands here (and in logcat under "ChildCapture") instead of disappearing.
 */
object StatusStore {
    const val TAG = "ChildCapture"
    private const val PREFS = "capture_status"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun listener(ctx: Context, connected: Boolean) {
        Log.i(TAG, "listener connected=$connected")
        prefs(ctx).edit().putBoolean("listenerConnected", connected).apply()
    }

    fun signedIn(ctx: Context, signedIn: Boolean) {
        prefs(ctx).edit().putBoolean("signedIn", signedIn).apply()
    }

    fun rulesLoaded(ctx: Context, count: Int) {
        Log.i(TAG, "rules loaded: $count")
        prefs(ctx).edit().putInt("rulesCount", count)
            .putLong("rulesAt", System.currentTimeMillis()).apply()
    }

    fun captured(ctx: Context, title: String) {
        Log.i(TAG, "saved to Firebase: '$title'")
        prefs(ctx).edit().putString("lastCaptureTitle", title)
            .putLong("lastCaptureAt", System.currentTimeMillis()).apply()
    }

    fun error(ctx: Context, message: String, t: Throwable? = null) {
        Log.e(TAG, message, t)
        prefs(ctx).edit().putString("lastError", message)
            .putLong("lastErrorAt", System.currentTimeMillis()).apply()
    }

    fun read(ctx: Context): Map<String, Any?> {
        val p = prefs(ctx)
        return mapOf(
            "listenerConnected" to p.getBoolean("listenerConnected", false),
            "signedIn" to p.getBoolean("signedIn", false),
            "rulesCount" to p.getInt("rulesCount", 0),
            "rulesAt" to p.getLong("rulesAt", 0L),
            "lastCaptureTitle" to p.getString("lastCaptureTitle", ""),
            "lastCaptureAt" to p.getLong("lastCaptureAt", 0L),
            "lastError" to p.getString("lastError", ""),
            "lastErrorAt" to p.getLong("lastErrorAt", 0L),
        )
    }

    /** Same value the old app used (ANDROID_ID), stored in each message's "child" field. */
    @SuppressLint("HardwareIds")
    fun deviceId(ctx: Context): String =
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
}
