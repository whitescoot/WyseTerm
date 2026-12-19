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
    )

    private companion object {
        const val KEY = "profiles"
    }
}

/** One open session shown as a tab in the terminal screen. */
class Tab(
    val title: String,
    val settings: ConnectionSettings,
    val session: TerminalSession,
) {
    /** 0 = connecting, 1 = connected, 2 = closed, 3 = error (see [stateDetail]). */
    @Volatile
    var stateCode = 0

    @Volatile
    var stateDetail: String? = null

    fun stateText(): String = when (stateCode) {
        0 -> tr("Menyambung...", "Connecting...")
        1 -> tr("Bersambung", "Connected")
        2 -> tr("Sambungan ditutup", "Connection closed")
        else -> tr("Ralat: ", "Error: ") + stateDetail.orEmpty()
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

    fun open(profileName: String, settings: ConnectionSettings, session: TerminalSession): Tab {
        var title = profileName
        var n = 2
        while (tabs.any { it.title == title }) title = "$profileName ($n)".also { n++ }
        val tab = Tab(title, settings, session)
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
        tabs.add(tab)
        current = tabs.lastIndex
        session.start()
        return tab
    }

    fun close(tab: Tab) {
        tab.onScreen = null
        tab.onState = null
        tab.onBell = null
        tab.onPrint = null
        tab.session.emulator.onPrintJob = null
        tab.session.onUpdate = null
        tab.session.onConnected = null
        tab.session.onClosed = null
        tab.session.emulator.onBell = null
        tab.session.close()
        tabs.remove(tab)
        current = current.coerceIn(0, maxOf(tabs.lastIndex, 0))
    }
}

fun colourNames(): List<String> = listOf(tr("Putih", "White"), tr("Hijau", "Green"), tr("Ambar", "Amber"))
val COLOR_VALUES = intArrayOf(0xFFE6E6E6.toInt(), 0xFF33FF66.toInt(), 0xFFFFB000.toInt())

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
