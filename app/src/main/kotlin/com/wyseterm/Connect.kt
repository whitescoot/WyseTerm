package com.wyseterm

import android.content.Context
import com.wyseterm.core.TelnetTransport
import com.wyseterm.core.TerminalSession
import com.wyseterm.core.Transport
import com.wyseterm.core.WyseEmulator
import java.io.File

/** Builds a fresh (not yet started) session for a profile. The password is only used for SSH. */
fun createSession(context: Context, p: Profile, password: String): Pair<ConnectionSettings, TerminalSession> {
    val (cols, rows) = SCREEN_SIZES[p.size.coerceIn(0, SCREEN_SIZES.lastIndex)]
    val mode = modeFor(p.emulation)
    val term = p.term.ifBlank { defaultTermFor(p.emulation) }
    val transport: Transport = if (p.ssh) {
        SshTransport(
            host = p.host,
            port = p.port,
            user = p.user,
            password = password,
            termType = term,
            cols = cols,
            rows = rows,
            legacyAlgorithms = p.legacy,
            knownHostsFile = File(context.filesDir, "known_hosts"),
        )
    } else {
        TelnetTransport(p.host, p.port, term, cols, rows)
    }
    val settings = ConnectionSettings(
        host = p.host,
        port = p.port,
        ssh = p.ssh,
        mode = mode,
        colorScheme = p.colour,
        backspaceMode = p.backspaceMode,
        legacySsh = p.legacy,
        printMode = p.printMode,
        fgColor = p.fgColor,
        bgColor = p.bgColor,
    )
    return settings to TerminalSession(transport, WyseEmulator(cols, rows, mode))
}

/** Turns a raw connection error into something a person can act on. */
fun friendlyError(raw: String?): String {
    val m = raw.orEmpty()
    return when {
        m.isEmpty() -> tr("tidak diketahui", "unknown")
        m.contains("timeout", true) || m.contains("timed out", true) ->
            tr("masa tamat, server tidak menjawab", "timed out, the server did not answer")
        m.contains("refused", true) ->
            tr("sambungan ditolak oleh server", "connection refused by the server")
        m.contains("Auth fail", true) || m.contains("Auth cancel", true) ->
            tr("log masuk gagal (nama pengguna atau kata laluan salah)", "login failed (wrong username or password)")
        m.contains("UnknownHost", true) || m.contains("Unable to resolve", true) ->
            tr("hos tidak dijumpai", "host not found")
        m.contains("reject HostKey", true) ->
            tr("kunci hos ditolak (kunci server berubah sejak sambungan lepas)", "host key rejected (the server key changed since the last connection)")
        m.contains("No route", true) || m.contains("unreachable", true) ->
            tr("tiada laluan ke hos (semak rangkaian atau VPN)", "no route to the host (check the network or VPN)")
        else -> m
    }
}
