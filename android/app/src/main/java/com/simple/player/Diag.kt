package com.simple.player

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A short event log kept on the phone, so problems can be reported without a computer. */
object Diag {
    private var file: File? = null

    fun init(c: Context) { file = File(c.filesDir, "diag.txt") }

    @Synchronized
    fun log(message: String) {
        Log.i("Plainsong", message)
        val f = file ?: return
        runCatching {
            if (f.length() > 40_000) f.writeText(f.readText().takeLast(20_000))
            f.appendText(SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date()) + " " + message + "\n")
        }
    }

    @Synchronized
    fun read(): String = runCatching { file?.readText() }.getOrNull().orEmpty()
}
