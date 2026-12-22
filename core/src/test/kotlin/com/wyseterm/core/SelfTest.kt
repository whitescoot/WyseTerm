package com.wyseterm.core

import java.net.ServerSocket
import kotlin.system.exitProcess

/**
 * Dependency-free tests. Run with `./gradlew :core:selfTest`.
 * (Plain main() instead of JUnit so it also runs where Maven Central is unreachable.)
 */
private var failures = 0
private var checks = 0

private fun check(name: String, ok: Boolean, detail: String = "") {
    checks++
    if (!ok) {
        failures++
        println("FAIL  $name ${if (detail.isNotEmpty()) "-> $detail" else ""}")
    }
}

private fun eq(name: String, actual: Any?, expected: Any?) = check(name, actual == expected, "got <$actual> expected <$expected>")

private fun WyseEmulator.put(s: String) = feed(s.toByteArray(Charsets.ISO_8859_1))

private fun Snapshot.line(r: Int) = String(chars, r * cols, cols).trimEnd()

private fun Snapshot.attrAt(r: Int, c: Int) = attrs[r * cols + c]

private const val E = "\u001B"

/** ESC = row col, the Wyse direct cursor address (both offset by 0x20). */
private fun at(r: Int, c: Int) = "$E=" + (0x20 + r).toChar() + (0x20 + c).toChar()

fun main() {
    basicText()
    cursorMovement()
    erasing()
    insertDelete()
    scrolling()
    scrollback()
    wrapping()
    tabsAndTabStops()
    attributesWyse60()
    attributesWyse50Cookies()
    statusLine()
    cursorAndScreenModes()
    unknownSequences()
    graphicsAndNewCodes()
    keys()
    telnetFilter()
    telnetLoopback()
    crLfStream()
    byteDump()
    hostCommand()
    formDetection()
    shellDetectionAfterForm()
    transparentPrint()
    ftpClient()

    println("$checks checks, $failures failures")
    if (failures > 0) exitProcess(1)
}

private fun basicText() {
    val e = WyseEmulator()
    e.put("Hello\r\nWorld")
    val s = e.snapshot()
    eq("text line 0", s.line(0), "Hello")
    eq("text line 1", s.line(1), "World")
    eq("cursor after text", s.cursorRow to s.cursorCol, 1 to 5)
}

private fun cursorMovement() {
    val e = WyseEmulator()
    e.put(at(5, 11))
    var s = e.snapshot()
    eq("ESC = row/col", s.cursorRow to s.cursorCol, 5 to 11)
    e.put("\u000B") // up
    e.put("\u0008") // left
    e.put("\u000C\u000C") // right x2
    s = e.snapshot()
    eq("up/left/right", s.cursorRow to s.cursorCol, 4 to 12)
    e.put("\u001E")
    s = e.snapshot()
    eq("home", s.cursorRow to s.cursorCol, 0 to 0)
    e.put("${E}=\u007F\u007F") // out of range clamps
    s = e.snapshot()
    eq("clamp", s.cursorRow to s.cursorCol, 23 to 79)
    e.put(at(0, 0) + "\u0008")
    s = e.snapshot()
    eq("backspace at 0,0 stays", s.cursorRow to s.cursorCol, 0 to 0)
    e.put("\r\n\u0008")
    s = e.snapshot()
    eq("backspace wraps to previous line end", s.cursorRow to s.cursorCol, 0 to 79)
    e.put("xyz\u001A")
    s = e.snapshot()
    eq("^Z homes", s.cursorRow to s.cursorCol, 0 to 0)
    eq("^Z clears", s.line(0), "")
}

private fun erasing() {
    val e = WyseEmulator()
    e.put("AAAAAAAAAA\r\nBBBBBBBBBB\r\nCCCCCCCCCC")
    e.put("${E}=\"%") // row 2, col 5 ... (0x22-0x20=2, 0x25-0x20=5)
    e.put("${E}T")
    eq("erase to eol", e.snapshot().line(2), "CCCCC")
    e.put("${E}=! ${E}Y") // row 1, col 0
    val s = e.snapshot()
    eq("erase to eos clears rest of line", s.line(1), "")
    eq("erase to eos clears below", s.line(2), "")
    eq("erase to eos keeps above", s.line(0), "AAAAAAAAAA")
    e.put("${E}+")
    eq("ESC + clears", e.snapshot().line(0), "")
}

