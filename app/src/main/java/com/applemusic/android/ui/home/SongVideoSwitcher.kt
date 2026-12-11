package com.applemusic.android.ui.home

import android.os.SystemClock
import com.applemusic.android.data.model.HomeItem
import com.applemusic.android.data.model.QueueTrackItem
import com.applemusic.android.playback.PlaybackUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Interruptor canción <-> video musical del reproductor.
 *
 * - Al pasar a video, el video arranca en el mismo minuto en que iba la canción; al volver, la canción
 *   sigue en el minuto en que iba el video (si un lado es más corto, se queda poco antes de su final).
 * - Mientras el modo video está activo, al terminar cada pista se pasa a la siguiente de la cola original
 *   (álbum, playlist…): si tiene video se reproduce el video; si no, suena la canción con su portada y,
 *   en cuanto vuelva a haber una canción con video, se regresa al video.
 */
class SongVideoSwitcher(
    private val scope: CoroutineScope,
    private val state: StateFlow<PlaybackUiState>,
    private val play: (PlayCall) -> Unit,
    private val seekTo: (Long) -> Unit,
    private val findVideo: suspend (HomeItem) -> HomeItem?
) {
    data class PlayCall(
        val item: HomeItem,
        val container: HomeItem? = null,
        val startIndex: Int = 0,
        val shuffle: Boolean = false,
        val preloadedTracks: List<HomeItem> = emptyList()
    )

    private class Session(
        val audio: PlayCall?,
        val queue: List<HomeItem>,
        var songIndex: Int,
        var showingVideo: Boolean = false,
        var videoId: String? = null,
        var videoTitle: String? = null,
        /** La canción actual se reprodujo sola (sin su álbum/playlist): el avance lo maneja este interruptor. */
        var audioAlone: Boolean = false,
        var lastCheckedSongKey: String? = null
    )

    private val _active = MutableStateFlow(false)
    /** `true` mientras el modo video está activo (viendo un video o una canción sin video dentro del modo). */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private var session: Session? = null
        set(value) {
            field = value
            _active.value = value != null
        }
    private var lastAudioCall: PlayCall? = null
    private var playToken = 0L
    private var settled = true
    private var advancing = false

    init {
        scope.launch { state.collect { onState(it) } }
    }

    /** Toda reproducción que pide el usuario fuera de este interruptor apaga el modo video. */
    fun onExternalPlay(call: PlayCall) {
        session = null
        if (!isVideo(call.item) && !isVideo(call.container)) lastAudioCall = call
    }

    /** Pasa de la canción que suena a su video, en el mismo minuto. */
    fun enterVideo(video: HomeItem) {
        val st = state.value
        val song = st.currentItem ?: return
        if (st.isVideo) return
        val queue = st.queueItems.map { it.toHomeItem() }
        val idxInQueue = st.queuePosition.takeIf { it in queue.indices && sameSong(queue[it], song) }
            ?: queue.indexOfFirst { sameSong(it, song) }
        // La última reproducción pedida solo sirve para volver al álbum/playlist si de verdad contiene esta canción.
        val audio = lastAudioCall?.takeIf { call ->
            sameSong(call.item, song) || call.preloadedTracks.any { sameSong(it, song) } ||
                (call.container != null && call.preloadedTracks.isEmpty())
        }
        val s = if (idxInQueue >= 0) {
            Session(audio = audio, queue = queue, songIndex = idxInQueue)
        } else {
            Session(audio = null, queue = listOf(song), songIndex = 0)
        }
        session = s
        startVideo(s, video, livePosition(st))
    }

    /**
     * Del video a la canción, en el mismo minuto. Si el video se abrió desde el modo video vuelve a la
     * canción dentro de su álbum/cola; si el video se abrió suelto, usa [songHint] (la canción del video).
     */
    fun backToSong(songHint: HomeItem?) {
        val st = state.value
        val pos = livePosition(st)
        val s = session
        if (s != null && s.showingVideo && s.songIndex in s.queue.indices) {
            session = null
            resumeAudio(s, s.songIndex, pos)
            return
        }
        val song = songHint ?: return
        session = null
        launchPlay(PlayCall(song), pos)
    }

    fun exitVideoMode() {
        session = null
    }

    /** `true` si el interruptor manejó el "siguiente" (estando en un video del modo video). */
    fun skipNext(): Boolean {
        val s = session ?: return false
        if (!s.showingVideo && !s.audioAlone) return false
        advance(s, +1)
        return true
    }

    fun skipPrevious(): Boolean {
        val s = session ?: return false
        if (!s.showingVideo && !s.audioAlone) return false
        if (livePosition(state.value) > 3_000L || s.songIndex <= 0) {
            seekTo(0L)
        } else {
            advance(s, -1)
        }
        return true
    }

    private fun onState(st: PlaybackUiState) {
        val s = session ?: return
        if (!settled || advancing) return
        val cur = st.currentItem ?: return
        if (s.showingVideo) {
            when {
                !st.isVideo -> session = null // empezó otra cosa por fuera (p. ej. Android Auto)
                isOtherVideo(s, cur) -> advance(s, +1) // el reproductor siguió solo con otro video
                nearEnd(st) -> advance(s, +1)
            }
            return
        }
        if (st.isVideo) {
            session = null
            return
        }
        if (s.audioAlone && nearEnd(st)) {
            advance(s, +1)
            return
        }
        // Canción dentro del modo video: si cambió de pista, ver si la nueva tiene video.
        val key = songKey(cur)
        if (key == s.lastCheckedSongKey) return
        s.lastCheckedSongKey = key
        val idx = s.queue.indexOfFirst { sameSong(it, cur) }
        s.songIndex = if (idx >= 0) idx else s.queue.size
        scope.launch {
            val video = runCatching { findVideo(cur) }.getOrNull() ?: return@launch
            val now = state.value.currentItem
            if (session === s && !s.showingVideo && now != null && songKey(now) == key) {
                startVideo(s, video, 0L)
            }
        }
    }

    private fun advance(s: Session, delta: Int) {
        if (advancing) return
        val target = s.songIndex + delta
        if (target !in s.queue.indices) {
            // Se acabó la cola original: el reproductor sigue como siempre.
            session = null
            return
        }
        advancing = true
        scope.launch {
            val track = s.queue[target]
            val video = runCatching { findVideo(track) }.getOrNull()
            advancing = false
            if (session !== s) return@launch
            s.songIndex = target
            if (video != null) {
                startVideo(s, video, 0L)
            } else {
                resumeAudio(s, target, 0L)
            }
        }
    }

    private fun startVideo(s: Session, video: HomeItem, seekMs: Long) {
        s.showingVideo = true
        s.videoId = video.id
        s.videoTitle = video.title
        s.audioAlone = false
        launchPlay(PlayCall(video), seekMs)
    }

    /** Vuelve a la canción [index] de la cola original, dentro de su álbum/playlist cuando se puede. */
    private fun resumeAudio(s: Session, index: Int, seekMs: Long) {
        val track = s.queue[index]
        s.showingVideo = false
        s.videoId = null
        s.videoTitle = null
        s.lastCheckedSongKey = songKey(track)
        val audio = s.audio
        val container = audio?.container
        val call = if (container != null && !audio.shuffle) {
            val inPreloaded = audio.preloadedTracks.indexOfFirst { sameSong(it, track) }
            PlayCall(
                item = if (inPreloaded >= 0) audio.preloadedTracks[inPreloaded] else track,
                container = container,
                startIndex = if (inPreloaded >= 0) inPreloaded else index,
                shuffle = false,
                preloadedTracks = audio.preloadedTracks
            )
        } else {
            PlayCall(track)
        }
        s.audioAlone = call.container == null
        launchPlay(call, seekMs)
    }

    private fun launchPlay(call: PlayCall, seekMs: Long) {
        val token = ++playToken
        settled = false
        play(call)
        scope.launch {
            // Esperar a que la nueva pista arranque de verdad antes de adelantarla.
            val ready = withTimeoutOrNull(20_000L) {
                state.first { !it.isBuffering && it.isPlaying && it.durationMs > 0L }
            }
            delay(400L)
            if (token != playToken) return@launch
            if (ready != null && seekMs > 1_500L) {
                val dur = state.value.durationMs
                val target = if (dur > 6_000L) seekMs.coerceAtMost(dur - 5_000L) else seekMs
                seekTo(target)
                delay(800L)
            }
            if (token == playToken) settled = true
        }
    }

    private fun isOtherVideo(s: Session, cur: HomeItem): Boolean =
        cur.id != s.videoId && cur.catalogId != s.videoId && cur.title != s.videoTitle

    private fun nearEnd(st: PlaybackUiState): Boolean =
        st.isPlaying && st.durationMs > 5_000L && livePosition(st) >= st.durationMs - 1_500L

    private fun livePosition(st: PlaybackUiState): Long {
        val extra = if (st.isPlaying && st.positionUpdatedAtElapsedMs > 0L) {
            (SystemClock.elapsedRealtime() - st.positionUpdatedAtElapsedMs).coerceIn(0L, 5_000L)
        } else 0L
        return st.positionMs + extra
    }

    private fun songKey(item: HomeItem): String = item.catalogId?.takeIf { it.isNotBlank() } ?: item.id

    private fun sameSong(a: HomeItem, b: HomeItem): Boolean {
        val ids = setOfNotNull(a.id, a.catalogId).filter { it.isNotBlank() }
        return b.id in ids || (b.catalogId != null && b.catalogId in ids)
    }

    private fun isVideo(item: HomeItem?): Boolean {
        val t = item?.type?.lowercase().orEmpty()
        return t.contains("video") || t.contains("movie")
    }

    private fun QueueTrackItem.toHomeItem(): HomeItem = HomeItem(
        id = id,
        type = type.ifBlank { "songs" },
        title = title,
        subtitle = subtitle,
        artworkUrl = artworkUrl,
        catalogId = catalogId
    )
}
