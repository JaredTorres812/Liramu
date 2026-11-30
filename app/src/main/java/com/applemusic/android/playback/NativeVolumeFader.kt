package com.applemusic.android.playback

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.SystemClock
import kotlin.math.roundToInt

/**
 * Crossfade para el motor nativo de Apple Music.
 *
 * El `MediaPlayerController` del SDK no expone volumen ni sesión de audio, así que el desvanecido se hace
 * con el volumen multimedia del sistema: baja al final de la canción, salta a la siguiente y vuelve a subir
 * hasta el nivel original. Se guarda el nivel original para restaurarlo aunque la app se cierre a media
 * transición, y si el usuario mueve el volumen durante el fundido se respeta su cambio.
 */
internal class NativeVolumeFader(context: Context, private val handler: Handler) {

    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val prefs = context.applicationContext.getSharedPreferences("am_native_fader", Context.MODE_PRIVATE)

    private var originalIndex = -1
    private var lastSetIndex = -1
    private var runner: Runnable? = null

    val isFading: Boolean get() = runner != null

    init {
        // Si la app se cerró a media transición, devolver el volumen a como estaba.
        val saved = prefs.getInt(KEY_ORIGINAL, -1)
        if (saved >= 0) {
            runCatching { audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, saved, 0) }
            prefs.edit().remove(KEY_ORIGINAL).apply()
        }
    }

    /** `false` con volumen fijo, silenciado (p. ej. Chromecast reproduciendo en la TV) o ya en 0. */
    fun canFade(): Boolean {
        val am = audioManager ?: return false
        if (isFading) return true
        return runCatching {
            !am.isVolumeFixed &&
                !am.isStreamMute(AudioManager.STREAM_MUSIC) &&
                am.getStreamVolume(AudioManager.STREAM_MUSIC) > 0
        }.getOrDefault(false)
    }

    /** Baja el volumen hasta 0 en [durationMs] y luego llama a [onFadedOut] (aquí se salta a la siguiente). */
    fun fadeOut(durationMs: Long, onFadedOut: () -> Unit) {
        val am = audioManager ?: run { onFadedOut(); return }
        cancelRunner()
        val current = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0)
        if (originalIndex < 0) {
            originalIndex = current
            prefs.edit().putInt(KEY_ORIGINAL, originalIndex).apply()
        }
        val from = current
        lastSetIndex = from
        val start = SystemClock.elapsedRealtime()
        val total = durationMs.coerceAtLeast(300L)
        val r = object : Runnable {
            override fun run() {
                if (userChangedVolume()) {
                    // El usuario movió el volumen: se respeta y se termina la transición sin tocar más.
                    forgetOriginal()
                    runner = null
                    onFadedOut()
                    return
                }
                val t = ((SystemClock.elapsedRealtime() - start).toFloat() / total).coerceIn(0f, 1f)
                // Curva coseno suave (tipo Apple Music) para transición musical sin cortes bruscos.
                val eased = ((1.0 - kotlin.math.cos(t.toDouble() * Math.PI)) * 0.5).toFloat()
                setIndex((from * (1f - eased)).roundToInt())
                if (t >= 1f) {
                    runner = null
                    onFadedOut()
                } else {
                    handler.postDelayed(this, STEP_MS)
                }
            }
        }
        runner = r
        handler.post(r)
    }

    /** Sube el volumen desde el nivel actual hasta el original en [durationMs]. */
    fun fadeIn(durationMs: Long) {
        val am = audioManager ?: return
        val target = originalIndex
        if (target < 0) return
        cancelRunner()
        val from = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0)
        lastSetIndex = from
        val start = SystemClock.elapsedRealtime()
        val total = durationMs.coerceAtLeast(300L)
        val r = object : Runnable {
            override fun run() {
                if (userChangedVolume()) {
                    forgetOriginal()
                    runner = null
                    return
                }
                val t = ((SystemClock.elapsedRealtime() - start).toFloat() / total).coerceIn(0f, 1f)
                val eased = ((1.0 - kotlin.math.cos(t.toDouble() * Math.PI)) * 0.5).toFloat()
                setIndex((from + (target - from) * eased).roundToInt())
                if (t >= 1f) {
                    runner = null
                    forgetOriginal()
                } else {
                    handler.postDelayed(this, STEP_MS)
                }
            }
        }
        runner = r
        handler.post(r)
    }

    /** Pausa, salto manual, búsqueda, etc.: corta la transición y deja el volumen como estaba. */
    fun cancelAndRestore() {
        cancelRunner()
        val target = originalIndex
        if (target >= 0) {
            runCatching { audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
        }
        forgetOriginal()
    }

    private fun setIndex(index: Int) {
        val am = audioManager ?: return
        val max = runCatching { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(index)
        val safe = index.coerceIn(0, max)
        if (safe != lastSetIndex) {
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, safe, 0) }
        }
        lastSetIndex = safe
    }

    private fun userChangedVolume(): Boolean {
        val am = audioManager ?: return false
        val now = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(lastSetIndex)
        return lastSetIndex >= 0 && now != lastSetIndex
    }

    private fun cancelRunner() {
        runner?.let { handler.removeCallbacks(it) }
        runner = null
    }

    private fun forgetOriginal() {
        originalIndex = -1
        lastSetIndex = -1
        prefs.edit().remove(KEY_ORIGINAL).apply()
    }

    private companion object {
        const val KEY_ORIGINAL = "original_index"
        const val STEP_MS = 40L
    }
}