private fun insertDelete() {
    val e = WyseEmulator()
    e.put("one\r\ntwo\r\nthree")
    e.put(at(0, 0) + "${E}E") // insert line at row 0
    var s = e.snapshot()
    eq("insert line 0", s.line(0), "")
    eq("insert line 1", s.line(1), "one")
    eq("insert line 3", s.line(3), "three")
    e.put("${E}R")
    s = e.snapshot()
    eq("delete line", s.line(0), "one")
    e.put(at(0, 0) + "${E}Q")
    eq("insert char", e.snapshot().line(0), " one")
    e.put("${E}W")
    eq("delete char", e.snapshot().line(0), "one")
    e.put(at(0, 0) + "${E}qXY")
    eq("insert mode", e.snapshot().line(0), "XYone")
    e.put("${E}r" + at(0, 0) + "ZZ")
    eq("overwrite after exit insert", e.snapshot().line(0), "ZZone")
}

private fun scrolling() {
    val e = WyseEmulator(10, 3)
    e.put("a\r\nb\r\nc\r\nd")
    var s = e.snapshot()
    eq("scroll up row0", s.line(0), "b")
    eq("scroll up row2", s.line(2), "d")
    e.put(at(0, 0) + "${E}j")
    s = e.snapshot()
    eq("reverse index scrolls down at top", s.line(0), "")
    eq("reverse index keeps content", s.line(1), "b")
}

private fun wrapping() {
    val e = WyseEmulator(5, 3)
    e.put("ABCDEFG")
    var s = e.snapshot()
    eq("wrap row0", s.line(0), "ABCDE")
    eq("wrap row1", s.line(1), "FG")
    // Writing the very last cell of the screen must not scroll until another character arrives.
    val f = WyseEmulator(3, 2)
    f.put("abcdef")
    s = f.snapshot()
    eq("no early scroll row0", s.line(0), "abc")
    eq("no early scroll row1", s.line(1), "def")
    f.put("g")
    s = f.snapshot()
    eq("scroll on next char", s.line(0), "def")
    eq("scroll on next char row1", s.line(1), "g")
}

private fun tabsAndTabStops() {
    val e = WyseEmulator()
    e.put("\tX")
    eq("default tab 8", e.snapshot().chars[8], 'X')
    e.put("${E}0" + at(0, 0) + "\t")
    eq("no stops goes to last col", e.snapshot().cursorCol, 79)
    e.put(at(0, 2) + "${E}1" + at(0, 0) + "\t")
    eq("custom tab stop", e.snapshot().cursorCol, 2)
    e.put("\t")
    eq("last col after custom stop", e.snapshot().cursorCol, 79)
    e.put("${E}I")
    eq("back tab", e.snapshot().cursorCol, 2)
    e.put("${E}2" + "\t")
    eq("cleared stop", e.snapshot().cursorCol, 79)
}

private fun attributesWyse60() {
    val e = WyseEmulator(mode = WyseMode.WYSE60)
    e.put("${E}G4rev${E}G0 ${E}G8ul${E}G2${E}G0x")
    val s = e.snapshot()
    eq("W60 reverse", s.attrAt(0, 0), Attr.REVERSE)
    eq("W60 reverse text", s.line(0).take(3), "rev")
    eq("W60 normal after G0", s.attrAt(0, 3), 0)
    eq("W60 underline", s.attrAt(0, 4), Attr.UNDERLINE)
    eq("W60 cell after reset", s.attrAt(0, 6), 0)
    val d = WyseEmulator(mode = WyseMode.WYSE60)
    d.put("${E}Gpx${E}G<y${E}G3z")
    val t = d.snapshot()
    eq("W60 dim", t.attrAt(0, 0), Attr.DIM)
    eq("W60 reverse+underline", t.attrAt(0, 1), Attr.REVERSE or Attr.UNDERLINE)
    eq("W60 blink+blank", t.attrAt(0, 2), Attr.BLINK or Attr.BLANK)
}

private fun attributesWyse50Cookies() {
    val e = WyseEmulator(mode = WyseMode.WYSE50_COOKIE)
    e.put("ab${E}G4cd${E}G0ef")
    val s = e.snapshot()
    eq("W50 cookie takes a cell", s.line(0), "ab cd ef")
    eq("W50 before cookie normal", s.attrAt(0, 1), 0)
    eq("W50 cookie cell itself is plain", s.attrAt(0, 2), 0)
    eq("W50 after cookie reverse", s.attrAt(0, 3), Attr.REVERSE)
    eq("W50 reverse ends at next cookie", s.attrAt(0, 4), Attr.REVERSE)
    eq("W50 normal after G0 cookie", s.attrAt(0, 6), 0)
    // A cookie never reaches into the next row.
    e.put("${E}G4")
    e.put(at(1, 3) + "zz")
    eq("W50 attrs do not leak to next row", e.snapshot().attrAt(1, 3), 0)
    // Text written after a cookie inherits it, even when positioned by cursor addressing.
    e.put(at(2, 0) + "${E}G8" + at(2, 4) + "u")
    eq("W50 addressed text inherits cookie", e.snapshot().attrAt(2, 4), Attr.UNDERLINE)
}

