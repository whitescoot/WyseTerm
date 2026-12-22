package com.wyseterm

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import com.wyseterm.core.Attr
import com.wyseterm.core.WyseEmulator
import com.wyseterm.core.WyseKeys

/** Draws the emulator's character grid, scaled so the whole screen fits, and turns input into Wyse key codes. */
class TerminalView(context: Context) : View(context) {
    var emulator: WyseEmulator? = null
    var onSend: ((ByteArray) -> Unit)? = null
    var onModifiersChanged: (() -> Unit)? = null
    /** 0 = automatic (^H ^X while a form is on screen, else ^H), 1 = ^H ^X (Informix 4GL), 2 = ^H only, 3 = DEL. */
    var backspaceMode = 0

    private val ERASE = byteArrayOf(0x08, 0x18)
    var foreground: Int = 0xFFE6E6E6.toInt()

    /** Screen background (View.background is something else, hence the name). */
    var screenBg: Int = Color.BLACK
        set(value) {
            field = value
            setBackgroundColor(value)
            invalidate()
        }

    /** One-shot modifiers armed from the on-screen key bar. */
    var ctrlArmed = false
    var shiftArmed = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val fill = Paint()
    private var blinkOn = true
    private var flashUntil = 0L

    private val blinker = object : Runnable {
        override fun run() {
            blinkOn = !blinkOn
            invalidate()
            postDelayed(this, 500)
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setBackgroundColor(Color.BLACK)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postDelayed(blinker, 500)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(blinker)
        super.onDetachedFromWindow()
    }

    /** Brief screen flash for BEL. Safe to call from any thread. */
    fun flash() {
        flashUntil = SystemClock.uptimeMillis() + 120
        postInvalidate()
        postDelayed({ invalidate() }, 140)
    }

    // ------------------------------------------------------------------ drawing

    override fun onDraw(canvas: Canvas) {
        val snap = emulator?.snapshot() ?: return
        val cols = snap.cols
        val rows = snap.rows
        if (width == 0 || height == 0) return

        paint.textSize = 100f
        val cw100 = paint.measureText("M")
        val fm100 = paint.fontMetrics
        val ch100 = fm100.descent - fm100.ascent
        val scale = minOf(width / (cols * cw100), height / (rows * ch100))
        paint.textSize = 100f * scale
        val fm = paint.fontMetrics
        val cellW = paint.measureText("M")
        val cellH = fm.descent - fm.ascent
        val originX = (width - cellW * cols) / 2f
        val originY = (height - cellH * rows) / 2f

        val flashing = SystemClock.uptimeMillis() < flashUntil
        val invert = snap.reverseScreen xor flashing
        val bg = if (invert) foreground else screenBg
        val fg = if (invert) screenBg else foreground
        canvas.drawColor(bg)

        val underlineH = maxOf(1f, cellH / 14f)
        for (r in 0 until rows) {
            val y = originY + r * cellH
            for (c in 0 until cols) {
                val i = r * cols + c
                val a = snap.attrs[i]
                var reverse = a and Attr.REVERSE != 0
                val isCursor = snap.cursorVisible && r == snap.cursorRow && c == snap.cursorCol && blinkOn
                if (isCursor) reverse = !reverse
                val x = originX + c * cellW

                if (reverse) {
                    fill.color = fg
                    canvas.drawRect(x, y, x + cellW, y + cellH, fill)
                }
                val hidden = a and Attr.BLANK != 0 || (a and Attr.BLINK != 0 && !blinkOn)
                if (hidden) continue

                var textColor = if (reverse) bg else fg
                if (a and Attr.DIM != 0) textColor = (textColor and 0x00FFFFFF) or (0x99 shl 24)
                paint.color = textColor
                val ch = snap.chars[i]
                if (ch != ' ' && !drawGraphic(canvas, ch, x, y, cellW, cellH, textColor)) {
                    canvas.drawText(snap.chars, i, 1, x, y - fm.ascent, paint)
                }
                if (a and Attr.UNDERLINE != 0) {
                    canvas.drawRect(x, y + cellH - underlineH, x + cellW, y + cellH, paint)
                }
            }
        }
    }


    /**
     * Draws the Wyse line-drawing characters ourselves so borders are crisp and join without gaps
     * whatever the system monospace font contains. Returns false for characters it does not handle.
     */
    private fun drawGraphic(canvas: Canvas, ch: Char, x: Float, y: Float, w: Float, h: Float, color: Int): Boolean {
        var l = false
        var r = false
        var u = false
        var d = false
        when (ch) {
            '\u2500' -> { l = true; r = true }
            '\u2502' -> { u = true; d = true }
            '\u250C' -> { r = true; d = true }
            '\u2510' -> { l = true; d = true }
            '\u2514' -> { r = true; u = true }
            '\u2518' -> { l = true; u = true }
            '\u251C' -> { u = true; d = true; r = true }
            '\u2524' -> { u = true; d = true; l = true }
            '\u252C' -> { l = true; r = true; d = true }
            '\u2534' -> { l = true; r = true; u = true }
            '\u253C' -> { l = true; r = true; u = true; d = true }
            '\u2588' -> {
                fill.color = color
                canvas.drawRect(x, y, x + w, y + h, fill)
                return true
            }
            '\u2592' -> {
                fill.color = (color and 0x00FFFFFF) or (0x66 shl 24)
                canvas.drawRect(x, y, x + w, y + h, fill)
                return true
            }
            else -> return false
        }
        val t = maxOf(1.5f, h / 14f)
        val cx = x + w / 2f
        val cy = y + h / 2f
        fill.color = color
        if (l) canvas.drawRect(x, cy - t / 2f, cx + t / 2f, cy + t / 2f, fill)
        if (r) canvas.drawRect(cx - t / 2f, cy - t / 2f, x + w, cy + t / 2f, fill)
        if (u) canvas.drawRect(cx - t / 2f, y, cx + t / 2f, cy + t / 2f, fill)
        if (d) canvas.drawRect(cx - t / 2f, cy - t / 2f, cx + t / 2f, y + h, fill)
        return true
    }

    // ------------------------------------------------------------------ input

    private fun send(bytes: ByteArray) {
        onSend?.invoke(bytes)
    }

    private fun consumeCtrl() {
        ctrlArmed = false
        onModifiersChanged?.invoke()
    }

    private fun consumeShift() {
        shiftArmed = false
        onModifiersChanged?.invoke()
    }

    /** Sends typed text (from the soft keyboard or the toolbar), honouring an armed Ctrl. */
    fun sendText(text: String) {
        for (ch in text) {
            var bytes: ByteArray? = null
            if (ctrlArmed) {
                bytes = WyseKeys.control(ch)
                consumeCtrl()
            }
            if (bytes == null) {
                bytes = if (ch == '\n') WyseKeys.ENTER else ch.toString().toByteArray(Charsets.ISO_8859_1)
            }
            send(bytes)
        }
    }

    fun sendFunctionKey(n: Int) {
        val shifted = shiftArmed
        if (shiftArmed) consumeShift()
        send(WyseKeys.function(n, shifted))
    }

    fun sendBackspace() = send(backspaceBytes())

    private fun backspaceBytes(): ByteArray = when (backspaceMode) {
        1 -> ERASE
        2 -> WyseKeys.BACKSPACE
        3 -> WyseKeys.DEL_ASCII
        else -> if (emulator?.formActive == true) ERASE else WyseKeys.BACKSPACE
    }

    /** Returns true when the key was turned into terminal input. */
    fun handleKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val special: ByteArray? = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> WyseKeys.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> WyseKeys.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> WyseKeys.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> WyseKeys.RIGHT
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> WyseKeys.ENTER
            KeyEvent.KEYCODE_TAB -> if (event.isShiftPressed) WyseKeys.BACK_TAB else WyseKeys.TAB
            KeyEvent.KEYCODE_DEL -> backspaceBytes()
            KeyEvent.KEYCODE_FORWARD_DEL -> WyseKeys.DELETE_CHAR
            KeyEvent.KEYCODE_ESCAPE -> WyseKeys.ESCAPE
            KeyEvent.KEYCODE_MOVE_HOME -> WyseKeys.HOME
            KeyEvent.KEYCODE_INSERT -> WyseKeys.INSERT
            KeyEvent.KEYCODE_PAGE_UP -> WyseKeys.PAGE_PREV
            KeyEvent.KEYCODE_PAGE_DOWN -> WyseKeys.PAGE_NEXT
            else -> null
        }
        if (special != null) {
            send(special)
            return true
        }

        if (keyCode in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12) {
            val shifted = event.isShiftPressed || shiftArmed
            if (shiftArmed) consumeShift()
            send(WyseKeys.function(keyCode - KeyEvent.KEYCODE_F1 + 1, shifted))
            return true
        }

        if (event.isCtrlPressed) {
            val base = event.getUnicodeChar(0)
            if (base > 0) {
                val bytes = WyseKeys.control(base.toChar())
                if (bytes != null) {
                    send(bytes)
                    return true
                }
            }
        }

        val u = event.unicodeChar
        if (u > 0) {
            sendText(String(Character.toChars(u)))
            return true
        }
        return false
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (handleKeyDown(keyCode, event)) true else super.onKeyDown(keyCode, event)

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // "Visible password" keeps most soft keyboards from composing/auto-correcting words.
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                if (!text.isNullOrEmpty()) sendText(text.toString())
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                repeat(maxOf(beforeLength, 1)) { sendBackspace() }
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN) handleKeyDown(event.keyCode, event)
                return true
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> {
                requestFocus()
                showKeyboard()
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    fun showKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(this, 0)
    }
}
