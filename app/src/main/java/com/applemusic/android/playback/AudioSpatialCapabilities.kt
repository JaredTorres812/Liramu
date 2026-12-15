package com.applemusic.android.playback

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.Spatializer
import android.os.Build
import android.util.Log
import com.apple.android.music.playback.model.AudioQuality
import com.apple.android.music.playback.model.DolbyAtmosState
import com.apple.android.music.playback.player.AudioConstants
import com.apple.android.music.playback.preferences.MediaPlaybackPreferences
import com.apple.android.music.util.AudioDeviceCapabilities

/** Calidad del audio estéreo (sin Atmos): Alta = AAC 256 kbps, Rápida = HE-AAC 64 kbps. */
enum class AudioQualityMode(val label: String) {
    HIGH("Alta"),
    FAST("Rápida")
}

enum class AtmosPreferenceMode(val label: String) {
    AUTOMATIC("Automático"),
    ALWAYS_ON("Siempre"),
    OFF("No")
}

data class DeviceDolbyCapabilities(
    val hasEac3JocDecoder: Boolean = false,
    val sdkReportsDolbyPlus: Boolean = false,
    val hasSpatializer: Boolean = false,
    val isSpatializerEnabled: Boolean = false,
    val hasSpatialOutputDevice: Boolean = false,
    val summaryLabel: String = "Verificando hardware…"
) {
    /**
     * El SDK de Apple solo elige la pista Dolby Atmos (E-AC-3 JOC) si el teléfono tiene ese decodificador
     * (`AudioDeviceCapabilities.isDolbyDigitalPlusAvailable()`), aunque la preferencia sea "Siempre".
     * El audio espacial de Android por sí solo no basta: sin decodificador suena en estéreo.
     */
    val isDolbyAtmosSupported: Boolean
        get() = hasEac3JocDecoder || sdkReportsDolbyPlus
}

object AudioSpatialCapabilities {
    private const val TAG = "AudioSpatialCaps"

    fun inspectDeviceCapabilities(context: Context): DeviceDolbyCapabilities {
        val sdkSupportsDdp = runCatching {
            AudioDeviceCapabilities.isDolbyDigitalPlusAvailable()
        }.getOrDefault(false)

        val hasEac3JocCodec = runCatching {
            val list = MediaCodecList(MediaCodecList.ALL_CODECS)
            list.codecInfos.any { info ->
                !info.isEncoder && info.supportedTypes.any { mime ->
                    mime.equals(MediaFormat.MIMETYPE_AUDIO_EAC3_JOC, ignoreCase = true) ||
                        mime.equals("audio/eac3-joc", ignoreCase = true)
                }
            }
        }.getOrDefault(false)

        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        var hasSpatializer = false
        var isSpatializerEnabled = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2 && am != null) {
            runCatching {
                val sp = am.spatializer
                hasSpatializer = sp.isAvailable &&
                    sp.immersiveAudioLevel != Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE
                isSpatializerEnabled = hasSpatializer && sp.isEnabled
            }
        }

