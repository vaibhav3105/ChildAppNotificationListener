package com.example.forground_app

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

/** One parent rule, in the format the parent app already stores in users/{uid}.rules. */
data class Rule(val packageName: String, val from: String, val keys: List<String>)

/** A notification that arrived before the rules finished loading. */
data class Candidate(val pkg: String, val title: String, val text: String, val postTime: Long)

object RuleMatcher {
    /**
     * Parses users/{uid}.rules. Rules without a package are skipped (they could never match,
     * and the parent screen gives no hint they're broken).
     */
    fun parse(raw: Any?): List<Rule> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val pkg = (m["packageName"] as? String)?.trim().orEmpty()
            if (pkg.isEmpty()) return@mapNotNull null
            val from = (m["title"] as? String)?.trim()?.lowercase().orEmpty()
            val keys = when (val k = m["keys"]) {
                is List<*> -> k.mapNotNull { (it as? String)?.trim()?.lowercase()?.takeIf(String::isNotEmpty) }
                is String -> k.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
                else -> emptyList()
            }
            Rule(pkg, from, keys)
        }
    }

    /**
     * Case-insensitive everywhere (old app: "otp" never matched "OTP").
     * "Message From" matches if the sender CONTAINS it (old app needed an exact match,
     * which fails for rotating sender IDs like JD-HDFCBK-S). Empty keys = everything from that app.
     */
    fun firstMatch(rules: List<Rule>, pkg: String, title: String, text: String): Rule? {
        val t = title.lowercase()
        val body = text.lowercase()
        return rules.firstOrNull { r ->
            r.packageName.equals(pkg, ignoreCase = true) &&
                (r.from.isEmpty() || t.contains(r.from)) &&
                (r.keys.isEmpty() || r.keys.any { body.contains(it) })
        }
    }
}

/**
 * Keeps the parent's rules in memory, live. Follows the Firebase sign-in: when signed in it
 * listens to users/{uid}; when signed out it clears the rules and reports it.
 */
object RulesSync {
    @Volatile private var rules: List<Rule>? = null
    private var registration: ListenerRegistration? = null
    private var authListener: FirebaseAuth.AuthStateListener? = null
    private val pending = mutableListOf<Candidate>()

    @Synchronized
    fun ensureStarted(ctx: Context) {
        if (authListener != null) return
        val app = ctx.applicationContext
        val l = FirebaseAuth.AuthStateListener { a -> onAuth(app, a.currentUser?.uid) }
        authListener = l
        FirebaseAuth.getInstance().addAuthStateListener(l) // fires once immediately
    }

    @Synchronized
    fun restart(ctx: Context) {
        authListener?.let { FirebaseAuth.getInstance().removeAuthStateListener(it) }
        authListener = null
        registration?.remove()
        registration = null
        rules = null
        ensureStarted(ctx)
    }

    /** Returns the rules, or null if they haven't loaded yet (caller queues the notification). */
    fun current(ctx: Context): List<Rule>? {
        ensureStarted(ctx)
        return rules
    }

    @Synchronized
    fun queue(c: Candidate) {
        if (pending.size < 50) pending.add(c)
    }

    @Synchronized
    private fun onAuth(ctx: Context, uid: String?) {
        registration?.remove()
        registration = null
        if (uid == null) {
            rules = emptyList()
            StatusStore.signedIn(ctx, false)
            StatusStore.error(ctx, "Signed out of Firebase. Open the Child app and sign in.")
            return
        }
        StatusStore.signedIn(ctx, true)
        registration = FirebaseFirestore.getInstance().collection("users").document(uid)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    StatusStore.error(ctx, "Couldn't load rules: ${err.message}", err)
                    return@addSnapshotListener
                }
                val loaded = RuleMatcher.parse(snap?.get("rules"))
                rules = loaded
                StatusStore.rulesLoaded(ctx, loaded.size)
                drainPending(ctx, loaded)
            }
    }

    private fun drainPending(ctx: Context, loaded: List<Rule>) {
        val waiting = synchronized(this) { pending.toList().also { pending.clear() } }
        for (c in waiting) {
            if (RuleMatcher.firstMatch(loaded, c.pkg, c.title, c.text) != null) {
                MessageWriter.write(ctx, c.pkg, c.title, c.text, c.postTime)
            }
        }
    }
}
