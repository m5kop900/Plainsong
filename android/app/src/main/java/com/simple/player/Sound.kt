package com.simple.player

import android.content.Context
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val outputTypes = setOf(
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_HDMI,
    AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_DOCK
)

fun outputDevices(audio: AudioManager) = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type in outputTypes }.distinctBy { outputKey(it) }

/** stays the same when a device is unplugged and comes back, unlike its id */
fun outputKey(d: AudioDeviceInfo) = "${d.type}:${d.productName}"

private fun outputName(d: AudioDeviceInfo) = when (d.type) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> tr("Phone speaker")
    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> tr("Wired headphones")
    else -> d.productName.toString()
}

/** the phone's media volume; follows the hardware buttons too */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VolumeBar() {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var level by remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()) }
    DisposableEffect(Unit) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { level = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() }
        }
        context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Outlined.VolumeDown, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            Slider(
                value = level,
                onValueChange = {
                    level = it
                    // "do not disturb" can refuse the change
                    runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(it), 0) }
                },
                valueRange = 0f..max.toFloat(),
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                thumb = { Box(Modifier.size(12.dp).background(colors.onBackground, CircleShape)) },
                track = {
                    Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(colors.outlineVariant)) {
                        Box(Modifier.fillMaxWidth((level / max).coerceIn(0f, 1f)).fillMaxHeight().background(colors.onBackground))
                    }
                }
            )
            Icon(Icons.AutoMirrored.Outlined.VolumeUp, tr("Volume"), Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        }
    }
}

/** output device and ReplayGain; the playback service picks both up from preferences */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundChips() {
    val context = LocalContext.current
    val p = prefs(context)
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var devices by remember { mutableStateOf(outputDevices(audio)) }
    DisposableEffect(Unit) {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) { devices = outputDevices(audio) }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) { devices = outputDevices(audio) }
        }
        audio.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        onDispose { audio.unregisterAudioDeviceCallback(callback) }
    }
    var output by remember { mutableStateOf(p.getString("output", "")!!) }
    var gain by remember { mutableStateOf(p.getString("replayGain", "track")!!) }
    var sheet by remember { mutableStateOf("") }
    val chosen = devices.firstOrNull { outputKey(it) == output }
    val modes = listOf("track" to tr("Track"), "album" to tr("Album"))
    // hidden unless switched on in Settings
    val enabled = remember { p.getBoolean("rgOn", false) }

    FilterChip(chosen != null, { sheet = "output" }, { Text(chosen?.let { outputName(it) } ?: tr("Automatic"), Modifier.widthIn(max = 110.dp), maxLines = 1) },
        leadingIcon = { Icon(Icons.Outlined.Speaker, tr("Output"), Modifier.size(18.dp)) }, shape = CircleShape)
    if (enabled) IconButton({ sheet = "gain" }) {
        Icon(Icons.Outlined.GraphicEq, tr("Replay gain"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (sheet.isNotEmpty()) ModalBottomSheet({ sheet = "" }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(if (sheet == "output") tr("Output") else tr("Replay gain"), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), fontSize = 22.sp)
            if (sheet == "output") {
                Pick(tr("Automatic"), chosen == null) { output = ""; p.edit().putString("output", "").apply(); sheet = "" }
                devices.forEach { d ->
                    Pick(outputName(d), d === chosen) { output = outputKey(d); p.edit().putString("output", output).apply(); sheet = "" }
                }
            } else {
                modes.forEach { (value, name) -> Pick(name, gain == value) { gain = value; p.edit().putString("replayGain", value).apply(); sheet = "" } }
                Text(tr("Turns loud songs down and quiet songs up, using the ReplayGain tags in your files. Songs without tags are not changed."),
                    Modifier.padding(horizontal = 24.dp, vertical = 8.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Pick(name: String, on: Boolean, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(horizontal = 24.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f))
        if (on) Icon(Icons.Outlined.Check, null)
    }
}
