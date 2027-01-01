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

    /** extra millibels for a quiet song (ReplayGain), on with or without the equalizer */
    var boost = 0
        set(value) { field = value; loud() }

    /** the loudness enhancer carries both the equalizer's preamp boost and ReplayGain's */
    private fun loud() {
        val p = prefs(context)
        val gain = boost + if (p.getBoolean("eqOn", false)) maxOf(p.getInt("eqPreamp", 0), 0) else 0
        runCatching {
            if (gain == 0 && loudness == null) return
            val l = loudness ?: LoudnessEnhancer(session).also { loudness = it }
            l.setTargetGain(gain)
            l.setEnabled(gain > 0)
        }.onFailure { Diag.log("loudness failed: ${it.message}") }
    }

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
        loud()
        if (!p.getBoolean("eqOn", false)) return releaseEqualizer()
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

        runCatching {
            val b = bass ?: BassBoost(0, session).also { bass = it }
            b.setStrength(p.getInt("eqBass", 0).toShort())
            b.setEnabled(p.getInt("eqBass", 0) > 0)
        }.onFailure { Diag.log("bass boost failed: ${it.message}") }
    }

    fun release() {
        releaseEqualizer()
        runCatching { loudness?.release() }
        loudness = null
    }

    private fun releaseEqualizer() {
        runCatching { bass?.release() }
        bass = null
        runCatching { equalizer?.release() }
        equalizer = null
    }
}
