package com.wyseterm.core

/** Turns host output into readable text for diagnostics: control bytes become <ESC>, <CR>, <0x07> and so on. */
object ByteDump {
    fun describe(data: ByteArray): String {
        val sb = StringBuilder()
        for (x in data) {
            val b = x.toInt() and 0xFF
            when {
                b == 0x1B -> sb.append("<ESC>")
                b == 0x0D -> sb.append("<CR>")
                b == 0x0A -> sb.append("<LF>\n")
                b == 0x09 -> sb.append("<TAB>")
                b == 0x08 -> sb.append("<BS>")
                b < 0x20 || b == 0x7F -> sb.append("<0x").append("%02X".format(b)).append('>')
                b >= 0x80 -> sb.append("<0x").append("%02X".format(b)).append('>')
                else -> sb.append(b.toChar())
            }
        }
        return sb.toString()
    }
}
