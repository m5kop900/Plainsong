package com.simple.player

import kotlin.math.pow
import kotlin.math.roundToInt

// ReplayGain arithmetic in common code, so it can be unit tested.

/** how many dB a file's ReplayGain tags (name to value) ask for; [mode] is "track" or "album", 0 without tags */
fun replayDb(tags: Map<String, String>, mode: String): Float {
    val found = tags.mapKeys { it.key.lowercase() }
    fun number(key: String) = found[key]?.trim()?.removeSuffix("dB")?.removeSuffix("db")?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }
    // Opus files store 1/256 dB against a level 5 dB lower than ReplayGain's
    fun gain(kind: String) = number("replaygain_${kind}_gain") ?: number("r128_${kind}_gain")?.let { it / 256f + 5f }
    val db = (if (mode == "album") gain("album") ?: gain("track") else gain("track") ?: gain("album")) ?: return 0f
    return db.coerceIn(-30f, 15f)
}

/** loud songs are turned down with the player's volume */
fun replayVolume(db: Float): Float = 10.0.pow(minOf(db, 0f) / 20.0).toFloat()

/** quiet songs are turned up with the loudness enhancer, which takes millibels and limits instead of clipping */
fun replayBoost(db: Float): Int = (maxOf(db, 0f) * 100).roundToInt()
