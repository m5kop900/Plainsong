package com.simple.player

import android.content.Intent
import android.media.audiofx.AudioEffect
import android.provider.DocumentsContract
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player

@Composable
fun Settings(player: Player?, count: Int, theme: String, onTheme: (String) -> Unit, anim: Boolean, onAnim: (Boolean) -> Unit, rescan: () -> Unit) {
    val context = LocalContext.current
    val p = prefs(context)
    val eq = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    var missing by remember { mutableStateOf(false) }
    var folder by remember { mutableStateOf(p.getString("folder", "")!!) }
    fun choose(value: String) { folder = value; p.edit().putString("folder", value).apply(); rescan() }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            if (uri.authority != "com.android.externalstorage.documents") {
                Toast.makeText(context, "Pick the folder from the phone storage list, not Downloads or another app", Toast.LENGTH_LONG).show()
                return@rememberLauncherForActivityResult
            }
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            p.edit().putString("tree", uri.toString()).apply()
            choose(DocumentsContract.getTreeDocumentId(uri))
        }
    }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Music folder: " + if (folder.isEmpty()) "whole phone" else folder.substringAfter(':').ifEmpty { "storage root" })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ tree.launch(null) }) { Text("Choose folder") }
            if (folder.isNotEmpty()) TextButton({ choose("") }) { Text("Use whole phone") }
        }
        Toggle("Animations", "anim", true, onAnim)
        Toggle("Pause at zero volume", "zero", true)
        Toggle("Resume when headphones reconnect", "headset", false)
        Toggle("Skip silence", "silence", false)
        Toggle("Hide clips under 30 seconds", "hideShort", false) { rescan() }
        Choice("Theme", listOf("system" to "System", "light" to "Light", "dark" to "Dark"), theme, onTheme)
        var speed by remember { mutableStateOf(p.getFloat("speed", 1f)) }
        Choice("Speed", listOf(0.75f, 1f, 1.25f, 1.5f).map { it to "${it}x" }, speed) {
            speed = it; p.edit().putFloat("speed", it).apply(); player?.setPlaybackSpeed(it)
        }
        var sleep by remember { mutableStateOf(if (p.getLong("sleepAt", 0) > System.currentTimeMillis()) p.getInt("sleep", 0) else 0) }
        Choice("Sleep timer (minutes)", listOf(0, 15, 30, 60).map { it to if (it == 0) "Off" else "$it" }, sleep) {
            sleep = it
            p.edit().putInt("sleep", it).putLong("sleepAt", if (it == 0) 0L else System.currentTimeMillis() + it * 60_000L).apply()
        }
        OutlinedButton({
            val i = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
                .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, p.getInt("session", 0))
                .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
            missing = runCatching { eq.launch(i) }.isFailure
        }) { Text("Equalizer") }
        if (missing) Text("This phone has no system equalizer.")
        val scope = rememberCoroutineScope()
        fun run(done: String, work: () -> Unit) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { runCatching(work).isSuccess }
                Toast.makeText(context, if (ok) done else "That did not work", Toast.LENGTH_SHORT).show()
                rescan()
            }
        }
        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) run("Exported") { exportData(context, uri) } }
        val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) run("Imported. Restart the app to apply settings.") { importData(context, uri) } }
        Text("Playlists, favorites and settings")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ save.launch("plainsong-backup.json") }) { Text("Export") }
            OutlinedButton({ open.launch(arrayOf("*/*")) }) { Text("Import") }
        }
        OutlinedButton({ context.startActivity(Intent(context, WidgetSettings::class.java)) }) { Text("Customize widget") }
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        OutlinedButton({
            clipboard.setText(androidx.compose.ui.text.AnnotatedString(Diag.read().ifEmpty { "empty" }))
            Toast.makeText(context, "Log copied", Toast.LENGTH_SHORT).show()
        }) { Text("Copy diagnostic log") }
        Text("$count tracks on this phone", fontSize = 13.sp)
    }
}

@Composable
private fun Toggle(label: String, key: String, default: Boolean, changed: (Boolean) -> Unit = {}) {
    val p = prefs(LocalContext.current)
    var on by remember { mutableStateOf(p.getBoolean(key, default)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(on, { on = it; p.edit().putBoolean(key, it).apply(); changed(it) })
    }
}

@Composable
private fun <T> Choice(label: String, options: List<Pair<T, String>>, selected: T, pick: (T) -> Unit) {
    Column {
        Text(label)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (v, name) -> FilterChip(v == selected, { pick(v) }, { Text(name) }) }
        }
    }
}
