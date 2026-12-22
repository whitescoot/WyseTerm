package com.wyseterm

import android.content.Context
import com.wyseterm.core.TerminalSession
import com.wyseterm.core.WyseMode
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ConnectionSettings(
    val host: String,
    val port: Int,
    val ssh: Boolean,
    val mode: WyseMode,
    val colorScheme: Int,
    val backspaceMode: Int, // 0 = auto, 1 = BS then ^X, 2 = BS only, 3 = DEL
    val legacySsh: Boolean,
    val printMode: Int = 0, // 0 = ask, 1 = Android print dialog, 2 = save PDF directly
    val fgColor: Int = 0xFF33FF66.toInt(),
    val bgColor: Int = 0xFF000000.toInt(),
)

val SCREEN_SIZES = listOf(80 to 24, 132 to 24, 80 to 25, 132 to 25)
val EMULATION_NAMES = listOf("Wyse 60", "Wyse 50", "Wyse 50 (cookie)")

fun modeFor(emulation: Int): WyseMode = when (emulation) {
    0 -> WyseMode.WYSE60
    1 -> WyseMode.WYSE50
    else -> WyseMode.WYSE50_COOKIE
}

fun defaultTermFor(emulation: Int): String = when (emulation) {
    0 -> "wyse60"
    1 -> "wyse50"
    else -> "wyse50-mc"
}

/** A saved connection. The password is never stored; SSH asks for it each time. */
data class Profile(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val ssh: Boolean,
    val user: String,
    val emulation: Int,
    val term: String,
    val size: Int,
    val colour: Int,
    val legacy: Boolean,
    val backspaceMode: Int,
    val printMode: Int = 0,
    val fgColor: Int = 0xFF33FF66.toInt(), // text colour of the terminal screen
    val bgColor: Int = 0xFF000000.toInt(), // background colour of the terminal screen
)

fun printModeNames(): List<String> = listOf(
    tr("Tanya setiap kali", "Ask every time"),
    tr("Dialog cetak Android (pilih printer atau Simpan sebagai PDF)", "Android print dialog (choose a printer or Save as PDF)"),
    tr("Simpan PDF terus (Download/WyseTerm)", "Save PDF directly (Download/WyseTerm)"),
)

/** Saved profiles, kept as JSON in the app's private preferences. */
class ProfileStore(context: Context) {
    private val prefs = context.getSharedPreferences("wyseterm", Context.MODE_PRIVATE)

