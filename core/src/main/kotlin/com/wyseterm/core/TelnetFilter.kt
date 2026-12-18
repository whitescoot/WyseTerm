package com.wyseterm.core

import java.io.ByteArrayOutputStream

/**
 * Telnet protocol layer (RFC 854 and friends). Feed it raw bytes from the socket and it returns the
 * data bytes for the terminal; replies to option negotiation are collected in [drainResponses].
 *
 * Supported options: BINARY, SGA, ECHO (accepted from the server), TERMINAL-TYPE and NAWS (offered).
 * Everything else is refused.
 */
class TelnetFilter(private val termType: String, private var cols: Int, private var rows: Int) {
    companion object {
        const val IAC = 255
        const val DONT = 254
        const val DO = 253
        const val WONT = 252
        const val WILL = 251
        const val SB = 250
        const val SE = 240

        const val OPT_BINARY = 0
        const val OPT_ECHO = 1
        const val OPT_SGA = 3
        const val OPT_TTYPE = 24
        const val OPT_NAWS = 31
    }

    private enum class S { DATA, CR, IAC, WILL, WONT, DO, DONT, SB, SB_IAC }

    private var s = S.DATA
    private val out = ByteArrayOutputStream()
    private val responses = ByteArrayOutputStream()
    private val sb = ByteArrayOutputStream()

    private val weEnabled = BooleanArray(256)
    private val theyEnabled = BooleanArray(256)
    private val refused = BooleanArray(256)

    private var binaryIn = false
    private var binaryOut = false

    /** Bytes to send when the connection opens: we volunteer terminal type and window size. */
    fun initialOffers(): ByteArray {
        offerWill(OPT_TTYPE)
        offerWill(OPT_NAWS)
        return drainResponses()
    }

    fun process(buf: ByteArray, len: Int): ByteArray {
        out.reset()
        for (i in 0 until len) step(buf[i].toInt() and 0xFF)
        return out.toByteArray()
    }

    fun drainResponses(): ByteArray {
        val r = responses.toByteArray()
        responses.reset()
        return r
    }

    /** Escapes data for the wire: IAC is doubled, and a bare CR becomes CR NUL unless in binary mode. */
    fun encode(data: ByteArray): ByteArray {
        val o = ByteArrayOutputStream(data.size + 4)
        for (x in data) {
            val b = x.toInt() and 0xFF
            o.write(b)
            if (b == IAC) o.write(IAC)
            if (b == 0x0D && !binaryOut) o.write(0)
        }
        return o.toByteArray()
    }

    /** Updates the window size; returns bytes to send (empty if NAWS is not active). */
    fun resize(newCols: Int, newRows: Int): ByteArray {
        cols = newCols
        rows = newRows
        if (!weEnabled[OPT_NAWS]) return ByteArray(0)
        writeNaws()
        return drainResponses()
    }

    // ------------------------------------------------------------------ state machine

    private fun data(b: Int) {
        when (b) {
            IAC -> s = S.IAC
            0x0D -> {
                out.write(b)
                if (!binaryIn) s = S.CR
            }
            else -> out.write(b)
        }
    }

    private fun step(b: Int) {
        when (s) {
            S.DATA -> data(b)
            S.CR -> {
                s = S.DATA
                if (b != 0) data(b) // CR NUL means a bare CR; anything else is ordinary data
            }
            S.IAC -> when (b) {
                IAC -> {
                    out.write(IAC)
                    s = S.DATA
                }
                WILL -> s = S.WILL
                WONT -> s = S.WONT
                DO -> s = S.DO
                DONT -> s = S.DONT
                SB -> {
                    sb.reset()
                    s = S.SB
                }
                else -> s = S.DATA
            }
            S.WILL -> {
                onWill(b)
                s = S.DATA
            }
            S.WONT -> {
                onWont(b)
                s = S.DATA
            }
            S.DO -> {
                onDo(b)
                s = S.DATA
            }
            S.DONT -> {
                onDont(b)
                s = S.DATA
            }
            S.SB -> if (b == IAC) s = S.SB_IAC else sb.write(b)
            S.SB_IAC -> when (b) {
                SE -> {
                    onSubnegotiation(sb.toByteArray())
                    s = S.DATA
                }
                IAC -> {
                    sb.write(IAC)
                    s = S.SB
                }
                else -> s = S.DATA
            }
        }
    }

    // ------------------------------------------------------------------ option handling

    private fun send(cmd: Int, opt: Int) {
        responses.write(IAC)
        responses.write(cmd)
        responses.write(opt)
    }

    private fun offerWill(opt: Int) {
        if (!weEnabled[opt]) {
            weEnabled[opt] = true
            send(WILL, opt)
        }
    }

    private fun onWill(opt: Int) {
        when (opt) {
            OPT_BINARY, OPT_ECHO, OPT_SGA -> {
                if (!theyEnabled[opt]) {
                    theyEnabled[opt] = true
                    send(DO, opt)
                }
                if (opt == OPT_BINARY) binaryIn = true
            }
            else -> if (!refused[opt]) {
                refused[opt] = true
                send(DONT, opt)
            }
        }
    }

    private fun onWont(opt: Int) {
        if (theyEnabled[opt]) {
            theyEnabled[opt] = false
            send(DONT, opt)
        }
        if (opt == OPT_BINARY) binaryIn = false
    }

    private fun onDo(opt: Int) {
        when (opt) {
            OPT_BINARY, OPT_SGA, OPT_TTYPE, OPT_NAWS -> {
                val alreadyOffered = weEnabled[opt]
                weEnabled[opt] = true
                if (!alreadyOffered) send(WILL, opt)
                if (opt == OPT_BINARY) binaryOut = true
                if (opt == OPT_NAWS) writeNaws()
            }
            else -> if (!refused[opt]) {
                refused[opt] = true
                send(WONT, opt)
            }
        }
    }

    private fun onDont(opt: Int) {
        if (weEnabled[opt]) {
            weEnabled[opt] = false
            send(WONT, opt)
        }
        if (opt == OPT_BINARY) binaryOut = false
    }

    private fun onSubnegotiation(body: ByteArray) {
        if (body.size >= 2 && (body[0].toInt() and 0xFF) == OPT_TTYPE && body[1].toInt() == 1) {
            responses.write(IAC)
            responses.write(SB)
            responses.write(OPT_TTYPE)
            responses.write(0) // IS
            responses.write(termType.toByteArray(Charsets.US_ASCII))
            responses.write(IAC)
            responses.write(SE)
        }
    }

    private fun writeNaws() {
        responses.write(IAC)
        responses.write(SB)
        responses.write(OPT_NAWS)
        for (v in intArrayOf(cols, rows)) {
            for (byte in intArrayOf((v shr 8) and 0xFF, v and 0xFF)) {
                responses.write(byte)
                if (byte == IAC) responses.write(IAC)
            }
        }
        responses.write(IAC)
        responses.write(SE)
    }
}
