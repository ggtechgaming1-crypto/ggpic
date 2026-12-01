package com.ggtech.ggpic.data

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList

/**
 * Tiny SharedPreferences-backed store for the "Recent Edits" strip on Home.
 * Holds up to 12 most recent saved image URIs, newest first.
 */
object RecentEditsRepository {

    private const val PREFS = "ggpic_recent_edits"
    private const val KEY_URIS = "uris"
    private const val SEPARATOR = "\n"
    private const val MAX_ENTRIES = 12

    private val _edits: SnapshotStateList<Uri> = mutableStateListOf()
    val edits: SnapshotStateList<Uri> get() = _edits

    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val stored = prefs(context).getString(KEY_URIS, null)
        val parsed = stored
            .orEmpty()
            .split(SEPARATOR)
            .filter { it.isNotBlank() }
            .mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
        _edits.clear()
        _edits.addAll(parsed.take(MAX_ENTRIES))
    }

    fun add(context: Context, uri: Uri) {
        _edits.remove(uri)
        _edits.add(0, uri)
        while (_edits.size > MAX_ENTRIES) {
            _edits.removeAt(_edits.lastIndex)
        }
        persist(context)
    }

    fun clear(context: Context) {
        _edits.clear()
        prefs(context).edit().remove(KEY_URIS).apply()
    }

    private fun persist(context: Context) {
        prefs(context)
            .edit()
            .putString(KEY_URIS, _edits.joinToString(SEPARATOR) { it.toString() })
            .apply()
    }

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}