    fun all(): List<Profile> {
        val raw = prefs.getString(KEY, null) ?: return migrateOldSettings()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun find(id: String): Profile? = all().firstOrNull { it.id == id }

    fun save(p: Profile) {
        val list = all().toMutableList()
        val i = list.indexOfFirst { it.id == p.id }
        if (i >= 0) list[i] = p else list.add(p)
        write(list)
    }

    fun delete(id: String) = write(all().filter { it.id != id })

    private fun write(list: List<Profile>) {
        val arr = JSONArray()
        for (p in list) arr.put(toJson(p))
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    /** Earlier versions kept a single connection form; turn it into the first profile. */
    private fun migrateOldSettings(): List<Profile> {
        val host = prefs.getString("host", "")?.trim().orEmpty()
        val list = if (host.isEmpty()) {
            emptyList()
        } else {
            val ssh = prefs.getBoolean("ssh", false)
            listOf(
                Profile(
                    id = UUID.randomUUID().toString(),
                    name = host,
                    host = host,
                    port = prefs.getString("port", null)?.toIntOrNull() ?: if (ssh) 22 else 23,
                    ssh = ssh,
                    user = prefs.getString("user", "") ?: "",
                    emulation = prefs.getInt("emulation", 0),
                    term = prefs.getString("term", "") ?: "",
                    size = prefs.getInt("size", 0),
                    colour = prefs.getInt("colour", 1),
                    legacy = prefs.getBoolean("legacy", false),
                    backspaceMode = prefs.getInt("bsmode2", 0),
                    fgColor = COLOR_VALUES[prefs.getInt("colour", 1).coerceIn(0, COLOR_VALUES.lastIndex)],
                ),
            )
        }
        write(list)
        return list
    }

    private fun toJson(p: Profile) = JSONObject()
        .put("id", p.id).put("name", p.name).put("host", p.host).put("port", p.port)
        .put("ssh", p.ssh).put("user", p.user).put("emulation", p.emulation).put("term", p.term)
        .put("size", p.size).put("colour", p.colour).put("legacy", p.legacy).put("bs", p.backspaceMode).put("print", p.printMode)
        .put("fg", p.fgColor).put("bg", p.bgColor)

    private fun fromJson(o: JSONObject) = Profile(
        id = o.getString("id"),
        name = o.optString("name"),
        host = o.optString("host"),
        port = o.optInt("port", 23),
        ssh = o.optBoolean("ssh", false),
        user = o.optString("user"),
        emulation = o.optInt("emulation", 0),
        term = o.optString("term"),
        size = o.optInt("size", 0),
        colour = o.optInt("colour", 1),
        legacy = o.optBoolean("legacy", false),
        backspaceMode = o.optInt("bs", 0),
        printMode = o.optInt("print", 0),
        // Profiles saved before colours could be chosen only had a text-colour index.
        fgColor = o.optInt("fg", COLOR_VALUES[o.optInt("colour", 1).coerceIn(0, COLOR_VALUES.lastIndex)]),
        bgColor = o.optInt("bg", 0xFF000000.toInt()),
    )

    private companion object {
        const val KEY = "profiles"
    }
}

/** One open session shown as a tab in the terminal screen. */
class Tab(
    val title: String,
    val profile: Profile,
    val settings: ConnectionSettings,
    var session: TerminalSession,
) {
    val protocolName: String get() = if (settings.ssh) "SSH" else "Telnet"

    /** 0 = connecting, 1 = connected, 2 = closed, 3 = error (see [stateDetail]). */
    @Volatile
    var stateCode = 0

    @Volatile
    var stateDetail: String? = null

    fun stateText(): String = when (stateCode) {
        0 -> tr("Menyambung...", "Connecting...")
        1 -> tr("Bersambung", "Connected")
        2 -> tr("Sambungan ditutup", "Connection closed")
        else -> tr("Ralat: ", "Error: ") + friendlyError(stateDetail)
    }

    @Volatile
    var closed = false
    var backspaceMode = settings.backspaceMode

    // Set by the terminal screen while it is visible; called from the session's reader thread.
    @Volatile
    var onScreen: (() -> Unit)? = null

    @Volatile
    var onState: (() -> Unit)? = null

    @Volatile
    var onBell: (() -> Unit)? = null

    /** Print jobs received from the host and not handled yet (raw bytes). */
    private val printJobs = ArrayDeque<ByteArray>()

    @Volatile
    var onPrint: (() -> Unit)? = null

    fun addPrintJob(bytes: ByteArray) {
        synchronized(printJobs) { printJobs.addLast(bytes) }
        onPrint?.invoke()
    }

    fun nextPrintJob(): ByteArray? = synchronized(printJobs) { printJobs.removeFirstOrNull() }
}

/** The open sessions. Sessions keep running while the user is in another screen. */
object SessionManager {
    val tabs = mutableListOf<Tab>()
    var current = 0

    fun currentTab(): Tab? = tabs.getOrNull(current)

    fun open(profile: Profile, settings: ConnectionSettings, session: TerminalSession): Tab {
        var title = profile.name
        var n = 2
        while (tabs.any { it.title == title }) title = "${profile.name} ($n)".also { n++ }
        val tab = Tab(title, profile, settings, session)
        bind(tab, session)
        tabs.add(tab)
        current = tabs.lastIndex
        session.start()
        return tab
    }

    /** Routes a session's events to its tab. */
    private fun bind(tab: Tab, session: TerminalSession) {
        session.onUpdate = { tab.onScreen?.invoke() }
        session.onConnected = {
            tab.stateCode = 1
            tab.onState?.invoke()
        }
        session.onClosed = { error ->
            tab.closed = true
            tab.stateCode = if (error == null) 2 else 3
            tab.stateDetail = error
            tab.onState?.invoke()
        }
        session.emulator.onBell = { tab.onBell?.invoke() }
        session.emulator.onPrintJob = { bytes -> tab.addPrintJob(bytes) }
    }

    private fun unbind(session: TerminalSession) {
        session.onUpdate = null
        session.onConnected = null
        session.onClosed = null
        session.emulator.onBell = null
        session.emulator.onPrintJob = null
    }

    /** Starts the tab's connection again with a new session (the old screen is dropped). */
    fun reconnect(context: android.content.Context, tab: Tab, password: String) {
        val old = tab.session
        unbind(old)
        old.close()
        val (_, fresh) = createSession(context, tab.profile, password)
        tab.session = fresh
        tab.closed = false
        tab.stateCode = 0
        tab.stateDetail = null
        bind(tab, fresh)
        fresh.start()
    }

    fun close(tab: Tab) {
        tab.onScreen = null
        tab.onState = null
        tab.onBell = null
        tab.onPrint = null
        unbind(tab.session)
        tab.session.close()
        val index = tabs.indexOf(tab)
        tabs.remove(tab)
        if (index in 0 until current) current--
        current = current.coerceIn(0, maxOf(tabs.lastIndex, 0))
    }
}

fun colourNames(): List<String> = listOf(tr("Putih", "White"), tr("Hijau", "Green"), tr("Ambar", "Amber"))
val COLOR_VALUES = intArrayOf(0xFFE6E6E6.toInt(), 0xFF33FF66.toInt(), 0xFFFFB000.toInt())

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

/** A named colour offered in the colour picker. */
class NamedColor(val value: Int, val ms: String, val en: String) {
    val name: String get() = tr(ms, en)
}

/** The colours a profile can use for its terminal text and background. */
val NAMED_COLORS = listOf(
    NamedColor(0xFF000000.toInt(), "Hitam", "Black"),
    NamedColor(0xFF2B2B2B.toInt(), "Kelabu gelap", "Dark grey"),
    NamedColor(0xFF808080.toInt(), "Kelabu", "Grey"),
    NamedColor(0xFFE6E6E6.toInt(), "Putih", "White"),
    NamedColor(0xFF33FF66.toInt(), "Hijau", "Green"),
    NamedColor(0xFF0B3D1E.toInt(), "Hijau gelap", "Dark green"),
    NamedColor(0xFFFFB000.toInt(), "Ambar", "Amber"),
    NamedColor(0xFFFFE24D.toInt(), "Kuning", "Yellow"),
    NamedColor(0xFFFF8A3D.toInt(), "Oren", "Orange"),
    NamedColor(0xFFFF5C5C.toInt(), "Merah", "Red"),
    NamedColor(0xFF4A0F14.toInt(), "Merah gelap", "Dark red"),
    NamedColor(0xFFFF7AC6.toInt(), "Merah jambu", "Pink"),
    NamedColor(0xFFB388FF.toInt(), "Ungu", "Purple"),
    NamedColor(0xFF2A1A4A.toInt(), "Ungu gelap", "Dark purple"),
    NamedColor(0xFF5C9DFF.toInt(), "Biru", "Blue"),
    NamedColor(0xFF0B1F4A.toInt(), "Biru laut", "Navy"),
    NamedColor(0xFF3DE0E8.toInt(), "Sian", "Cyan"),
    NamedColor(0xFF0F4C4C.toInt(), "Teal gelap", "Dark teal"),
    NamedColor(0xFF5A3A1E.toInt(), "Coklat", "Brown"),
    NamedColor(0xFFFFF3D6.toInt(), "Krim", "Cream"),
)

fun colorName(value: Int): String =
    NAMED_COLORS.firstOrNull { it.value == value }?.name ?: String.format("#%06X", value and 0xFFFFFF)

/** WCAG contrast ratio between two colours: 1 = identical, 21 = black on white. */
fun contrastRatio(a: Int, b: Int): Double {
    fun lum(c: Int): Double {
        fun ch(v: Int): Double {
            val x = v / 255.0
            return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * ch((c shr 16) and 0xFF) + 0.7152 * ch((c shr 8) and 0xFF) + 0.0722 * ch(c and 0xFF)
    }
    val la = lum(a)
    val lb = lum(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}
