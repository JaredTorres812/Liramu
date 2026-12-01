package com.applemusic.android.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.applemusic.android.data.model.ArtistDetail
import com.applemusic.android.data.model.HomeItem
import com.applemusic.android.data.model.ReplayPeriodOption
import com.applemusic.android.data.model.ReplayRankedItem
import com.applemusic.android.data.model.ReplaySummary
import com.applemusic.android.data.model.SocialProfileDetail
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private val ReplayMuted = Color(0xFFB3B3BC)

/**
 * Contenedor de subpágina integrada dentro de la pestaña actual (respeta la barra de navegación y minireproductor inferiores).
 */
internal val LocalIsTopNavPage = androidx.compose.runtime.compositionLocalOf { true }

@Composable
internal fun InAppPageContainer(
    onBack: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val isTop = LocalIsTopNavPage.current
    BackHandler(enabled = isTop, onBack = onBack)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = {}
            ),
        content = content
    )
}

private data class ArtistSeeAllSection(
    val title: String,
    val items: List<HomeItem>,
    val isCircular: Boolean = false,
    val isSongs: Boolean = false,
    val isVideos: Boolean = false
)

/** Vista completa de Artista (hero, último lanzamiento, top canciones, álbumes, sencillos, playlists, videos, recopilaciones, aparece en, artistas similares y biografía). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArtistDetailDialog(
    seed: HomeItem,
    loadArtist: suspend (String) -> ArtistDetail?,
    onDismiss: () -> Unit,
    onNavigateItem: (HomeItem) -> Unit,
    onPlay: (HomeItem) -> Unit
) {
    var artist by remember(seed.id) { mutableStateOf<ArtistDetail?>(null) }
    var loading by remember(seed.id) { mutableStateOf(true) }
    var seeAllSection by remember(seed.id) { mutableStateOf<ArtistSeeAllSection?>(null) }
    var showAboutPage by remember(seed.id) { mutableStateOf(false) }
    var showCustomizeSheet by remember(seed.id) { mutableStateOf(false) }
    var extractedPhotoColor by remember(seed.id) { mutableStateOf<Color?>(null) }

    val artistContext = androidx.compose.ui.platform.LocalContext.current
    val customOverrides by com.applemusic.android.data.settings.MediaCustomizationStore
        .ensureLoaded(artistContext)
        .collectAsState()
    val canonicalArtistStorageId = artist?.id?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
        ?: seed.catalogId?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
        ?: seed.id.removePrefix("ra.a-")
    val artistCustom = remember(customOverrides, canonicalArtistStorageId, seed.id) {
        com.applemusic.android.data.settings.MediaCustomizationStore.resolveArtist(customOverrides, canonicalArtistStorageId)
            ?: com.applemusic.android.data.settings.MediaCustomizationStore.resolveArtist(customOverrides, seed.id)
    }
    val current = remember(artist, artistCustom) {
        val base = artist ?: return@remember null
        if (artistCustom == null) base
        else base.copy(
            name = artistCustom.customTitle ?: base.name,
            artworkUrl = artistCustom.customArtworkPath?.let { "file://$it" } ?: base.artworkUrl,
            heroUrl = artistCustom.customArtworkPath?.let { "file://$it" } ?: base.heroUrl,
            nameLogoUrl = artistCustom.customTitleImagePath?.let { "file://$it" } ?: base.nameLogoUrl,
            motionHeroUrl = artistCustom.customMotionVideoPath ?: base.motionHeroUrl
        )
    }
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val topHazeState = rememberHazeState()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val mediaActions = LocalMediaActionController.current
    val artistItem = remember(seed, current) {
        val canonicalId = current?.id?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
            ?: seed.catalogId?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
            ?: seed.id.removePrefix("ra.a-")
        seed.copy(
            id = canonicalId,
            title = current?.name?.ifBlank { seed.title } ?: seed.title,
            artworkUrl = current?.artworkUrl?.takeIf { it.isNotBlank() } ?: seed.artworkUrl,
            type = "artists",
            catalogId = canonicalId.takeIf { it.all(Char::isDigit) } ?: seed.catalogId
        )
    }
    // La estrella se rellena si el artista está en favoritos por id (catálogo/biblioteca) o por nombre.
    val favMap = mediaActions?.favoriteOverrides?.invoke().orEmpty()
    // `any`: un `false` viejo en una clave no debe tapar un `true` en otra (id de biblioteca, de catálogo o nombre).
    val isArtistFavorite = listOfNotNull(
        favMap[seed.id],
        favMap[artistItem.id],
        seed.catalogId?.let { favMap[it] },
        favMap[artistFavoriteNameKey(artistItem.title)],
        favMap[artistFavoriteNameKey(seed.title)]
    ).any { it }

    LaunchedEffect(seed.id) {
        listState.scrollToItem(0)
        mediaActions?.onRefreshStatus?.invoke(artistItem)
        artist = loadArtist(seed.id)
        loading = false
    }

    val showTitlePill by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex >= 1 || listState.firstVisibleItemScrollOffset > 650
        }
    }

    // Priorizar el color más llamativo extraído directamente de la foto de perfil (siempre en modo oscuro inmersivo, nunca fondo blanco)
    val metadataAccent = parseHexColor(current?.bgColorHex ?: seed.bgColorHex)?.takeIf { c ->
        val lum = c.luminance()
        lum in 0.05f..0.90f
    }
    val baseProfileColor = extractedPhotoColor ?: metadataAccent ?: Color(0xFF3A3A48)
    val targetPageBg = run {
        val lum = baseProfileColor.luminance()
        when {
            lum > 0.65f -> lerp(baseProfileColor, Color(0xFF141418), 0.52f)
            lum > 0.22f -> lerp(baseProfileColor, Color(0xFF140E0E), 0.22f)
            else -> lerp(baseProfileColor, Color(0xFF121216), 0.12f)
        }
    }
    val targetCardBg = lerp(lerp(targetPageBg, baseProfileColor, 0.26f), Color.White, 0.08f)
    val targetPillBg = lerp(lerp(targetPageBg, baseProfileColor, 0.22f), Color.White, 0.14f)
    val targetAccentPill = lerp(baseProfileColor, Color.White, 0.38f)
    val targetAccentInk = lerp(baseProfileColor, Color.Black, 0.80f)

    val artistPageBg by animateColorAsState(targetValue = targetPageBg, label = "artist_page_bg")
    val artistCardBg by animateColorAsState(targetValue = targetCardBg, label = "artist_card_bg")
    val artistAccentPill by animateColorAsState(targetValue = targetAccentPill, label = "artist_accent_pill")
    val artistAccentInk by animateColorAsState(targetValue = targetAccentInk, label = "artist_accent_ink")
    val artistPillBg by animateColorAsState(targetValue = targetPillBg, label = "artist_pill_bg")
    val onArtistBg = Color.White
    val onArtistMuted = Color.White.copy(alpha = 0.78f)

    val artistColorScheme = MaterialTheme.colorScheme.copy(
        background = artistPageBg,
        surface = artistPageBg,
        onBackground = onArtistBg,
        onSurface = onArtistBg,
        onSurfaceVariant = onArtistMuted,
        surfaceContainer = artistCardBg,
        surfaceContainerHigh = artistCardBg,
        surfaceContainerHighest = artistPillBg,
        primary = artistAccentPill,
        onPrimary = artistAccentInk,
        primaryContainer = artistCardBg,
        onPrimaryContainer = onArtistBg
    )

    InAppPageContainer(
        onBack = {
            when {
                showAboutPage -> showAboutPage = false
                seeAllSection != null -> seeAllSection = null
                else -> onDismiss()
            }
        }
    ) {
        MaterialTheme(colorScheme = artistColorScheme) {
        CompositionLocalProvider(LocalContentColor provides onArtistBg) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(artistPageBg)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(state = topHazeState),
                contentPadding = PaddingValues(bottom = 188.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                item(key = "hero") {
                    // Renderizado instantáneo con los datos disponibles del seed mientras llegan las secciones
                    val displayName = current?.name?.ifBlank { seed.title } ?: seed.title
                    val profileArt = current?.artworkUrl?.takeIf { it.isNotBlank() }
                        ?: seed.artworkUrl?.takeIf { it.isNotBlank() }

                    // Tablet: foto panorámica más baja, nombre y botones alineados a la izquierda (estilo iPad).
                    val heroAdaptive = rememberAdaptiveInfo()
                    val tabletArtist = heroAdaptive.isExpandedWidth
                    val heroSidePadding = if (tabletArtist) 40.dp else 24.dp
                    val heroHeight = if (tabletArtist) {
                        (heroAdaptive.heightDp * 0.60f).dp.coerceIn(360.dp, 560.dp)
                    } else {
                        adaptiveHeroHeight(470.dp)
                    }

                    // En tablet la foto se muestra mucho más ancha: pedir la versión de alta resolución para que no se vea borrosa.
                    val heroArtUrl = if (tabletArtist) {
                        profileArt?.replace(Regex("""/\d+x\d+([a-zA-Z]*)\."""), "/2000x2000$1.")
                    } else profileArt

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Nombre (logo o texto) sobre la parte baja de la cabecera
                        val nameOverlay: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {
                            val nameLogoUrl = current?.nameLogoUrl
                            if (!nameLogoUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = nameLogoUrl,
                                    contentDescription = displayName,
                                    contentScale = ContentScale.Fit,
                                    alignment = if (tabletArtist) Alignment.CenterStart else Alignment.Center,
                                    modifier = Modifier
                                        .align(if (tabletArtist) Alignment.BottomStart else Alignment.BottomCenter)
                                        .fillMaxWidth(if (tabletArtist) 0.45f else 0.84f)
                                        .heightIn(min = 44.dp, max = if (tabletArtist) 120.dp else 96.dp)
                                        .padding(horizontal = if (tabletArtist) heroSidePadding else 16.dp, vertical = 10.dp)
                                )
                            } else {
                                Text(
                                    text = displayName,
                                    style = if (tabletArtist) MaterialTheme.typography.displayMedium else MaterialTheme.typography.displaySmall,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = (-0.8).sp,
                                    textAlign = if (tabletArtist) TextAlign.Start else TextAlign.Center,
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .align(if (tabletArtist) Alignment.BottomStart else Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(horizontal = heroSidePadding, vertical = 10.dp)
                                )
                            }
                        }

                        if (tabletArtist) {
                            // TABLET: foto / video de perfil COMPLETOS (sin recortes) con su proporción real.
                            TabletHeroMedia(
                                imageUrl = heroArtUrl,
                                videoUrl = current?.motionHeroUrl,
                                backgroundColor = artistPageBg,
                                contentDescription = displayName,
                                isVideoActive = seeAllSection == null,
                                onImageSuccess = { drawable ->
                                    scope.launch(Dispatchers.Default) {
                                        val dominant = extractVibrantDominantColor(drawable, focusSubject = true)
                                        if (dominant != null) extractedPhotoColor = dominant
                                    }
                                }
                            ) { _ ->
                                nameOverlay()
                            }
                        } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(heroHeight)
                                .background(artistPageBg)
                        ) {
                            if (!profileArt.isNullOrBlank()) {
                                AsyncImage(
                                    model = heroArtUrl,
                                    contentDescription = displayName,
                                    contentScale = ContentScale.Crop,
                                    // En tablet la foto se recorta a lo ancho: enfocar el tercio superior (cara del artista).
                                    alignment = if (tabletArtist) androidx.compose.ui.BiasAlignment(0f, -0.25f) else Alignment.TopCenter,
                                    onSuccess = { state ->
                                        scope.launch(Dispatchers.Default) {
                                            val dominant = extractVibrantDominantColor(state.result.drawable, focusSubject = true)
                                            if (dominant != null) extractedPhotoColor = dominant
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            if (!current?.motionHeroUrl.isNullOrBlank()) {
                                MotionArtworkVideo(
                                    videoUrl = current?.motionHeroUrl,
                                    isActive = seeAllSection == null,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            // Degradado progresivo suave para que no se note ningún salto entre la foto y el color de fondo
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            0.46f to Color.Transparent,
                                            0.66f to artistPageBg.copy(alpha = 0.34f),
                                            0.82f to artistPageBg.copy(alpha = 0.80f),
                                            0.93f to artistPageBg.copy(alpha = 0.96f),
                                            1f to artistPageBg
                                        )
                                    )
                            )
                            nameOverlay()
                        }
                        }

                        // Botones compactos centrados estilo captura, 100% opacos en la paleta del artista
                        Row(
                            modifier = if (tabletArtist) {
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = heroSidePadding, end = heroSidePadding, top = 6.dp, bottom = 6.dp)
                            } else {
                                Modifier.padding(top = 6.dp, bottom = 6.dp)
                            },
                            horizontalArrangement = Arrangement.spacedBy(12.dp, if (tabletArtist) Alignment.Start else Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = artistCardBg,
                                contentColor = onArtistBg,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable { showAboutPage = true }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Info,
                                        contentDescription = "Acerca de",
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }

                            Surface(
                                shape = CircleShape,
                                color = artistCardBg,
                                contentColor = if (isArtistFavorite) Color(0xFFFFD54F) else onArtistBg,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable { mediaActions?.onToggleFavorite?.invoke(artistItem) }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isArtistFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = "Favorito",
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }

                            Surface(
                                shape = CircleShape,
                                color = artistAccentPill,
                                contentColor = artistAccentInk,
                                shadowElevation = 4.dp,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                    val songs = current?.topSongs.orEmpty()
                                    if (songs.isNotEmpty() && mediaActions?.onPlayTrackList != null) {
                                        mediaActions.onPlayTrackList.invoke(songs, 0, current?.name ?: seed.title, false)
                                    } else {
                                        onPlay(songs.firstOrNull() ?: seed)
                                    }
                                }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Reproducir",
                                        modifier = Modifier.size(36.dp)
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = artistAccentPill,
                                contentColor = artistAccentInk,
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable {
                                        if (mediaActions != null) {
                                            mediaActions.onStartStation(artistItem)
                                        } else {
                                            onPlay(seed)
                                        }
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Shuffle,
                                        contentDescription = "Estación",
                                        modifier = Modifier.size(23.dp)
                                    )
                                }
                            }

                            Surface(
                                shape = CircleShape,
                                color = artistCardBg,
                                contentColor = onArtistBg,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        mediaActions?.onOpenMenu?.invoke(
                                            MediaMenuRequest(
                                                item = artistItem,
                                                artistIdHint = artistItem.id,
                                                onNavigateItem = onNavigateItem
                                            )
                                        )
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "Más opciones",
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (loading && current == null) {
                    item(key = "artist_sections_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = artistAccentPill)
                        }
                    }
                } else if (current == null) {
                    item(key = "artist_load_error") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("No se pudo cargar el artista", color = onArtistMuted)
                            FilledTonalButton(onClick = { onPlay(seed) }) {
                                Text("Reproducir estación del artista")
                            }
                        }
                    }
                } else {
                    current.latestRelease?.let { latest ->
                        item(key = "latest_release") {
                            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Último lanzamiento",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = onArtistBg
                                )
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = artistCardBg,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(24.dp))
                                        .clickable { onNavigateItem(latest) }
                                ) {
                                    Row(
                                        Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        ArtworkBox(
                                            artworkUrl = latest.artworkUrl,
                                            fallbackColor = parseHexColor(latest.bgColorHex) ?: artistPillBg,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(80.dp)
                                                .clip(RoundedCornerShape(16.dp))
                                        )
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(
                                                    text = latest.title,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = onArtistBg,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (latest.isExplicit) ExplicitBadge(onArtistMuted)
                                            }
                                            if (latest.subtitle.isNotBlank()) {
                                                Text(
                                                    text = latest.subtitle,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = onArtistMuted,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Surface(
                                            shape = CircleShape,
                                            color = artistPillBg,
                                            contentColor = onArtistBg,
                                            modifier = Modifier.size(38.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                if (current.topSongs.isNotEmpty()) {
                    item(key = "top_songs") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ArtistSectionHeader(
                                title = "Top canciones",
                                showSeeAll = current.topSongs.size > 6,
                                onSeeAll = {
                                    seeAllSection = ArtistSeeAllSection(
                                        title = "Top canciones · ${current.name}",
                                        items = current.topSongs,
                                        isSongs = true
                                    )
                                }
                            )
                            val topShown = current.topSongs.take(6)
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                topShown.forEachIndexed { idx, song ->
                                    ExpressiveMediaRow(
                                        item = song,
                                        shape = segmentedRowShape(idx == 0, idx == topShown.lastIndex),
                                        onClick = {
                                            if (mediaActions?.onPlayTrackList != null) {
                                                mediaActions.onPlayTrackList.invoke(current.topSongs, idx, current.name, false)
                                            } else {
                                                onPlay(song)
                                            }
                                        },
                                        containerColor = artistCardBg,
                                        contentColor = onArtistBg,
                                        secondaryContentColor = onArtistMuted,
                                        playButtonBg = artistAccentPill,
                                        playButtonFg = artistAccentInk
                                    )
                                }
                            }
                        }
                    }
                }

                if (current.featuredAlbums.isNotEmpty()) {
                    item(key = "featured_albums") {
                        ArtistCarouselSection(
                            title = "Álbumes imprescindibles",
                            items = current.featuredAlbums,
                            onItemClick = onNavigateItem,
                            onSeeAll = if (current.featuredAlbums.size > 3) {
                                {
                                    seeAllSection = ArtistSeeAllSection("Álbumes imprescindibles", current.featuredAlbums)
                                }
                            } else null
                        )
                    }
                }

                if (current.albums.isNotEmpty()) {
                    item(key = "albums") {
                        ArtistCarouselSection(
                            title = "Álbumes",
                            items = current.albums,
                            onItemClick = onNavigateItem,
                            onSeeAll = if (current.albums.size > 3) {
                                { seeAllSection = ArtistSeeAllSection("Álbumes · ${current.name}", current.albums) }
                            } else null
                        )
                    }
                }

                if (current.singles.isNotEmpty()) {
                    item(key = "singles") {
                        ArtistCarouselSection(
                            title = "Sencillos y EP",
                            items = current.singles,
                            onItemClick = onNavigateItem,
                            onSeeAll = if (current.singles.size > 3) {
                                { seeAllSection = ArtistSeeAllSection("Sencillos y EP · ${current.name}", current.singles) }
                            } else null
                        )
                    }
                }

                if (current.playlists.isNotEmpty()) {
                    item(key = "playlists") {
                        ArtistCarouselSection(
                            title = "Playlists",
                            items = current.playlists,
                            onItemClick = onNavigateItem,
                            onSeeAll = if (current.playlists.size > 3) {
                                { seeAllSection = ArtistSeeAllSection("Playlists · ${current.name}", current.playlists) }
                            } else null
                        )
                    }
                }

                if (current.musicVideos.isNotEmpty()) {
                    item(key = "videos") {
                        val vidActionCtrl = LocalMediaActionController.current
                        val vidStrings = com.applemusic.android.ui.theme.LocalAppStrings.current
                        ArtistVideoCarousel(
                            title = if (vidStrings.isEnglish) "Music Videos" else "Videos musicales",
                            items = current.musicVideos,
                            onItemClick = { clickedVideo ->
                                val idx = current.musicVideos.indexOfFirst { it.id == clickedVideo.id }.coerceAtLeast(0)
                                val playList = vidActionCtrl?.onPlayTrackList
                                if (playList != null && current.musicVideos.size > 1) {
                                    playList(current.musicVideos, idx, current.name, false)
                                } else {
                                    onPlay(clickedVideo)
                                }
                            },
                            onSeeAll = if (current.musicVideos.size > 2) {
                                {
                                    seeAllSection = ArtistSeeAllSection(
                                        title = "Videos · ${current.name}",
                                        items = current.musicVideos,
                                        isVideos = true
                                    )
                                }
                            } else null
                        )
                    }
                }

                if (current.liveAlbums.isNotEmpty()) {
                    item(key = "live_albums") {
                        ArtistCarouselSection(
                            title = "Álbumes en vivo",
                            items = current.liveAlbums,
                            onItemClick = onNavigateItem,
                            onSeeAll = if (current.liveAlbums.size > 3) {
                                { seeAllSection = ArtistSeeAllSection("Álbumes en vivo", current.liveAlbums) }
                            } else null
                        )
                    }
                }

                if (current.compilationAlbums.isNotEmpty()) {
                    item(key = "compilation_albums") {
                        ArtistCarouselSection(
                            title = "Recopilaciones",
                            items = current.compilationAlbums,
                            onItemClick = onNavigateItem,
                            onSeeAll = if (current.compilationAlbums.size > 3) {
                                { seeAllSection = ArtistSeeAllSection("Recopilaciones", current.compilationAlbums) }
                            } else null
                        )
                    }
                }

                if (current.appearsOnAlbums.isNotEmpty()) {
                    item(key = "appears_on") {
                        ArtistCarouselSection(
                            title = "Aparece en",
                            items = current.appearsOnAlbums,
                            onItemClick = onNavigateItem,
                            onSeeAll = if (current.appearsOnAlbums.size > 3) {
                                { seeAllSection = ArtistSeeAllSection("Aparece en", current.appearsOnAlbums) }
                            } else null
                        )
                    }
                }

                if (current.similarArtists.isNotEmpty()) {
                    item(key = "similar") {
                        ArtistSimilarCarousel(
                            title = "Artistas similares",
                            items = current.similarArtists,
                            onItemClick = { sim -> onNavigateItem(sim.copy(type = "artists")) },
                            onSeeAll = if (current.similarArtists.size > 3) {
                                {
                                    seeAllSection = ArtistSeeAllSection(
                                        title = "Artistas similares",
                                        items = current.similarArtists.map { it.copy(type = "artists") },
                                        isCircular = false
                                    )
                                }
                            } else null
                        )
                    }
                }

                }
            }

            // Blur sutil concentrado arriba de la píldora (barra de estado)
            TopProgressiveBlur(
                hazeState = topHazeState,
                height = statusBarTop + 32.dp,
                tintColor = artistPageBg,
                modifier = Modifier.align(Alignment.TopCenter)
            )

            // Píldora de regreso siempre visible + píldora del nombre que aparece al pasar la foto de perfil
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = artistPillBg,
                    contentColor = onArtistBg,
                    shadowElevation = 6.dp
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver")
                    }
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    val pillProgress by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (showTitlePill) 1f else 0f,
                        animationSpec = tween(durationMillis = 200),
                        label = "artist_pill_progress"
                    )
                    if (pillProgress > 0.01f) {
                        Surface(
                            shape = CircleShape,
                            color = artistPillBg,
                            contentColor = onArtistBg,
                            border = BorderStroke(1.dp, onArtistBg.copy(alpha = 0.12f)),
                            shadowElevation = 4.dp,
                            modifier = Modifier
                                .height(44.dp)
                                .graphicsLayer {
                                    alpha = pillProgress
                                    val s = 0.94f + 0.06f * pillProgress
                                    scaleX = s
                                    scaleY = s
                                    translationY = (1f - pillProgress) * 10f
                                }
                        ) {
                            val pillLogoUrl = current?.nameLogoUrl
                            Box(
                                contentAlignment = Alignment.CenterStart,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) {
                                if (!pillLogoUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = pillLogoUrl,
                                        contentDescription = current.name,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .height(22.dp)
                                            .widthIn(min = 48.dp, max = 164.dp)
                                    )
                                } else {
                                    Text(
                                        text = current?.name ?: seed.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                if (current != null) {
                    Surface(
                        shape = CircleShape,
                        color = artistPillBg,
                        contentColor = onArtistBg,
                        shadowElevation = 6.dp
                    ) {
                        IconButton(onClick = { showCustomizeSheet = true }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Personalizar artista")
                        }
                    }
                }
            }
        }
        }
        }

        if (showCustomizeSheet && artist != null) {
            MediaCustomizeSheet(
                storageKey = com.applemusic.android.data.settings.MediaCustomizationStore.artistKey(canonicalArtistStorageId),
                isArtist = true,
                originalTitle = artist?.name?.ifBlank { seed.title } ?: seed.title,
                initialOverride = artistCustom,
                pageBg = artistPageBg,
                cardBg = artistCardBg,
                tonalBtnBg = artistPillBg,
                accentBg = artistAccentPill,
                accentFg = artistAccentInk,
                onPrimary = onArtistBg,
                onMuted = onArtistMuted,
                onDismiss = { showCustomizeSheet = false }
            )
        }

        seeAllSection?.let { sec ->
            ArtistSeeAllOverlay(
                section = sec,
                onDismiss = { seeAllSection = null },
                onItemClick = { item ->
                    seeAllSection = null
                    when {
                        sec.isSongs && mediaActions?.onPlayTrackList != null -> {
                            val idx = sec.items.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                            mediaActions.onPlayTrackList.invoke(sec.items, idx, current?.name ?: seed.title, false)
                        }
                        sec.isSongs || sec.isVideos -> onPlay(item)
                        else -> onNavigateItem(item)
                    }
                }
            )
        }

        AnimatedVisibility(
            visible = showAboutPage && current != null,
            enter = slideInVertically(
                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                initialOffsetY = { it / 7 }
            ) + scaleIn(
                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                initialScale = 0.95f
            ) + fadeIn(
                animationSpec = tween(durationMillis = 230, easing = FastOutSlowInEasing)
            ),
            exit = slideOutVertically(
                animationSpec = tween(durationMillis = 230, easing = FastOutSlowInEasing),
                targetOffsetY = { it / 7 }
            ) + scaleOut(
                animationSpec = tween(durationMillis = 230, easing = FastOutSlowInEasing),
                targetScale = 0.95f
            ) + fadeOut(
                animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing)
            )
        ) {
            current?.let { aboutArtist ->
                ArtistAboutOverlay(
                    artist = aboutArtist,
                    fallbackArtworkUrl = seed.artworkUrl,
                    accentBg = artistPageBg,
                    pillBg = artistPillBg,
                    onDismiss = { showAboutPage = false }
                )
            }
        }
    }
}

/**
 * Pantalla dedicada de información del artista ("Acerca de") con foto de perfil full-bleed,
 * origen, fecha de nacimiento/formación, género y biografía completa.
 */