private fun statusLine() {
    val e = WyseEmulator()
    e.put("A${E}Fhost message\rB")
    val s = e.snapshot()
    eq("status text stored", s.statusLine, "host message")
    eq("status text not on screen", s.line(0), "AB")
    val f = WyseEmulator()
    f.put("${E}z(clear me\rQ")
    eq("ESC z", f.snapshot().statusLine, "clear me")
    eq("ESC z after text", f.snapshot().line(0), "Q")
    // Runaway: no CR for a long time must not swallow output forever.
    val g = WyseEmulator()
    g.put("${E}F" + "x".repeat(300) + "OK")
    check("runaway status recovers", g.snapshot().line(0).isNotEmpty())
}

private fun cursorAndScreenModes() {
    val e = WyseEmulator()
    e.put("${E}`0")
    check("cursor hidden", !e.snapshot().cursorVisible)
    e.put("${E}`1")
    check("cursor shown", e.snapshot().cursorVisible)
    e.put("${E}`8")
    check("screen reverse", e.snapshot().reverseScreen)
    e.put("${E}`9")
    check("screen normal", !e.snapshot().reverseScreen)
    var bells = 0
    e.onBell = { bells++ }
    e.put("\u0007\u0007")
    eq("bell", bells, 2)
}

private fun unknownSequences() {
    val e = WyseEmulator()
    e.put("${E}%")
    check("unknown ESC recorded", e.unknownSequences().isNotEmpty())
    e.put(at(3, 3) + "${E}G")
    e.put(at(1, 2)) // a new ESC interrupts the pending ESC G and still takes effect
    eq("interrupted sequence resyncs", e.snapshot().cursorRow to e.snapshot().cursorCol, 1 to 2)
}


/** Codes found in the ncurses terminfo entries for wy50, wy50-mc, wy60 and wy60-w. */
private fun graphicsAndNewCodes() {
    // wy50 graphics: ESC H 0x02 on, ESC H 0x03 off (the screen from a real wy50-mc host).
    val g = WyseEmulator(mode = WyseMode.WYSE50)
    g.put("${E}H\u00022:::3${E}H\u0003 txt ${E}H\u00021:::5${E}H\u0003")
    eq("wy50 graphics box line", g.snapshot().line(0), "\u250C\u2500\u2500\u2500\u2510 txt \u2514\u2500\u2500\u2500\u2518")
    g.put(at(1, 0) + "${E}H\u00026${E}H\u0003x")
    eq("wy50 vertical bar then text", g.snapshot().line(1), "\u2502x")
    g.put(at(2, 0) + "${E}H\u000240819${E}H\u0003")
    eq("wy50 junctions", g.snapshot().line(2), "\u251C\u252C\u253C\u2514\u2524")

    // wy60 graphics: ESC c E on, ESC c D off.
    val h = WyseEmulator(mode = WyseMode.WYSE60)
    h.put("${E}cEZDD?${E}cD Z")
    eq("wy60 graphics", h.snapshot().line(0), "\u250C\u2500\u2500\u2510 Z")
    h.put(at(1, 0) + "${E}cE3C4${E}cD")
    eq("wy60 vertical and tees", h.snapshot().line(1), "\u2502\u251C\u2524")

    // ESC { is home on wy60.
    val m = WyseEmulator()
    m.put(at(5, 5) + "${E}{")
    eq("ESC { homes", m.snapshot().cursorRow to m.snapshot().cursorCol, 0 to 0)

    // Setup commands with parameter characters must not leak onto the screen.
    val n = WyseEmulator()
    n.put("${E}cB0${E}cC1${E}c20${E}c21${E}d\$${E}d/${E}e1${E}wJ${E}w1${E}~!${E}A10${E}A11${E}'${E}O${E}l")
    n.put("OK")
    eq("parameter characters are swallowed", n.snapshot().line(0), "OK")
    check("none of them are unknown", n.unknownSequences().isEmpty())

    // ESC a row R col C (wy60-w style addressing, 1-based).
    val a = WyseEmulator()
    a.put("${E}a12R40C")
    eq("ESC a address", a.snapshot().cursorRow to a.snapshot().cursorCol, 11 to 39)

    // Host switches column mode: ESC ` ; = 132, ESC ` : = 80.
    val w = WyseEmulator()
    w.put("${E}`;")
    eq("132 columns", w.cols, 132)
    w.put("${E}`:")
    eq("80 columns", w.cols, 80)

    // Plain wy50 protect attribute: ESC ` 6 ESC ) = reverse, ESC ( = normal.
    val p = WyseEmulator(mode = WyseMode.WYSE50)
    p.put("${E}`6${E})AB${E}(CD")
    val ps = p.snapshot()
    eq("protect text is reverse", ps.attrAt(0, 0), Attr.REVERSE)
    eq("protect ends", ps.attrAt(0, 2), 0)
    eq("protect takes no cell", ps.line(0), "ABCD")
    p.put("${E}`7")
    eq("last protect attribute applies to all protected text", p.snapshot().attrAt(0, 0), Attr.DIM)
    // The protect attribute is shown in every mode.
    val q = WyseEmulator(mode = WyseMode.WYSE60)
    q.put("${E}`6${E})AB")
    eq("wy60 protect highlighted too", q.snapshot().attrAt(0, 0), Attr.REVERSE)

    // wy50 (not -mc): ESC G is per character, takes no cell, so a typed field shows as one solid block.
    val f = WyseEmulator(mode = WyseMode.WYSE50)
    f.put("x${E}G42${E}G0${E}G43${E}G0y")
    val fs = f.snapshot()
    eq("wy50 per-char attr takes no cell", fs.line(0), "x23y")
    eq("wy50 per-char reverse", fs.attrAt(0, 1), Attr.REVERSE)
    eq("wy50 per-char reverse 2", fs.attrAt(0, 2), Attr.REVERSE)
    eq("wy50 per-char normal after", fs.attrAt(0, 3), 0)
}

