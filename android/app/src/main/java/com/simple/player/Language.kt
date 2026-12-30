package com.simple.player

import android.content.Context
import java.util.Locale

/** "system", "en" or "fa" */
fun applyLanguage(c: Context) {
    val chosen = prefs(c).getString("lang", "system")
    Lang.persian = chosen == "fa" || (chosen == "system" && Locale.getDefault().language == "fa")
}
