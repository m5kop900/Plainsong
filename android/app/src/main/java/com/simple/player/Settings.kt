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
import androidx.compose.ui.text.style.TextAlign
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
                Toast.makeText(context, tr("Pick the folder from the phone storage list, not Downloads or another app"), Toast.LENGTH_LONG).show()
                return@rememberLauncherForActivityResult
            }
            LrcFiles.allow(context, uri)
            p.edit().putString("tree", uri.toString()).apply()
            choose(DocumentsContract.getTreeDocumentId(uri))
        }
    }
    Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Text(tr("Music folder: %s", if (folder.isEmpty()) tr("whole phone") else folder.substringAfter(':').ifEmpty { tr("storage root") }), textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ tree.launch(null) }) { Text(tr("Choose folder")) }
            if (folder.isNotEmpty()) TextButton({ choose("") }) { Text(tr("Use whole phone")) }
        }
        Toggle(tr("Animations"), "anim", true, onAnim)
        Toggle(tr("Pause at zero volume"), "zero", true)
        Toggle(tr("Resume when headphones reconnect"), "headset", false)
        Toggle(tr("Skip silence"), "silence", false)
        Toggle(tr("Replay gain"), "rgOn", false)
        Toggle(tr("Hide clips under 30 seconds"), "hideShort", false) { rescan() }
        Choice("زبان / Language", listOf("system" to tr("System"), "en" to "English", "fa" to "فارسی"), p.getString("lang", "system")!!) {
            p.edit().putString("lang", it).apply()
            applyLanguage(context)
            (context as? android.app.Activity)?.recreate()
        }
        Choice(tr("Theme"), listOf("system" to tr("System"), "light" to tr("Light"), "dark" to tr("Dark")), theme, onTheme)
        var speed by remember { mutableStateOf(p.getFloat("speed", 1f)) }
        Choice(tr("Speed"), listOf(0.75f, 1f, 1.25f, 1.5f).map { it to "${it}x" }, speed) {
            speed = it; p.edit().putFloat("speed", it).apply(); player?.setPlaybackSpeed(it)
        }
        var sleep by remember { mutableStateOf(if (p.getLong("sleepAt", 0) > System.currentTimeMillis()) p.getInt("sleep", 0) else 0) }
        Choice(tr("Sleep timer (minutes)"), listOf(0, 15, 30, 60).map { it to if (it == 0) tr("Off") else "$it" }, sleep) {
            sleep = it
            p.edit().putInt("sleep", it).putLong("sleepAt", if (it == 0) 0L else System.currentTimeMillis() + it * 60_000L).apply()
        }
        EqSettings()
        OutlinedButton({
            val i = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
                .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, p.getInt("session", 0))
                .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
            missing = runCatching { eq.launch(i) }.isFailure
        }) { Text(tr("System equalizer")) }
        if (missing) Text(tr("This phone has no system equalizer."))
        val scope = rememberCoroutineScope()
        fun run(done: String, work: () -> Unit) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { runCatching(work).isSuccess }
                Toast.makeText(context, if (ok) done else tr("That did not work"), Toast.LENGTH_SHORT).show()
                rescan()
            }
        }
        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) run(tr("Exported")) { exportData(context, uri) } }
        val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) run(tr("Imported. Restart the app to apply settings.")) { importData(context, uri) } }
        Text(tr("Playlists, favorites and settings"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ save.launch("plainsong-backup.json") }) { Text(tr("Export")) }
            OutlinedButton({ open.launch(arrayOf("*/*")) }) { Text(tr("Import")) }
        }
        OutlinedButton({ context.startActivity(Intent(context, WidgetSettings::class.java)) }) { Text(tr("Customize widget")) }
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        OutlinedButton({
            clipboard.setText(androidx.compose.ui.text.AnnotatedString(Diag.read().ifEmpty { "-" }))
            Toast.makeText(context, tr("Log copied"), Toast.LENGTH_SHORT).show()
        }) { Text(tr("Copy diagnostic log")) }
        Text(tr("%s tracks on this phone", count), fontSize = 13.sp)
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
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (v, name) -> FilterChip(v == selected, { pick(v) }, { Text(name) }) }
        }
    }
}
