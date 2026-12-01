package com.applemusic.android.playback

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.util.Base64
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DrmInitData
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.ExoMediaDrm
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.MediaDrmCallback
import androidx.media3.exoplayer.drm.MediaDrmCallbackException
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Motor dedicado de reproducción Dolby Atmos (E-AC-3 JOC / `ec-3`) sobre Android Media3 ExoPlayer + Widevine.
 *
 * Optimizado para arranque inmediato:
 * - Usa `player.setMediaSources(listOf(intro, main))` (no bloqueante) en lugar de `ConcatenatingMediaSource2`:
 *   el audio empieza en cuanto el bloque intro (~30 s) está listo, mientras la licencia y segmentos del
 *   bloque principal se preparan en segundo plano sin demorar el inicio.
 * - Buffer inicial agresivo (`bufferForPlaybackMs = 150 ms`) + `allowChunklessPreparation(true)`.
 * - Caché en memoria de manifiestos resueltos, URLs `enhancedHls` en lote (`?ids=...`) y caché negativa
 *   para pistas sin Atmos (fallback instantáneo a WebView sin bajar el master `.m3u8`).
 * - Carga instantánea al tocar: las canciones visibles (álbum/playlist abierta y próximas en cola) se
 *   resuelven en paralelo ANTES del toque y su primer segmento de audio queda en caché de disco
 *   ([SimpleCache]); si el usuario toca una canción que aún se está precargando, se reutiliza esa misma
 *   resolución en curso en vez de empezar de cero.
 * - ExoPlayer descarga los segmentos con el mismo [OkHttpClient] (conexiones TLS ya abiertas y reutilizadas).
 * - Licencia Widevine anticipada: para las canciones precargadas (y para la tocada, en cuanto se conoce su
 *   PSSH) se abre la sesión DRM y se pide la licencia ANTES de que ExoPlayer la necesite, en el mismo
 *   [DefaultDrmSessionManager] que luego usa el reproductor, que reutiliza esa sesión ya con llaves.
 */
