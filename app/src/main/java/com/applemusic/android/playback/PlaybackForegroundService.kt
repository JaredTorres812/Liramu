package com.applemusic.android.playback

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Servicio en primer plano de tipo `mediaPlayback` mientras suena música (como Apple Music / Spotify).
 *
 * Sin él, con la pantalla apagada o la app en segundo plano Android trata la app como "en caché":
 * le restringe red y CPU (Doze, ahorro de batería, congelador de apps) y el streaming se corta y vuelve.
 * El servicio usa la misma notificación multimedia que ya publica [PlaybackMediaSessionBridge].
 */
class PlaybackForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = latestNotification
        if (notification == null) {
            // No debería pasar (solo se inicia con notificación lista); sin notificación no hay primer plano.
            stopSelf()
            return START_NOT_STICKY
        }
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(notificationId, notification)
            }
        }.onFailure { Log.w(TAG, "startForeground falló: ${it.message}") }.isSuccess
        if (!ok || !shouldBeForeground) {
            leaveForeground()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun leaveForeground() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_DETACH)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(false)
            }
        }
        stopSelf()
    }

    companion object {
        private const val TAG = "PlaybackFgService"

        @Volatile
        private var instance: PlaybackForegroundService? = null

        @Volatile
        private var latestNotification: Notification? = null

        @Volatile
        private var notificationId: Int = 0

        @Volatile
        private var shouldBeForeground = false

        /** Reproduciendo: entra (o sigue) en primer plano con [notification]. */
        fun enter(context: Context, id: Int, notification: Notification) {
            latestNotification = notification
            notificationId = id
            shouldBeForeground = true
            if (instance != null) return
            runCatching {
                ContextCompat.startForegroundService(
                    context.applicationContext,
                    Intent(context.applicationContext, PlaybackForegroundService::class.java)
                )
            }.onFailure {
                // Android 12+ puede negar el inicio desde segundo plano; la notificación normal sigue mostrándose.
                Log.w(TAG, "No se pudo iniciar el servicio en primer plano: ${it.message}")
            }
        }

        /** En pausa o detenido: sale del primer plano pero deja la notificación (se puede deslizar). */
        fun exit() {
            shouldBeForeground = false
            instance?.leaveForeground()
        }
    }
}
