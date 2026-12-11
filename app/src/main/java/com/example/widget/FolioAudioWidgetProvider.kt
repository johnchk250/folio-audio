package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.player.FolioEngineHolder
import com.example.player.PlaybackUiState

class FolioAudioWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_PLAY_PAUSE = "com.example.action.WIDGET_PLAY_PAUSE"
        const val ACTION_REWIND = "com.example.action.WIDGET_REWIND"
        const val ACTION_FORWARD = "com.example.action.WIDGET_FORWARD"

        fun updateAllWidgets(context: Context, playbackState: PlaybackUiState) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val componentName = ComponentName(context, FolioAudioWidgetProvider::class.java)
            val widgetIds = appWidgetManager.getAppWidgetIds(componentName)
            if (widgetIds.isEmpty()) return

            for (appWidgetId in widgetIds) {
                val views = buildRemoteViews(context, playbackState)
                appWidgetManager.updateAppWidget(appWidgetId, views)
            }
        }

        private fun buildRemoteViews(context: Context, state: PlaybackUiState): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_folio_player)
            val book = state.currentBook
            if (book != null) {
                views.setTextViewText(R.id.widget_book_title, book.title)
                val chapterLabel = state.currentTrack?.displayTitle ?: "Chapter ${state.currentTrackIndex + 1}"
                views.setTextViewText(R.id.widget_chapter_title, "${book.author} • $chapterLabel")
                val remMin = (state.remainingBookMs / 60_000L).coerceAtLeast(0L)
                val remHr = remMin / 60
                val remMinPart = remMin % 60
                val remStr = if (remHr > 0) "${remHr}h ${remMinPart}m left" else "${remMinPart}m left"
                views.setTextViewText(R.id.widget_time_remaining, remStr)
            } else {
                views.setTextViewText(R.id.widget_book_title, context.getString(R.string.app_name))
                views.setTextViewText(R.id.widget_chapter_title, context.getString(R.string.widget_idle_subtitle))
                views.setTextViewText(R.id.widget_time_remaining, "")
            }

            val playIcon = if (state.isPlaying) {
                android.R.drawable.ic_media_pause
            } else {
                android.R.drawable.ic_media_play
            }
            views.setImageViewResource(R.id.widget_btn_play_pause, playIcon)

            val openAppIntent = PendingIntent.getActivity(
                context,
                100,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    if (book != null) putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppIntent)

            views.setOnClickPendingIntent(R.id.widget_btn_play_pause, widgetBroadcast(context, ACTION_PLAY_PAUSE, 101))
            views.setOnClickPendingIntent(R.id.widget_btn_rewind, widgetBroadcast(context, ACTION_REWIND, 102))
            views.setOnClickPendingIntent(R.id.widget_btn_forward, widgetBroadcast(context, ACTION_FORWARD, 103))

            return views
        }

        private fun widgetBroadcast(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, FolioAudioWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        FolioEngineHolder.ensureInitialized(context)
        val state = FolioEngineHolder.playbackController.state.value
        updateAllWidgets(context, state)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        FolioEngineHolder.ensureInitialized(context)
        val controller = FolioEngineHolder.playbackController
        val skipSec = controller.currentShortSkipSec
        when (intent.action) {
            ACTION_PLAY_PAUSE -> {
                controller.connectMediaSession()
                controller.togglePlayPause()
            }
            ACTION_REWIND -> {
                controller.connectMediaSession()
                controller.jumpRelativeSeconds(-skipSec, isLongJump = false)
            }
            ACTION_FORWARD -> {
                controller.connectMediaSession()
                controller.jumpRelativeSeconds(skipSec, isLongJump = false)
            }
        }
    }
}
