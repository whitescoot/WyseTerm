package com.wyseterm

import android.content.Context
import com.wyseterm.core.TerminalSession
import com.wyseterm.core.WyseMode

data class ConnectionSettings(
    val host: String,
    val port: Int,
    val ssh: Boolean,
    val mode: WyseMode,
    val colorScheme: Int,
    val backspaceMode: Int, // 0 = auto, 1 = BS then ^X, 2 = BS only, 3 = DEL
    val legacySsh: Boolean,
)

/** Keeps the running session alive across activities (the terminal screen reads it from here). */
object SessionHolder {
    var session: TerminalSession? = null
    var settings: ConnectionSettings? = null
    var started = false

    fun set(s: TerminalSession, c: ConnectionSettings) {
        session?.close()
        session = s
        settings = c
        started = false
    }

    fun clear() {
        session?.close()
        session = null
        settings = null
        started = false
    }
}

val COLOR_NAMES = arrayOf("Putih", "Hijau", "Ambar")
val COLOR_VALUES = intArrayOf(0xFFE6E6E6.toInt(), 0xFF33FF66.toInt(), 0xFFFFB000.toInt())

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
