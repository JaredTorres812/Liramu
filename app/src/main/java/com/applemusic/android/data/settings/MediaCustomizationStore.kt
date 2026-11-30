package com.applemusic.android.data.settings

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Personalización local guardada por el usuario para un artista o álbum/playlist:
 * - Foto de perfil / portada (imagen o PNG)
 * - Diseño de título en PNG (logo personalizado)
 * - Nombre personalizado en texto
 * - Video de portada o perfil (MP4 local en bucle silencioso)
 */
data class MediaCustomOverride(
    val customTitle: String? = null,
    val customTitleImagePath: String? = null,
    val customArtworkPath: String? = null,
    val customMotionVideoPath: String? = null
) {
    val hasAny: Boolean
        get() = !customTitle.isNullOrBlank() ||
            !customTitleImagePath.isNullOrBlank() ||
            !customArtworkPath.isNullOrBlank() ||
            !customMotionVideoPath.isNullOrBlank()

    fun validOnly(): MediaCustomOverride = copy(
        customTitle = customTitle?.trim()?.takeIf { it.isNotBlank() },
        customTitleImagePath = customTitleImagePath?.takeIf { it.isNotBlank() && File(it).exists() },
        customArtworkPath = customArtworkPath?.takeIf { it.isNotBlank() && File(it).exists() },
        customMotionVideoPath = customMotionVideoPath?.takeIf { it.isNotBlank() && File(it).exists() }
    )
}

/**
 * Almacén persistente (SharedPreferences + copia local en `filesDir/custom_media`) para las
 * personalizaciones de artistas y álbumes, con reactividad inmediata en toda la UI y restablecimiento
 * completo al original.
 */
object MediaCustomizationStore {
    private const val PREFS_NAME = "am_media_customizations"
    private const val DIR_NAME = "custom_media"

    @Volatile
    private var initialized = false
    private val _overrides = MutableStateFlow<Map<String, MediaCustomOverride>>(emptyMap())
    val overrides: StateFlow<Map<String, MediaCustomOverride>> = _overrides.asStateFlow()

    fun ensureLoaded(context: Context): StateFlow<Map<String, MediaCustomOverride>> {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    val loaded = mutableMapOf<String, MediaCustomOverride>()
                    for ((key, raw) in prefs.all) {
                        val jsonStr = raw as? String ?: continue
                        parse(jsonStr)?.validOnly()?.takeIf { it.hasAny }?.let { loaded[key] = it }
                    }
                    _overrides.value = loaded
                    initialized = true
                }
            }
        }
        return overrides
    }

    fun artistKey(artistId: String): String = "artist_${artistId.trim()}"

    fun albumKey(albumId: String): String = "album_${albumId.trim()}"

    fun resolveArtist(map: Map<String, MediaCustomOverride>, artistId: String?): MediaCustomOverride? {
        val id = artistId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return map[artistKey(id)]?.validOnly()?.takeIf { it.hasAny }
    }

    fun resolveAlbum(
        map: Map<String, MediaCustomOverride>,
        albumId: String?,
        catalogId: String? = null
    ): MediaCustomOverride? {
        val primary = albumId?.trim()?.takeIf { it.isNotBlank() }
        val catalog = catalogId?.trim()?.takeIf { it.isNotBlank() }
        val hit = primary?.let { map[albumKey(it)] } ?: catalog?.let { map[albumKey(it)] }
        return hit?.validOnly()?.takeIf { it.hasAny }
    }

    /** Copia un archivo elegido desde el selector de Android a almacenamiento interno persistente. */
    suspend fun importMediaUri(
        context: Context,
        key: String,
        slot: String,
        uri: Uri,
        fallbackExt: String
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val app = context.applicationContext
            val dir = File(app.filesDir, DIR_NAME).apply { mkdirs() }
            val mime = app.contentResolver.getType(uri)
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
                ?.takeIf { it.isNotBlank() }
                ?: fallbackExt
            val safeKey = key.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val stamp = System.currentTimeMillis()
            val outFile = File(dir, "${safeKey}_${slot}_${stamp}.$ext")
            app.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            } ?: return@runCatching null
            if (outFile.length() <= 0L) {
                outFile.delete()
                return@runCatching null
            }
            outFile.absolutePath
        }.getOrNull()
    }

    fun save(context: Context, key: String, override: MediaCustomOverride) {
        ensureLoaded(context)
        val clean = override.validOnly()
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val previous = _overrides.value[key]

        // Borrar archivos viejos reemplazados para no acumular basura en disco
        cleanupReplacedFile(previous?.customArtworkPath, clean.customArtworkPath)
        cleanupReplacedFile(previous?.customTitleImagePath, clean.customTitleImagePath)
        cleanupReplacedFile(previous?.customMotionVideoPath, clean.customMotionVideoPath)

        val updated = _overrides.value.toMutableMap()
        if (!clean.hasAny) {
            prefs.edit().remove(key).apply()
            updated.remove(key)
        } else {
            prefs.edit().putString(key, serialize(clean)).apply()
            updated[key] = clean
        }
        _overrides.value = updated
    }

    fun reset(context: Context, key: String) {
        save(context, key, MediaCustomOverride())
    }

    private fun cleanupReplacedFile(oldPath: String?, newPath: String?) {
        if (!oldPath.isNullOrBlank() && oldPath != newPath) {
            runCatching { File(oldPath).delete() }
        }
    }

    private fun serialize(o: MediaCustomOverride): String = JSONObject().apply {
        o.customTitle?.let { put("title", it) }
        o.customTitleImagePath?.let { put("titleImg", it) }
        o.customArtworkPath?.let { put("art", it) }
        o.customMotionVideoPath?.let { put("video", it) }
    }.toString()

    private fun parse(raw: String): MediaCustomOverride? = runCatching {
        val obj = JSONObject(raw)
        MediaCustomOverride(
            customTitle = obj.optString("title").takeIf { it.isNotBlank() },
            customTitleImagePath = obj.optString("titleImg").takeIf { it.isNotBlank() },
            customArtworkPath = obj.optString("art").takeIf { it.isNotBlank() },
            customMotionVideoPath = obj.optString("video").takeIf { it.isNotBlank() }
        )
    }.getOrNull()
}
