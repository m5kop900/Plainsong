package com.simple.player

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.ComposeUIViewController

/** phase 1: an empty screen that proves shared Compose code runs on iOS */
fun MainViewController() = ComposeUIViewController {
    val colors = mono(isSystemInDarkTheme())
    MaterialTheme(colors) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Box(Modifier.safeDrawingPadding(), Alignment.Center) { Text("Plainsong", fontSize = 38.sp) }
        }
    }
}