private fun hostCommand() {
    val e = WyseEmulator(mode = WyseMode.WYSE50)
    e.put("${E}&oFSetPropNow(158,\"/home/dev/afiq\");AppRedraw();\r #FAIS> ")
    eq("ESC & o ... CR is swallowed", e.snapshot().line(0), " #FAIS>")
    eq("ESC & o is not reported unknown", e.unknownSequences().size, 0)
    val f = WyseEmulator(mode = WyseMode.WYSE50)
    f.put("a${E}&bc")
    eq("plain ESC & keeps following text", f.snapshot().line(0), "abc")
}

private fun formDetection() {
    val e = WyseEmulator(mode = WyseMode.WYSE50)
    eq("no form at start", e.formActive, false)
    e.put(at(3, 4) + "menu")
    eq("cursor addressing means form", e.formActive, true)
    e.put("${E}&oFx();\r #FAIS> ")
    eq("prompt marker ends form", e.formActive, false)
    e.put(at(1, 1))
    e.put("${E}*")
    eq("clear screen ends form", e.formActive, false)
}

private fun shellDetectionAfterForm() {
    val e = WyseEmulator(mode = WyseMode.WYSE50)
    e.put(at(23, 0) + "${E}G0${E}G0fais01> ")
    eq("form still assumed after bare prompt", e.formActive, true)
    e.noteSent("s".toByteArray())
    e.put("s")
    eq("bare echo of typed char means shell", e.formActive, false)
    // A form echoes with attributes: stays a form.
    e.put(at(3, 3))
    e.noteSent("3".toByteArray())
    e.put("${E}G43${E}G0")
    eq("attribute echo keeps form", e.formActive, true)
    // Enter at a shell produces CR LF.
    e.put("\r\nout")
    eq("CR LF means shell", e.formActive, false)
    // Non-printable keys never set an expectation.
    e.put(at(1, 1))
    e.noteSent(byteArrayOf(0x08, 0x18))
    e.put("x")
    eq("control keys do not trigger echo detection", e.formActive, true)
}

private fun transparentPrint() {
    val e = WyseEmulator(mode = WyseMode.WYSE50)
    val jobs = mutableListOf<String>()
    e.onPrintJob = { jobs.add(String(it, Charsets.ISO_8859_1)) }
    e.put("A${E}d#line1\r\nline2\u000c\r\npage2\u0014B")
    eq("print job captured", jobs, listOf("line1\r\nline2\u000c\r\npage2"))
    eq("print data is not drawn", e.snapshot().line(0), "AB")
    // Bytes arriving one at a time give the same result.
    jobs.clear()
    for (c in "${E}d#x\r\ny\u0014") e.feed(c.toString().toByteArray(Charsets.ISO_8859_1))
    eq("split print job", jobs, listOf("x\r\ny"))
    // ESC d with another parameter is still just swallowed.
    e.put("${E}d/C")
    eq("other ESC d parameter ignored", jobs.size, 1)
    // A job cut off by a closed connection is still delivered.
    e.put("${E}d#tail")
    e.finishPrint()
    eq("unterminated job flushed", jobs.last(), "tail")
}

private fun byteDump() {
    eq("dump escapes", ByteDump.describe("\u001B=a\r\n\u0007x\u00ff".toByteArray(Charsets.ISO_8859_1)), "<ESC>=a<CR><LF>\n<0x07>x<0xFF>")
}

