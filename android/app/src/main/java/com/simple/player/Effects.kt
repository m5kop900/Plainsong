package com.simple.player

import android.content.Context
import android.media.audiofx.Equalizer

/** the built-in equalizer, owned by the playback service; settings arrive through preferences */
class Effects(private val context: Context, private val session: Int) {
    private var equalizer: Equalizer? = null

    /** tells the settings page which bands this phone has */
    fun describe() {
        runCatching {
            val e = Equalizer(0, session)
            val frequencies = (0 until e.numberOfBands).joinToString(",") { "${e.getCenterFreq(it.toShort()) / 1000}" }
            val range = e.bandLevelRange
            e.release()
            prefs(context).edit().putString("eqFreqs", frequencies).putInt("eqMin", range[0].toInt()).putInt("eqMax", range[1].toInt()).apply()
        }.onFailure {
            Diag.log("no equalizer: ${it.message}")
            prefs(context).edit().putString("eqFreqs", "").apply()
        }
    }

    fun apply() {
        val p = prefs(context)
        if (!p.getBoolean("eqOn", false)) return release()
        runCatching {
            val e = equalizer ?: Equalizer(0, session).also { equalizer = it }
            val levels = p.getString("eqBands", "")!!.split(",").mapNotNull { it.toIntOrNull() }
            val range = e.bandLevelRange
            for (band in 0 until e.numberOfBands)
                e.setBandLevel(band.toShort(), (levels.getOrNull(band) ?: 0).coerceIn(range[0].toInt(), range[1].toInt()).toShort())
            e.setEnabled(true)
        }.onFailure { Diag.log("equalizer failed: ${it.message}") }
    }

    fun release() {
        runCatching { equalizer?.release() }
        equalizer = null
    }
}
