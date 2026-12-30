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
fun widgetDefault(key: String) = key !in listOf("shuffle", "fav", "repeat")

val widgetParts = listOf(Triple("progress", "Progress bar", 0), Triple("cover", "Cover", 0), Triple("title", "Title", 0), Triple("artist", "Artist", 0),
    Triple("prev", "Previous", R.id.prev), Triple("play", "Play / pause", R.id.play), Triple("next", "Next", R.id.next),
    Triple("shuffle", "Shuffle", R.id.shuffle), Triple("fav", "Favorite", R.id.fav), Triple("repeat", "Repeat", R.id.repeat))

class Widget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = update(context)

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
                .putInt("wRepeat", player.repeatMode)
                .putLong("wPos", player.currentPosition).putLong("wDur", player.duration.coerceAtLeast(0)).apply()
            update(c)
        }

        /** only the bar and elapsed time, once a second */
        fun progress(c: Context, player: Player) {
            val manager = AppWidgetManager.getInstance(c)
            val ids = manager.getAppWidgetIds(ComponentName(c, Widget::class.java))
            if (ids.isEmpty()) return
            val v = RemoteViews(c.packageName, R.layout.widget)
            bar(c, v, player.currentPosition, player.duration.coerceAtLeast(0))
            manager.partiallyUpdateAppWidget(ids, v)
        }

        private fun time(ms: Long) = "%02d:%02d".format(ms / 60000, ms / 1000 % 60)

        private fun ink(c: Context) = if (Color.luminance(prefs(c).getInt("wColor", 0xFF1B1D30.toInt())) > 0.4f) 0xFF1A1A17.toInt() else 0xFFE4E2EC.toInt()

        private fun bar(c: Context, v: RemoteViews, position: Long, duration: Long) {
            val out = Bitmap.createBitmap(600, 18, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink(c); alpha = 60 }
            canvas.drawRoundRect(0f, 3f, 600f, 15f, 6f, 6f, paint)
            paint.alpha = 255
            val x = if (duration > 0) 600f * position.coerceIn(0, duration) / duration else 0f
            canvas.drawRoundRect(0f, 3f, x, 15f, 6f, 6f, paint)
            v.setImageViewBitmap(R.id.bar, out)
            v.setTextViewText(R.id.pos, time(position))
            v.setTextViewText(R.id.dur, time(duration))
        }

        private var coverId: String? = null
        private var coverArt: Bitmap? = null

        fun update(c: Context) {
            val manager = AppWidgetManager.getInstance(c)
            val ids = manager.getAppWidgetIds(ComponentName(c, Widget::class.java))
            ids.forEach { id ->
                val options = manager.getAppWidgetOptions(id)
                // in portrait a widget is its minimum width and maximum height
                manager.updateAppWidget(id, views(c, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)))
            }
        }

        fun views(c: Context, width: Int = 0, height: Int = 0): RemoteViews {
            val p = prefs(c)
            val v = RemoteViews(c.packageName, R.layout.widget)
            fun shown(key: String) = p.getBoolean("w_$key", widgetDefault(key)) && widgetFits(key, width, height)
            val pad = ((if (height in 1..129) 6 else 16) * c.resources.displayMetrics.density).toInt()
            v.setViewPadding(R.id.content, pad, pad, pad, pad)
            val back = p.getInt("wColor", 0xFF1B1D30.toInt())
            val alpha = p.getInt("wAlpha", 85) * 255 / 100
            val ink = ink(c)
            val id = p.getString("wId", null)
            if (id != coverId) {
                coverId = id
                coverArt = id?.toLongOrNull()?.let {
                    runCatching { embeddedCover(c, ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it))?.asAndroidBitmap() }.getOrNull()
                }
            }
            val cover = coverArt
            val blurred = p.getBoolean("wBlur", false) && cover != null
            if (blurred) v.setImageViewBitmap(R.id.bg, blur(cover!!, back)) else v.setImageViewResource(R.id.bg, R.drawable.widget_bg)
            v.setInt(R.id.bg, "setColorFilter", if (blurred) 0 else back)
            v.setInt(R.id.bg, "setImageAlpha", alpha)

            v.setViewVisibility(R.id.cover, if (shown("cover")) View.VISIBLE else View.GONE)
            if (cover != null) v.setImageViewBitmap(R.id.cover, Bitmap.createScaledBitmap(cover, 200, 200, true))
            else v.setImageViewResource(R.id.cover, R.drawable.ic_play)
            v.setViewVisibility(R.id.progress, if (shown("progress")) View.VISIBLE else View.GONE)
            v.setTextColor(R.id.pos, ink)
            v.setTextColor(R.id.dur, ink)
            bar(c, v, p.getLong("wPos", 0), p.getLong("wDur", 0))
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
