package com.applemusic.android.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.applemusic.android.data.settings.MediaCustomOverride
import com.applemusic.android.data.settings.MediaCustomizationStore
import kotlinx.coroutines.launch
import java.io.File

/**
 * Hoja de personalización para Artistas y Álbumes/Playlists:
 * permite cambiar foto de perfil/portada, diseño de título en PNG, nombre y video de portada/perfil,
 * con persistencia local y opción de restablecer al original.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaCustomizeSheet(
    storageKey: String,
    isArtist: Boolean,
    originalTitle: String,
    initialOverride: MediaCustomOverride?,
    pageBg: Color,
    cardBg: Color,
    tonalBtnBg: Color,
    accentBg: Color,
    accentFg: Color,
    onPrimary: Color,
    onMuted: Color,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var titleText by remember(storageKey) { mutableStateOf(initialOverride?.customTitle.orEmpty()) }
    var artworkPath by remember(storageKey) { mutableStateOf(initialOverride?.customArtworkPath) }
    var titleImagePath by remember(storageKey) { mutableStateOf(initialOverride?.customTitleImagePath) }
    var motionVideoPath by remember(storageKey) { mutableStateOf(initialOverride?.customMotionVideoPath) }
    var busyLabel by remember { mutableStateOf<String?>(null) }

    val artworkPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                busyLabel = "Importando imagen…"
                val saved = MediaCustomizationStore.importMediaUri(context, storageKey, "art", uri, "png")
                if (saved != null) artworkPath = saved
                busyLabel = null
            }
        }
    }
    val titlePngPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                busyLabel = "Importando diseño de título…"
                val saved = MediaCustomizationStore.importMediaUri(context, storageKey, "title", uri, "png")
                if (saved != null) titleImagePath = saved
                busyLabel = null
            }
        }
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                busyLabel = "Importando video…"
                val saved = MediaCustomizationStore.importMediaUri(context, storageKey, "video", uri, "mp4")
                if (saved != null) motionVideoPath = saved
                busyLabel = null
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = pageBg,
        contentColor = onPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isArtist) "Personalizar artista" else "Personalizar álbum",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = onPrimary
            )
            Text(
                text = originalTitle,
                style = MaterialTheme.typography.bodyMedium,
                color = onMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // 1. Nombre personalizado en texto
            OutlinedTextField(
                value = titleText,
                onValueChange = { titleText = it },
                singleLine = true,
                label = { Text(if (isArtist) "Nombre del artista" else "Nombre del álbum") },
                placeholder = { Text(originalTitle) },
                leadingIcon = { Icon(Icons.Rounded.TextFields, contentDescription = null) },
                trailingIcon = if (titleText.isNotBlank()) {
                    {
                        IconButton(onClick = { titleText = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Borrar nombre")
                        }
                    }
                } else null,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = onPrimary,
                    unfocusedTextColor = onPrimary,
                    focusedBorderColor = accentBg,
                    unfocusedBorderColor = onMuted.copy(alpha = 0.35f),
                    focusedLabelColor = accentBg,
                    unfocusedLabelColor = onMuted,
                    focusedLeadingIconColor = accentBg,
                    unfocusedLeadingIconColor = onMuted,
                    cursorColor = accentBg
                ),
                modifier = Modifier.fillMaxWidth()
            )

            // 2. Foto de perfil / Portada (imagen o PNG)
            CustomizeMediaPickerRow(
                icon = Icons.Rounded.Image,
                title = if (isArtist) "Foto de perfil (imagen / PNG)" else "Portada del álbum (imagen / PNG)",
                subtitle = if (!artworkPath.isNullOrBlank()) "Imagen personalizada seleccionada" else "Toca para elegir de tu galería",
                previewPath = artworkPath,
                isVideo = false,
                cardBg = cardBg,
                tonalBtnBg = tonalBtnBg,
                onPrimary = onPrimary,
                onMuted = onMuted,
                onPick = { artworkPicker.launch("image/*") },
                onClear = if (!artworkPath.isNullOrBlank()) ({ artworkPath = null }) else null
            )

            // 3. Diseño de título en PNG
            CustomizeMediaPickerRow(
                icon = Icons.Rounded.TextFields,
                title = if (isArtist) "Diseño de título del artista (PNG)" else "Diseño de título del álbum (PNG)",
                subtitle = if (!titleImagePath.isNullOrBlank()) "Diseño PNG personalizado seleccionado" else "Logo o tipografía en PNG transparente",
                previewPath = titleImagePath,
                isVideo = false,
                cardBg = cardBg,
                tonalBtnBg = tonalBtnBg,
                onPrimary = onPrimary,
                onMuted = onMuted,
                onPick = { titlePngPicker.launch("image/*") },
                onClear = if (!titleImagePath.isNullOrBlank()) ({ titleImagePath = null }) else null
            )

            // 4. Video de portada / perfil
            CustomizeMediaPickerRow(
                icon = Icons.Rounded.Movie,
                title = if (isArtist) "Video de perfil (animado)" else "Video de portada (animado)",
                subtitle = if (!motionVideoPath.isNullOrBlank()) "Video personalizado seleccionado" else "Se reproduce en bucle silencioso",
                previewPath = motionVideoPath,
                isVideo = true,
                cardBg = cardBg,
                tonalBtnBg = tonalBtnBg,
                onPrimary = onPrimary,
                onMuted = onMuted,
                onPick = { videoPicker.launch("video/*") },
                onClear = if (!motionVideoPath.isNullOrBlank()) ({ motionVideoPath = null }) else null
            )

            if (busyLabel != null) {
                Text(
                    text = busyLabel.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = accentBg,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(Modifier.height(4.dp))

            val hasAnythingToReset = (initialOverride?.hasAny == true) ||
                titleText.isNotBlank() ||
                !artworkPath.isNullOrBlank() ||
                !titleImagePath.isNullOrBlank() ||
                !motionVideoPath.isNullOrBlank()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (hasAnythingToReset) {
                    OutlinedButton(
                        onClick = {
                            MediaCustomizationStore.reset(context, storageKey)
                            onDismiss()
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = onPrimary),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Restablecer", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                Button(
                    enabled = busyLabel == null,
                    onClick = {
                        MediaCustomizationStore.save(
                            context = context,
                            key = storageKey,
                            override = MediaCustomOverride(
                                customTitle = titleText.trim().takeIf { it.isNotBlank() },
                                customTitleImagePath = titleImagePath,
                                customArtworkPath = artworkPath,
                                customMotionVideoPath = motionVideoPath
                            )
                        )
                        onDismiss()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = accentBg, contentColor = accentFg),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("Guardar", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun CustomizeMediaPickerRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    previewPath: String?,
    isVideo: Boolean,
    cardBg: Color,
    tonalBtnBg: Color,
    onPrimary: Color,
    onMuted: Color,
    onPick: () -> Unit,
    onClear: (() -> Unit)?
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cardBg,
        contentColor = onPrimary,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onPick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(tonalBtnBg)
            ) {
                if (!previewPath.isNullOrBlank() && !isVideo) {
                    AsyncImage(
                        model = File(previewPath),
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(46.dp)
                    )
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = onPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = onPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = onMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onClear != null) {
                IconButton(onClick = onClear) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Quitar",
                        tint = onMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
