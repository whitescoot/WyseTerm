package com.wyseterm.core

/**
 * Byte sequences a Wyse 50/60 keyboard sends to the host.
 * Values follow the terminfo entries for wy50/wy60.
 */
object WyseKeys {
    private const val ESC = 0x1B.toByte()

    val UP = byteArrayOf(0x0B)
    val DOWN = byteArrayOf(0x0A)
    val LEFT = byteArrayOf(0x08)
    val RIGHT = byteArrayOf(0x0C)
    val HOME = byteArrayOf(0x1E)
    val ENTER = byteArrayOf(0x0D)
    val TAB = byteArrayOf(0x09)
    val BACKSPACE = byteArrayOf(0x08)
    val DEL_ASCII = byteArrayOf(0x7F)
    val ESCAPE = byteArrayOf(ESC)

    val BACK_TAB = byteArrayOf(ESC, 'I'.code.toByte())
    val INSERT = byteArrayOf(ESC, 'Q'.code.toByte()) // kich1
    val DELETE_CHAR = byteArrayOf(ESC, 'W'.code.toByte())
    val INSERT_LINE = byteArrayOf(ESC, 'E'.code.toByte())
    val DELETE_LINE = byteArrayOf(ESC, 'R'.code.toByte())
    val CLEAR_LINE = byteArrayOf(ESC, 'T'.code.toByte())
    val CLEAR_SCREEN = byteArrayOf(ESC, 'Y'.code.toByte())
    val PAGE_NEXT = byteArrayOf(ESC, 'K'.code.toByte())
    val PAGE_PREV = byteArrayOf(ESC, 'J'.code.toByte())

    /** F1..F16 send SOH, '@'+n-1, CR. Shifted F1..F16 send SOH, 'P'+n-1, CR. */
    fun function(n: Int, shift: Boolean = false): ByteArray {
        require(n in 1..16) { "Wyse function keys are F1..F16" }
        val base = if (shift) 0x50 else 0x40
        return byteArrayOf(0x01, (base + n - 1).toByte(), 0x0D)
    }

    /** Ctrl+letter (and a few punctuation keys) as a control code, or null if not applicable. */
    fun control(ch: Char): ByteArray? {
        val c = ch.uppercaseChar()
        return when (c) {
            in '@'..'_' -> byteArrayOf((c.code and 0x1F).toByte())
            ' ' -> byteArrayOf(0)
            else -> null
        }
    }
}
