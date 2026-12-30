package com.simple.player

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

fun prefs(c: Context) = c.getSharedPreferences("s", Context.MODE_PRIVATE)

class MainActivity : ComponentActivity() {
    private var player by mutableStateOf<MediaController?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Diag.init(this)
        applyLanguage(this)
        Diag.log("start ${packageManager.getPackageInfo(packageName, 0).versionName} sdk ${Build.VERSION.SDK_INT}")
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        future.addListener({ if (!future.isCancelled) player = future.get() }, ContextCompat.getMainExecutor(this))
        setContent {
            var theme by remember { mutableStateOf(prefs(this).getString("theme", "system")!!) }
            val dark = if (theme == "system") isSystemInDarkTheme() else theme == "dark"
            val colors = mono(dark)
            MaterialTheme(colors) {
                Surface(Modifier.fillMaxSize(), color = colors.background) {
                    CompositionLocalProvider(LocalLayoutDirection provides if (Lang.persian) LayoutDirection.Rtl else LayoutDirection.Ltr, LocalTextStyle provides TextStyle(fontFamily = Sans, fontSize = 15.sp)) {
                        App(player, theme) { theme = it; prefs(this).edit().putString("theme", it).apply() }
                        Editors.lyrics?.let { t -> player?.let { p -> LrcEditor(t, p) { Editors.lyrics = null } } }
                        Editors.tags?.let { TagEditor(it, player) { Editors.tags = null } }
                        SaveStatus()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        player?.release()
        super.onDestroy()
    }
}
