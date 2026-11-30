package com.applemusic.android.playback

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Servicio en primer plano de tipo `mediaPlayback` mientras suena música (como Apple Music / Spotify).
 *
 * Sin él, con la pantalla apagada o la app en segundo plano Android trata la app como "en caché":
 * le restringe red y CPU (Doze, ahorro de batería, congelador de apps) y el streaming se corta y vuelve.
 * El servicio usa la misma notificación multimedia que ya publica [PlaybackMediaSessionBridge], mantiene
 * un WakeLock parcial mientras reproduce y espera un margen breve al pausar para no perder el primer plano
 * durante cambios de pista o micro-cortes de buffer en Android 12+.
 */
class PlaybackForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var lastStartId: Int = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        startRequested = false
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        startRequested = false
        val notification = latestNotification
        if (notification == null) {
            // Sin notificación disponible: detener de forma segura sin crashear.
            runCatching { stopSelfResult(startId) }
            return START_NOT_STICKY
        }
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(notificationId, notification)
            }
        }.onFailure { Log.w(TAG, "startForeground falló: ${it.message}") }.isSuccess
        if (!ok) {
            releaseWakeLock()
            runCatching { stopSelfResult(startId) }
        } else if (shouldBeForeground) {
            acquireWakeLock()
        } else {
            // Si pausó mientras arrancaba el servicio, ya cumplimos el contrato de startForeground;
            // liberar WakeLock y dejar que el temporizador de gracia (EXIT_GRACE_MS) cierre suavemente.
            releaseWakeLock()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        startRequested = false
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        runCatching {
            val wl = wakeLock ?: (getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Liramu:AudioPlayback")
                ?.apply { setReferenceCounted(false) }
                ?.also { wakeLock = it }
            if (wl != null && !wl.isHeld) {
                // Tope de seguridad de 4 horas; se renueva al cambiar de pista o reanudar.
                wl.acquire(4L * 60L * 60L * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
    }

    private fun leaveForeground() {
        releaseWakeLock()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_DETACH)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(false)
            }
        }
        runCatching {
            if (lastStartId > 0) stopSelfResult(lastStartId) else stopSelf()
        }
    }

    companion object {
        private const val TAG = "PlaybackFgService"
        private const val EXIT_GRACE_MS = 20_000L

        private val mainHandler = Handler(Looper.getMainLooper())

        @Volatile
        private var instance: PlaybackForegroundService? = null

        @Volatile
        private var startRequested: Boolean = false

        @Volatile
        private var latestNotification: Notification? = null

        @Volatile
        private var notificationId: Int = 0

        @Volatile
        private var shouldBeForeground = false

        private val pendingExitRunnable = Runnable {
            if (!shouldBeForeground) {
                instance?.leaveForeground()
            }
        }

        /** Reproduciendo o cargando buffer: entra (o sigue) en primer plano con [notification]. */
        fun enter(context: Context, id: Int, notification: Notification) {
            mainHandler.removeCallbacks(pendingExitRunnable)
            latestNotification = notification
            notificationId = id
            shouldBeForeground = true
            val running = instance
            if (running != null) {
                running.acquireWakeLock()
                return
            }
            if (startRequested) return
            startRequested = true
            val started = runCatching {
                ContextCompat.startForegroundService(
                    context.applicationContext,
                    Intent(context.applicationContext, PlaybackForegroundService::class.java)
                )
            }.onFailure {
                // Android 12+ puede negar el inicio desde segundo plano; la notificación normal sigue mostrándose.
                Log.w(TAG, "No se pudo iniciar el servicio en primer plano: ${it.message}")
            }.isSuccess
            if (!started) startRequested = false
        }

        /**
         * En pausa: libera el WakeLock de inmediato pero mantiene el servicio vivo durante [EXIT_GRACE_MS]
         * para que una reanudación rápida o una transición de pista no pierda el primer plano en segundo plano.
         */
        fun scheduleExit() {
            shouldBeForeground = false
            instance?.releaseWakeLock()
            mainHandler.removeCallbacks(pendingExitRunnable)
            mainHandler.postDelayed(pendingExitRunnable, EXIT_GRACE_MS)
        }

        /** Detenido o app liberada: sale del primer plano de inmediato pero deja la notificación deslizable. */
        fun exit() {
            shouldBeForeground = false
            mainHandler.removeCallbacks(pendingExitRunnable)
            instance?.leaveForeground()
        }
    }
}
