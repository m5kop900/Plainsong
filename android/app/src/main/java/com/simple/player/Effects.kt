package com.simple.player

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer

/** the built-in equalizer, owned by the playback service; settings arrive through preferences */
class Effects(private val context: Context, private val session: Int) {
    private var equalizer: Equalizer? = null
    private var bass: BassBoost? = null
    private var loudness: LoudnessEnhancer? = null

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
            // a cut is taken off every band; a boost goes to the loudness enhancer, which limits instead of clipping
            val preamp = p.getInt("eqPreamp", 0)
            for (band in 0 until e.numberOfBands)
                e.setBandLevel(band.toShort(), ((levels.getOrNull(band) ?: 0) + minOf(preamp, 0)).coerceIn(range[0].toInt(), range[1].toInt()).toShort())
            e.setEnabled(true)
        }.onFailure { Diag.log("equalizer failed: ${it.message}") }

        val p2 = prefs(context)
        runCatching {
            val b = bass ?: BassBoost(0, session).also { bass = it }
            b.setStrength(p2.getInt("eqBass", 0).toShort())
            b.setEnabled(p2.getInt("eqBass", 0) > 0)
        }.onFailure { Diag.log("bass boost failed: ${it.message}") }
        runCatching {
            val l = loudness ?: LoudnessEnhancer(session).also { loudness = it }
            val gain = maxOf(p2.getInt("eqPreamp", 0), 0)
            l.setTargetGain(gain)
            l.setEnabled(gain > 0)
        }.onFailure { Diag.log("preamp failed: ${it.message}") }
    }

    fun release() {
        runCatching { bass?.release() }
        runCatching { loudness?.release() }
        bass = null
        loudness = null
        runCatching { equalizer?.release() }
        equalizer = null
    }
}
