package com.wyseterm.core

enum class WyseMode {
    /**
     * Wyse 50. ESC G sets an attribute that is stored with each character written afterwards (no cell is
     * used), and the plain wy50 "protect" attribute (ESC ` 6 / ESC ` 7 with ESC ) / ESC () is shown too.
     * This is how real hosts and TinyTERM treat a wy50 session.
     */
    WYSE50,

    /**
     * Wyse 50 with magic cookies (terminfo wy50-mc, xmc#1): ESC G occupies one blank cell and applies to
     * the cells to its right on the same row. Only for hosts that really use that mode.
     */
    WYSE50_COOKIE,

    /** Wyse 60. ESC G sets an attribute that is stored with each character (terminfo wy60). */
    WYSE60,
}

/**
 * Wyse 50 / Wyse 60 escape sequence interpreter.
 *
 * The command set is reconstructed from the ncurses terminfo entries wy50, wy50-mc, wy60, wy60-w
 * and wy60-25, not from Wyse's manuals. Anything not recognised is skipped and recorded in
 * [unknownSequences] so it can be added later.
 */
class WyseEmulator(
    cols: Int = 80,
    rows: Int = 24,
    @Volatile var mode: WyseMode = WyseMode.WYSE60,
) {
    private enum class St { GROUND, ESC, CUP_ROW, CUP_COL, ATTR, BACKTICK, STATUS_SEL, STATUS_TEXT, GFX50, CCMD, SKIP, ADDR, AMP, HOSTCMD, PRINTCMD }

    companion object {
        private const val MAX_PRINT_BYTES = 16 * 1024 * 1024
        private const val MAX_HISTORY = 5000

        /** wy50 alternate character set (ESC H 0x02 on, ESC H 0x03 off): terminal byte -> glyph. */
        private val GFX50 = mapOf(
            '5' to '\u2518', '3' to '\u2510', '2' to '\u250C', '1' to '\u2514', '8' to '\u253C',
            ':' to '\u2500', '4' to '\u251C', '9' to '\u2524', '=' to '\u2534', '0' to '\u252C',
            '6' to '\u2502', ';' to '\u2592',
        )

        /** wy60 alternate character set (ESC c E on, ESC c D off). */
        private val GFX60 = mapOf(
            'Y' to '\u2518', '?' to '\u2510', 'Z' to '\u250C', '@' to '\u2514', 'E' to '\u253C',
            'D' to '\u2500', 'C' to '\u251C', '4' to '\u2524', 'A' to '\u2534', 'B' to '\u252C',
            '3' to '\u2502', '2' to '\u2592', '1' to '\u2592', 'x' to '\u00B0', 'q' to '\u00B1',
            'h' to '#', 'r' to '\u2265', 's' to '\u2264', 'c' to '\u03C0', '~' to '\u2022',
            '[' to '\u2588', '/' to '\u2192', '.' to '\u2190',
        )
    }

    private val screen = Screen(cols, rows)
    private val history = ArrayDeque<HistoryLine>()
    private var st = St.GROUND
    private var cupRow = 0
    private var skipLeft = 0
    private val addrBuf = StringBuilder()
    private var curAttr = 0
    private var insertMode = false
    private var cursorVisible = true
    private var reverseScreen = false
    private var graphics: Map<Char, Char>? = null
    private var protectOn = false
    private var protectAttr = 0
    private var statusLine = ""
    private val statusBuf = StringBuilder()
    private var tabs = BooleanArray(cols)
    private val unknown = ArrayDeque<String>()

    /**
     * True while the host is drawing a full-screen form (it has addressed the cursor with ESC = since the
     * last clear screen or shell-prompt marker). Used to pick the Backspace key code automatically.
     */
    @Volatile
    var formActive = false
        private set

    private var expectedEcho = -1
    private var printing = false
    private val printBuf = java.io.ByteArrayOutputStream()

    /**
     * Called with the raw bytes of a print job: everything the host sent between ESC d # (transparent
     * print on) and ^T (print off). May run on the reader thread.
     */
    @Volatile
    var onPrintJob: ((ByteArray) -> Unit)? = null
    private var prevByte = 0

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
        graphics = null
        protectOn = false
        protectAttr = 0
        statusLine = ""
        formActive = false
        printing = false
        printBuf.reset()
        resetTabs()
    }

    @Synchronized
    fun feed(buf: ByteArray, off: Int = 0, len: Int = buf.size - off) {
        if (len > 0 && expectedEcho >= 0) {
            // The host answered a typed character with that bare character: cooked-mode (shell) echo.
            // A form redraws with ESC sequences around it instead.
            if ((buf[off].toInt() and 0xFF) == expectedEcho) formActive = false
            expectedEcho = -1
        }
        for (i in off until off + len) process(buf[i].toInt() and 0xFF)
    }

    private fun endPrint() {
        printing = false
        val data = printBuf.toByteArray()
        printBuf.reset()
        if (data.isNotEmpty()) onPrintJob?.invoke(data)
    }

    /** Ends a print job that was still open when the connection closed. */
    @Synchronized
    fun finishPrint() {
        if (printing) endPrint()
    }

    /** Tell the emulator what the user just sent so the host's echo can be recognised. */
    @Synchronized
    fun noteSent(bytes: ByteArray) {
        expectedEcho = if (bytes.isNotEmpty() && (bytes[0].toInt() and 0xFF) in 0x20..0x7E) bytes[0].toInt() and 0xFF else -1
    }

    @Synchronized
    fun unknownSequences(): List<String> = unknown.toList()

    /** The host message field (ESC F / ESC z) without copying the whole screen. */
    @Synchronized
    fun statusText(): String = statusLine

    /** Number of lines in the scrollback history. */
    @Synchronized
    fun historyCount(): Int = history.size

    /** Forgets the scrollback history. */
    @Synchronized
    fun clearHistory() = history.clear()

    /** One row that scrolled off the top, with cookies and protect already resolved into attributes. */
    private class HistoryLine(val cols: Int, val chars: CharArray, val attrs: IntArray)

    /** Resolves cookies and the protect attribute of one row of [src] into plain per-cell attributes. */
    private fun resolveRow(srcChars: CharArray, srcAttrs: IntArray, base: Int, cols: Int, outChars: CharArray, outAttrs: IntArray, outBase: Int) {
        val protectDisplay = protectAttr
        var running = 0
        for (x in 0 until cols) {
            val a = srcAttrs[base + x]
            if (a and Attr.COOKIE != 0) {
                running = a and (Attr.COOKIE or Attr.PROTECT).inv()
                outChars[outBase + x] = ' '
                outAttrs[outBase + x] = 0
            } else {
                val protectBits = if (a and Attr.PROTECT != 0) protectDisplay else 0
                outChars[outBase + x] = srcChars[base + x]
                outAttrs[outBase + x] = (a and Attr.PROTECT.inv()) or running or protectBits
            }
        }
    }

    /** Called just before the top row scrolls off the screen. */
    private fun pushHistory() {
        val c = screen.cols
        val ch = CharArray(c)
        val at = IntArray(c)
        resolveRow(screen.chars, screen.attrs, 0, c, ch, at, 0)
        if (history.size >= MAX_HISTORY) history.removeFirst()
        history.addLast(HistoryLine(c, ch, at))
    }

    /** Plain text of the last screen saved by [saveScreenToHistory], to skip identical repeats. */
    private var lastSavedScreen: String? = null

    /**
     * A full-screen host program (such as a 4GL menu) never scrolls: it addresses the cursor and
     * clears the screen between displays. So that an earlier display, an error message for instance,
     * can still be scrolled back to, the screen's lines are moved into the history just before it is
     * cleared, followed by a dim divider line. Blank screens and exact repeats are skipped.
     */
    private fun saveScreenToHistory() {
        val c = screen.cols
        var last = -1
        for (y in screen.rows - 1 downTo 0) {
            var blank = true
            for (x in 0 until c) if (screen.chars[y * c + x] != ' ') { blank = false; break }
            if (!blank) { last = y; break }
        }
        if (last < 0) return
        val text = String(screen.chars, 0, (last + 1) * c)
        if (text == lastSavedScreen) return
        lastSavedScreen = text
        for (y in 0..last) {
            val ch = CharArray(c)
            val at = IntArray(c)
            resolveRow(screen.chars, screen.attrs, y * c, c, ch, at, 0)
            if (history.size >= MAX_HISTORY) history.removeFirst()
            history.addLast(HistoryLine(c, ch, at))
        }
        if (history.size >= MAX_HISTORY) history.removeFirst()
        history.addLast(HistoryLine(c, CharArray(c) { '\u2500' }, IntArray(c) { Attr.DIM }))
    }

    /**
     * Copy of the screen with cookies and the protect attribute resolved into per-cell attributes.
     * With [scrollOffset] > 0 it shows that many lines further back: history rows above, the live
     * screen pushed down (the cursor goes with it and may leave the view).
     */
    @Synchronized
    fun snapshot(scrollOffset: Int = 0): Snapshot {
        val c = screen.cols
        val r = screen.rows
        val outChars = CharArray(c * r)
        val outAttrs = IntArray(c * r)
        for (y in 0 until r) resolveRow(screen.chars, screen.attrs, y * c, c, outChars, outAttrs, y * c)
        val off = scrollOffset.coerceIn(0, history.size)
        if (off == 0) {
            return Snapshot(c, r, outChars, outAttrs, screen.row, screen.col, cursorVisible, reverseScreen, statusLine, history.size, 0)
        }
        val chars = CharArray(c * r) { ' ' }
        val attrs = IntArray(c * r)
        for (y in 0 until r) {
            val live = y - off
            if (live >= 0) {
                System.arraycopy(outChars, live * c, chars, y * c, c)
                System.arraycopy(outAttrs, live * c, attrs, y * c, c)
            } else {
                val line = history[history.size + live]
                val n = minOf(c, line.cols)
                System.arraycopy(line.chars, 0, chars, y * c, n)
                System.arraycopy(line.attrs, 0, attrs, y * c, n)
            }
        }
        val cursorRowShown = screen.row + off
        return Snapshot(
            c, r, chars, attrs, cursorRowShown, screen.col,
            cursorVisible && cursorRowShown < r, reverseScreen, statusLine, history.size, off,
        )
    }

    // ---------------------------------------------------------------- parser

    private fun process(b: Int) {
        if (printing) {
            // Transparent print: the host's bytes go to the printer, not the screen.
            if (b == 0x14) endPrint() else if (printBuf.size() < MAX_PRINT_BYTES) printBuf.write(b)
            return
        }
        val before = prevByte
        prevByte = b
        processByte(b, before)
    }

    private fun processByte(b: Int, before: Int) {
        if (b == 0x1B && st != St.GROUND && st != St.ESC) {
            // A new escape sequence interrupts a half-finished one.
            st = St.ESC
            return
        }
        when (st) {
            St.GROUND -> ground(b, before)
            St.ESC -> {
                st = St.GROUND
                escape(b)
            }
            St.CUP_ROW -> {
                formActive = true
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
                st = St.GROUND
                backtick(b)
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
            St.GFX50 -> {
                st = St.GROUND
                when (b) {
                    0x02 -> graphics = GFX50
                    0x03 -> graphics = null
                    else -> noteUnknown("ESC H 0x" + b.toString(16))
                }
            }
            St.CCMD -> {
                st = St.GROUND
                when (b.toChar()) {
                    'E' -> graphics = GFX60
                    'D' -> graphics = null
                    'B', 'C', in '0'..'9' -> skip(1) // mode settings with one parameter: accepted, ignored
                    else -> noteUnknown("ESC c " + printable(b))
                }
            }
            St.PRINTCMD -> {
                st = St.GROUND
                if (b == '#'.code) {
                    printing = true
                    printBuf.reset()
                }
            }
            St.AMP -> {
                // "ESC & o ... CR" is a host command for the terminal program (seen from HP-UX prompts,
                // e.g. ESC & o F SetPropNow(...);AppRedraw(); CR). It is not text and is swallowed.
                if (b == 'o'.code) {
                    formActive = false // the shell is about to show its prompt
                    skipLeft = 0
                    st = St.HOSTCMD
                } else {
                    st = St.GROUND // plain ESC & (protect submode): nothing to draw
                    process(b)
                }
            }
            St.HOSTCMD -> {
                skipLeft++
                if (b == 0x0D || skipLeft > 300) st = St.GROUND
            }
            St.SKIP -> {
                skipLeft--
                if (skipLeft <= 0) st = St.GROUND
            }
            St.ADDR -> {
                // ESC a <row> R <col> C  (1-based decimal, used by the 132-column terminals)
                if (b == 'C'.code) {
                    st = St.GROUND
                    val parts = addrBuf.toString().split('R')
                    val r = parts.getOrNull(0)?.toIntOrNull()
                    val c = parts.getOrNull(1)?.toIntOrNull()
                    if (parts.size == 2 && r != null && c != null) moveTo(r - 1, c - 1)
                } else if (addrBuf.length < 12) {
                    addrBuf.append(b.toChar())
                } else {
                    st = St.GROUND
                }
            }
        }
    }

    private fun ground(b: Int, before: Int) {
        when (b) {
            0x00, 0x7F -> Unit
            0x07 -> onBell?.invoke()
            0x08 -> cursorLeft()
            0x09 -> tab()
            0x0A -> {
                if (before == 0x0D) formActive = false // CR LF: normal line output from a shell
                lineFeed()
            }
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
            in 0x20..0x7E, in 0xA0..0xFF -> {
                val ch = b.toChar()
                putCell(graphics?.get(ch) ?: ch, if (mode == WyseMode.WYSE50_COOKIE) 0 else curAttr)
            }
            else -> Unit
        }
    }

    private fun escape(b: Int) {
        val c = b.toChar()
        when (c) {
            '=' -> st = St.CUP_ROW
            'a' -> {
                addrBuf.setLength(0)
                st = St.ADDR
            }
            'G' -> st = St.ATTR
            '`' -> st = St.BACKTICK
            'H' -> st = St.GFX50
            'c' -> st = St.CCMD
            'F' -> {
                statusBuf.setLength(0)
                st = St.STATUS_TEXT
            }
            'z' -> st = St.STATUS_SEL
            '+', '*', ':', ';' -> clearScreenHome()
            '{' -> home()
            'T', 't' -> screen.eraseLineFrom(screen.row, screen.col)
            'Y', 'y' -> {
                if (screen.row == 0 && screen.col == 0) saveScreenToHistory() // erase to end from home = clear
                screen.eraseScreenFrom(screen.row, screen.col)
            }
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
            '&' -> st = St.AMP
            ')' -> protectOn = true
            '(' -> protectOn = false
            // Setup commands that take one parameter character: accepted and ignored.
            'd' -> st = St.PRINTCMD
            'e', 'w', '~' -> skip(1)
            // Line labels (ESC A n m): two parameter characters.
            'A' -> skip(2)
            // Commands without parameters that do not affect what we draw.
            '\'', 'O', 'l' -> Unit
            else -> noteUnknown("ESC " + printable(b))
        }
    }

    // ------------------------------------------------------------ operations

    private fun skip(n: Int) {
        skipLeft = n
        st = St.SKIP
    }

    private fun printable(b: Int) = if (b in 0x20..0x7E) b.toChar().toString() else "0x" + b.toString(16)

    private fun noteUnknown(label: String) {
        if (unknown.size >= 50) unknown.removeFirst()
        unknown.addLast(label)
    }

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
        if (mode == WyseMode.WYSE50_COOKIE) {
            putCell(' ', a or Attr.COOKIE)
        } else {
            curAttr = a
        }
    }

    private fun backtick(b: Int) {
        when (b.toChar()) {
            '0' -> cursorVisible = false
            in '1'..'5' -> cursorVisible = true
            '6' -> protectAttr = Attr.REVERSE
            '7' -> protectAttr = Attr.DIM
            '8' -> reverseScreen = true
            '9' -> reverseScreen = false
            ':' -> setColumns(80)
            ';' -> setColumns(132)
            else -> Unit
        }
    }

    private fun setColumns(n: Int) {
        if (screen.cols != n) resize(n, screen.rows)
    }

    private fun putCell(ch: Char, attr: Int) {
        if (screen.pendingWrap) {
            screen.col = 0
            lineFeed()
            screen.pendingWrap = false
        }
        if (insertMode) screen.insertChar(screen.row, screen.col)
        screen.set(screen.row, screen.col, ch, if (protectOn) attr or Attr.PROTECT else attr)
        if (screen.col < screen.cols - 1) screen.col++ else screen.pendingWrap = true
    }

    private fun moveTo(r: Int, c: Int) {
        screen.row = r.coerceIn(0, screen.rows - 1)
        screen.col = c.coerceIn(0, screen.cols - 1)
        screen.pendingWrap = false
    }

    private fun home() = moveTo(0, 0)

    private fun clearScreenHome() {
        formActive = false
        saveScreenToHistory()
        screen.clearAll()
        home()
    }

    private fun lineFeed() {
        screen.pendingWrap = false
        if (screen.row < screen.rows - 1) {
            screen.row++
        } else {
            pushHistory()
            screen.scrollUp()
        }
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
