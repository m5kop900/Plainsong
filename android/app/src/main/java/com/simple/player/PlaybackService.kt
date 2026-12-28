package com.simple.player

import android.content.ContentUris
import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private lateinit var audio: AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private var mutedPause = false
    private var unplugPause = false

    private val sleep = Runnable {
        mutedPause = false
        unplugPause = false
        player.pause()
        prefs(this).edit().putLong("sleepAt", 0).putInt("sleep", 0).apply()
    }
    private val volume = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) = checkVolume()
    }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            val headphones = added.any { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            if (headphones && unplugPause && prefs(this@PlaybackService).getBoolean("headset", false)) player.play()
        }
    }
    private val changes = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "silence" || key == "sleepAt") apply()
    }

    private fun checkVolume() {
        val silent = audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
        if (silent && player.playWhenReady && prefs(this).getBoolean("zero", true)) {
            player.pause()
            mutedPause = true
        } else if (!silent && mutedPause) {
            mutedPause = false
            player.play()
        }
    }

    private fun apply() {
        val p = prefs(this)
        player.skipSilenceEnabled = p.getBoolean("silence", false)
        handler.removeCallbacks(sleep)
        val left = p.getLong("sleepAt", 0) - System.currentTimeMillis()
        if (left > 0) handler.postDelayed(sleep, left)
    }

    private fun save() {
        if (player.mediaItemCount == 0) return
        val ids = (0 until player.mediaItemCount).joinToString(",") { player.getMediaItemAt(it).mediaId }
        prefs(this).edit().putString("queue", ids).putInt("index", player.currentMediaItemIndex).putLong("position", player.currentPosition).apply()
    }

    private fun restore() {
        val p = prefs(this)
        val items = p.getString("queue", "")!!.split(",").mapNotNull { it.toLongOrNull() }.map {
            MediaItem.Builder().setMediaId(it.toString()).setUri(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it)).build()
        }
        if (items.isEmpty()) return
        player.setMediaItems(items, p.getInt("index", 0).coerceIn(items.indices), p.getLong("position", 0))
        player.prepare()
    }

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        player = ExoPlayer.Builder(this).setAudioAttributes(attributes, true).setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL).build()
        val id = audio.generateAudioSessionId()
        player.setAudioSessionId(id)
        prefs(this).edit().putInt("session", id).apply()
        player.setPlaybackSpeed(prefs(this).getFloat("speed", 1f))
        restore()
        player.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                unplugPause = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
                if (playWhenReady) mutedPause = false
                save()
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = save()
        })
        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volume)
        audio.registerAudioDeviceCallback(devices, handler)
        prefs(this).registerOnSharedPreferenceChangeListener(changes)
        apply()
        session = MediaSession.Builder(this, player).setCallback(object : MediaSession.Callback {
            // rebuild each file's address from its id, so a tapped track is always playable
            override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
                Futures.immediateFuture(mediaItems.map {
                    it.buildUpon().setUri(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it.mediaId.toLong())).build()
                }.toMutableList())
        }).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        save()
        handler.removeCallbacks(sleep)
        contentResolver.unregisterContentObserver(volume)
        audio.unregisterAudioDeviceCallback(devices)
        prefs(this).unregisterOnSharedPreferenceChangeListener(changes)
        session?.release()
        player.release()
        session = null
        super.onDestroy()
    }
}