private fun crLfStream() {
    val o = java.io.ByteArrayOutputStream()
    val c = CrLfOutputStream(o)
    c.write("a\nb\r\nc\n".toByteArray())
    eq("LF becomes CRLF, CRLF kept", String(o.toByteArray()), "a\r\nb\r\nc\r\n")
    val o2 = java.io.ByteArrayOutputStream()
    val c2 = CrLfOutputStream(o2)
    c2.write("x\r".toByteArray())
    c2.write("\ny".toByteArray())
    eq("CR and LF split across writes", String(o2.toByteArray()), "x\r\ny")
}

/** A one-session FTP server in a thread. It announces a bogus PASV address to prove the client ignores it. */
private class FakeFtp(private val files: Map<String, ByteArray>, private val password: String) {
    val stored: MutableMap<String, ByteArray> = java.util.concurrent.ConcurrentHashMap()
    val server = ServerSocket(0)
    val commands: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

    fun start(): FakeFtp {
        Thread {
            try {
                serve()
            } catch (_: Exception) {
            }
        }.apply {
            isDaemon = true
            start()
        }
        return this
    }

    private fun serve() {
        server.accept().use { c ->
            val r = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val w = c.getOutputStream().bufferedWriter(Charsets.ISO_8859_1)
            fun say(s: String) {
                w.write(s + "\r\n")
                w.flush()
            }
            say("220-Welcome to the fake server")
            say("220-second banner line")
            say("220 ready")
            var pasv: ServerSocket? = null
            while (true) {
                val line = r.readLine() ?: break
                commands.add(line)
                val cmd = line.substringBefore(' ').uppercase()
                val arg = line.substringAfter(' ', "")
                when (cmd) {
                    "USER" -> say("331 Password required")
                    "PASS" -> if (arg == password) say("230 Logged in") else say("530 Login incorrect")
                    "TYPE" -> say("200 Type set")
                    "SIZE" -> {
                        val f = files[arg]
                        if (f != null) say("213 ${f.size}") else say("550 No such file")
                    }
                    "PASV" -> {
                        val ps = ServerSocket(0)
                        pasv = ps
                        say("227 Entering Passive Mode (10,255,255,1,${ps.localPort / 256},${ps.localPort % 256}).")
                    }
                    "RETR" -> {
                        val f = files[arg]
                        if (f == null) {
                            say("550 $arg: No such file or directory")
                        } else {
                            say("150 Opening data connection")
                            pasv!!.accept().use { d -> d.getOutputStream().write(f) }
                            pasv.close()
                            say("226 Transfer complete")
                        }
                    }
                    "STOR" -> {
                        say("150 Ok to send data")
                        val bytes = pasv!!.accept().use { d -> d.getInputStream().readBytes() }
                        pasv.close()
                        stored[arg] = bytes
                        say("226 Transfer complete")
                    }
                    "QUIT" -> {
                        say("221 Bye")
                        return
                    }
                    else -> say("502 Not implemented")
                }
            }
        }
    }
}

