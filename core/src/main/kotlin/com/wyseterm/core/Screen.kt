package com.wyseterm.core

/** Video attribute bits stored per cell. */
object Attr {
    const val BLANK = 1
    const val BLINK = 2
    const val REVERSE = 4
    const val UNDERLINE = 8
    const val DIM = 16

    /**
     * Wyse 50 style attribute "cookie". The cell itself is displayed as a blank and its other bits
     * apply to every cell to its right on the same row, until the next cookie.
     */
    const val COOKIE = 128

    /** Cell was written while the host had "protect" switched on (ESC )); wy50 shows these with the protect attribute. */
    const val PROTECT = 256
}

/** An immutable copy of the screen, safe to draw from the UI thread. */
class Snapshot(
    val cols: Int,
    val rows: Int,
    val chars: CharArray,
    /** Effective attributes per cell (cookies already resolved). */
    val attrs: IntArray,
    val cursorRow: Int,
    val cursorCol: Int,
    val cursorVisible: Boolean,
    val reverseScreen: Boolean,
    val statusLine: String,
    /** Number of lines of history (lines that scrolled off the top) available to scroll back through. */
    val historySize: Int = 0,
    /** How many lines back this snapshot is showing; 0 is the live screen. */
    val scrollOffset: Int = 0,
)

/** Character grid plus the cursor. All terminal semantics live in [WyseEmulator]. */
class Screen(cols: Int, rows: Int) {
    var cols: Int = cols
        private set
    var rows: Int = rows
        private set
    var chars = CharArray(cols * rows) { ' ' }
        private set
    var attrs = IntArray(cols * rows)
        private set

    var row = 0
    var col = 0

    /** True when the last column was just written and the next printable character must wrap first. */
    var pendingWrap = false

    fun resize(newCols: Int, newRows: Int) {
        cols = newCols
        rows = newRows
        chars = CharArray(cols * rows) { ' ' }
        attrs = IntArray(cols * rows)
        row = 0
        col = 0
        pendingWrap = false
    }

    private fun idx(r: Int, c: Int) = r * cols + c

    fun set(r: Int, c: Int, ch: Char, attr: Int) {
        val i = idx(r, c)
        chars[i] = ch
        attrs[i] = attr
    }

    fun clearAll() {
        chars.fill(' ')
        attrs.fill(0)
    }

    fun eraseLineFrom(r: Int, c: Int) {
        for (x in c until cols) {
            val i = idx(r, x)
            chars[i] = ' '
            attrs[i] = 0
        }
    }

    fun eraseScreenFrom(r: Int, c: Int) {
        eraseLineFrom(r, c)
        for (y in r + 1 until rows) eraseLineFrom(y, 0)
    }

    /** Content moves up one row; a blank row appears at the bottom. */
    fun scrollUp() {
        System.arraycopy(chars, cols, chars, 0, cols * (rows - 1))
        System.arraycopy(attrs, cols, attrs, 0, cols * (rows - 1))
        eraseLineFrom(rows - 1, 0)
    }

    /** Content moves down one row; a blank row appears at the top. */
    fun scrollDown() {
        System.arraycopy(chars, 0, chars, cols, cols * (rows - 1))
        System.arraycopy(attrs, 0, attrs, cols, cols * (rows - 1))
        eraseLineFrom(0, 0)
    }

    fun insertLine(r: Int) {
        if (r < rows - 1) {
            val n = cols * (rows - 1 - r)
            System.arraycopy(chars, idx(r, 0), chars, idx(r + 1, 0), n)
            System.arraycopy(attrs, idx(r, 0), attrs, idx(r + 1, 0), n)
        }
        eraseLineFrom(r, 0)
    }

    fun deleteLine(r: Int) {
        if (r < rows - 1) {
            val n = cols * (rows - 1 - r)
            System.arraycopy(chars, idx(r + 1, 0), chars, idx(r, 0), n)
            System.arraycopy(attrs, idx(r + 1, 0), attrs, idx(r, 0), n)
        }
        eraseLineFrom(rows - 1, 0)
    }

    fun insertChar(r: Int, c: Int) {
        if (c < cols - 1) {
            val n = cols - 1 - c
            System.arraycopy(chars, idx(r, c), chars, idx(r, c) + 1, n)
            System.arraycopy(attrs, idx(r, c), attrs, idx(r, c) + 1, n)
        }
        set(r, c, ' ', 0)
    }

    fun deleteChar(r: Int, c: Int) {
        if (c < cols - 1) {
            val n = cols - 1 - c
            System.arraycopy(chars, idx(r, c) + 1, chars, idx(r, c), n)
            System.arraycopy(attrs, idx(r, c) + 1, attrs, idx(r, c), n)
        }
        set(r, cols - 1, ' ', 0)
    }
}
