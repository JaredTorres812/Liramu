package com.applemusic.android.playback

import android.util.Log
import java.lang.reflect.Field

/**
 * El reproductor del SDK de MusicKit (1.1.4) trae fijo cuánto audio junta antes de sonar:
 * 5 s al empezar una canción o después de adelantar, y 10 s después de quedarse sin datos.
 * El reproductor de Android usa 2,5 s y 5 s, y para solo audio basta con menos.
 * El SDK no tiene un ajuste público para esto, así que bajamos esos dos valores en su
 * objeto interno. No toca el cifrado ni cómo se descarga el audio: solo cuándo empieza a sonar.
 *
 * Los nombres son los de MediaPlayback-release-1.1.4.aar (la app no ofusca el SDK).
 * Si el SDK cambia y algo no coincide, no se toca nada y todo sigue como antes.
 */
internal object NativeBufferTuning {
    private const val TAG = "NativeBufferTuning"
    private const val PKG = "com.apple.android.music.playback."

    /** Audio que se junta antes de sonar al empezar o al adelantar. */
    const val START_BUFFER_MS = 1_500L

    /** Audio que se junta antes de volver a sonar si se quedó sin datos. */
    const val REBUFFER_MS = 3_000L

    fun apply(controller: Any): Boolean = runCatching {
        val player = read(controller, "b", PKG + "d9")
        val exo = read(player, "c", PKG + "j9")
        val internal = read(exo, "f", PKG + "o9")
        val loadControlWrapper = read(internal, "f", PKG + "an")
        val loadControl = read(loadControlWrapper, "b", PKG + "m6")

        val startField = longField(loadControl, "e")
        val rebufferField = longField(loadControl, "f")
        val currentStartUs = startField.getLong(loadControl)
        val currentRebufferUs = rebufferField.getLong(loadControl)
        // Valores de fábrica esperados: 5 s y 10 s (en microsegundos). Si no se parecen, no tocar.
        if (currentStartUs !in 1_000_000L..20_000_000L || currentRebufferUs !in 1_000_000L..30_000_000L) {
            Log.w(TAG, "Valores inesperados ($currentStartUs, $currentRebufferUs); no se cambian")
            return false
        }
        startField.setLong(loadControl, minOf(currentStartUs, START_BUFFER_MS * 1_000L))
        rebufferField.setLong(loadControl, minOf(currentRebufferUs, REBUFFER_MS * 1_000L))
        Log.d(TAG, "Búfer de arranque ${currentStartUs / 1000} -> $START_BUFFER_MS ms, tras corte ${currentRebufferUs / 1000} -> $REBUFFER_MS ms")
        true
    }.getOrElse {
        Log.w(TAG, "No se pudo ajustar el búfer del SDK", it)
        false
    }

    private fun read(owner: Any, name: String, expectedClass: String): Any {
        val field = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }
        val value = field.get(owner) ?: error("$name es null")
        check(value.javaClass.name == expectedClass) { "$name es ${value.javaClass.name}, se esperaba $expectedClass" }
        return value
    }

    private fun longField(owner: Any, name: String): Field {
        val field = owner.javaClass.getDeclaredField(name)
        check(field.type == java.lang.Long.TYPE) { "$name no es long" }
        field.isAccessible = true
        return field
    }
}