        val hasSpatialOutput = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && am != null) {
            runCatching {
                val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                outputs.any { dev ->
                    val encs = dev.encodings
                    encs.any { enc ->
                        enc == AudioFormat.ENCODING_E_AC3_JOC ||
                            enc == AudioFormat.ENCODING_E_AC3 ||
                            enc == AudioFormat.ENCODING_DOLBY_TRUEHD ||
                            enc == AudioFormat.ENCODING_AC4
                    } || (isSpatializerEnabled && (
                        dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                            dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                            dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                            dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                            dev.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                        ))
                }
            }.getOrDefault(false)
        } else {
            false
        }

        val supported = hasEac3JocCodec || sdkSupportsDdp
        val summary = when {
            supported && isSpatializerEnabled ->
                "Compatible: decodificador Dolby Atmos (E-AC-3 JOC) + Audio Espacial activos"
            supported ->
                "Compatible: decodificador Dolby Atmos (E-AC-3 JOC)"
            isSpatializerEnabled ->
                "Audio Espacial activo, pero sin decodificador Dolby Atmos: suena en estéreo"
            else ->
                "Sin decodificador Dolby Atmos: suena en estéreo"
        }

        return DeviceDolbyCapabilities(
            hasEac3JocDecoder = hasEac3JocCodec,
            sdkReportsDolbyPlus = sdkSupportsDdp,
            hasSpatializer = hasSpatializer,
            isSpatializerEnabled = isSpatializerEnabled,
            hasSpatialOutputDevice = hasSpatialOutput,
            summaryLabel = summary
        ).also {
            Log.d(
                TAG,
                "Dolby caps: supported=$supported eac3joc=$hasEac3JocCodec sdkDdp=$sdkSupportsDdp spatial=$hasSpatializer/$isSpatializerEnabled out=$hasSpatialOutput"
            )
        }
    }

    /**
     * Configura `MediaPlaybackPreferences` del SDK oficial de Apple (`MediaPlayback-release-1.1.4.aar`)
     * para reproducir Dolby Atmos (`E-AC-3 JOC`). Lossless queda desactivado a propósito.
     *
     * Atmos se controla solo con `DolbyAtmosState`. La calidad por red se deja SIEMPRE en `HIGH_QUALITY`:
     * el SDK usa esa calidad para elegir la pista estéreo (canciones sin Atmos o teléfonos sin decodificador),
     * y con `DOLBY_ATMOS` ahí la bajaba a la pista AAC más básica. Se deja activo el cambio de bitrate del
     * SDK para que la canción empiece con lo que llegue primero y suba de calidad sin cortar.
     */
    fun applyNativePreferences(
        context: Context,
        atmosMode: AtmosPreferenceMode,
        caps: DeviceDolbyCapabilities = inspectDeviceCapabilities(context),
        qualityMode: AudioQualityMode = AudioQualityMode.HIGH
    ) {
        runCatching {
            val prefs = MediaPlaybackPreferences.with(context.applicationContext)
            val sdkAtmos = when (atmosMode) {
                // El SDK ya comprueba el decodificador en "Automático".
                AtmosPreferenceMode.AUTOMATIC -> DolbyAtmosState.AUTOMATIC
                // Sin decodificador el SDK nunca elige la pista Atmos; "Siempre" solo pediría de más.
                AtmosPreferenceMode.ALWAYS_ON ->
                    if (caps.isDolbyAtmosSupported) DolbyAtmosState.ALWAYS_ON else DolbyAtmosState.AUTOMATIC
                AtmosPreferenceMode.OFF -> DolbyAtmosState.OFF
            }
            prefs.setDolbyAtmosState(sdkAtmos)
            prefs.setLosslessEnabled(false)
            // HIGH_QUALITY deja al SDK usar la pista AAC 256k; HIGH_EFFICIENCY lo limita a la de 64k,
            // que baja unas 4 veces menos datos y arranca y adelanta antes con internet lento.
            val stereoQuality = when (qualityMode) {
                AudioQualityMode.HIGH -> AudioQuality.HIGH_QUALITY
                AudioQualityMode.FAST -> AudioQuality.HIGH_EFFICIENCY
            }
            prefs.setHighQualityOnCellularEnabled(qualityMode == AudioQualityMode.HIGH)
            prefs.setWifiAudioQuality(stereoQuality)
            prefs.setCellularAudioQuality(stereoQuality)
            prefs.setBitStreamSwitching(true)
            Log.d(
                TAG,
                "Applied Apple SDK prefs: quality=$qualityMode, dolby=${prefs.dolbyAtmosState}, wifi=${prefs.wifiAudioQuality}, cellular=${prefs.cellularAudioQuality}, decoder=${caps.isDolbyAtmosSupported}"
            )
        }.onFailure {
            Log.w(TAG, "No se pudo configurar MediaPlaybackPreferences", it)
        }
    }

    fun mapAudioVariantBadge(variant: Int): String? = when (variant) {
        AudioConstants.TRACK_VARIANTS_DOLBY_ATMOS -> "Dolby Atmos"
        AudioConstants.TRACK_VARIANTS_AAC_STEREO_HIGH_QUALITY -> "AAC Alta calidad"
        else -> null
    }
}
