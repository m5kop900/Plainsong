package com.simple.player

import android.Manifest
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** which editor is open; global so that any menu can open one */
object Editors {
    var tags by mutableStateOf<List<Track>?>(null)
    var lyrics by mutableStateOf<Track?>(null)
    /** raised after an .lrc is saved, so the player reads it again */
    var lyricsVersion by mutableIntStateOf(0)
}

/** Saving runs here, outside any screen, so leaving or rotating cannot stop it halfway. */
object TagJob {
    var progress by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
    /** raised after every save, so the library is read again */
    var version by mutableIntStateOf(0)
        private set
    /** songs edited since the app started; their covers are read from the file, not Android's thumbnails */
    val edited = mutableSetOf<Long>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun start(context: Context, player: Player?, tracks: List<Track>, edit: TagEdit) {
        if (progress != null) return
        progress = "0/${tracks.size}"
        val app = context.applicationContext
        scope.launch {
            val ids = tracks.map { "${it.id}" }.toSet()
            // let go of a file the player is reading before replacing it
            val busy = player != null && listOf(player.currentMediaItemIndex, player.nextMediaItemIndex)
                .any { it in 0 until player.mediaItemCount && player.getMediaItemAt(it).mediaId in ids }
            val wasPlaying = player?.playWhenReady == true
            val position = player?.currentPosition ?: 0
            if (busy) player?.stop()

            val saved = mutableListOf<Track>()
            val failed = mutableListOf<String>()
            tracks.forEachIndexed { i, t ->
                progress = "${i + 1}/${tracks.size}"
                val result = withContext(Dispatchers.IO) { runCatching { TagSave.save(app, t.id, t.uri, edit) } }
                result.onSuccess { saved += t }.onFailure {
                    Diag.log("tag save failed for ${t.id}: ${it.message}")
                    failed += "${t.title}: ${tr(it.message.orEmpty())}"
                }
            }
            withContext(Dispatchers.IO) { runCatching { TagSave.rescan(app, saved.map { it.uri }) } }
            saved.forEach { edited += it.id; forgetCover(it.id) }

            if (player != null) {
                val changed = saved.associateBy { "${it.id}" }
                for (i in 0 until player.mediaItemCount) {
                    val t = changed[player.getMediaItemAt(i).mediaId] ?: continue
                    player.replaceMediaItem(i, t.copy(title = edit.title?.takeIf { it.isNotEmpty() } ?: t.title,
                        artist = edit.artist?.takeIf { it.isNotEmpty() } ?: t.artist).item())
                }
                if (busy) {
                    player.prepare()
                    player.seekTo(position)
                    player.playWhenReady = wasPlaying
                }
            }
            version++
            progress = null
            if (failed.isEmpty()) Toast.makeText(app, tr("Saved"), Toast.LENGTH_SHORT).show()
            else error = tr("%s saved, %s not changed.", saved.size, failed.size) + "\n\n" + failed.take(8).joinToString("\n")
        }
    }
}

/** asks Android for permission to change these songs, then runs the action */
@Composable
fun rememberWriteAccess(): (List<Uri>, () -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun finish(ok: Boolean) {
        if (ok) pending?.invoke() else Toast.makeText(context, tr("Permission is needed to change the files"), Toast.LENGTH_LONG).show()
        pending = null
    }
    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { finish(it.resultCode == Activity.RESULT_OK) }
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { finish(it) }
    return { uris, action ->
        pending = action
        if (Build.VERSION.SDK_INT >= 30) {
            if (uris.size > 2000) Toast.makeText(context, tr("Choose 2000 songs or fewer at a time"), Toast.LENGTH_LONG).show()
            else system.launch(IntentSenderRequest.Builder(MediaStore.createWriteRequest(context.contentResolver, uris).intentSender).build())
        } else if (context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == 0) finish(true)
        else legacy.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
}

/** progress, errors, and originals left over from an interrupted save; shown above every screen */
@Composable
fun SaveStatus() {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf(emptyList<Uri>()) }
    var retry by remember { mutableIntStateOf(0) }
    val access = rememberWriteAccess()
    LaunchedEffect(retry) {
        // never while a save is running: its files look the same as leftovers
        if (TagJob.progress == null) waiting = withContext(Dispatchers.IO) { runCatching { TagSave.recover(context) }.getOrDefault(emptyList()) }
    }
    TagJob.progress?.let { AlertDialog({}, confirmButton = {}, title = { Text(tr("Saving %s", it)) }, text = { Text(tr("Keep the app open until this finishes.")) }) }
    TagJob.error?.let { AlertDialog({ TagJob.error = null }, confirmButton = { TextButton({ TagJob.error = null }) { Text(tr("OK")) } }, text = { Text(it) }) }
    if (waiting.isNotEmpty()) AlertDialog({ waiting = emptyList() },
        title = { Text(tr("Restore songs")) },
        text = { Text(tr("A tag save was interrupted. Allow access so the original files can be put back.")) },
        confirmButton = { TextButton({ val uris = waiting; waiting = emptyList(); access(uris) { retry++ } }) { Text(tr("Restore")) } },
        dismissButton = { TextButton({ waiting = emptyList() }) { Text(tr("Later")) } })
}
