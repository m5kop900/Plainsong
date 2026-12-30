package com.simple.player

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val previewSizes = listOf("Small" to (200 to 100), "Medium" to (260 to 170), "Large" to (300 to 200))

class WidgetSettings : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyLanguage(this)
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)))
        val p = prefs(this)
        var version by mutableIntStateOf(0)
        fun apply(change: android.content.SharedPreferences.Editor.() -> Unit) {
            p.edit().apply(change).apply()
            Widget.update(this)
            version++
        }
        setContent {
            MaterialTheme(darkColorScheme(primary = Color(0xFFF0EDE4), onPrimary = Color.Black)) {
                CompositionLocalProvider(LocalLayoutDirection provides if (Lang.persian) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                Surface(Modifier.fillMaxSize()) {
                    var color by remember { mutableIntStateOf(p.getInt("wColor", 0xFF1B1D30.toInt())) }
                    var alpha by remember { mutableFloatStateOf(p.getInt("wAlpha", 85).toFloat()) }
                    var blur by remember { mutableStateOf(p.getBoolean("wBlur", false)) }
                    var hex by remember { mutableStateOf("") }
                    fun pick(value: Int) { color = value; apply { putInt("wColor", value) } }
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(10.dp)) {
                        Text(tr("Widget"), style = MaterialTheme.typography.headlineMedium)
                        var size by remember { mutableIntStateOf(1) }
                        val (width, height) = previewSizes[size].second
                        Box(Modifier.fillMaxWidth().background(Color(0xFF6E6E6A)).padding(12.dp), Alignment.Center) {
                            // the real widget layout, drawn by the system
                            AndroidView({ FrameLayout(it) }, Modifier.size(width.dp, height.dp)) { frame ->
                                version.let {}
                                frame.removeAllViews()
                                frame.addView(Widget.views(frame.context, width, height).apply(frame.context, frame))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            previewSizes.forEachIndexed { i, (name, _) -> FilterChip(size == i, { size = i }, { Text(tr(name)) }) }
                        }
                        Text(tr("Background color"))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(0xFF000000, 0xFF14140F, 0xFF55554F, 0xFFF5F2EA, 0xFFFFFFFF, 0xFF1B1D30).forEach {
                                Box(Modifier.size(40.dp).background(Color(it), CircleShape)
                                    .border(if (color == it.toInt()) 3.dp else 1.dp, Color.Gray, CircleShape).clickable { pick(it.toInt()) })
                            }
                        }
                        OutlinedTextField(hex, { typed ->
                            hex = typed
                            val digits = typed.removePrefix("#")
                            if (digits.length == 6) digits.toIntOrNull(16)?.let { pick(it or 0xFF000000.toInt()) }
                        }, singleLine = true, placeholder = { Text("#RRGGBB") })
                        Text(tr("Opacity %s%%", alpha.toInt()))
                        Slider(alpha, { alpha = it }, valueRange = 0f..100f, onValueChangeFinished = { apply { putInt("wAlpha", alpha.toInt()) } })
                        Toggle(tr("Blurred cover as background"), blur) { blur = it; apply { putBoolean("wBlur", it) } }
                        Text(tr("Show"))
                        widgetParts.forEach { (key, label, _) ->
                            var on by remember { mutableStateOf(p.getBoolean("w_$key", widgetDefault(key))) }
                            Toggle(tr(label), on) { on = it; apply { putBoolean("w_$key", it) } }
                        }
                        Button({ finish() }) { Text(tr("Done")) }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun Toggle(label: String, on: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(on, change)
    }
}