@OptIn(UnstableApi::class)
class AtmosExoPlayerEngine(
    private val appContext: Context,
    private val mainHandler: Handler,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onPlaybackUpdate(
            isPlaying: Boolean,
            isBuffering: Boolean,
            positionMs: Long,
            durationMs: Long,
            audioBadge: String?
        )
        fun onTrackEnded()
        fun onFallbackRequired(reason: String)
    }

    private val httpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS)
        .build()

    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LiramuAtmosResolver").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY - 1
        }
    }

    private val prefetchExecutor = Executors.newFixedThreadPool(3) { r ->
        Thread(r, "LiramuAtmosPrefetch").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }

    private val resolvedCache = ConcurrentHashMap<String, CachedAtmosStream>()
    private val enhancedUrlCache = ConcurrentHashMap<String, String>()
    private val noAtmosCache = ConcurrentHashMap<String, Long>()
    /** Resoluciones en curso: un toque sobre una canción que se está precargando se une a esta tarea. */
    private val inflight = ConcurrentHashMap<String, CompletableFuture<ResolvedAtmosStream?>>()
    /** Canciones que el usuario acaba de tocar: su licencia se pide en cuanto se conoce el PSSH. */
    private val tapRequested: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Gestores DRM con la licencia ya pedida (clave = "songId|psshUri"). */
    private class WarmDrm(val manager: DefaultDrmSessionManager, val createdAtMs: Long) {
        @Volatile var prepared = false
        @Volatile var ref: DrmSessionManager.DrmSessionReference? = null
    }
    private val warmDrm = ConcurrentHashMap<String, WarmDrm>()

    /** Primeros segmentos ya calentados en caché de disco (clave = URL#offset). */
    private val warmedSegments = ConcurrentHashMap<String, Boolean>()

    /** Fuente de datos compartida: OkHttp (pool de conexiones caliente) + caché de disco de segmentos. */
    private val mediaDataSourceFactory: DataSource.Factory by lazy {
        val upstream = DefaultDataSource.Factory(appContext, OkHttpDataSource.Factory(httpClient))
        CacheDataSource.Factory()
            .setCache(sharedMediaCache(appContext))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    private data class CachedAtmosStream(
        val stream: ResolvedAtmosStream,
        val cachedAtMs: Long
    )

    private val requestSeq = AtomicLong(0L)
    private var exoPlayer: ExoPlayer? = null
    private var activeCodecBadge: String? = null
    private var isActive = false
    private var pendingSeekMs: Long = -1L

    // Duraciones de los segmentos divididos (intro + main) para exponer una línea de tiempo continua única
    private var activeHasIntro = false
    private var activeIntroDurationMs = 0L
    private var activeTotalDurationMs = 0L

    private val cacheDir: File by lazy {
        File(appContext.cacheDir, "atmos_hls").apply { mkdirs() }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            val player = exoPlayer
            if (!isActive || player == null) return
            emitNow(player)
            mainHandler.postDelayed(this, if (player.isPlaying) 200L else 500L)
        }
    }

    /** Precalienta la instancia de ExoPlayer en el hilo principal para eliminar latencia en la primera canción. */
    fun prewarm() {
        mainHandler.post { runCatching { ensurePlayer() } }
        // Abrir de antemano las conexiones TLS (catálogo + licencia Widevine) para ahorrar el handshake al tocar.
        prefetchExecutor.execute {
            listOf("https://amp-api.music.apple.com/", "https://play.itunes.apple.com/").forEach { url ->
                runCatching {
                    httpClient.newCall(Request.Builder().url(url).head().build()).execute().close()
                }
            }
            runCatching { sharedMediaCache(appContext) }
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 12_000,
                /* maxBufferMs = */ 40_000,
                /* bufferForPlaybackMs = */ 150,
                /* bufferForPlaybackAfterRebufferMs = */ 600
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val player = ExoPlayer.Builder(appContext)
            .setLoadControl(loadControl)
            .setAudioAttributes(attrs, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                var detectedMime: String? = null
                for (group in tracks.groups) {
                    if (group.type == C.TRACK_TYPE_AUDIO && group.isSelected) {
                        for (i in 0 until group.length) {
                            if (group.isTrackSelected(i)) {
                                detectedMime = group.getTrackFormat(i).sampleMimeType
                                break
                            }
                        }
                    }
                }
                if (detectedMime != null) {
                    val isAtmos = detectedMime.equals(MimeTypes.AUDIO_E_AC3_JOC, ignoreCase = true) ||
                        detectedMime.equals(MimeTypes.AUDIO_E_AC3, ignoreCase = true) ||
                        detectedMime.equals(MimeTypes.AUDIO_AC3, ignoreCase = true)
                    activeCodecBadge = if (isAtmos) "Dolby Atmos" else "AAC Alta calidad"
                    Log.d(TAG, "ExoPlayer active audio track mime=$detectedMime badge=$activeCodecBadge")
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (!isActive) return
                when (playbackState) {
                    Player.STATE_READY -> {
                        // Refinar la duración real de la ventana actual si ExoPlayer la conoce con más precisión
                        if (activeHasIntro && player.currentMediaItemIndex == 0) {
                            val realIntro = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                            if (realIntro != null) {
                                val delta = realIntro - activeIntroDurationMs
                                activeIntroDurationMs = realIntro
                                activeTotalDurationMs = (activeTotalDurationMs + delta).coerceAtLeast(realIntro)
                            }
                        }
                        val target = pendingSeekMs
                        if (target > 0L) {
                            pendingSeekMs = -1L
                            seekCombined(player, target)
                        }
                        emitNow(player)
                    }
                    Player.STATE_ENDED -> {
                        mainHandler.removeCallbacks(pollRunnable)
                        callbacks.onTrackEnded()
                    }
                    Player.STATE_BUFFERING -> emitNow(player)
                    else -> Unit
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isActive) return
                emitNow(player)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!isActive) return
                Log.w(TAG, "Atmos ExoPlayer error (${error.errorCodeName}): ${error.message}", error)
                stopInternal()
                callbacks.onFallbackRequired("ExoPlayer ${error.errorCodeName}: ${error.cause?.message ?: error.message}")
            }
        })
        exoPlayer = player
        return player
    }

    private fun computeCombinedPositionMs(player: ExoPlayer): Long {
        val raw = player.currentPosition.coerceAtLeast(0L)
        return if (activeHasIntro && player.currentMediaItemIndex > 0) {
            activeIntroDurationMs + raw
        } else {
            raw
        }
    }

    private fun computeCombinedDurationMs(player: ExoPlayer): Long {
        if (activeTotalDurationMs > 0L) return activeTotalDurationMs
        return player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
    }

    private fun seekCombined(player: ExoPlayer, positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        if (activeHasIntro && player.mediaItemCount >= 2) {
            if (target < activeIntroDurationMs) {
                player.seekTo(0, target)
            } else {
                player.seekTo(1, (target - activeIntroDurationMs).coerceAtLeast(0L))
            }
        } else {
            player.seekTo(target)
        }
    }

    private fun emitNow(player: ExoPlayer) {
        callbacks.onPlaybackUpdate(
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            positionMs = computeCombinedPositionMs(player),
            durationMs = computeCombinedDurationMs(player),
            audioBadge = activeCodecBadge
        )
    }

    private fun getCachedResolved(cacheKey: String): ResolvedAtmosStream? {
        val entry = resolvedCache[cacheKey] ?: return null
        val age = System.currentTimeMillis() - entry.cachedAtMs
        val filesExist = entry.stream.main.file.exists() && (entry.stream.intro == null || entry.stream.intro.file.exists())
        if (age > RESOLVED_CACHE_TTL_MS || !filesExist) {
            resolvedCache.remove(cacheKey)
            return null
        }
        return entry.stream
    }

    private fun isNegativeCached(key: String): Boolean {
        val negAt = noAtmosCache[key] ?: return false
        if (System.currentTimeMillis() - negAt < NO_ATMOS_CACHE_TTL_MS) return true
        noAtmosCache.remove(key, negAt)
        return false
    }

    /**
     * Devuelve la resolución Atmos de [songId]: inmediata si está en caché, la tarea en curso si ya se está
     * precargando (sin duplicar peticiones) o una nueva tarea en [executor].
     * El resultado `null` significa "la canción no tiene Dolby Atmos"; un error de red NO se cachea como negativo.
     */
    private fun resolveAsync(
        songId: String,
        storefront: String,
        devToken: String,
        userToken: String,
        executor: java.util.concurrent.Executor
    ): CompletableFuture<ResolvedAtmosStream?> {
        val key = "${storefront}_$songId"
        getCachedResolved(key)?.let { return CompletableFuture.completedFuture(it) }
        if (isNegativeCached(key)) return CompletableFuture.completedFuture(null)
        val fresh = CompletableFuture<ResolvedAtmosStream?>()
        inflight.putIfAbsent(key, fresh)?.let { return it }
        val task = Runnable {
            val result = runCatching {
                resolveAtmosPlaylist(songId, storefront, devToken, userToken)
            }
            result.onSuccess { resolved ->
                if (resolved != null) {
                    resolvedCache[key] = CachedAtmosStream(resolved, System.currentTimeMillis())
                } else {
                    noAtmosCache[key] = System.currentTimeMillis()
                }
            }.onFailure {
                Log.w(TAG, "No se pudo resolver Atmos HLS para $songId: ${it.message}")
            }
            inflight.remove(key, fresh)
            fresh.complete(result.getOrNull())
        }
        runCatching { executor.execute(task) }.onFailure {
            inflight.remove(key, fresh)
            fresh.complete(null)
        }
        return fresh
    }

    /**
     * Precarga en lote (`?ids=...&extend=extendedAssetUrls`) las URLs `enhancedHls` de [catalogSongIds] en UNA
     * sola petición HTTP y resuelve por completo (manifiestos + init parcheado + primer segmento en caché de
     * disco) las primeras [fullResolveCount] en paralelo, para que al tocarlas suenen al instante.
     */
    fun prefetchCatalogSongs(
        catalogSongIds: List<String>,
        storefront: String,
        developerToken: String,
        userToken: String,
        fullResolveCount: Int = 3,
        warmCount: Int = 2
    ) {
        val cleanIds = catalogSongIds
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.all(Char::isDigit) }
            .distinct()
            .take(MAX_BATCH_IDS)
        if (cleanIds.isEmpty()) return

        val missingBatch = cleanIds.filter { id ->
            val key = "${storefront}_$id"
            getCachedResolved(key) == null &&
                !enhancedUrlCache.containsKey(key) &&
                !inflight.containsKey(key) &&
                !isNegativeCached(key)
        }

        runCatching {
            prefetchExecutor.execute {
                if (missingBatch.isNotEmpty()) {
                    runCatching {
                        val batchUrl = "https://amp-api.music.apple.com/v1/catalog/$storefront/songs?ids=${missingBatch.joinToString(",")}&extend=extendedAssetUrls"
                        val jsonText = httpGetText(batchUrl, developerToken, userToken) ?: return@runCatching
                        val dataArr = JSONObject(jsonText).optJSONArray("data") ?: return@runCatching
                        for (i in 0 until dataArr.length()) {
                            val songObj = dataArr.optJSONObject(i) ?: continue
                            val sid = songObj.optString("id").takeIf { it.isNotBlank() } ?: continue
                            val attrs = songObj.optJSONObject("attributes") ?: continue
                            val key = "${storefront}_$sid"
                            if (!hasAtmosTrait(attrs)) {
                                noAtmosCache[key] = System.currentTimeMillis()
                                continue
                            }
                            val hls = attrs.optJSONObject("extendedAssetUrls")?.optString("enhancedHls").orEmpty()
                            if (hls.isNotBlank()) {
                                enhancedUrlCache[key] = hls
                            } else {
                                noAtmosCache[key] = System.currentTimeMillis()
                            }
                        }
                    }
                }
                // Resolver por completo en paralelo las primeras canciones con Atmos y calentar su primer segmento
                cleanIds
                    .filter { !isNegativeCached("${storefront}_$it") }
                    .take(fullResolveCount.coerceAtLeast(0))
                    .forEachIndexed { idx, id ->
                        resolveAsync(id, storefront, developerToken, userToken, prefetchExecutor)
                            .thenAccept { resolved ->
                                if (resolved != null && idx < warmCount) {
                                    // Las primeras quedan listas para sonar sin red: licencia + primer segmento.
                                    val firstPart = resolved.intro ?: resolved.main
                                    preacquireLicense(id, firstPart.psshUri, developerToken, userToken)
                                    runCatching { prefetchExecutor.execute { warmFirstSegment(resolved) } }
                                }
                            }
                    }
            }
        }
    }

    /**
     * Intenta resolver y reproducir la variante Dolby Atmos (`ec-3`) de [catalogSongId].
     * Si la canción no tiene pista Atmos o falla Widevine/red, invoca [Callbacks.onFallbackRequired].
     * Debe llamarse desde el hilo principal.
     */
    fun playCatalogSong(
        catalogSongId: String,
        storefront: String,
        developerToken: String,
        userToken: String,
        startPositionMs: Long = 0L
    ) {
        val seq = requestSeq.incrementAndGet()
        isActive = true
        activeCodecBadge = null
        pendingSeekMs = startPositionMs
        mainHandler.removeCallbacks(pollRunnable)

        val tapKey = "${storefront}_$catalogSongId"
        tapRequested.add(tapKey)
        val future = resolveAsync(catalogSongId, storefront, developerToken, userToken, ioExecutor)
        future.whenComplete { _, _ -> tapRequested.remove(tapKey) }

        fun handle(resolved: ResolvedAtmosStream?) {
            if (requestSeq.get() != seq || !isActive) return
            if (resolved == null) {
                stopInternal()
                callbacks.onFallbackRequired("Sin pista Dolby Atmos disponible en enhancedHls")
                return
            }
            startExoPlayback(
                songId = catalogSongId,
                resolved = resolved,
                devToken = developerToken,
                userToken = userToken
            )
        }

        // Hit inmediato en caché (0 ms de red): arrancar ya mismo, sin saltos de hilo.
        if (future.isDone) {
            handle(future.getNow(null))
            return
        }
        future.whenComplete { resolved, _ -> mainHandler.post { handle(resolved) } }
    }

    /**
     * Descarga a la caché de disco el primer segmento (cifrado) de audio para que ExoPlayer no espere red al
     * arrancar: tras el toque solo queda la petición de licencia Widevine.
     */
    private fun warmFirstSegment(resolved: ResolvedAtmosStream) {
        val playlistFile = (resolved.intro ?: resolved.main).file
        val spec = runCatching { firstSegmentDataSpec(playlistFile.readText()) }.getOrNull() ?: return
        val warmKey = "${spec.uri}#${spec.position}"
        if (warmedSegments.putIfAbsent(warmKey, true) != null) return
        runCatching {
            CacheWriter(
                mediaDataSourceFactory.createDataSource() as CacheDataSource,
                spec,
                /* temporaryBuffer = */ null,
                /* progressListener = */ null
            ).cache()
        }.onFailure {
            warmedSegments.remove(warmKey)
            Log.d(TAG, "No se pudo precalentar el primer segmento: ${it.message}")
        }
    }

    private fun firstSegmentDataSpec(playlist: String): DataSpec? {
        var byteRange: Pair<Long, Long?>? = null
        for (raw in playlist.lineSequence()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    val value = line.substringAfter(':')
                    val length = value.substringBefore('@').toLongOrNull()
                    val offset = value.substringAfter('@', "0").toLongOrNull() ?: 0L
                    if (length != null) byteRange = offset to length
                }
                line.startsWith("#") -> Unit
                line.startsWith("http://") || line.startsWith("https://") -> {
                    val builder = DataSpec.Builder().setUri(Uri.parse(line))
                    byteRange?.let { (offset, length) ->
                        builder.setPosition(offset)
                        if (length != null) builder.setLength(length)
                    }
                    return builder.build()
                }
                else -> return null
            }
        }
        return null
    }

    private fun buildDrmManager(
        songId: String,
        psshUri: String,
        devToken: String,
        userToken: String
    ): DefaultDrmSessionManager {
        val drmCallback = AppleWidevineDrmCallback(
            httpClient = httpClient,
            adamId = songId,
            psshUri = psshUri,
            devToken = devToken,
            userToken = userToken
        )
        return DefaultDrmSessionManager.Builder()
            .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
            .setMultiSession(true)
            .build(drmCallback)
    }

    /** Gestor DRM con licencia ya pedida si existe (sesión reutilizada al instante), o uno nuevo. */
    private fun obtainDrmManager(
        songId: String,
        psshUri: String,
        devToken: String,
        userToken: String
    ): DefaultDrmSessionManager {
        val warm = warmDrm["$songId|$psshUri"]
        if (warm != null && System.currentTimeMillis() - warm.createdAtMs < WARM_DRM_TTL_MS) {
            return warm.manager
        }
        return buildDrmManager(songId, psshUri, devToken, userToken)
    }

    /**
     * Pide la licencia Widevine de [psshUri] por adelantado. La sesión se abre en el hilo de reproducción de
     * ExoPlayer con un [Format] cuyos datos DRM son idénticos a los que genera el parser HLS para ese
     * `#EXT-X-KEY`, así el reproductor encuentra la sesión ya abierta (con llaves) y no espera red.
     */
    private fun preacquireLicense(songId: String, psshUri: String, devToken: String, userToken: String) {
        val key = "$songId|$psshUri"
        warmDrm[key]?.let { if (System.currentTimeMillis() - it.createdAtMs < WARM_DRM_TTL_MS) return }
        val format = runCatching { buildDrmFormat(psshUri) }.getOrNull() ?: return
        mainHandler.post {
            val player = runCatching { ensurePlayer() }.getOrNull() ?: return@post
            val looper = player.playbackLooper
            val entry = WarmDrm(buildDrmManager(songId, psshUri, devToken, userToken), System.currentTimeMillis())
            val previous = warmDrm.put(key, entry)
            previous?.let { releaseWarmDrm(it, looper) }
            Handler(looper).post {
                runCatching {
                    entry.manager.setPlayer(looper, PlayerId.UNSET)
                    entry.manager.prepare()
                    entry.prepared = true
                    entry.ref = entry.manager.preacquireSession(null, format)
                }.onFailure {
                    Log.d(TAG, "No se pudo preadquirir licencia Widevine: ${it.message}")
                    warmDrm.remove(key, entry)
                    releaseWarmDrm(entry, looper)
                }
            }
            trimWarmDrm(looper)
        }
    }

    private fun buildDrmFormat(psshUri: String): Format {
        // Igual que HlsPlaylistParser: Base64.decode(uri.substring(uri.indexOf(',')), DEFAULT)
        val psshBox = Base64.decode(psshUri.substring(psshUri.indexOf(',')), Base64.DEFAULT)
        return Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_E_AC3_JOC)
            .setDrmInitData(DrmInitData(DrmInitData.SchemeData(C.WIDEVINE_UUID, MimeTypes.VIDEO_MP4, psshBox)))
            .build()
    }

    private fun releaseWarmDrm(entry: WarmDrm, looper: android.os.Looper) {
        Handler(looper).post {
            runCatching { entry.ref?.release() }
            entry.ref = null
            if (entry.prepared) {
                entry.prepared = false
                runCatching { entry.manager.release() }
            }
        }
    }

    /** Limita las sesiones DRM abiertas (el hardware admite pocas a la vez) y descarta las caducadas. */
    private fun trimWarmDrm(looper: android.os.Looper) {
        val now = System.currentTimeMillis()
        val sorted = warmDrm.entries.sortedByDescending { it.value.createdAtMs }
        sorted.forEachIndexed { idx, (key, entry) ->
            if (idx >= MAX_WARM_DRM || now - entry.createdAtMs >= WARM_DRM_TTL_MS) {
                if (warmDrm.remove(key, entry)) releaseWarmDrm(entry, looper)
            }
        }
    }

    private fun startExoPlayback(
        songId: String,
        resolved: ResolvedAtmosStream,
        devToken: String,
        userToken: String
    ) {
        runCatching {
            val player = ensurePlayer()
            val dataSourceFactory = mediaDataSourceFactory

            fun buildPartSource(part: PlaylistPart): MediaSource {
                val drmManager = obtainDrmManager(songId, part.psshUri, devToken, userToken)
                return HlsMediaSource.Factory(dataSourceFactory)
                    .setDrmSessionManagerProvider { drmManager }
                    .setAllowChunklessPreparation(true)
                    .createMediaSource(MediaItem.fromUri(Uri.fromFile(part.file)))
            }

            activeCodecBadge = "Dolby Atmos"
            if (resolved.intro != null) {
                activeHasIntro = true
                activeIntroDurationMs = resolved.intro.durationMs
                activeTotalDurationMs = resolved.intro.durationMs + resolved.main.durationMs
                // setMediaSources NO bloquea en la preparación/licencia de `main`: `intro` suena al instante!
                player.setMediaSources(listOf(buildPartSource(resolved.intro), buildPartSource(resolved.main)))
            } else {
                activeHasIntro = false
                activeIntroDurationMs = 0L
                activeTotalDurationMs = resolved.main.durationMs
                player.setMediaSource(buildPartSource(resolved.main))
            }

            player.prepare()
            player.playWhenReady = true
            mainHandler.removeCallbacks(pollRunnable)
            mainHandler.postDelayed(pollRunnable, 150L)
        }.onFailure { err ->
            Log.w(TAG, "Fallo al iniciar ExoPlayer Atmos: ${err.message}", err)
            stopInternal()
            callbacks.onFallbackRequired("Error ExoPlayer Atmos: ${err.message}")
        }
    }

    fun setPlaying(play: Boolean) {
        mainHandler.post {
            val player = exoPlayer ?: return@post
            if (!isActive) return@post
            player.playWhenReady = play
            if (play && player.playbackState == Player.STATE_ENDED) {
                seekCombined(player, 0L)
            }
            emitNow(player)
        }
    }

    fun seekTo(positionMs: Long) {
        mainHandler.post {
            val player = exoPlayer ?: return@post
            if (!isActive) return@post
            pendingSeekMs = -1L
            seekCombined(player, positionMs)
            emitNow(player)
        }
    }

    fun setVolume(volume: Float) {
        mainHandler.post {
            exoPlayer?.volume = volume.coerceIn(0f, 1f)
        }
    }

    fun stop() {
        requestSeq.incrementAndGet()
        mainHandler.post { stopInternal() }
    }

    private fun stopInternal() {
        isActive = false
        activeCodecBadge = null
        pendingSeekMs = -1L
        activeHasIntro = false
        activeIntroDurationMs = 0L
        activeTotalDurationMs = 0L
        mainHandler.removeCallbacks(pollRunnable)
        runCatching {
            exoPlayer?.playWhenReady = false
            exoPlayer?.stop()
            exoPlayer?.clearMediaItems()
        }
    }

    fun release() {
        stop()
        mainHandler.post {
            exoPlayer?.playbackLooper?.let { looper ->
                warmDrm.values.forEach { releaseWarmDrm(it, looper) }
            }
            warmDrm.clear()
            runCatching { exoPlayer?.release() }
            exoPlayer = null
        }
        ioExecutor.shutdownNow()
        prefetchExecutor.shutdownNow()
    }

    // ---- Resolución de enhancedHls + parcheo tenc + split de llaves Widevine ----

    private data class PlaylistPart(
        val file: File,
        val psshUri: String,
        val durationMs: Long
    )

    private data class ResolvedAtmosStream(
        val intro: PlaylistPart?,
        val main: PlaylistPart
    )

    private fun hasAtmosTrait(attrs: JSONObject): Boolean {
        val traits = attrs.optJSONArray("audioTraits") ?: return true
        if (traits.length() == 0) return true
        for (i in 0 until traits.length()) {
            val t = traits.optString(i).lowercase()
            if (t.contains("atmos") || t.contains("spatial")) return true
        }
        return false
    }

    private fun resolveAtmosPlaylist(
        songId: String,
        storefront: String,
        devToken: String,
        userToken: String
    ): ResolvedAtmosStream? {
        val key = "${storefront}_$songId"
        // 1. Obtener enhancedHls (desde caché de lote o catálogo individual)
        val enhancedHlsUrl = enhancedUrlCache[key] ?: run {
            val songUrl = "https://amp-api.music.apple.com/v1/catalog/$storefront/songs/$songId?extend=extendedAssetUrls"
            val songJsonText = httpGetText(songUrl, devToken, userToken)
                ?: throw java.io.IOException("Catálogo no disponible para $songId")
            val attrs = JSONObject(songJsonText)
                .optJSONArray("data")
                ?.optJSONObject(0)
                ?.optJSONObject("attributes")
                ?: return null
            // Salida temprana si la pista no tiene Dolby Atmos: ahorra descargar el master .m3u8
            if (!hasAtmosTrait(attrs)) return null
            val url = attrs.optJSONObject("extendedAssetUrls")
                ?.optString("enhancedHls")
                ?.takeIf { it.isNotBlank() }
                ?: return null
            enhancedUrlCache[key] = url
            url
        }

        // 2. Descargar el manifiesto maestro y elegir variante ec-3 (Dolby Atmos)
        val masterText = httpGetText(enhancedHlsUrl, null, null)
            ?: throw java.io.IOException("Master enhancedHls no disponible")
        val atmosVariantUrl = selectAtmosVariantUrl(masterText, enhancedHlsUrl) ?: return null

        // 3. Descargar media playlist de la pista ec-3
        val mediaPlaylistText = httpGetText(atmosVariantUrl, null, null)
            ?: throw java.io.IOException("Media playlist ec-3 no disponible")
        val widevineUris = mediaPlaylistText.lines()
            .filter { it.startsWith("#EXT-X-KEY:") && it.contains(WIDEVINE_KEYFORMAT, ignoreCase = true) }
            .mapNotNull { ATTR_URI.find(it)?.groupValues?.get(1) }
            .distinct()
            .toList()
        if (widevineUris.isEmpty()) return null

        val kids = widevineUris.mapNotNull { extractWidevineKeyId(it) }
        if (kids.isEmpty()) return null

        // Canción tocada: pedir la licencia YA, en paralelo con la descarga del init y la escritura de archivos.
        if (tapRequested.contains(key)) {
            val firstPsshUri = if (widevineUris.size >= 2) widevineUris[0] else widevineUris.last()
            preacquireLicense(songId, firstPsshUri, devToken, userToken)
        }

        // 4. Descargar init segment (#EXT-X-MAP) y parchear tenc.default_KID
        val mapMatch = EXT_X_MAP_URI_REGEX.find(mediaPlaylistText) ?: return null
        val initUrl = resolveUri(mapMatch.groupValues[1], atmosVariantUrl)
        val rawInitBytes = httpGetBytes(initUrl)
            ?: throw java.io.IOException("Init segment no disponible")
        val patchedInitBytes = patchInitSegmentKids(rawInitBytes, kids)

        // Limpiar archivos viejos para no acumular caché
        cacheDir.listFiles()?.forEach { f ->
            if (System.currentTimeMillis() - f.lastModified() > 15 * 60_000L) f.delete()
        }
        val tag = "${songId}_${System.currentTimeMillis()}"
        val initFile = File(cacheDir, "${tag}_init.mp4").apply { writeBytes(patchedInitBytes) }

        // 5. Reescribir media playlist: URLs absolutas, init local parcheado y solo llaves Widevine
        val rewritten = rewriteMediaPlaylist(
            content = mediaPlaylistText,
            playlistUrl = atmosVariantUrl,
            localInitUri = Uri.fromFile(initFile).toString()
        )

        // 6. Dividir por bloque de clave Widevine si hay más de una clave (intro + principal)
        val split = splitAtSecondWidevineKey(rewritten)
        return if (split.intro != null && widevineUris.size >= 2) {
            val introFile = File(cacheDir, "${tag}_intro.m3u8").apply { writeText(split.intro) }
            val mainFile = File(cacheDir, "${tag}_main.m3u8").apply { writeText(split.main) }
            ResolvedAtmosStream(
                intro = PlaylistPart(introFile, widevineUris[0], sumExtInfMs(split.intro)),
                main = PlaylistPart(mainFile, widevineUris[1], sumExtInfMs(split.main))
            )
        } else {
            val mainFile = File(cacheDir, "${tag}_main.m3u8").apply { writeText(split.main) }
            ResolvedAtmosStream(
                intro = null,
                main = PlaylistPart(mainFile, widevineUris.last(), sumExtInfMs(split.main))
            )
        }
    }

    private fun selectAtmosVariantUrl(masterText: String, masterUrl: String): String? {
        data class Candidate(val uri: String, val priority: Int, val bandwidth: Int)
        val candidates = mutableListOf<Candidate>()

        val lines = masterText.lines()
        for (i in lines.indices) {
            val line = lines[i].trim()
            if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO", ignoreCase = true)) {
                val groupId = ATTR_GROUP_ID.find(line)?.groupValues?.get(1).orEmpty()
                val channels = ATTR_CHANNELS.find(line)?.groupValues?.get(1).orEmpty()
                val uri = ATTR_URI.find(line)?.groupValues?.get(1).orEmpty()
                if (uri.isNotBlank() && isAtmosMarker(groupId, channels, "")) {
                    val isPureAtmos = groupId.contains("atmos", ignoreCase = true) &&
                        !groupId.contains("binaural", ignoreCase = true) &&
                        !groupId.contains("downmix", ignoreCase = true)
                    val prio = when {
                        isPureAtmos || channels.contains("JOC", ignoreCase = true) -> 3
                        groupId.contains("ec3", ignoreCase = true) -> 2
                        else -> 1
                    }
                    candidates += Candidate(resolveUri(uri, masterUrl), prio, 768_000)
                }
            } else if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val codecs = ATTR_CODECS.find(line)?.groupValues?.get(1).orEmpty()
                val audioGroup = ATTR_AUDIO.find(line)?.groupValues?.get(1).orEmpty()
                val bw = ATTR_BANDWIDTH.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val nextUri = lines.getOrNull(i + 1)?.trim().orEmpty()
                if (nextUri.isNotBlank() && !nextUri.startsWith("#") && isAtmosMarker(audioGroup, "", codecs)) {
                    val isPureAtmos = codecs.contains("ec-3", ignoreCase = true) &&
                        !audioGroup.contains("binaural", ignoreCase = true) &&
                        !audioGroup.contains("downmix", ignoreCase = true)
                    val prio = if (isPureAtmos) 4 else 2
                    candidates += Candidate(resolveUri(nextUri, masterUrl), prio, bw)
                }
            }
        }
        return candidates
            .sortedWith(compareByDescending<Candidate> { it.priority }.thenByDescending { it.bandwidth })
            .firstOrNull()
            ?.uri
    }

    private fun isAtmosMarker(group: String, channels: String, codecs: String): Boolean =
        codecs.contains("ec-3", ignoreCase = true) ||
            group.contains("atmos", ignoreCase = true) ||
            group.contains("ec3", ignoreCase = true) ||
            channels.contains("JOC", ignoreCase = true)

    private fun rewriteMediaPlaylist(content: String, playlistUrl: String, localInitUri: String): String {
        val out = StringBuilder(content.length)
        content.lines().forEach { rawLine ->
            val line = rawLine.trimEnd('\r')
            when {
                line.isBlank() -> Unit
                line.startsWith("#EXT-X-KEY:") -> {
                    if (line.contains(WIDEVINE_KEYFORMAT, ignoreCase = true)) {
                        out.append(line).append('\n')
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val replaced = ATTR_URI.replace(line, "URI=\"$localInitUri\"")
                    out.append(replaced).append('\n')
                }
                !line.startsWith("#") -> {
                    out.append(resolveUri(line.trim(), playlistUrl)).append('\n')
                }
                else -> {
                    out.append(line).append('\n')
                }
            }
        }
        return out.toString()
    }

    private data class SplitPlaylist(val intro: String?, val main: String)

    private fun splitAtSecondWidevineKey(content: String): SplitPlaylist {
        val lines = content.lines()
            .filter { it.isNotBlank() }
            .filterNot { it.trim() == "#EXT-X-ENDLIST" }
        val keyIndices = lines.indices.filter { lines[it].startsWith("#EXT-X-KEY:") }
        if (keyIndices.size < 2) {
            return SplitPlaylist(null, (lines + "#EXT-X-ENDLIST").joinToString("\n") + "\n")
        }
        val firstKey = keyIndices[0]
        val secondKey = keyIndices[1]
        val header = lines.subList(0, firstKey)
        val mapLines = lines.subList(firstKey, secondKey).filter { it.startsWith("#EXT-X-MAP:") }
        val intro = (header + lines.subList(firstKey, secondKey) + "#EXT-X-ENDLIST").joinToString("\n") + "\n"
        val main = (header + mapLines + lines.subList(secondKey, lines.size) + "#EXT-X-ENDLIST").joinToString("\n") + "\n"
        return SplitPlaylist(intro, main)
    }

    private fun sumExtInfMs(playlist: String): Long {
        var totalSec = 0.0
        EXT_INF_REGEX.findAll(playlist).forEach { m ->
            totalSec += m.groupValues[1].toDoubleOrNull() ?: 0.0
        }
        return (totalSec * 1000.0).toLong().coerceAtLeast(1_000L)
    }

    private fun extractWidevineKeyId(psshUri: String): ByteArray? {
        val b64 = psshUri.substringAfter("base64,", "").trim()
        if (b64.isEmpty()) return null
        val box = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
        if (box.size < 32) return null
        var i = 32
        while (i + 18 <= box.size) {
            if (box[i] == 0x12.toByte() && box[i + 1] == 0x10.toByte()) {
                return box.copyOfRange(i + 2, i + 18)
            }
            i++
        }
        return null
    }

    private fun patchInitSegmentKids(init: ByteArray, kids: List<ByteArray>): ByteArray {
        if (kids.isEmpty() || kids.any { it.size != 16 }) return init
        val out = init.copyOf()
        val marker = byteArrayOf('t'.code.toByte(), 'e'.code.toByte(), 'n'.code.toByte(), 'c'.code.toByte())
        var i = 0
        var seen = 0
        while (i <= out.size - 4) {
            if (out[i] == marker[0] && out[i + 1] == marker[1] && out[i + 2] == marker[2] && out[i + 3] == marker[3]) {
                val kidOffset = i + 4 + 8
                if (kidOffset + 16 <= out.size) {
                    kids[minOf(seen, kids.lastIndex)].copyInto(out, kidOffset)
                }
                seen++
                i += 4
            } else {
                i++
            }
        }
        return out
    }

    private fun resolveUri(value: String, baseUrl: String): String {
        if (value.startsWith("http://") || value.startsWith("https://") || value.startsWith("file://") || value.startsWith("data:")) {
            return value
        }
        return runCatching { URI(baseUrl).resolve(value).toString() }.getOrDefault(value)
    }

    private fun httpGetText(url: String, devToken: String?, userToken: String?): String? {
        val req = Request.Builder()
            .url(url)
            .header("Origin", APPLE_ORIGIN)
            .header("Referer", "$APPLE_ORIGIN/")
            .apply {
                if (!devToken.isNullOrBlank()) header("Authorization", "Bearer $devToken")
                if (!userToken.isNullOrBlank()) {
                    header("Music-User-Token", userToken)
                    header("media-user-token", userToken)
                }
            }
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }

    private fun httpGetBytes(url: String): ByteArray? {
        val req = Request.Builder().url(url).build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.bytes()
        }
    }

    private class AppleWidevineDrmCallback(
        private val httpClient: OkHttpClient,
        private val adamId: String,
        private val psshUri: String,
        private val devToken: String,
        private val userToken: String
    ) : MediaDrmCallback {

        override fun executeProvisionRequest(uuid: UUID, request: ExoMediaDrm.ProvisionRequest): ByteArray {
            val url = "${request.defaultUrl}&signedRequest=${String(request.data, Charsets.UTF_8)}"
            val httpReq = Request.Builder()
                .url(url)
                .post(ByteArray(0).toRequestBody(null))
                .build()
            return httpClient.newCall(httpReq).execute().use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                if (!resp.isSuccessful) {
                    throw MediaDrmCallbackException(
                        DataSpec(Uri.parse(url)),
                        Uri.parse(url),
                        emptyMap(),
                        0L,
                        IllegalStateException("Widevine provision HTTP ${resp.code}")
                    )
                }
                bytes
            }
        }

        override fun executeKeyRequest(uuid: UUID, request: ExoMediaDrm.KeyRequest): ByteArray {
            val challengeB64 = Base64.encodeToString(request.data, Base64.NO_WRAP)
            val bodyJson = JSONObject().apply {
                put("adamId", adamId)
                put("challenge", challengeB64)
                put("isLibrary", false)
                put("key-system", "com.widevine.alpha")
                put("uri", psshUri)
                put("user-initiated", true)
            }.toString()

            val httpReq = Request.Builder()
                .url(LICENSE_ENDPOINT)
                .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Origin", APPLE_ORIGIN)
                .header("Referer", "$APPLE_ORIGIN/")
                .header("Authorization", "Bearer $devToken")
                .header("media-user-token", userToken)
                .header("Music-User-Token", userToken)
                .header("Cookie", "media-user-token=$userToken")
                .build()

            val respText = httpClient.newCall(httpReq).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw MediaDrmCallbackException(
                        DataSpec(Uri.parse(LICENSE_ENDPOINT)),
                        Uri.parse(LICENSE_ENDPOINT),
                        emptyMap(),
                        0L,
                        IllegalStateException("Apple license HTTP ${resp.code}: ${text.take(180)}")
                    )
                }
                text
            }
            val json = JSONObject(respText)
            val licenseB64 = json.optString("license")
            if (licenseB64.isBlank()) {
                val status = json.optInt("status", -1)
                throw MediaDrmCallbackException(
                    DataSpec(Uri.parse(LICENSE_ENDPOINT)),
                    Uri.parse(LICENSE_ENDPOINT),
                    emptyMap(),
                    0L,
                    IllegalStateException("Apple license vacía (status=$status): ${respText.take(180)}")
                )
            }
            return Base64.decode(licenseB64, Base64.DEFAULT)
        }
    }

    companion object {
        private const val TAG = "AtmosExoEngine"
        private const val RESOLVED_CACHE_TTL_MS = 12 * 60_000L
        private const val NO_ATMOS_CACHE_TTL_MS = 10 * 60_000L
        private const val MAX_BATCH_IDS = 25
        private const val MAX_WARM_DRM = 4
        private const val WARM_DRM_TTL_MS = 10 * 60_000L
        private const val MEDIA_CACHE_BYTES = 150L * 1024L * 1024L

        @Volatile
        private var mediaCache: SimpleCache? = null

        /** SimpleCache solo admite una instancia por carpeta en todo el proceso. */
        private fun sharedMediaCache(context: Context): SimpleCache {
            mediaCache?.let { return it }
            return synchronized(this) {
                mediaCache ?: SimpleCache(
                    File(context.applicationContext.cacheDir, "atmos_media"),
                    LeastRecentlyUsedCacheEvictor(MEDIA_CACHE_BYTES),
                    StandaloneDatabaseProvider(context.applicationContext)
                ).also { mediaCache = it }
            }
        }
        private const val APPLE_ORIGIN = "https://music.apple.com"
        private const val LICENSE_ENDPOINT =
            "https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/acquireWebPlaybackLicense"
        private const val WIDEVINE_KEYFORMAT = "urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"

        private val EXT_X_MAP_URI_REGEX = Regex("""#EXT-X-MAP:[^\r\n]*URI="([^"]+)"""")
        private val ATTR_URI = Regex("""URI="([^"]+)"""")
        private val ATTR_GROUP_ID = Regex("""GROUP-ID="([^"]+)"""")
        private val ATTR_CHANNELS = Regex("""CHANNELS="([^"]+)"""")
        private val ATTR_CODECS = Regex("""CODECS="([^"]+)"""")
        private val ATTR_AUDIO = Regex("""AUDIO="([^"]+)"""")
        private val ATTR_BANDWIDTH = Regex("""BANDWIDTH=(\d+)""")
        private val EXT_INF_REGEX = Regex("""#EXTINF:([\d.]+)""")
    }
}