private fun ftpClient() {
    val big = ByteArray(100_000) { (it * 31).toByte() }
    val files = mapOf("/reports/SA." to big, "/small" to "line1\r\nline2\r\n".toByteArray())

    // Binary download with progress, multi-line banner, bogus PASV address.
    val ftp = FakeFtp(files, "secret").start()
    val client = FtpClient("127.0.0.1", ftp.server.localPort, 5000)
    client.connect()
    client.login("afiq", "secret")
    client.setBinary(true)
    eq("ftp size", client.size("/reports/SA."), 100_000L)
    val out = java.io.ByteArrayOutputStream()
    var last = 0L
    client.retrieve("/reports/SA.", { out }, { last = it })
    client.quit()
    client.close()
    check("ftp binary content identical", out.toByteArray().contentEquals(big))
    eq("ftp progress reaches size", last, 100_000L)
    check("ftp sent TYPE I", ftp.commands.contains("TYPE I"))

    // ASCII mode is requested with TYPE A.
    val ftp2 = FakeFtp(files, "secret").start()
    val c2 = FtpClient("127.0.0.1", ftp2.server.localPort, 5000)
    c2.connect()
    c2.login("afiq", "secret")
    c2.setBinary(false)
    val o2 = java.io.ByteArrayOutputStream()
    c2.retrieve("/small", { o2 }, {})
    c2.close()
    eq("ftp ascii content", String(o2.toByteArray()), "line1\r\nline2\r\n")
    check("ftp sent TYPE A", ftp2.commands.contains("TYPE A"))

    // Wrong password.
    val ftp3 = FakeFtp(files, "secret").start()
    val c3 = FtpClient("127.0.0.1", ftp3.server.localPort, 5000)
    c3.connect()
    val bad = runCatching { c3.login("afiq", "wrong") }.exceptionOrNull()
    check("ftp bad password rejected", bad is FtpException && bad.code == 530, "got $bad")
    c3.close()

    // Missing file: error from the server, and the output file is never created.
    val ftp4 = FakeFtp(files, "secret").start()
    val c4 = FtpClient("127.0.0.1", ftp4.server.localPort, 5000)
    c4.connect()
    c4.login("afiq", "secret")
    var opened = false
    val missing = runCatching { c4.retrieve("/nope", { opened = true; java.io.ByteArrayOutputStream() }, {}) }.exceptionOrNull()
    check("ftp missing file reported", missing is FtpException && missing.code == 550, "got $missing")
    check("ftp missing file creates no output", !opened)
    c4.close()

    // A newline in the path must never reach the wire (command injection).
    val ftp5 = FakeFtp(files, "secret").start()
    val c5 = FtpClient("127.0.0.1", ftp5.server.localPort, 5000)
    c5.connect()
    c5.login("afiq", "secret")
    val inj = runCatching { c5.retrieve("/x\r\nDELE /y", { java.io.ByteArrayOutputStream() }, {}) }.exceptionOrNull()
    check("ftp newline in path rejected", inj is IllegalArgumentException, "got $inj")
    check("ftp injected command not sent", ftp5.commands.none { it.startsWith("DELE") })
    c5.close()

    // Anonymous login.
    val ftp6 = FakeFtp(files, "wyseterm@").start()
    val c6 = FtpClient("127.0.0.1", ftp6.server.localPort, 5000)
    c6.connect()
    c6.login("", "")
    check("ftp anonymous login", ftp6.commands.first() == "USER anonymous")
    c6.close()

    // Upload: binary is identical, ASCII turns LF into CR LF.
    val up = FakeFtp(files, "secret").start()
    val cu = FtpClient("127.0.0.1", up.server.localPort, 5000)
    cu.connect()
    cu.login("u", "secret")
    cu.setBinary(true)
    var lastUp = 0L
    cu.store("/in/data.bin", java.io.ByteArrayInputStream(big), false) { lastUp = it }
    check("ftp upload binary identical", up.stored["/in/data.bin"]?.contentEquals(big) == true)
    check("ftp upload progress reaches size", lastUp == big.size.toLong(), "got $lastUp")
    check("ftp upload sent STOR", up.commands.contains("STOR /in/data.bin"))
    cu.close()
    val up2 = FakeFtp(files, "secret").start()
    val cu2 = FtpClient("127.0.0.1", up2.server.localPort, 5000)
    cu2.connect()
    cu2.login("u", "secret")
    cu2.setBinary(false)
    cu2.store("/in/t.txt", java.io.ByteArrayInputStream("a\nb\r\nc\n".toByteArray()), true) {}
    eq("ftp upload ascii CRLF", String(up2.stored["/in/t.txt"]!!), "a\r\nb\r\nc\r\n")
    cu2.close()
    val up3 = FakeFtp(files, "secret").start()
    val cu3 = FtpClient("127.0.0.1", up3.server.localPort, 5000)
    cu3.connect()
    cu3.login("u", "secret")
    val badPath = runCatching { cu3.store("/x\nDELE /y", java.io.ByteArrayInputStream(ByteArray(1)), false) {} }.exceptionOrNull()
    check("ftp upload newline in path rejected", badPath is IllegalArgumentException, "got $badPath")
    cu3.close()

    // StripCrOutputStream: CR LF -> LF, lone CR kept, trailing CR kept.
    val sc = java.io.ByteArrayOutputStream()
    StripCrOutputStream(sc).use { it.write("a\r\nb\rc\r\n\r".toByteArray()) }
    eq("strip CR", String(sc.toByteArray()), "a\nb\rc\n\r")
}

private fun keys() {
    eq("F1", WyseKeys.function(1).toList(), listOf<Byte>(1, 0x40, 13))
    eq("F10", WyseKeys.function(10).toList(), listOf<Byte>(1, 0x49, 13))
    eq("F16", WyseKeys.function(16).toList(), listOf<Byte>(1, 0x4F, 13))
    eq("Shift F1", WyseKeys.function(1, shift = true).toList(), listOf<Byte>(1, 0x50, 13))
    eq("Shift F16", WyseKeys.function(16, shift = true).toList(), listOf<Byte>(1, 0x5F, 13))
    eq("up", WyseKeys.UP.toList(), listOf<Byte>(0x0B))
    eq("insert key is ESC Q", WyseKeys.INSERT.toList(), listOf<Byte>(0x1B, 'Q'.code.toByte()))
    eq("ctrl-c", WyseKeys.control('c')?.toList(), listOf<Byte>(3))
    eq("ctrl-?", WyseKeys.control('1'), null)
    check("F17 rejected", runCatching { WyseKeys.function(17) }.isFailure)
}

