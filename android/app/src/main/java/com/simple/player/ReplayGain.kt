package com.simple.player

// ReplayGain arithmetic with no Android classes, so it can be unit tested.

/** the player volume for a file's ReplayGain tags (name to value); [mode] is "off", "track" or "album".
 *  Only ever turns a song down: the player cannot go above full volume. */
fun replayVolume(tags: Map<String, String>, mode: String): Float {
    if (mode == "off") return 1f
    val found = tags.mapKeys { it.key.lowercase() }
    fun number(key: String) = found[key]?.trim()?.removeSuffix("dB")?.removeSuffix("db")?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }
    // Opus files store 1/256 dB against a level 5 dB lower than ReplayGain's
    fun gain(kind: String) = number("replaygain_${kind}_gain") ?: number("r128_${kind}_gain")?.let { it / 256f + 5f }
    val db = (if (mode == "album") gain("album") ?: gain("track") else gain("track") ?: gain("album")) ?: return 1f
    return Math.pow(10.0, db / 20.0).toFloat().coerceIn(0f, 1f)
}
