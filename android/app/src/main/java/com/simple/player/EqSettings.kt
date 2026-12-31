package com.simple.player

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun EqSettings() {
    val p = prefs(LocalContext.current)
    val frequencies = remember { idList(p.getString("eqFreqs", "")!!).map { it.toInt() } }
    val min = p.getInt("eqMin", -1500)
    val max = p.getInt("eqMax", 1500)
    var on by remember { mutableStateOf(p.getBoolean("eqOn", false)) }
    var preset by remember { mutableStateOf(p.getString("eqPreset", "Flat")!!) }
    var levels by remember {
        mutableStateOf(p.getString("eqBands", "")!!.split(",").mapNotNull { it.toIntOrNull() }
            .let { saved -> List(frequencies.size) { saved.getOrNull(it) ?: 0 } })
    }
    var preamp by remember { mutableStateOf(p.getInt("eqPreamp", 0)) }
    var bass by remember { mutableStateOf(p.getInt("eqBass", 0)) }
    fun save(name: String, new: List<Int>) {
        preset = name
        levels = new
        p.edit().putString("eqPreset", name).putString("eqBands", new.joinToString(",")).apply()
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Equalizer"), Modifier.weight(1f))
            Switch(on, { on = it; p.edit().putBoolean("eqOn", it).apply() }, enabled = frequencies.isNotEmpty())
        }
        if (frequencies.isEmpty()) Text(tr("This phone does not offer a built-in equalizer."), fontSize = 13.sp)
        else if (on) {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                eqPresets.forEach { (name, gains) ->
                    FilterChip(preset == name, { save(name, presetLevels(gains, frequencies, min, max)) }, { Text(tr(name)) })
                }
            }
            Text("${tr("Preamp")}: ${"%+.1f".format(preamp / 100f)} dB", fontSize = 13.sp)
            Slider(preamp.toFloat(), { preamp = it.toInt() }, valueRange = -1200f..1200f,
                onValueChangeFinished = { p.edit().putInt("eqPreamp", preamp).apply() })
            Text("${tr("Bass")}: ${bass / 10}%", fontSize = 13.sp)
            Slider(bass.toFloat(), { bass = it.toInt() }, valueRange = 0f..1000f,
                onValueChangeFinished = { p.edit().putInt("eqBass", bass).apply() })
            frequencies.forEachIndexed { i, hz ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (hz >= 1000) "${hz / 1000}k" else "$hz", Modifier.width(44.dp), fontSize = 13.sp)
                    Slider(levels[i].toFloat(), { v -> preset = "Custom"; levels = levels.toMutableList().also { it[i] = v.toInt() } },
                        Modifier.weight(1f), valueRange = min.toFloat()..max.toFloat(), onValueChangeFinished = { save("Custom", levels) })
                    Text("${levels[i] / 100}", Modifier.width(36.dp).padding(start = 8.dp), fontSize = 13.sp)
                }
            }
        }
    }
}
