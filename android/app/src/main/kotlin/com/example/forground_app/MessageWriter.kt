package com.example.forground_app

import android.content.Context
import android.util.Base64
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saves a matched notification in the exact shape the existing parent app reads:
 *   data/{uid}/messages/{id} = { package, title, content (base64), time, child }
 */
object MessageWriter {
    fun write(ctx: Context, pkg: String, title: String, text: String, postTime: Long) {
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            StatusStore.error(ctx, "Not saved: signed out of Firebase. Sign in again.")
            return
        }
        val deviceId = StatusStore.deviceId(ctx)
        val millis = if (postTime > 0) postTime else System.currentTimeMillis()
        // Same format as Dart's DateTime.toString() ("2026-11-29 16:19:43.477000"),
        // which the parent filters on (by date prefix) and sorts by.
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(millis)) + "000"

        // Deterministic id: re-posted/updated notifications for the same message collapse
        // into one document instead of creating duplicates.
        val docId = md5("$deviceId|$pkg|$title|$text|${time.substring(0, 10)}")

        val data = hashMapOf(
            "package" to pkg,
            "title" to title,
            "content" to Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP),
            "time" to time,
            "child" to deviceId,
        )

        FirebaseFirestore.getInstance()
            .collection("data").document(user.uid)
            .collection("messages").document(docId)
            .set(data)
            .addOnSuccessListener { StatusStore.captured(ctx, title) }
            .addOnFailureListener { e -> StatusStore.error(ctx, "Save failed: ${e.message}", e) }
    }

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
