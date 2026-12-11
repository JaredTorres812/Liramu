package com.applemusic.android.playback

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Servicio en primer plano (tipo `mediaPlayback`) que mantiene viva la app mientras suena música.
 *
 * Sin él, Android trata a la app como "en segundo plano" en cuanto se apaga la pantalla o se cambia de app:
 * le baja la prioridad de CPU (y al proceso del WebView), puede congelarla y deja dormir al Wi-Fi.
 * Eso provoca cortes y tirones en el audio en streaming. Mientras suena también se sostienen un
 * WakeLock parcial y un WifiLock, como hacen los reproductores de Android (Media3).
 */
class PlaybackForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var isForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEverything()
            return START_NOT_STICKY
        }
        // Siempre hay que llamar a startForeground tras startForegroundService, o Android cierra la app.
        goForeground()
        if (pendingStop) {
            pendingStop = false
            stopEverything()
        }
        return START_NOT_STICKY
    }

    /** Pasa (o vuelve) a primer plano con la notificación actual y sostiene los locks. */
    internal fun goForeground() {
        lastForegroundAttemptMs = SystemClock.elapsedRealtime()
        val notification = PlaybackSessionRegistry.latestNotification ?: buildFallbackNotification()
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    PlaybackMediaSessionBridge.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(PlaybackMediaSessionBridge.NOTIFICATION_ID, notification)
            }
        }.onFailure {
            // Android 12+ puede negarlo si la app está en segundo plano; la música sigue sonando igual.
            Log.w(TAG, "No se pudo pasar a primer plano", it)
        }.isSuccess
        isForeground = ok
        acquireLocks()
    }

    /** En pausa: suelta los locks y deja la notificación, pero ya sin mantener la app en primer plano. */
    internal fun onPaused() {
        releaseLocks()
        if (isForeground) {
            isForeground = false
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_DETACH)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(false)
                }
            }
        }
    }

    private fun stopEverything() {
        releaseLocks()
        isForeground = false
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        stopSelf()
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireLocks() {
        runCatching {
            val wl = wakeLock ?: (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Liramu:playback")
                .apply { setReferenceCounted(false) }
                .also { wakeLock = it }
            // Con tiempo límite por seguridad; se renueva cada vez que se reanuda la reproducción.
            wl.acquire(WAKE_LOCK_TIMEOUT_MS)
        }.onFailure { Log.w(TAG, "WakeLock no disponible", it) }
        runCatching {
            val wifi = wifiLock ?: (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .let {
                    @Suppress("DEPRECATION")
                    it.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Liramu:playback")
                }
                .apply { setReferenceCounted(false) }
                .also { wifiLock = it }
            if (!wifi.isHeld) wifi.acquire()
        }.onFailure { Log.w(TAG, "WifiLock no disponible", it) }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
    }

    private fun buildFallbackNotification(): Notification =
        Notification.Builder(this, PlaybackMediaSessionBridge.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Liramu")
            .setContentText("Reproduciendo")
            .setOnlyAlertOnce(true)
            .build()

    override fun onDestroy() {
        releaseLocks()
        if (instance === this) instance = null
        startRequested = false
        super.onDestroy()
    }

    companion object {
        private const val TAG = "PlaybackFgService"
        private const val ACTION_STOP = "com.applemusic.android.action.STOP_PLAYBACK_SERVICE"
        private const val WAKE_LOCK_TIMEOUT_MS = 3 * 60 * 60 * 1000L

        @Volatile
        private var instance: PlaybackForegroundService? = null

        @Volatile
        private var startRequested = false

        @Volatile
        private var pendingStop = false

        /** Evita reintentar startForeground cada 400 ms si Android lo niega en segundo plano. */
        @Volatile
        private var lastForegroundAttemptMs = 0L
        private const val FOREGROUND_RETRY_MS = 10_000L

        /** Llamar en el hilo principal cuando hay música sonando. */
        internal fun startOrUpdate(context: Context) {
            val svc = instance
            if (svc != null) {
                if (!svc.isForeground &&
                    SystemClock.elapsedRealtime() - lastForegroundAttemptMs > FOREGROUND_RETRY_MS
                ) {
                    svc.goForeground()
                }
                return
            }
            pendingStop = false
            if (startRequested) return
            startRequested = true
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, PlaybackForegroundService::class.java)
                )
            }.onFailure {
                startRequested = false
                Log.w(TAG, "No se pudo iniciar el servicio de reproducción", it)
            }
        }

        /** Llamar en el hilo principal cuando la música está en pausa. */
        internal fun pause() {
            instance?.onPaused()
        }

        internal fun stop() {
            val svc = instance
            if (svc != null) {
                svc.stopEverything()
            } else if (startRequested) {
                // El servicio aún no arranca: se detendrá en cuanto llegue a onStartCommand.
                pendingStop = true
            }
        }
    }
}