private fun telnetFilter() {
    val f = TelnetFilter("wyse60", 80, 24)
    val offers = f.initialOffers().map { it.toInt() and 0xFF }
    eq("initial offers", offers, listOf(255, 251, 24, 255, 251, 31))

    // Server: DO TTYPE, DO NAWS (already offered -> no duplicate WILL, but NAWS data follows), WILL ECHO, WILL SGA, DO 99
    val input = byteArrayOf(
        -1, 253.toByte(), 24, -1, 253.toByte(), 31, -1, 251.toByte(), 1, -1, 251.toByte(), 3, -1, 253.toByte(), 99,
    )
    val data = f.process(input, input.size)
    eq("negotiation yields no data", data.size, 0)
    val r = f.drainResponses().map { it.toInt() and 0xFF }
    check("replies DO ECHO", containsSeq(r, listOf(255, 253, 1)))
    check("replies DO SGA", containsSeq(r, listOf(255, 253, 3)))
    check("refuses unknown option", containsSeq(r, listOf(255, 252, 99)))
    check("sends NAWS 80x24", containsSeq(r, listOf(255, 250, 31, 0, 80, 0, 24, 255, 240)))
    check("no duplicate WILL TTYPE", !containsSeq(r, listOf(255, 251, 24)))

    // Terminal type request
    val sbSend = byteArrayOf(-1, 250.toByte(), 24, 1, -1, 240.toByte())
    f.process(sbSend, sbSend.size)
    val t = f.drainResponses().map { it.toInt() and 0xFF }
    val expected = listOf(255, 250, 24, 0) + "wyse60".map { it.code } + listOf(255, 240)
    eq("terminal type reply", t, expected)

    // Data handling: escaped IAC, CR NUL, plain CR LF
    val mixed = byteArrayOf(0x41, -1, -1, 0x0D, 0, 0x42, 0x0D, 0x0A, 0x43)
    val d = f.process(mixed, mixed.size)
    eq("data decode", d.map { it.toInt() and 0xFF }, listOf(0x41, 0xFF, 0x0D, 0x42, 0x0D, 0x0A, 0x43))

    // Split across reads
    val p1 = byteArrayOf(0x41, -1)
    val p2 = byteArrayOf(-1, 0x42)
    val joined = f.process(p1, p1.size) + f.process(p2, p2.size)
    eq("IAC split across reads", joined.map { it.toInt() and 0xFF }, listOf(0x41, 0xFF, 0x42))

    // Encoding
    eq(
        "encode",
        f.encode(byteArrayOf(0x41, -1, 0x0D)).map { it.toInt() and 0xFF },
        listOf(0x41, 0xFF, 0xFF, 0x0D, 0x00),
    )
    val resized = f.resize(132, 24).map { it.toInt() and 0xFF }
    eq("resize sends NAWS", resized, listOf(255, 250, 31, 0, 132, 0, 24, 255, 240))
}

private fun containsSeq(hay: List<Int>, needle: List<Int>): Boolean {
    for (i in 0..hay.size - needle.size) if (hay.subList(i, i + needle.size) == needle) return true
    return false
}

/** Real socket round trip: server negotiates, sends a Wyse screen, expects the typed reply. */
private fun telnetLoopback() {
    val server = ServerSocket(0)
    val received = java.io.ByteArrayOutputStream()
    val t = Thread {
        server.accept().use { c ->
            val o = c.getOutputStream()
            val i = c.getInputStream()
            o.write(byteArrayOf(-1, 253.toByte(), 24)) // DO TTYPE
            o.write(byteArrayOf(-1, 250.toByte(), 24, 1, -1, 240.toByte())) // SB TTYPE SEND
            o.write("${E}=\"#HELLO\r\n".toByteArray(Charsets.ISO_8859_1))
            o.flush()
            Thread.sleep(200)
            val buf = ByteArray(256)
            c.soTimeout = 500
            try {
                while (true) {
                    val n = i.read(buf)
                    if (n < 0) break
                    synchronized(received) { received.write(buf, 0, n) }
                }
            } catch (_: java.net.SocketTimeoutException) {
            }
        }
    }
    t.start()

    val emu = WyseEmulator()
    val tr = TelnetTransport("127.0.0.1", server.localPort, "wyse60", 80, 24)
    val session = TerminalSession(tr, emu)
    var connected = false
    session.onConnected = { connected = true }
    session.start()
    Thread.sleep(400)
    session.send(WyseKeys.function(2))
    Thread.sleep(300)
    session.close()
    t.join(2000)
    server.close()

    check("loopback connected", connected)
    eq("loopback screen", emu.snapshot().line(2).trimStart(), "HELLO")
    val got = synchronized(received) { received.toByteArray().map { it.toInt() and 0xFF } }
    check("loopback sent terminal type", containsSeq(got, listOf(255, 250, 24, 0) + "wyse60".map { it.code } + listOf(255, 240)))
    check("loopback sent F2 as SOH A CR NUL", containsSeq(got, listOf(1, 0x41, 13, 0)))
}

