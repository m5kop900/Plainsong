package com.simple.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.*
import android.graphics.*
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken

/** item key, label, button id (0 = not a button) */
val widgetParts = listOf(Triple("cover", "Cover", 0), Triple("title", "Title", 0), Triple("artist", "Artist", 0),
    Triple("prev", "Previous", R.id.prev), Triple("play", "Play / pause", R.id.play), Triple("next", "Next", R.id.next),
    Triple("shuffle", "Shuffle", R.id.shuffle), Triple("fav", "Favorite", R.id.fav), Triple("repeat", "Repeat", R.id.repeat))

class Widget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in widgetParts.map { it.first }) return super.onReceive(context, intent)
        val app = context.applicationContext
        val pending = goAsync()
        val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        future.addListener({
            runCatching {
                val c = future.get()
                when (action) {
                    "play" -> if (c.isPlaying) c.pause() else { c.prepare(); c.play() }
                    "prev" -> c.seekToPrevious()
                    "next" -> c.seekToNext()
                    else -> c.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), Bundle.EMPTY)
                }
            }
            Handler(Looper.getMainLooper()).postDelayed({ MediaController.releaseFuture(future); pending.finish() }, 1500)
        }, ContextCompat.getMainExecutor(app))
    }

    companion object {
        fun save(c: Context, player: Player) {
            val item = player.currentMediaItem
            prefs(c).edit().putString("wId", item?.mediaId)
                .putString("wTitle", player.mediaMetadata.title?.toString())
                .putString("wArtist", player.mediaMetadata.artist?.toString())
                .putBoolean("wPlaying", player.isPlaying).putBoolean("wShuffle", player.shuffleModeEnabled)
                .putInt("wRepeat", player.repeatMode).apply()
            update(c)
        }

        fun update(c: Context) {
            val manager = AppWidgetManager.getInstance(c)
            val ids = manager.getAppWidgetIds(ComponentName(c, Widget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(c))
        }

        private fun views(c: Context): RemoteViews {
            val p = prefs(c)
            val v = RemoteViews(c.packageName, R.layout.widget)
            fun shown(key: String) = p.getBoolean("w_$key", key !in listOf("shuffle", "repeat"))
            val back = p.getInt("wColor", 0xFF14140F.toInt())
            val alpha = p.getInt("wAlpha", 85) * 255 / 100
            val ink = if (Color.luminance(back) > 0.4f) 0xFF1A1A17.toInt() else 0xFFF0EDE4.toInt()
            val id = p.getString("wId", null)
            val cover = id?.toLongOrNull()?.let {
                runCatching { embeddedCover(c, ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it))?.asAndroidBitmap() }.getOrNull()
            }

            val blurred = p.getBoolean("wBlur", false) && cover != null
            if (blurred) v.setImageViewBitmap(R.id.bg, blur(cover!!, back)) else v.setImageViewResource(R.id.bg, R.drawable.widget_bg)
            v.setInt(R.id.bg, "setColorFilter", if (blurred) 0 else back)
            v.setInt(R.id.bg, "setImageAlpha", alpha)

            v.setViewVisibility(R.id.cover, if (shown("cover") && cover != null) View.VISIBLE else View.GONE)
            if (cover != null) v.setImageViewBitmap(R.id.cover, Bitmap.createScaledBitmap(cover, 160, 160, true))
            listOf(Triple(R.id.title, "title", p.getString("wTitle", null) ?: "Plainsong"),
                Triple(R.id.artist, "artist", p.getString("wArtist", null) ?: "")).forEach { (view, key, text) ->
                v.setViewVisibility(view, if (shown(key)) View.VISIBLE else View.GONE)
                v.setTextViewText(view, text)
                v.setTextColor(view, ink)
            }

            val liked = id in p.getStringSet("fav", emptySet())!!
            val icons = mapOf("prev" to R.drawable.ic_prev, "next" to R.drawable.ic_next,
                "play" to if (p.getBoolean("wPlaying", false)) R.drawable.ic_pause else R.drawable.ic_play,
                "shuffle" to if (p.getBoolean("wShuffle", false)) R.drawable.ic_shuffle_on else R.drawable.ic_shuffle,
                "fav" to if (liked) R.drawable.ic_heart_on else R.drawable.ic_heart,
                "repeat" to when (p.getInt("wRepeat", 0)) { 1 -> R.drawable.ic_repeat_one; 2 -> R.drawable.ic_repeat_on; else -> R.drawable.ic_repeat })
            widgetParts.filter { it.third != 0 }.forEachIndexed { i, (key, _, button) ->
                v.setViewVisibility(button, if (shown(key)) View.VISIBLE else View.GONE)
                v.setImageViewResource(button, icons.getValue(key))
                v.setInt(button, "setColorFilter", ink)
                v.setOnClickPendingIntent(button, PendingIntent.getBroadcast(c, i, Intent(c, Widget::class.java).setAction(key), PendingIntent.FLAG_IMMUTABLE))
            }
            v.setOnClickPendingIntent(R.id.info, PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            return v
        }

        /** widgets cannot blur the wallpaper, so this blurs the cover by shrinking and re-enlarging it */
        private fun blur(cover: Bitmap, tint: Int): Bitmap {
            val out = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.clipPath(Path().apply { addRoundRect(0f, 0f, 400f, 200f, 32f, 32f, Path.Direction.CW) })
            canvas.drawBitmap(Bitmap.createScaledBitmap(cover, 12, 12, true), null, RectF(0f, -100f, 400f, 300f), paint)
            canvas.drawColor((tint and 0x00FFFFFF) or 0x99000000.toInt())
            return out
        }
    }
}
