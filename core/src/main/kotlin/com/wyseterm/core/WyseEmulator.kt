package com.wyseterm.core

enum class WyseMode {
    /** Attributes are "cookies": an ESC G occupies one blank cell (terminfo wy50, xmc#1). */
    WYSE50,

    /** Attributes are stored per character cell (terminfo wy60). */
    WYSE60,
}

/**
 * Wyse 50 / Wyse 60 escape sequence interpreter.
 *
 * The command set is a practical subset reconstructed from the terminfo wy50/wy60 entries, not from
 * Wyse's manuals. Anything not recognised is skipped and recorded in [unknownSequences] so it can
 * be added later.
 */
class WyseEmulator(
    cols: Int = 80,
    rows: Int = 24,
    @Volatile var mode: WyseMode = WyseMode.WYSE60,
) {
    private enum class St { GROUND, ESC, CUP_ROW, CUP_COL, ATTR, BACKTICK, STATUS_SEL, STATUS_TEXT }

    private val screen = Screen(cols, rows)
    private var st = St.GROUND
    private var cupRow = 0
    private var curAttr = 0
    private var insertMode = false
    private var cursorVisible = true
    private var reverseScreen = false
    private var statusLine = ""
    private val statusBuf = StringBuilder()
    private var tabs = BooleanArray(cols)
    private val unknown = ArrayDeque<String>()

    /** Called on BEL. May be invoked from the reader thread. */
    @Volatile
    var onBell: (() -> Unit)? = null

    val cols: Int @Synchronized get() = screen.cols
    val rows: Int @Synchronized get() = screen.rows

    init {
        resetTabs()
    }

    @Synchronized
    fun resize(newCols: Int, newRows: Int) {
        screen.resize(newCols, newRows)
        tabs = BooleanArray(newCols)
        resetTabs()
        st = St.GROUND
        curAttr = 0
    }

    @Synchronized
    fun reset() {
        screen.clearAll()
        screen.row = 0
        screen.col = 0
        screen.pendingWrap = false
        st = St.GROUND
        curAttr = 0
        insertMode = false
        cursorVisible = true
        reverseScreen = false
        statusLine = ""
        resetTabs()
    }

    @Synchronized
    fun feed(buf: ByteArray, off: Int = 0, len: Int = buf.size - off) {
        for (i in off until off + len) process(buf[i].toInt() and 0xFF)
    }

    @Synchronized
    fun unknownSequences(): List<String> = unknown.toList()

    /** The host message field (ESC F / ESC z) without copying the whole screen. */
    @Synchronized
    fun statusText(): String = statusLine

    /** Copy of the screen with Wyse 50 cookies resolved into per-cell attributes. */
    @Synchronized
    fun snapshot(): Snapshot {
        val c = screen.cols
        val r = screen.rows
        val outChars = screen.chars.copyOf()
        val outAttrs = IntArray(c * r)
        for (y in 0 until r) {
            var running = 0
            for (x in 0 until c) {
                val i = y * c + x
                val a = screen.attrs[i]
                if (a and Attr.COOKIE != 0) {
                    running = a and Attr.COOKIE.inv()
                    outChars[i] = ' '
                    outAttrs[i] = 0
                } else {
                    outAttrs[i] = a or running
                }
            }
        }
        return Snapshot(c, r, outChars, outAttrs, screen.row, screen.col, cursorVisible, reverseScreen, statusLine)
    }

    // ---------------------------------------------------------------- parser

    private fun process(b: Int) {
        if (b == 0x1B && st != St.GROUND && st != St.ESC) {
            // A new escape sequence interrupts a half-finished one.
            st = St.ESC
            return
        }
        when (st) {
            St.GROUND -> ground(b)
            St.ESC -> {
                st = St.GROUND
                escape(b)
            }
            St.CUP_ROW -> {
                cupRow = b - 0x20
                st = St.CUP_COL
            }
            St.CUP_COL -> {
                moveTo(cupRow, b - 0x20)
                st = St.GROUND
            }
            St.ATTR -> {
                setAttr(b)
                st = St.GROUND
            }
            St.BACKTICK -> {
                backtick(b)
                st = St.GROUND
            }
            St.STATUS_SEL -> {
                statusBuf.setLength(0)
                st = St.STATUS_TEXT
            }
            St.STATUS_TEXT -> {
                if (b == 0x0D) {
                    statusLine = statusBuf.toString()
                    st = St.GROUND
                } else if (statusBuf.length < 200) {
                    statusBuf.append(b.toChar())
                } else {
                    // Runaway text: give up so we never swallow the whole session.
                    st = St.GROUND
                }
            }
        }
    }

    private fun ground(b: Int) {
        when (b) {
            0x00, 0x7F -> Unit
            0x07 -> onBell?.invoke()
            0x08 -> cursorLeft()
            0x09 -> tab()
            0x0A -> lineFeed()
            0x0B -> cursorUp()
            0x0C -> cursorRight()
            0x0D -> {
                screen.col = 0
                screen.pendingWrap = false
            }
            0x1A -> clearScreenHome()
            0x1B -> st = St.ESC
            0x1E -> home()
            0x1F -> {
                screen.col = 0
                lineFeed()
            }
            in 0x20..0x7E, in 0xA0..0xFF -> putCell(b.toChar(), if (mode == WyseMode.WYSE60) curAttr else 0)
            else -> Unit
        }
    }

    private fun escape(b: Int) {
        val c = b.toChar()
        when (c) {
            '=' -> st = St.CUP_ROW
            'G' -> st = St.ATTR
            '`' -> st = St.BACKTICK
            'F' -> {
                statusBuf.setLength(0)
                st = St.STATUS_TEXT
            }
            'z' -> st = St.STATUS_SEL
            '+', '*', ':', ';' -> clearScreenHome()
            'T', 't' -> screen.eraseLineFrom(screen.row, screen.col)
            'Y', 'y' -> screen.eraseScreenFrom(screen.row, screen.col)
            'E' -> screen.insertLine(screen.row)
            'R' -> screen.deleteLine(screen.row)
            'Q' -> screen.insertChar(screen.row, screen.col)
            'W' -> screen.deleteChar(screen.row, screen.col)
            'q' -> insertMode = true
            'r' -> insertMode = false
            'j' -> reverseIndex()
            'I' -> backTab()
            '1' -> tabs[screen.col] = true
            '2' -> tabs[screen.col] = false
            '0', '3' -> tabs.fill(false)
            '(', ')' -> Unit // write-protect on/off: accepted, not modelled
            else -> {
                val label = if (b in 0x20..0x7E) "ESC $c" else "ESC 0x" + b.toString(16)
                if (unknown.size >= 50) unknown.removeFirst()
                unknown.addLast(label)
            }
        }
    }

    // ------------------------------------------------------------ operations

    private fun decodeAttr(b: Int): Int {
        var a = 0
        if (b and 1 != 0) a = a or Attr.BLANK
        if (b and 2 != 0) a = a or Attr.BLINK
        if (b and 4 != 0) a = a or Attr.REVERSE
        if (b and 8 != 0) a = a or Attr.UNDERLINE
        if (b and 0x40 != 0) a = a or Attr.DIM
        return a
    }

    private fun setAttr(b: Int) {
        val a = decodeAttr(b)
        if (mode == WyseMode.WYSE50) {
            putCell(' ', a or Attr.COOKIE)
        } else {
            curAttr = a
        }
    }

    private fun backtick(b: Int) {
        when (b.toChar()) {
            '0' -> cursorVisible = false
            in '1'..'7' -> cursorVisible = true
            '8' -> reverseScreen = true
            '9' -> reverseScreen = false
            else -> Unit
        }
    }

    private fun putCell(ch: Char, attr: Int) {
        if (screen.pendingWrap) {
            screen.col = 0
            lineFeed()
            screen.pendingWrap = false
        }
        if (insertMode) screen.insertChar(screen.row, screen.col)
        screen.set(screen.row, screen.col, ch, attr)
        if (screen.col < screen.cols - 1) screen.col++ else screen.pendingWrap = true
    }

    private fun moveTo(r: Int, c: Int) {
        screen.row = r.coerceIn(0, screen.rows - 1)
        screen.col = c.coerceIn(0, screen.cols - 1)
        screen.pendingWrap = false
    }

    private fun home() = moveTo(0, 0)

    private fun clearScreenHome() {
        screen.clearAll()
        home()
    }

    private fun lineFeed() {
        screen.pendingWrap = false
        if (screen.row < screen.rows - 1) screen.row++ else screen.scrollUp()
    }

    private fun reverseIndex() {
        screen.pendingWrap = false
        if (screen.row > 0) screen.row-- else screen.scrollDown()
    }

    private fun cursorUp() {
        screen.pendingWrap = false
        if (screen.row > 0) screen.row--
    }

    private fun cursorRight() {
        screen.pendingWrap = false
        if (screen.col < screen.cols - 1) screen.col++
    }

    private fun cursorLeft() {
        screen.pendingWrap = false
        if (screen.col > 0) {
            screen.col--
        } else if (screen.row > 0) {
            screen.row--
            screen.col = screen.cols - 1
        }
    }

    private fun tab() {
        screen.pendingWrap = false
        var x = screen.col + 1
        while (x < screen.cols && !tabs[x]) x++
        screen.col = if (x < screen.cols) x else screen.cols - 1
    }

    private fun backTab() {
        screen.pendingWrap = false
        var x = screen.col - 1
        while (x > 0 && !tabs[x]) x--
        screen.col = x.coerceAtLeast(0)
    }

    private fun resetTabs() {
        for (x in tabs.indices) tabs[x] = x % 8 == 0
    }
}