private fun scrollback() {
    // 5 rows, 10 numbered lines: lines 1-6 scroll off, 7-10 and the prompt stay.
    val e = WyseEmulator(20, 5, WyseMode.WYSE50)
    for (i in 1..10) e.put("line $i\r\n")
    eq("history count", e.historyCount(), 6)
    eq("live view has no offset", e.snapshot().scrollOffset, 0)
    eq("live view last text row", e.snapshot().line(3), "line 10")
    val back1 = e.snapshot(1)
    eq("one line back: top row", back1.line(0), "line 6")
    eq("one line back: next row", back1.line(1), "line 7")
    eq("one line back: offset", back1.scrollOffset, 1)
    val top = e.snapshot(100)
    eq("offset is clamped to history size", top.scrollOffset, 6)
    eq("oldest line first", top.line(0), "line 1")
    eq("oldest view: row 4", top.line(4), "line 5")
    check("cursor leaves the view when scrolled far back", !top.cursorVisible)
    check("cursor (on the last row) leaves the view after one line back", !back1.cursorVisible)
    val e6 = WyseEmulator(20, 5, WyseMode.WYSE50)
    for (i in 1..8) e6.put("l$i\r\n")
    e6.put(at(1, 0))
    check("cursor moves down with the content", e6.snapshot(1).cursorVisible && e6.snapshot(1).cursorRow == e6.snapshot().cursorRow + 1)

    // Attributes are kept in history (reverse text) and resolved from cookies.
    val e2 = WyseEmulator(20, 3, WyseMode.WYSE50)
    e2.put("${E}G4ERR${E}G0 ok\r\n")
    e2.put("b\r\nc\r\nd\r\n")
    val old = e2.snapshot(e2.historyCount())
    eq("history keeps text", old.line(0), "ERR ok")
    check("history keeps attribute", old.attrAt(0, 0) and Attr.REVERSE != 0)
    check("history attribute ends", old.attrAt(0, 4) and Attr.REVERSE == 0)

    // A cursor-addressed full-screen program does not create history.
    val e3 = WyseEmulator(20, 5, WyseMode.WYSE50)
    e3.put(at(4, 0) + "bottom row" + at(0, 0) + "top")
    eq("cursor addressing adds no history", e3.historyCount(), 0)

    // Clearing the screen saves what was on it (a full-screen program never scrolls).
    val e7 = WyseEmulator(10, 4, WyseMode.WYSE50)
    e7.put(at(0, 0) + "ERROR 1" + at(1, 0) + "line two")
    e7.put("${E}*")
    eq("clear saves two rows and a divider", e7.historyCount(), 3)
    val h7 = e7.snapshot(3)
    eq("saved row 0", h7.line(0), "ERROR 1")
    eq("saved row 1", h7.line(1), "line two")
    check("divider drawn", h7.chars[2 * 10] == '\u2500')
    check("live screen is blank after the clear", e7.snapshot().line(0) == "")
    e7.put(at(0, 0) + "ERROR 1" + at(1, 0) + "line two")
    e7.put("${E}*")
    eq("identical screen is not saved twice", e7.historyCount(), 3)
    e7.put("${E}*")
    eq("blank screen is not saved", e7.historyCount(), 3)
    e7.put("menu B")
    e7.put("${E}+")
    eq("a different screen is saved", e7.historyCount(), 5)
    e7.put(at(0, 0) + "tail" + at(0, 0) + "${E}Y")
    eq("erase to end of screen from home saves too", e7.historyCount(), 7)

    // The history is capped.
    val e4 = WyseEmulator(10, 2, WyseMode.WYSE50)
    for (i in 1..6000) e4.put("x$i\r\n")
    eq("history is capped at 5000", e4.historyCount(), 5000)
    eq("newest history line", e4.snapshot(1).line(0), "x5999")

    // Lines of a different width (host switched 80/132) still show.
    val e5 = WyseEmulator(10, 2, WyseMode.WYSE50)
    e5.put("0123456789\r\nabc\r\n")
    e5.clearHistory()
    eq("clearHistory", e5.historyCount(), 0)
}
