package com.applemusic.android.ui.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.applemusic.android.R

private val WelcomeBg = Color(0xFF0A0A0C)
private val WelcomeAccent = Color(0xFFFA243C)
private val WelcomeTextPrimary = Color(0xFFF5F5F7)
private val WelcomeTextSecondary = Color(0xFF98989F)

/**
 * Pantalla de bienvenida sencilla y nativa mostrada al abrir la app por primera vez (sin sesión activa).
 * Permite iniciar sesión en Apple Music directamente y, al completarlo, entra a la app.
 */
@Composable
fun WelcomeOnboardingScreen(
    onSignInClick: () -> Unit,
    onContinueWithoutAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(WelcomeBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 36.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_liramu_fg),
                    contentDescription = "Liramu",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(68.dp)
                        .clip(RoundedCornerShape(18.dp))
                )

                Spacer(Modifier.height(24.dp))

                Text(
                    text = "Bienvenido a\nLiramu",
                    fontSize = 36.sp,
                    lineHeight = 40.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.8).sp,
                    color = WelcomeTextPrimary
                )

                Spacer(Modifier.height(36.dp))

                Column(verticalArrangement = Arrangement.spacedBy(26.dp)) {
                    WelcomeFeatureItem(
                        icon = Icons.Rounded.SurroundSound,
                        title = "Dolby Atmos",
                        description = "Escucha tus canciones con sonido espacial y envolvente."
                    )
                    WelcomeFeatureItem(
                        icon = Icons.Rounded.Lyrics,
                        title = "Portadas animadas y letras",
                        description = "Reproductor inmersivo con letras sincronizadas al instante."
                    )
                    WelcomeFeatureItem(
                        icon = Icons.Rounded.Palette,
                        title = "A tu estilo",
                        description = "Personaliza artistas, álbumes, portadas, videos y títulos."
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onSignInClick,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WelcomeAccent,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    Text(
                        text = "Iniciar sesión con Apple Music",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                TextButton(
                    onClick = onContinueWithoutAccount,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = WelcomeTextSecondary
                    )
                ) {
                    Text(
                        text = "Ahora no",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeFeatureItem(
    icon: ImageVector,
    title: String,
    description: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = WelcomeAccent,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(28.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = WelcomeTextPrimary
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = WelcomeTextSecondary,
                lineHeight = 20.sp
            )
        }
    }
}
