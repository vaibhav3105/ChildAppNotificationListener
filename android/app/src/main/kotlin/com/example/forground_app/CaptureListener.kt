package com.example.forground_app

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Bound by Android once Notification Access is granted; it keeps running without the app
 * being open and comes back after reboot. Replaces the old Flutter background isolate
 * (flutter_foreground_task + notification_listener_service), which could die silently.
 */
class CaptureListener : NotificationListenerService() {

    override fun onListenerConnected() {
        StatusStore.listener(this, true)
        RulesSync.ensureStarted(this)
    }

    override fun onListenerDisconnected() {
        StatusStore.listener(this, false)
        // Ask Android to reconnect us (e.g. after an app update).
        try {
            requestRebind(ComponentName(this, CaptureListener::class.java))
        } catch (e: Exception) {
            Log.w(StatusStore.TAG, "requestRebind failed", e)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            handle(sbn)
        } catch (t: Throwable) {
            // Never let one odd notification stop capturing.
            StatusStore.error(this, "Capture error: ${t.message}", t)
        }
    }

    // Swiping/dismissing a notification must never create an entry (old duplicate bug).
    override fun onNotificationRemoved(sbn: StatusBarNotification) {}

    private fun handle(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return
        val n = sbn.notification ?: return
        // Group summaries repeat the real message; ongoing ones are "app is working" notices.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return

        val rules = RulesSync.current(this)
        if (rules == null) {
            // Rules still loading (e.g. right after reboot): hold it and check once they arrive.
            RulesSync.queue(Candidate(pkg, title, text, sbn.postTime))
            return
        }
        if (RuleMatcher.firstMatch(rules, pkg, title, text) == null) return

        Log.i(StatusStore.TAG, "matched rule for $pkg: '$title'")
        MessageWriter.write(this, pkg, title, text, sbn.postTime)
    }
}
