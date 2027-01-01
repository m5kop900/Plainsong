package com.simple.player

import android.content.Intent
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private lateinit var audio: AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private var mutedPause = false
    private var effects: Effects? = null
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
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = route()
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            route()
            val headphones = added.any { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            if (headphones && unplugPause && prefs(this@PlaybackService).getBoolean("headset", false)) player.play()
        }
    }
    private val changes = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "silence" || key == "sleepAt") apply()
        if (key == "eqOn" || key == "eqBands" || key == "eqPreamp" || key == "eqBass") effects?.apply()
        if (key == "fav") { buttons(); Widget.update(this) }
        if (key == "output") route()
        if (key == "replayGain" || key == "rgOn") replayGain()
    }

    /** the chosen output while it is connected, otherwise wherever Android sends music */
    private fun route() {
        val wanted = prefs(this).getString("output", "")!!
        player.setPreferredAudioDevice(outputDevices(audio).firstOrNull { outputKey(it) == wanted })
    }

    private fun replayGain() {
        val tags = HashMap<String, String>()
        for (group in player.currentTracks.groups) for (i in 0 until group.length) {
            if (!group.isTrackSelected(i)) continue
            val metadata = group.getTrackFormat(i).metadata ?: continue
            for (j in 0 until metadata.length()) when (val e = metadata.get(j)) {
                is TextInformationFrame -> e.description?.let { tags[it.lowercase()] = e.values.first() } // MP3
                is InternalFrame -> tags[e.description.lowercase()] = e.text // M4A
                is VorbisComment -> tags[e.key.lowercase()] = e.value // FLAC, Ogg, Opus
            }
        }
        val p = prefs(this)
        val db = if (p.getBoolean("rgOn", false)) replayDb(tags, p.getString("replayGain", "track")!!) else 0f
        player.volume = replayVolume(db)
        effects?.boost = replayBoost(db)
    }

    private fun button(action: String, name: String, icon: Int) = CommandButton.Builder()
        .setDisplayName(tr(name)).setIconResId(icon).setSessionCommand(SessionCommand(action, Bundle.EMPTY)).build()

    /** shuffle, repeat and favorite in the media notification. Android 13+ shows only the first two extra buttons */
    private fun buttons() {
        val liked = player.currentMediaItem?.mediaId in prefs(this).getStringSet("fav", emptySet())!!
        session?.setCustomLayout(listOf(
            button("shuffle", "Shuffle", if (player.shuffleModeEnabled) R.drawable.ic_shuffle_on else R.drawable.ic_shuffle),
            button("repeat", "Repeat", when (player.repeatMode) {
                Player.REPEAT_MODE_ONE -> R.drawable.ic_repeat_one
                Player.REPEAT_MODE_ALL -> R.drawable.ic_repeat_on
                else -> R.drawable.ic_repeat
            }),
            button("fav", "Favorite", if (liked) R.drawable.ic_heart_on else R.drawable.ic_heart)))
    }

    private fun command(action: String) {
        when (action) {
            "shuffle" -> player.shuffleModeEnabled = !player.shuffleModeEnabled
            "repeat" -> player.repeatMode = when (player.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            "fav" -> player.currentMediaItem?.mediaId?.takeIf { it.toLongOrNull() != null }?.let { id ->
                val old = prefs(this).getStringSet("fav", emptySet())!!
                prefs(this).edit().putStringSet("fav", if (id in old) old - id else old + id).apply()
            }
        }
    }

    private fun checkVolume() {
        val silent = audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
        if (silent && player.playWhenReady && prefs(this).getBoolean("zero", true)) {
            Diag.log("paused: volume is zero")
            player.pause()
            mutedPause = true
        } else if (!silent && mutedPause) {
            mutedPause = false
            player.play()
        }
    }

    /** the playing song goes first without a break, everything else follows in a new random order */
    private fun reshuffle() {
        val count = player.mediaItemCount
        if (count < 2) return
        val now = player.currentMediaItemIndex
        val rest = (0 until count).filter { it != now }.map { player.getMediaItemAt(it) }.shuffled()
        player.removeMediaItems(now + 1, count)
        player.removeMediaItems(0, now)
        player.addMediaItems(rest)
    }

    private fun saveModes() {
        prefs(this).edit().putInt("repeat", player.repeatMode).putBoolean("shuffle", player.shuffleModeEnabled).apply()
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
        prefs(this).edit().putInt("index", player.currentMediaItemIndex).putLong("position", player.currentPosition).apply()
    }

    private var lastPlayed = -1L
    private fun remember(id: Long) {
        if (id == lastPlayed) return
        lastPlayed = id
        val p = prefs(this)
        p.edit().putString("recent", pushRecent(idList(p.getString("recent", "")!!), id).joinToString(",")).apply()
    }

    private fun saveQueue() {
        val ids = (0 until player.mediaItemCount).joinToString(",") { player.getMediaItemAt(it).mediaId }
        val names = remoteNames((0 until player.mediaItemCount).map { player.getMediaItemAt(it) })
        prefs(this).edit().putString("queue", ids).putString("queueRemote", encodeNames(names).toString()).apply()
    }

    private val progress = object : Runnable {
        override fun run() {
            if (!player.isPlaying) return
            if (getSystemService(android.os.PowerManager::class.java).isInteractive) Widget.progress(this@PlaybackService, player)
            handler.postDelayed(this, 1000)
        }
    }

    /** Media3 leaves the notification's clock alone after a seek or a repeat, and some phones keep an old seek bar:
     *  send both the position again, after a jump and every few seconds while the screen is on */
    private val sync = object : Runnable {
        override fun run() {
            if (getSystemService(android.os.PowerManager::class.java).isInteractive) {
                buttons() // setting the buttons also publishes the playback state, position included
                session?.let { onUpdateNotification(it, player.playWhenReady) }
            }
            if (player.isPlaying) handler.postDelayed(this, 5000)
        }
    }

    private fun restore() {
        val p = prefs(this)
        val names = runCatching { decodeNames(org.json.JSONObject(p.getString("queueRemote", "{}")!!)) }.getOrDefault(emptyMap())
        val items = p.getString("queue", "")!!.split(",").filter { isRemote(it) || it.toLongOrNull() != null }.map { savedItem(it, names) }
        if (items.isEmpty()) return
        player.setMediaItems(items, p.getInt("index", 0).coerceIn(items.indices), p.getLong("position", 0))
        player.prepare()
    }

    override fun onCreate() {
        super.onCreate()
        Diag.init(this)
        applyLanguage(this)
        Diag.log("service created")
        audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        player = ExoPlayer.Builder(this).setAudioAttributes(attributes, true).setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK).build()
        val id = audio.generateAudioSessionId()
        player.setAudioSessionId(id)
        prefs(this).edit().putInt("session", id).apply()
        effects = Effects(this, id).also { it.describe(); it.apply() }
        player.setPlaybackSpeed(prefs(this).getFloat("speed", 1f))
        player.repeatMode = prefs(this).getInt("repeat", Player.REPEAT_MODE_OFF)
        // shuffle rearranges the queue itself, so playback always follows the order on screen
        player.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(0))
        player.shuffleModeEnabled = prefs(this).getBoolean("shuffle", false)
        restore()
        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) = replayGain()
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                unplugPause = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
                if (playWhenReady) mutedPause = false
                save()
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { save(); buttons() }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (shuffleModeEnabled) reshuffle()
                saveModes()
                buttons()
            }
            override fun onRepeatModeChanged(repeatMode: Int) { saveModes(); buttons() }
        })
        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volume)
        audio.registerAudioDeviceCallback(devices, handler)
        prefs(this).registerOnSharedPreferenceChangeListener(changes)
        apply()
        route()
        player.addListener(object : Player.Listener {
            // keep the place after seeking while paused
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) = save()
            override fun onEvents(p: Player, events: Player.Events) {
                if (p.isPlaying) p.currentMediaItem?.mediaId?.toLongOrNull()?.let { remember(it) }
                Widget.save(this@PlaybackService, p)
                handler.removeCallbacks(progress)
                if (p.isPlaying) handler.postDelayed(progress, 1000)
                if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_POSITION_DISCONTINUITY)) {
                    // a short wait, so that the new position has reached the notification's controller
                    handler.removeCallbacks(sync)
                    handler.postDelayed(sync, 300)
                }
            }
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                saveQueue()
                // removing or moving songs shifts the playing one without a transition
                save()
            }
        })
        session = MediaSession.Builder(this, player).setCallback(object : MediaSession.Callback {
            override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                listOf("fav", "shuffle", "repeat").forEach { commands.add(SessionCommand(it, Bundle.EMPTY)) }
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(commands.build()).build()
            }
            override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                command(customCommand.customAction)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            // rebuild each file's address from its id, so a tapped track is always playable
            override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
                Futures.immediateFuture(mediaItems.map {
                    it.buildUpon().setUri(if (it.mediaId.startsWith("http://")) android.net.Uri.parse(it.mediaId)
                        else ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it.mediaId.toLong())).build()
                }.toMutableList())
        })
            // tapping the notification opens the app
            .setSessionActivity(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()
        buttons()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        Diag.log("service destroyed")
        save()
        handler.removeCallbacks(sleep)
        handler.removeCallbacks(progress)
        handler.removeCallbacks(sync)
        contentResolver.unregisterContentObserver(volume)
        audio.unregisterAudioDeviceCallback(devices)
        prefs(this).unregisterOnSharedPreferenceChangeListener(changes)
        effects?.release()
        session?.release()
        player.release()
        session = null
        super.onDestroy()
    }
}