@Composable
private fun ArtistAboutOverlay(
    artist: ArtistDetail,
    fallbackArtworkUrl: String?,
    accentBg: Color,
    pillBg: Color,
    onDismiss: () -> Unit
) {
    val bgColor = lerp(Color(0xFF0A0A0C), accentBg, 0.28f)
    val photoUrl = artist.artworkUrl?.takeIf { it.isNotBlank() }
        ?: artist.heroUrl?.takeIf { it.isNotBlank() }
        ?: fallbackArtworkUrl

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
    ) {
        // Tablet: foto panorámica en alta resolución y texto con ancho de lectura cómodo.
        val aboutAdaptive = rememberAdaptiveInfo()
        val tabletAbout = aboutAdaptive.isExpandedWidth
        val aboutSidePadding = if (tabletAbout) 40.dp else 22.dp
        val aboutHeroHeight = if (tabletAbout) {
            (aboutAdaptive.heightDp * 0.55f).dp.coerceIn(340.dp, 520.dp)
        } else {
            adaptiveHeroHeight(410.dp)
        }
        val aboutPhotoUrl = if (tabletAbout) {
            photoUrl?.replace(Regex("""/\d+x\d+([a-zA-Z]*)\."""), "/2000x2000$1.")
        } else photoUrl

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 140.dp)
        ) {
            // Nombre del artista sobre la parte baja de la foto
            val aboutName: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {
                Text(
                    text = artist.name,
                    style = if (tabletAbout) MaterialTheme.typography.displayMedium else MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.8).sp,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = aboutSidePadding, vertical = 12.dp)
                )
            }
            if (tabletAbout) {
                // TABLET: foto completa sin recortes
                TabletHeroMedia(
                    imageUrl = aboutPhotoUrl,
                    videoUrl = null,
                    backgroundColor = bgColor,
                    contentDescription = artist.name
                ) { _ -> aboutName() }
            } else {
            // Foto de perfil grande con degradado hacia el fondo oscuro
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(aboutHeroHeight)
                    .background(bgColor)
            ) {
                if (!aboutPhotoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = aboutPhotoUrl,
                        contentDescription = artist.name,
                        contentScale = ContentScale.Crop,
                        alignment = if (tabletAbout) androidx.compose.ui.BiasAlignment(0f, -0.25f) else Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.28f),
                                0.30f to Color.Transparent,
                                0.58f to bgColor.copy(alpha = 0.32f),
                                0.80f to bgColor.copy(alpha = 0.84f),
                                0.94f to bgColor.copy(alpha = 0.97f),
                                1f to bgColor
                            )
                        )
                )
                aboutName()
            }
            }

            Column(
                modifier = Modifier
                    .widthIn(max = AdaptiveReadableMaxWidth + aboutSidePadding * 2)
                    .fillMaxWidth()
                    .padding(horizontal = aboutSidePadding),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // Cuadrícula de metadatos estilo Apple Music (De | Fecha de nacimiento / Género)
                if (!artist.origin.isNullOrBlank() || !artist.bornOrFormed.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        if (!artist.origin.isNullOrBlank()) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "De",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White.copy(alpha = 0.54f)
                                )
                                Text(
                                    text = artist.origin,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                        val aboutStrings = com.applemusic.android.ui.theme.LocalAppStrings.current
                        if (!artist.bornOrFormed.isNullOrBlank()) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = aboutStrings.born,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White.copy(alpha = 0.54f)
                                )
                                Text(
                                    text = artist.bornOrFormed,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                val aboutStringsMain = com.applemusic.android.ui.theme.LocalAppStrings.current
                if (!artist.genre.isNullOrBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = aboutStringsMain.genre,
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White.copy(alpha = 0.54f)
                        )
                        Text(
                            text = artist.genre,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }

                // Sección "Acerca de"
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = aboutStringsMain.about,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                    Text(
                        text = artist.bio?.takeIf { it.isNotBlank() }
                            ?: if (aboutStringsMain.isEnglish) {
                                "No biography available for ${artist.name} right now."
                            } else {
                                "No hay biografía disponible para ${artist.name} en este momento."
                            },
                        style = MaterialTheme.typography.bodyLarge,
                        lineHeight = 25.sp,
                        color = Color.White.copy(alpha = 0.86f)
                    )
                }
            }
        }

        // Botón circular de cerrar (✕) arriba a la izquierda
        Surface(
            shape = CircleShape,
            color = pillBg,
            contentColor = Color.White,
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 12.dp)
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClick = onDismiss)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cerrar información",
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun ArtistSectionHeader(
    title: String,
    showSeeAll: Boolean,
    onSeeAll: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (showSeeAll) Modifier.clickable(onClick = onSeeAll) else Modifier)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (showSeeAll) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "Ver todo",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun ArtistCarouselSection(
    title: String,
    items: List<HomeItem>,
    onItemClick: (HomeItem) -> Unit,
    onSeeAll: (() -> Unit)? = null
) {
    val distinct = remember(items) { items.distinctBy { "${it.type}_${it.id}" } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ArtistSectionHeader(title = title, showSeeAll = onSeeAll != null, onSeeAll = { onSeeAll?.invoke() })
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.height(218.dp)
        ) {
            items(distinct, key = { "${title}_${it.type}_${it.id}" }) { item ->
                val accent = parseHexColor(item.bgColorHex) ?: MaterialTheme.colorScheme.surfaceContainerHigh
                Column(
                    modifier = Modifier
                        .width(152.dp)
                        .clickable { onItemClick(item) }
                ) {
                    ArtworkBox(
                        artworkUrl = item.artworkUrl,
                        fallbackColor = accent,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(152.dp)
                            .clip(CoverShape)
                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), CoverShape)
                    )
                    Spacer(Modifier.height(7.dp))
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.subtitle.isNotBlank()) {
                        Text(
                            text = item.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistVideoCarousel(
    title: String,
    items: List<HomeItem>,
    onItemClick: (HomeItem) -> Unit,
    onSeeAll: (() -> Unit)? = null
) {
    val distinct = remember(items) { items.distinctBy { "${it.type}_${it.id}" } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ArtistSectionHeader(title = title, showSeeAll = onSeeAll != null, onSeeAll = { onSeeAll?.invoke() })
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(distinct, key = { "vid_${it.type}_${it.id}" }) { item ->
                val accent = parseHexColor(item.bgColorHex) ?: MaterialTheme.colorScheme.surfaceContainerHigh
                Column(
                    modifier = Modifier
                        .width(236.dp)
                        .clickable { onItemClick(item) }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(CoverShape)
                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), CoverShape)
                    ) {
                        ArtworkBox(
                            artworkUrl = item.artworkUrl,
                            fallbackColor = accent,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.65f),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Reproducir video",
                                tint = Color.White,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.subtitle.isNotBlank()) {
                        Text(
                            text = item.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistSimilarCarousel(
    title: String,
    items: List<HomeItem>,
    onItemClick: (HomeItem) -> Unit,
    onSeeAll: (() -> Unit)? = null
) {
    val distinct = remember(items) { items.distinctBy { "${it.type}_${it.id}" } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ArtistSectionHeader(title = title, showSeeAll = onSeeAll != null, onSeeAll = { onSeeAll?.invoke() })
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(distinct, key = { "sim_${it.type}_${it.id}" }) { item ->
                val accent = parseHexColor(item.bgColorHex) ?: MaterialTheme.colorScheme.surfaceContainerHigh
                val artistTileShape = RoundedCornerShape(22.dp)
                Column(
                    horizontalAlignment = Alignment.Start,
                    modifier = Modifier
                        .width(132.dp)
                        .clickable { onItemClick(item) }
                ) {
                    ArtworkBox(
                        artworkUrl = item.artworkUrl,
                        fallbackColor = accent,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(132.dp)
                            .clip(artistTileShape)
                            .border(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f), artistTileShape)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistSeeAllOverlay(
    section: ArtistSeeAllSection,
    onDismiss: () -> Unit,
    onItemClick: (HomeItem) -> Unit
) {
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val headerClearance = statusBarTop + 74.dp
    val topHazeState = rememberHazeState()
    val distinct = remember(section.items) { section.items.distinctBy { "${it.type}_${it.id}" } }

    InAppPageContainer(onBack = onDismiss) {
        if (section.isSongs) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(state = topHazeState),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = headerClearance, bottom = 132.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                itemsIndexed(distinct, key = { _, it -> "all_song_${it.id}" }) { idx, item ->
                    ExpressiveMediaRow(
                        item = item,
                        shape = segmentedRowShape(idx == 0, idx == distinct.lastIndex),
                        onClick = { onItemClick(item) }
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (section.isCircular) 100.dp else 150.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = headerClearance, bottom = 132.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(state = topHazeState)
            ) {
                gridItems(distinct, key = { "all_${it.type}_${it.id}" }) { item ->
                    val accent = parseHexColor(item.bgColorHex) ?: MaterialTheme.colorScheme.surfaceContainerHigh
                    Column(
                        horizontalAlignment = if (section.isCircular) Alignment.CenterHorizontally else Alignment.Start,
                        modifier = Modifier
                            .fillMaxWidth()
                            .mediaItemClickable(item) { onItemClick(item) }
                    ) {
                        val shape = if (section.isCircular) CircleShape else CoverShape
                        ArtworkBox(
                            artworkUrl = item.artworkUrl,
                            fallbackColor = accent,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(if (section.isVideos) 16f / 9f else 1f)
                                .clip(shape)
                                .border(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), shape)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = if (section.isCircular) TextAlign.Center else TextAlign.Start,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!section.isCircular && item.subtitle.isNotBlank()) {
                            Text(
                                text = item.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        TopProgressiveBlur(
            hazeState = topHazeState,
            height = headerClearance + 10.dp,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 6.dp
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver")
                }
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 6.dp,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp)
                )
            }
        }
    }
}

/** Perfil social de amigo (foto, handle, géneros y playlists compartidas). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SocialProfileDialog(
    seed: HomeItem,
    loadProfile: suspend (String) -> SocialProfileDetail?,
    onDismiss: () -> Unit,
    onNavigateItem: (HomeItem) -> Unit
) {
    var profile by remember(seed.id) { mutableStateOf<SocialProfileDetail?>(null) }
    var loading by remember(seed.id) { mutableStateOf(true) }
    var peopleSheetTitle by remember(seed.id) { mutableStateOf<String?>(null) }
    var peopleSheetItems by remember(seed.id) { mutableStateOf<List<HomeItem>>(emptyList()) }

    LaunchedEffect(seed.id) {
        profile = loadProfile(seed.id)
        loading = false
    }

    val current = profile
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val headerClearance = statusBarTop + 76.dp
    val topHazeState = rememberHazeState()

    InAppPageContainer(onBack = onDismiss) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            current == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Perfil no disponible", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(state = topHazeState),
                contentPadding = PaddingValues(top = headerClearance, bottom = 132.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ArtworkBox(
                            artworkUrl = current.avatarUrl ?: seed.artworkUrl,
                            fallbackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(112.dp)
                                .clip(CircleShape)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), CircleShape)
                        )
                        Text(
                            text = current.name,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        current.handle?.takeIf { it.isNotBlank() }?.let { h ->
                            Text("@${h.removePrefix("@")}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (seed.id == "me" || current.followers.isNotEmpty() || current.following.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    onClick = {
                                        if (current.followers.isNotEmpty()) {
                                            peopleSheetTitle = "Seguidores"
                                            peopleSheetItems = current.followers
                                        }
                                    }
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                                    ) {
                                        Text(
                                            text = "${current.followers.size}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                        Text(
                                            text = "Seguidores",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    onClick = {
                                        if (current.following.isNotEmpty()) {
                                            peopleSheetTitle = "Siguiendo"
                                            peopleSheetItems = current.following
                                        }
                                    }
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                                    ) {
                                        Text(
                                            text = "${current.following.size}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                        Text(
                                            text = "Siguiendo",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        if (current.topGenres.isNotEmpty()) {
                            Text(
                                text = current.topGenres.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = AppleRed,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                if (current.listeningTo.isNotEmpty()) {
                    item {
                        DetailCarouselRow("Escuchando", current.listeningTo.take(20), onNavigateItem)
                    }
                }

                if (current.sharedPlaylists.isNotEmpty()) {
                    item {
                        DetailCarouselRow(
                            title = if (seed.id == "me") "Playlists" else "Playlists compartidas",
                            items = current.sharedPlaylists,
                            onClick = onNavigateItem
                        )
                    }
                }

                if (current.following.isNotEmpty()) {
                    item {
                        SocialFriendCarouselRow(
                            title = "Siguiendo",
                            friends = current.following,
                            onFriendClick = onNavigateItem,
                            onSeeAllClick = {
                                peopleSheetTitle = "Siguiendo"
                                peopleSheetItems = current.following
                            }
                        )
                    }
                }

                if (current.followers.isNotEmpty()) {
                    item {
                        SocialFriendCarouselRow(
                            title = "Seguidores",
                            friends = current.followers,
                            onFriendClick = onNavigateItem,
                            onSeeAllClick = {
                                peopleSheetTitle = "Seguidores"
                                peopleSheetItems = current.followers
                            }
                        )
                    }
                }

                if (current.listeningTo.isEmpty() && current.sharedPlaylists.isEmpty() &&
                    current.followers.isEmpty() && current.following.isEmpty()
                ) {
                    item {
                        Text(
                            text = "Este perfil no tiene actividad pública visible.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )
                    }
                }
            }
        }

        TopProgressiveBlur(
            hazeState = topHazeState,
            height = headerClearance + 10.dp,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 6.dp
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver")
                }
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 6.dp,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Text(
                    text = current?.name ?: seed.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp)
                )
            }
        }
    }

    val sheetTitle = peopleSheetTitle
    if (sheetTitle != null) {
        ModalBottomSheet(
            onDismissRequest = { peopleSheetTitle = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp)
            ) {
                Text(
                    text = "$sheetTitle (${peopleSheetItems.size})",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(peopleSheetItems, key = { "friend_${it.id}" }) { friend ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    peopleSheetTitle = null
                                    onNavigateItem(friend)
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            ArtworkBox(
                                artworkUrl = friend.artworkUrl,
                                fallbackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), CircleShape)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = friend.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (friend.subtitle.isNotBlank()) {
                                    Text(
                                        text = friend.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SocialFriendCarouselRow(
    title: String,
    friends: List<HomeItem>,
    onFriendClick: (HomeItem) -> Unit,
    onSeeAllClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSeeAllClick)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "Ver todo",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(friends.take(25), key = { "soc_row_${it.id}" }) { friend ->
                Column(
                    modifier = Modifier
                        .width(92.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onFriendClick(friend) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ArtworkBox(
                        artworkUrl = friend.artworkUrl,
                        fallbackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(82.dp)
                            .clip(CircleShape)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), CircleShape)
                    )
                    Text(
                        text = friend.title,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    if (friend.subtitle.isNotBlank()) {
                        Text(
                            text = friend.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

private val ReplayBg = Color(0xFF0A0A0C)
private val ReplaySurface = Color(0xFF16161A)
private val ReplaySurfaceElevated = Color(0xFF1F1F24)
private val ReplayDivider = Color(0x14FFFFFF)
private val ReplayAccent = Color(0xFFFA243C)
private val ReplayTextPrimary = Color(0xFFF5F5F7)
private val ReplayTextSecondary = Color(0xFF98989F)

/** Apple Music Replay anual y mensual (`/v1/me/music-summaries`) con diseño nativo limpio e historias anuales. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReplayDetailDialog(
    loadReplay: suspend (Int?, ReplayPeriodOption?) -> ReplaySummary?,
    onDismiss: () -> Unit,
    onNavigateItem: (HomeItem) -> Unit,
    onPlay: (HomeItem) -> Unit
) {
    val strings = com.applemusic.android.ui.theme.LocalAppStrings.current
    var selectedYear by remember { mutableStateOf<Int?>(null) }
    var selectedMonth by remember { mutableStateOf<ReplayPeriodOption?>(null) }
    var summary by remember { mutableStateOf<ReplaySummary?>(null) }
    var loading by remember { mutableStateOf(true) }
    var showAllTopSongs by remember { mutableStateOf(false) }
    var showStories by remember { mutableStateOf(false) }

    LaunchedEffect(selectedYear, selectedMonth?.id) {
        loading = true
        showAllTopSongs = false
        showStories = false
        summary = loadReplay(selectedYear, selectedMonth)
        loading = false
    }

    Dialog(
        onDismissRequest = {
            if (showStories) showStories = false else onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = ReplayBg,
            contentColor = ReplayTextPrimary
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ReplayBg)
            ) {
                val current = summary
                when {
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ContainedLoadingIndicator()
                    }
                    current == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            modifier = Modifier.padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = if (strings.isEnglish) "Replay unavailable for this period" else "Replay no disponible para este período",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = ReplayTextPrimary,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = {
                                    selectedMonth = null
                                    selectedYear = null
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ReplayAccent,
                                    contentColor = Color.White
                                )
                            ) {
                                Text(
                                    text = if (strings.isEnglish) "Back to current year" else "Volver al año actual",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 84.dp, bottom = 56.dp),
                        verticalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        // Selector de año minimalista
                        if (current.availableYears.isNotEmpty()) {
                            item(key = "replay_years") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(ReplaySurface)
                                        .padding(3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    val yrs = current.availableYears.take(5)
                                    yrs.forEach { yr ->
                                        val isSelected = yr == current.selectedYear && current.selectedMonth == null
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(if (isSelected) ReplaySurfaceElevated else Color.Transparent)
                                                .clickable {
                                                    selectedMonth = null
                                                    selectedYear = yr
                                                }
                                                .padding(vertical = 9.dp)
                                        ) {
                                            Text(
                                                text = yr.toString(),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSelected) ReplayTextPrimary else ReplayTextSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Selector horizontal de meses
                        if (current.availableMonths.isNotEmpty()) {
                            item(key = "replay_months") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ReplayPeriodChip(
                                        text = if (strings.isEnglish) "Full Year" else "Año completo",
                                        selected = current.selectedMonth == null,
                                        onClick = {
                                            selectedMonth = null
                                            selectedYear = current.selectedYear
                                        }
                                    )
                                    current.availableMonths.forEach { m ->
                                        ReplayPeriodChip(
                                            text = m.label,
                                            selected = current.selectedMonth == m.month,
                                            onClick = {
                                                selectedYear = m.year
                                                selectedMonth = m
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Botón de Historias (solo cuando es resumen de año completo)
                        if (current.selectedMonth == null && (current.listenTimeMinutes > 0 || current.topArtists.isNotEmpty())) {
                            item(key = "replay_stories_cta") {
                                val coverArt = current.topArtists.firstOrNull()?.item?.artworkUrl
                                    ?: current.topAlbums.firstOrNull()?.item?.artworkUrl
                                    ?: current.playlist?.artworkUrl
                                Row(
                                    modifier = Modifier
                                        .padding(horizontal = 16.dp)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(ReplayAccent)
                                        .clickable { showStories = true }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    if (!coverArt.isNullOrBlank()) {
                                        AsyncImage(
                                            model = coverArt,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color.Black.copy(alpha = 0.2f))
                                        )
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = if (strings.isEnglish) "Replay ${current.selectedYear} Stories" else "Historias de Replay ${current.selectedYear}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        Text(
                                            text = if (strings.isEnglish) "Watch your year in review" else "Ver tu resumen del año",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.85f)
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                        }

                        // Tiempo escuchado y métricas limpias (sin recargues)
                        item(key = "replay_hero") { ReplayHero(current, strings) }

                        // Playlist Replay
                        current.playlist?.let { pl ->
                            item(key = "replay_playlist") {
                                Row(
                                    modifier = Modifier
                                        .padding(horizontal = 16.dp)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(ReplaySurface)
                                        .clickable { onNavigateItem(pl) }
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    AsyncImage(
                                        model = pl.artworkUrl,
                                        contentDescription = pl.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(ReplaySurfaceElevated)
                                    )
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = pl.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = ReplayTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (strings.isEnglish) "Your Replay playlist" else "Tu playlist Replay",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = ReplayTextSecondary
                                        )
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = ReplayAccent,
                                        contentColor = Color.White,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .clickable { onPlay(pl) }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = strings.play,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Destacados #1 (Artista #1 y Álbum #1)
                        if (current.topArtists.isNotEmpty() || current.topAlbums.isNotEmpty()) {
                            item(key = "replay_podium") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    current.topArtists.firstOrNull()?.let { a1 ->
                                        ReplaySpotlightCard(
                                            label = if (strings.isEnglish) "#1 Artist" else "Artista #1",
                                            ranked = a1,
                                            playsSuffix = if (strings.isEnglish) "plays" else "reproducciones",
                                            onClick = { onNavigateItem(a1.item) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    current.topAlbums.firstOrNull()?.let { al1 ->
                                        ReplaySpotlightCard(
                                            label = if (strings.isEnglish) "#1 Album" else "Álbum #1",
                                            ranked = al1,
                                            playsSuffix = if (strings.isEnglish) "plays" else "reproducciones",
                                            onClick = { onNavigateItem(al1.item) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }

                        // Top Canciones: muestra 5 y botón "Ver más" hasta 100
                        if (current.topSongs.isNotEmpty()) {
                            item(key = "replay_top_songs") {
                                val allSongs = remember(current.topSongs) { current.topSongs.take(100) }
                                val visibleSongs = if (showAllTopSongs) allSongs else allSongs.take(5)
                                val playsUnit = if (strings.isEnglish) "plays" else "rep."

                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (strings.isEnglish) "Top Songs" else "Top canciones",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = ReplayTextPrimary
                                        )
                                        if (allSongs.size > 5) {
                                            Text(
                                                text = if (showAllTopSongs) {
                                                    if (strings.isEnglish) "Show less" else "Ver menos"
                                                } else {
                                                    if (strings.isEnglish) "See all (${allSongs.size})" else "Ver más (${allSongs.size})"
                                                },
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = ReplayAccent,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { showAllTopSongs = !showAllTopSongs }
                                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                                            )
                                        }
                                    }

                                    Column(
                                        modifier = Modifier
                                            .padding(horizontal = 16.dp)
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(ReplaySurface)
                                    ) {
                                        visibleSongs.forEachIndexed { idx, entry ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { onPlay(entry.item) }
                                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                Text(
                                                    text = "${idx + 1}",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (idx < 3) ReplayTextPrimary else ReplayTextSecondary,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier.width(26.dp)
                                                )
                                                AsyncImage(
                                                    model = entry.item.artworkUrl,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(46.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(ReplaySurfaceElevated)
                                                )
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(
                                                        text = entry.item.title,
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        fontWeight = FontWeight.Medium,
                                                        color = ReplayTextPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    val subtitleText = if (entry.playCount > 0) {
                                                        "${entry.item.subtitle} · ${entry.playCount} $playsUnit"
                                                    } else {
                                                        entry.item.subtitle
                                                    }
                                                    Text(
                                                        text = subtitleText,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = ReplayTextSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            if (idx < visibleSongs.lastIndex) {
                                                HorizontalDivider(
                                                    color = ReplayDivider,
                                                    modifier = Modifier.padding(start = 52.dp)
                                                )
                                            }
                                        }
                                        if (allSongs.size > 5) {
                                            HorizontalDivider(color = ReplayDivider)
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { showAllTopSongs = !showAllTopSongs }
                                                    .padding(vertical = 13.dp)
                                            ) {
                                                Text(
                                                    text = if (showAllTopSongs) {
                                                        if (strings.isEnglish) "Show top 5" else "Mostrar solo top 5"
                                                    } else {
                                                        if (strings.isEnglish) "See all ${allSongs.size} songs" else "Ver más (${allSongs.size} canciones)"
                                                    },
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = ReplayAccent
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Top Artistas y Top Álbumes
                        if (current.topArtists.isNotEmpty()) {
                            item(key = "replay_top_artists") {
                                ReplayRankedCarousel(
                                    title = if (strings.isEnglish) "Top Artists" else "Top artistas",
                                    items = current.topArtists,
                                    playsSuffix = if (strings.isEnglish) "plays" else "rep.",
                                    circularArtwork = true,
                                    onClick = onNavigateItem
                                )
                            }
                        }
                        if (current.topAlbums.isNotEmpty()) {
                            item(key = "replay_top_albums") {
                                ReplayRankedCarousel(
                                    title = if (strings.isEnglish) "Top Albums" else "Top álbumes",
                                    items = current.topAlbums,
                                    playsSuffix = if (strings.isEnglish) "plays" else "rep.",
                                    circularArtwork = false,
                                    onClick = onNavigateItem
                                )
                            }
                        }

                        // Géneros principales
                        if (current.topGenres.isNotEmpty()) {
                            item(key = "replay_genres") {
                                Column(
                                    modifier = Modifier
                                        .padding(horizontal = 16.dp)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(ReplaySurface)
                                        .padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Text(
                                        text = if (strings.isEnglish) "Top Genres" else "Géneros principales",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = ReplayTextPrimary
                                    )
                                    current.topGenres.forEach { (genre, pct) ->
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = genre,
                                                    color = ReplayTextPrimary,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text(
                                                    text = "$pct%",
                                                    color = ReplayTextSecondary,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(5.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.White.copy(alpha = 0.08f))
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth((pct / 100f).coerceIn(0.05f, 1f))
                                                        .fillMaxHeight()
                                                        .clip(CircleShape)
                                                        .background(ReplayAccent)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Barra superior limpia
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(ReplayBg.copy(alpha = 0.94f))
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = strings.back,
                            tint = ReplayTextPrimary
                        )
                    }
                    Text(
                        text = "Replay",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = ReplayTextPrimary
                    )
                    summary?.let { s ->
                        Text(
                            text = s.periodLabel,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                            color = ReplayTextSecondary,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                }

                // Visor de Historias tipo IG para el año completo
                if (showStories && current != null) {
                    ReplayStoriesOverlay(
                        summary = current,
                        strings = strings,
                        onClose = { showStories = false }
                    )
                }
            }
        }
    }
}

@Composable
private fun ReplayPeriodChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) ReplayAccent else ReplaySurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else ReplayTextSecondary
        )
    }
}

@Composable
private fun ReplaySectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = ReplayTextPrimary,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun ReplayHero(
    current: ReplaySummary,
    strings: com.applemusic.android.ui.theme.AppStrings
) {
    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(ReplaySurface)
                .padding(horizontal = 20.dp, vertical = 22.dp)
        ) {
            Text(
                text = if (strings.isEnglish) "Listening time" else "Tiempo escuchado",
                style = MaterialTheme.typography.labelLarge,
                color = ReplayTextSecondary,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "${current.listenHours}",
                    fontSize = 64.sp,
                    lineHeight = 68.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-2).sp,
                    color = ReplayTextPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (strings.isEnglish) "hours" else "horas",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ReplayTextSecondary,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }
            Text(
                text = if (strings.isEnglish) {
                    "${current.listenTimeMinutes} minutes in total"
                } else {
                    "${current.listenTimeMinutes} minutos en total"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = ReplayTextSecondary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ReplayStatPill(
                value = "${current.uniqueArtistCount}",
                label = strings.artists,
                modifier = Modifier.weight(1f)
            )
            ReplayStatPill(
                value = "${current.uniqueAlbumCount}",
                label = strings.albums,
                modifier = Modifier.weight(1f)
            )
            ReplayStatPill(
                value = "${current.uniqueSongCount}",
                label = strings.songs,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ReplayStatPill(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(ReplaySurface)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = value,
            fontSize = 24.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.Bold,
            color = ReplayTextPrimary
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = ReplayTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ReplaySpotlightCard(
    label: String,
    ranked: ReplayRankedItem,
    playsSuffix: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(ReplaySurface)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = ReplayAccent
        )
        AsyncImage(
            model = ranked.item.artworkUrl,
            contentDescription = ranked.item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(ReplaySurfaceElevated)
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = ranked.item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = ReplayTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (ranked.playCount > 0) {
                Text(
                    text = "${ranked.playCount} $playsSuffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = ReplayTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ReplayRankedCarousel(
    title: String,
    items: List<ReplayRankedItem>,
    playsSuffix: String,
    circularArtwork: Boolean,
    onClick: (HomeItem) -> Unit
) {
    val distinctItems = remember(items) { items.distinctBy { "${it.item.type}_${it.item.id}" } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ReplaySectionTitle(title)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(distinctItems, key = { _, entry -> "${entry.item.type}_${entry.item.id}" }) { idx, ranked ->
                Column(
                    modifier = Modifier
                        .width(136.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onClick(ranked.item) },
                    horizontalAlignment = if (circularArtwork) Alignment.CenterHorizontally else Alignment.Start
                ) {
                    AsyncImage(
                        model = ranked.item.artworkUrl,
                        contentDescription = ranked.item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(136.dp)
                            .clip(if (circularArtwork) CircleShape else RoundedCornerShape(12.dp))
                            .background(ReplaySurface)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "${idx + 1}. ${ranked.item.title}",
                        color = ReplayTextPrimary,
                        fontWeight = FontWeight.Medium,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = if (circularArtwork) TextAlign.Center else TextAlign.Start,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (ranked.playCount > 0) {
                        Text(
                            text = "${ranked.playCount} $playsSuffix",
                            color = ReplayTextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = if (circularArtwork) TextAlign.Center else TextAlign.Start,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

private sealed interface ReplayStorySlide {
    data object Intro : ReplayStorySlide
    data object TopArtist : ReplayStorySlide
    data object TopAlbum : ReplayStorySlide
    data object TopSong : ReplayStorySlide
    data object Summary : ReplayStorySlide
}

/** Visor de historias anuales estilo Apple Music Replay Highlight Reel. */
@Composable
private fun ReplayStoriesOverlay(
    summary: ReplaySummary,
    strings: com.applemusic.android.ui.theme.AppStrings,
    onClose: () -> Unit
) {
    val slides = remember(summary) {
        buildList {
            add(ReplayStorySlide.Intro)
            if (summary.topArtists.isNotEmpty()) add(ReplayStorySlide.TopArtist)
            if (summary.topAlbums.isNotEmpty()) add(ReplayStorySlide.TopAlbum)
            if (summary.topSongs.isNotEmpty()) add(ReplayStorySlide.TopSong)
            add(ReplayStorySlide.Summary)
        }
    }
    var currentIndex by remember { mutableStateOf(0) }
    var slideProgress by remember { mutableStateOf(0f) }
    val playsUnit = if (strings.isEnglish) "plays" else "reproducciones"

    BackHandler(onBack = onClose)

    // Movimiento Ken Burns lento para el fondo inmersivo de cada historia
    val bgMotion = rememberInfiniteTransition(label = "replay_story_ken_burns")
    val bgScale by bgMotion.animateFloat(
        initialValue = 1.06f,
        targetValue = 1.16f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7_000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bg_scale"
    )

    LaunchedEffect(currentIndex, slides.size) {
        slideProgress = 0f
        val totalMs = 6_000L
        val stepMs = 50L
        var elapsed = 0L
        while (elapsed < totalMs) {
            kotlinx.coroutines.delay(stepMs)
            elapsed += stepMs
            slideProgress = (elapsed.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
        }
        if (currentIndex < slides.lastIndex) {
            currentIndex++
        } else {
            onClose()
        }
    }

    val slide = slides.getOrElse(currentIndex) { ReplayStorySlide.Intro }

    val backdropArtwork = when (slide) {
        ReplayStorySlide.Intro -> summary.topArtists.firstOrNull()?.item?.artworkUrl
            ?: summary.topAlbums.firstOrNull()?.item?.artworkUrl
            ?: summary.playlist?.artworkUrl
        ReplayStorySlide.TopArtist -> summary.topArtists.firstOrNull()?.item?.artworkUrl
        ReplayStorySlide.TopAlbum -> summary.topAlbums.firstOrNull()?.item?.artworkUrl
        ReplayStorySlide.TopSong -> summary.topSongs.firstOrNull()?.item?.artworkUrl
        ReplayStorySlide.Summary -> summary.playlist?.artworkUrl
            ?: summary.topAlbums.firstOrNull()?.item?.artworkUrl
            ?: summary.topArtists.firstOrNull()?.item?.artworkUrl
    }

    val slideAccent = when (slide) {
        ReplayStorySlide.Intro -> Color(0xFFFA243C)
        ReplayStorySlide.TopArtist -> Color(0xFFFF375F)
        ReplayStorySlide.TopAlbum -> Color(0xFF7B61FF)
        ReplayStorySlide.TopSong -> Color(0xFF30D158)
        ReplayStorySlide.Summary -> Color(0xFFFA243C)
    }

    val slideGradientColors = when (slide) {
        ReplayStorySlide.Intro -> listOf(Color(0xD9FA243C), Color(0xE6340919), Color(0xF809090D))
        ReplayStorySlide.TopArtist -> listOf(Color(0xB8FF2D55), Color(0xE6181229), Color(0xFA09090D))
        ReplayStorySlide.TopAlbum -> listOf(Color(0xB85E3AE8), Color(0xE6151128), Color(0xFA09090D))
        ReplayStorySlide.TopSong -> listOf(Color(0xA616A34A), Color(0xE60B1E1A), Color(0xFA09090D))
        ReplayStorySlide.Summary -> listOf(Color(0xCC280B18), Color(0xEA111018), Color(0xFA08080B))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF09090D))
    ) {
        // Fondo full-bleed animado con la portada del momento + baño de color estilo Apple Music Replay
        AnimatedContent(
            targetState = backdropArtwork,
            transitionSpec = { fadeIn(tween(450)) togetherWith fadeOut(tween(450)) },
            label = "story_backdrop"
        ) { artUrl ->
            if (!artUrl.isNullOrBlank()) {
                AsyncImage(
                    model = artUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.42f,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = bgScale
                            scaleY = bgScale
                        }
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(slideGradientColors))
        )

        // Zonas táctiles izquierda (anterior) y derecha (siguiente) estilo Instagram / Apple Replay
        Row(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(0.35f)
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        if (currentIndex > 0) currentIndex-- else slideProgress = 0f
                    }
            )
            Box(
                modifier = Modifier
                    .weight(0.65f)
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        if (currentIndex < slides.lastIndex) currentIndex++ else onClose()
                    }
            )
        }

        // Contenido principal de las historias
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 22.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Barras de progreso segmentadas + cabecera estilo Apple Music Replay
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    slides.indices.forEach { idx ->
                        val frac = when {
                            idx < currentIndex -> 1f
                            idx == currentIndex -> slideProgress
                            else -> 0f
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.5.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.28f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(frac)
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(Color.White)
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.34f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(slideAccent)
                            )
                            Text(
                                text = "REPLAY '${summary.selectedYear % 100}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.sp,
                                color = Color.White
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.34f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                    ) {
                        IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = strings.close,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Cuerpo animado de cada historia
            AnimatedContent(
                targetState = slide,
                transitionSpec = {
                    (fadeIn(tween(340)) + scaleIn(initialScale = 0.94f, animationSpec = tween(340))) togetherWith
                        (fadeOut(tween(220)) + scaleOut(targetScale = 1.03f, animationSpec = tween(220)))
                },
                label = "replay_story_body",
                modifier = Modifier.fillMaxWidth()
            ) { currentSlide ->
                when (currentSlide) {
                    ReplayStorySlide.Intro -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            Text(
                                text = if (strings.isEnglish) "YOUR YEAR IN MUSIC" else "TU AÑO EN MÚSICA",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.8.sp,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                            Column {
                                Text(
                                    text = "${summary.listenHours}",
                                    fontSize = 96.sp,
                                    lineHeight = 92.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = (-4).sp,
                                    color = Color.White
                                )
                                Text(
                                    text = if (strings.isEnglish) "HOURS LISTENED" else "HORAS ESCUCHADAS",
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.5.sp,
                                    color = Color.White.copy(alpha = 0.92f)
                                )
                            }
                            Text(
                                text = if (strings.isEnglish) {
                                    "${summary.listenTimeMinutes} minutes of your favorite music in ${summary.selectedYear}."
                                } else {
                                    "${summary.listenTimeMinutes} minutos de tu música favorita en ${summary.selectedYear}."
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White.copy(alpha = 0.78f),
                                lineHeight = 24.sp
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ReplayStoryStatGlass("${summary.uniqueArtistCount}", strings.artists, Modifier.weight(1f))
                                ReplayStoryStatGlass("${summary.uniqueAlbumCount}", strings.albums, Modifier.weight(1f))
                                ReplayStoryStatGlass("${summary.uniqueSongCount}", strings.songs, Modifier.weight(1f))
                            }
                        }
                    }

                    ReplayStorySlide.TopArtist -> {
                        val top = summary.topArtists.first()
                        ReplayStoryRankedBody(
                            eyebrow = if (strings.isEnglish) "YOUR #1 ARTIST" else "TU ARTISTA #1",
                            topItem = top,
                            others = summary.topArtists.drop(1).take(4),
                            playsUnit = playsUnit,
                            accent = slideAccent,
                            circular = true
                        )
                    }

                    ReplayStorySlide.TopAlbum -> {
                        val top = summary.topAlbums.first()
                        ReplayStoryRankedBody(
                            eyebrow = if (strings.isEnglish) "YOUR #1 ALBUM" else "TU ÁLBUM #1",
                            topItem = top,
                            others = summary.topAlbums.drop(1).take(4),
                            playsUnit = playsUnit,
                            accent = slideAccent,
                            circular = false
                        )
                    }

                    ReplayStorySlide.TopSong -> {
                        val top = summary.topSongs.first()
                        ReplayStoryRankedBody(
                            eyebrow = if (strings.isEnglish) "YOUR #1 SONG" else "TU CANCIÓN #1",
                            topItem = top,
                            others = summary.topSongs.drop(1).take(4),
                            playsUnit = playsUnit,
                            accent = slideAccent,
                            circular = false
                        )
                    }

                    ReplayStorySlide.Summary -> {
                        val mosaicArts = remember(summary) {
                            listOfNotNull(
                                summary.topArtists.firstOrNull()?.item?.artworkUrl,
                                summary.topAlbums.firstOrNull()?.item?.artworkUrl,
                                summary.topSongs.firstOrNull()?.item?.artworkUrl,
                                summary.topSongs.getOrNull(1)?.item?.artworkUrl
                                    ?: summary.topAlbums.getOrNull(1)?.item?.artworkUrl
                            ).distinct().take(4)
                        }
                        Surface(
                            shape = RoundedCornerShape(28.dp),
                            color = Color.Black.copy(alpha = 0.52f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    if (mosaicArts.isNotEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .size(64.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(ReplaySurface)
                                        ) {
                                            AsyncImage(
                                                model = mosaicArts.first(),
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                    Column {
                                        Text(
                                            text = "REPLAY ${summary.selectedYear}",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Black,
                                            letterSpacing = 0.4.sp,
                                            color = Color.White
                                        )
                                        Text(
                                            text = "${summary.listenHours} h · ${summary.listenTimeMinutes} min",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White.copy(alpha = 0.78f)
                                        )
                                    }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                                summary.topArtists.firstOrNull()?.let { a ->
                                    ReplayStorySummaryRow(
                                        label = if (strings.isEnglish) "Top Artist" else "Artista #1",
                                        value = a.item.title
                                    )
                                }
                                summary.topSongs.firstOrNull()?.let { s ->
                                    ReplayStorySummaryRow(
                                        label = if (strings.isEnglish) "Top Song" else "Canción #1",
                                        value = s.item.title
                                    )
                                }
                                summary.topAlbums.firstOrNull()?.let { al ->
                                    ReplayStorySummaryRow(
                                        label = if (strings.isEnglish) "Top Album" else "Álbum #1",
                                        value = al.item.title
                                    )
                                }
                                summary.topGenres.firstOrNull()?.let { (g, _) ->
                                    ReplayStorySummaryRow(
                                        label = if (strings.isEnglish) "Top Genre" else "Género principal",
                                        value = g
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Pie de la historia
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${currentIndex + 1} / ${slides.size}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.65f)
                )
                if (currentIndex == slides.lastIndex) {
                    Surface(
                        shape = CircleShape,
                        color = Color.White,
                        contentColor = Color.Black,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onClose)
                    ) {
                        Text(
                            text = if (strings.isEnglish) "Done" else "Listo",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 9.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplayStoryStatGlass(value: String, label: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Black.copy(alpha = 0.36f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = Color.White
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ReplayStoryRankedBody(
    eyebrow: String,
    topItem: ReplayRankedItem,
    others: List<ReplayRankedItem>,
    playsUnit: String,
    accent: Color,
    circular: Boolean
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = eyebrow,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.6.sp,
            color = Color.White.copy(alpha = 0.88f)
        )
        Surface(
            shape = if (circular) CircleShape else RoundedCornerShape(24.dp),
            shadowElevation = 22.dp,
            border = BorderStroke(2.dp, Color.White.copy(alpha = 0.24f)),
            color = ReplaySurface,
            modifier = Modifier.size(214.dp)
        ) {
            AsyncImage(
                model = topItem.item.artworkUrl,
                contentDescription = topItem.item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = topItem.item.title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                letterSpacing = (-0.5).sp,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (topItem.playCount > 0) {
                Surface(
                    shape = CircleShape,
                    color = accent.copy(alpha = 0.28f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                ) {
                    Text(
                        text = "${topItem.playCount} $playsUnit",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                    )
                }
            }
        }
        if (others.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.Black.copy(alpha = 0.42f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    others.forEachIndexed { idx, entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "${idx + 2}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Black,
                                color = Color.White.copy(alpha = 0.62f),
                                modifier = Modifier.width(20.dp)
                            )
                            Text(
                                text = entry.item.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (entry.playCount > 0) {
                                Text(
                                    text = "${entry.playCount}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.72f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplayStorySummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.70f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier
                .widthIn(max = 210.dp)
                .padding(start = 12.dp)
        )
    }
}

@Composable
private fun DetailCarouselRow(
    title: String,
    items: List<HomeItem>,
    onClick: (HomeItem) -> Unit
) {
    val distinctItems = remember(items) { items.distinctBy { "${it.type}_${it.id}" } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(distinctItems, key = { "${it.type}_${it.id}" }) { item ->
                Column(modifier = Modifier.width(148.dp).mediaItemClickable(item) { onClick(item) }) {
                    AsyncImage(
                        model = item.artworkUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(148.dp)
                            .clip(CoverShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (item.subtitle.isNotBlank()) {
                        Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
