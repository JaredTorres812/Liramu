package com.applemusic.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import com.applemusic.android.MainActivity
import com.applemusic.android.R

/**
 * Widget de pantalla de inicio estilo Apple Music para Liramu.
 * Muestra portada, título, artista y controles (anterior / play-pausa / siguiente).
 */
class LiramuMusicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val views = buildViews(
            context = context,
            title = lastTitle,
            subtitle = lastSubtitle,
            isPlaying = lastIsPlaying,
            artwork = lastArtwork
        )
        appWidgetIds.forEach { id ->
            runCatching { appWidgetManager.updateAppWidget(id, views) }
        }
    }

    companion object {
        private const val ACTION_PREV = "com.applemusic.android.action.PREV"
        private const val ACTION_TOGGLE = "com.applemusic.android.action.TOGGLE"
        private const val ACTION_NEXT = "com.applemusic.android.action.NEXT"

        @Volatile
        private var lastTitle: String? = null
        @Volatile
        private var lastSubtitle: String? = null
        @Volatile
        private var lastIsPlaying: Boolean = false
        @Volatile
        private var lastArtwork: Bitmap? = null

        fun updateAll(
            context: Context,
            title: String?,
            subtitle: String?,
            isPlaying: Boolean,
            artwork: Bitmap?
        ) {
            lastTitle = title
            lastSubtitle = subtitle
            lastIsPlaying = isPlaying
            lastArtwork = artwork
            runCatching {
                val appContext = context.applicationContext
                val mgr = AppWidgetManager.getInstance(appContext)
                val ids = mgr.getAppWidgetIds(ComponentName(appContext, LiramuMusicWidgetProvider::class.java))
                if (ids.isEmpty()) return
                val views = buildViews(appContext, title, subtitle, isPlaying, artwork)
                ids.forEach { id -> mgr.updateAppWidget(id, views) }
            }
        }

        private fun buildViews(
            context: Context,
            title: String?,
            subtitle: String?,
            isPlaying: Boolean,
            artwork: Bitmap?
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_liramu_music)
            views.setTextViewText(R.id.widget_title, title?.takeIf { it.isNotBlank() } ?: "Sin reproducción")
            views.setTextViewText(R.id.widget_artist, subtitle?.takeIf { it.isNotBlank() } ?: "Toca para abrir Liramu")
            views.setImageViewResource(
                R.id.widget_play_pause,
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )
            if (artwork != null && !artwork.isRecycled) {
                val scaled = runCatching { Bitmap.createScaledBitmap(artwork, 192, 192, true) }.getOrNull() ?: artwork
                views.setImageViewBitmap(R.id.widget_artwork, scaled)
            } else {
                views.setImageViewResource(R.id.widget_artwork, R.drawable.ic_stat_liramu)
            }

            val openIntent = PendingIntent.getActivity(
                context,
                300,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_artwork, openIntent)
            views.setOnClickPendingIntent(R.id.widget_meta, openIntent)
            views.setOnClickPendingIntent(R.id.widget_prev, actionPendingIntent(context, ACTION_PREV, 301))
            views.setOnClickPendingIntent(R.id.widget_play_pause, actionPendingIntent(context, ACTION_TOGGLE, 302))
            views.setOnClickPendingIntent(R.id.widget_next, actionPendingIntent(context, ACTION_NEXT, 303))
            return views
        }

        private fun actionPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                reqCode,
                Intent(action).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
    }
}
