package com.applemusic.android.playback

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PlaybackErrorEntry(
    val id: Long,
    val timestampMs: Long,
    val category: String,
    val message: String,
    val trackTitle: String? = null
) {
    fun formattedTime(): String =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))

    fun formattedDateTime(): String =
        SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))
}

/**
 * Registro centralizado y persistente de errores de reproducción para diagnóstico en vivo
 * (banner rojo en el reproductor grande + "Historial de errores" en Configuración).
 */
object PlaybackErrorLog {
    private const val PREFS_NAME = "am_error_history"
    private const val KEY_ENTRIES = "entries_json"
    private const val MAX_ENTRIES = 60

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _entries = MutableStateFlow<List<PlaybackErrorEntry>>(emptyList())
    val entries: StateFlow<List<PlaybackErrorEntry>> = _entries.asStateFlow()

    private val _liveError = MutableStateFlow<PlaybackErrorEntry?>(null)
    val liveError: StateFlow<PlaybackErrorEntry?> = _liveError.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            _entries.value = loadFromPrefs(sp)
        }
    }

    fun record(
        category: String,
        message: String,
        trackTitle: String? = null,
        showInPlayer: Boolean = true
    ) {
        val cleanMsg = message.trim().ifBlank { "Error desconocido" }
        val now = System.currentTimeMillis()
        val entry = PlaybackErrorEntry(
            id = now * 31L + cleanMsg.hashCode(),
            timestampMs = now,
            category = category.trim().ifBlank { "Reproducción" },
            message = cleanMsg,
            trackTitle = trackTitle?.takeIf { it.isNotBlank() }
        )
        synchronized(this) {
            val updated = (listOf(entry) + _entries.value).take(MAX_ENTRIES)
            _entries.value = updated
            if (showInPlayer) {
                _liveError.value = entry
            }
            prefs?.let { saveToPrefs(it, updated) }
        }
    }

    fun dismissLiveError() {
        _liveError.value = null
    }

    fun clearHistory() {
        synchronized(this) {
            _entries.value = emptyList()
            _liveError.value = null
            prefs?.edit()?.remove(KEY_ENTRIES)?.apply()
        }
    }

    fun formatAllForCopy(): String = _entries.value.joinToString("\n") { e ->
        val track = e.trackTitle?.let { " [$it]" }.orEmpty()
        "${e.formattedDateTime()} · ${e.category}$track: ${e.message}"
    }

    private fun loadFromPrefs(sp: SharedPreferences): List<PlaybackErrorEntry> = runCatching {
        val raw = sp.getString(KEY_ENTRIES, null) ?: return emptyList()
        val arr = JSONArray(raw)
        buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    PlaybackErrorEntry(
                        id = o.optLong("id", i.toLong()),
                        timestampMs = o.optLong("ts", 0L),
                        category = o.optString("cat", "Reproducción"),
                        message = o.optString("msg", ""),
                        trackTitle = o.optString("track").takeIf { it.isNotBlank() }
                    )
                )
            }
        }.filter { it.message.isNotBlank() }
    }.getOrDefault(emptyList())

    private fun saveToPrefs(sp: SharedPreferences, list: List<PlaybackErrorEntry>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { e ->
                arr.put(
                    JSONObject().apply {
                        put("id", e.id)
                        put("ts", e.timestampMs)
                        put("cat", e.category)
                        put("msg", e.message)
                        if (!e.trackTitle.isNullOrBlank()) put("track", e.trackTitle)
                    }
                )
            }
            sp.edit().putString(KEY_ENTRIES, arr.toString()).apply()
        }
    }
}
