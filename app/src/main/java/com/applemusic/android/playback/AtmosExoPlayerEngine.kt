package com.applemusic.android.playback

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.ExoMediaDrm
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.MediaDrmCallback
import androidx.media3.exoplayer.drm.MediaDrmCallbackException
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ConcatenatingMediaSource2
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Motor dedicado de reproducción Dolby Atmos (E-AC-3 JOC / `ec-3`) sobre Android Media3 ExoPlayer + Widevine.
 *
 * Permite reproducir pistas reales en Dolby Atmos de Apple Music usando únicamente la sesión web
 * (`webDeveloperToken` + `webUserToken`), sin requerir una llave `.p8` de Apple Developer:
 * 1. Consulta `/v1/catalog/{sf}/songs/{id}?extend=extendedAssetUrls` para obtener `enhancedHls`.
 * 2. Selecciona la variante Dolby Atmos (`ec-3` / `audio-atmos`) del manifiesto maestro.
 * 3. Descarga el segmento de inicialización (`#EXT-X-MAP`) y corrige los `tenc.default_KID` (Apple los
 *    emite en ceros; el CDM de Android exige el `key_id` real del PSSH Widevine).
 * 4. Divide el playlist en bloque intro + bloque principal cuando hay doble `#EXT-X-KEY` Widevine y
 *    los une sin cortes con [ConcatenatingMediaSource2].
 * 5. Obtiene licencias Widevine directamente en `acquireWebPlaybackLicense` de Apple.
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
        .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LiramuAtmosResolver").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY - 1
        }
    }

    private val prefetchExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LiramuAtmosPrefetch").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }

    private val resolvedCache = ConcurrentHashMap<String, CachedAtmosStream>()
    private val noAtmosCache = ConcurrentHashMap<String, Long>()

    private data class CachedAtmosStream(
        val stream: ResolvedAtmosStream,
        val cachedAtMs: Long
    )

    private val requestSeq = AtomicLong(0L)
    private var exoPlayer: ExoPlayer? = null
    private var activeCodecBadge: String? = null
    private var isActive = false
    private var pendingSeekMs: Long = -1L

    private val cacheDir: File by lazy {
        File(appContext.cacheDir, "atmos_hls").apply { mkdirs() }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            val player = exoPlayer
            if (!isActive || player == null) return
            val state = player.playbackState
            val playing = player.isPlaying
            val buffering = state == Player.STATE_BUFFERING
            val pos = player.currentPosition.coerceAtLeast(0L)
            val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            callbacks.onPlaybackUpdate(
                isPlaying = playing,
                isBuffering = buffering,
                positionMs = pos,
                durationMs = dur,
                audioBadge = activeCodecBadge
            )
            mainHandler.postDelayed(this, if (playing) 250L else 600L)
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        // Buffer agresivo de arranque rápido (~450 ms en vez de 2500 ms por defecto) para iniciar al instante
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 45_000,
                /* bufferForPlaybackMs = */ 450,
                /* bufferForPlaybackAfterRebufferMs = */ 1_000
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
                        val target = pendingSeekMs
                        if (target > 0L) {
                            pendingSeekMs = -1L
                            player.seekTo(target)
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

    private fun emitNow(player: ExoPlayer) {
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        callbacks.onPlaybackUpdate(
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            positionMs = pos,
            durationMs = dur,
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

    /** Precarga en segundo plano el manifiesto Atmos + init parcheado de la siguiente canción en cola. */
    fun prefetchCatalogSong(
        catalogSongId: String,
        storefront: String,
        developerToken: String,
        userToken: String
    ) {
        val key = "${storefront}_$catalogSongId"
        if (getCachedResolved(key) != null) return
        val negAt = noAtmosCache[key]
        if (negAt != null && System.currentTimeMillis() - negAt < NO_ATMOS_CACHE_TTL_MS) return

        prefetchExecutor.execute {
            if (getCachedResolved(key) != null) return@execute
            val resolved = runCatching {
                resolveAtmosPlaylist(catalogSongId, storefront, developerToken, userToken)
            }.getOrNull()
            if (resolved != null) {
                resolvedCache[key] = CachedAtmosStream(resolved, System.currentTimeMillis())
            } else {
                noAtmosCache[key] = System.currentTimeMillis()
            }
        }
    }

    /**
     * Intenta resolver y reproducir la variante Dolby Atmos (`ec-3`) de [catalogSongId].
     * Si la canción no tiene pista Atmos o falla Widevine/red, invoca [Callbacks.onFallbackRequired].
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

        val key = "${storefront}_$catalogSongId"
        val negAt = noAtmosCache[key]
        if (negAt != null && System.currentTimeMillis() - negAt < NO_ATMOS_CACHE_TTL_MS) {
            stopInternal()
            callbacks.onFallbackRequired("Sin pista Dolby Atmos (caché)")
            return
        }

        // Hit inmediato en caché (0 ms de red para manifiestos e init!)
        getCachedResolved(key)?.let { cached ->
            startExoPlayback(
                songId = catalogSongId,
                resolved = cached,
                devToken = developerToken,
                userToken = userToken
            )
            return
        }

        ioExecutor.execute {
            val resolved = runCatching {
                resolveAtmosPlaylist(
                    songId = catalogSongId,
                    storefront = storefront,
                    devToken = developerToken,
                    userToken = userToken
                )
            }.onFailure {
                Log.w(TAG, "No se pudo resolver Atmos HLS para $catalogSongId: ${it.message}")
            }.getOrNull()

            if (resolved != null) {
                resolvedCache[key] = CachedAtmosStream(resolved, System.currentTimeMillis())
            } else {
                noAtmosCache[key] = System.currentTimeMillis()
            }

            mainHandler.post {
                if (requestSeq.get() != seq || !isActive) return@post
                if (resolved == null) {
                    stopInternal()
                    callbacks.onFallbackRequired("Sin pista Dolby Atmos disponible en enhancedHls")
                    return@post
                }
                startExoPlayback(
                    songId = catalogSongId,
                    resolved = resolved,
                    devToken = developerToken,
                    userToken = userToken
                )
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
            val dataSourceFactory = DefaultDataSource.Factory(appContext)

            fun buildPartSource(part: PlaylistPart): MediaSource {
                val drmCallback = AppleWidevineDrmCallback(
                    httpClient = httpClient,
                    adamId = songId,
                    psshUri = part.psshUri,
                    devToken = devToken,
                    userToken = userToken
                )
                val drmManager = DefaultDrmSessionManager.Builder()
                    .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
                    .setMultiSession(true)
                    .build(drmCallback)
                return HlsMediaSource.Factory(dataSourceFactory)
                    .setDrmSessionManagerProvider { drmManager }
                    .setAllowChunklessPreparation(true)
                    .createMediaSource(MediaItem.fromUri(Uri.fromFile(part.file)))
            }

            val mediaSource: MediaSource = if (resolved.intro != null) {
                ConcatenatingMediaSource2.Builder()
                    .useDefaultMediaSourceFactory(appContext)
                    .add(buildPartSource(resolved.intro), resolved.intro.durationMs)
                    .add(buildPartSource(resolved.main), resolved.main.durationMs)
                    .build()
            } else {
                buildPartSource(resolved.main)
            }

            activeCodecBadge = "Dolby Atmos"
            player.setMediaSource(mediaSource)
            player.prepare()
            player.playWhenReady = true
            mainHandler.removeCallbacks(pollRunnable)
            mainHandler.postDelayed(pollRunnable, 200L)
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
                player.seekTo(0L)
            }
            emitNow(player)
        }
    }

    fun seekTo(positionMs: Long) {
        mainHandler.post {
            val player = exoPlayer ?: return@post
            if (!isActive) return@post
            pendingSeekMs = -1L
            player.seekTo(positionMs.coerceAtLeast(0L))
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

    private fun resolveAtmosPlaylist(
        songId: String,
        storefront: String,
        devToken: String,
        userToken: String
    ): ResolvedAtmosStream? {
        // 1. Obtener enhancedHls del catálogo de Apple Music
        val songUrl = "https://amp-api.music.apple.com/v1/catalog/$storefront/songs/$songId?extend=extendedAssetUrls"
        val songJsonText = httpGetText(songUrl, devToken, userToken) ?: return null
        val root = JSONObject(songJsonText)
        val enhancedHlsUrl = root.optJSONArray("data")
            ?.optJSONObject(0)
            ?.optJSONObject("attributes")
            ?.optJSONObject("extendedAssetUrls")
            ?.optString("enhancedHls")
            ?.takeIf { it.isNotBlank() }
            ?: return null

        // 2. Descargar el manifiesto maestro y elegir variante ec-3 (Dolby Atmos)
        val masterText = httpGetText(enhancedHlsUrl, null, null) ?: return null
        val atmosVariantUrl = selectAtmosVariantUrl(masterText, enhancedHlsUrl) ?: return null

        // 3. Descargar media playlist de la pista ec-3
        val mediaPlaylistText = httpGetText(atmosVariantUrl, null, null) ?: return null
        val widevineUris = mediaPlaylistText.lines()
            .filter { it.startsWith("#EXT-X-KEY:") && it.contains(WIDEVINE_KEYFORMAT, ignoreCase = true) }
            .mapNotNull { ATTR_URI.find(it)?.groupValues?.get(1) }
            .distinct()
            .toList()
        if (widevineUris.isEmpty()) return null

        val kids = widevineUris.mapNotNull { extractWidevineKeyId(it) }
        if (kids.isEmpty()) return null

        // 4. Descargar init segment (#EXT-X-MAP) y parchear tenc.default_KID
        val mapMatch = EXT_X_MAP_URI_REGEX.find(mediaPlaylistText) ?: return null
        val initUrl = resolveUri(mapMatch.groupValues[1], atmosVariantUrl)
        val rawInitBytes = httpGetBytes(initUrl) ?: return null
        val patchedInitBytes = patchInitSegmentKids(rawInitBytes, kids)

        // Limpiar archivos viejos para no acumular caché
        cacheDir.listFiles()?.forEach { f ->
            if (System.currentTimeMillis() - f.lastModified() > 10 * 60_000L) f.delete()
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
                    // Conservar únicamente las llaves Widevine (eliminar FairPlay/PlayReady)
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
        // Payload protobuf inicia tras 32 bytes de cabecera PSSH (4 size + 4 'pssh' + 4 ver/flags + 16 uuid + 4 dataSize)
        val start = 32
        var i = start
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
        private const val APPLE_ORIGIN = "https://music.apple.com"
        private const val LICENSE_ENDPOINT =
            "https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/acquireWebPlaybackLicense"
        private const val WIDEVINE_KEYFORMAT = "urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"

        private val WIDEVINE_KEY_REGEX = Regex(
            """#EXT-X-KEY:[^\r\n]*URI="([^"]+)"[^\r\n]*KEYFORMAT="urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"""",
            RegexOption.IGNORE_CASE
        )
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
