# WyseTerm

**English** · [Bahasa Melayu](README.ms.md)

A Wyse 50 / Wyse 60 terminal emulator for Android (Kotlin). Connects to servers over **Telnet** or **SSH**.

There are no native libraries (.so), so it runs as a 64-bit app on modern Android tablets and phones.

## Build

The easiest way: every push to GitHub is built by GitHub Actions. Open the **Actions** tab, pick the latest build and download the `WyseTerm-debug-apk` artifact (unzip it, then install `app-debug.apk`).

To build it yourself:

1. Install the latest Android Studio.
2. File > Open, choose the `WyseTerm` folder and wait for the Gradle sync.
3. Connect a device (USB debugging) and press Run, or use Build > Build APK(s).

Requirements: Android 8.0 (API 26) or newer. The Gradle wrapper is not included; Android Studio downloads a suitable Gradle itself.

## Using it

**App settings** (the ⚙ icon on the profile list): language (Bahasa Melayu, English or follow the system) and theme (light, dark or follow the system). Changes apply immediately.

The first screen is the **profile list**. Tap **+** to add a profile (name, host, port, protocol, emulation, screen size, text and background colours, Backspace) and **Save**. Tap a profile to open a session; tap **⋮** (or long-press) for Edit, Duplicate or Delete.

- **Tabs:** every connection opens as a tab on the terminal screen. The same profile can be opened several times. The **+** next to the tabs opens the profile list for a new tab. Each tab has a status dot (green = connected, amber = connecting, red = disconnected), a **TELNET** or **SSH** label, and a **✕** to close it. When a connection drops or times out, a red bar appears with a **Reconnect** button (SSH asks for the password again; it is never stored). The Back button only returns to the list and the session keeps running (as long as Android does not kill the app).
- **Passwords** are not stored. SSH asks every time you connect; with Telnet the server normally asks for the login on screen.
- The single settings form of older versions is converted into one profile automatically.

- **Emulation:** Wyse 60 or Wyse 50 (the `ESC G` attribute is stored per character and takes no cell; the Wyse 50 protect attribute is displayed too), or **Wyse 50 (cookie)** for hosts that really use magic cookies (terminfo `wy50-mc`, where an attribute takes one cell).
- **Terminal name:** the TERM value for SSH, or the terminal type reported over Telnet. Change it to `wy60` / `wy50` if your server uses that terminfo name.
- **Legacy SSH:** tick this if an old server fails to negotiate algorithms (SCO, AIX and so on).
- **Backspace key:** "Automatic" (the default) sends `^H` then `^X` while a 4GL form is on screen (the host addresses the cursor with `ESC =`), and plain `^H` at the shell. The `ESC & o` marker at a prompt, or a clear-screen command, ends form mode. The **⋮** menu in the top bar switches Backspace between Auto, 4GL and Shell. Other fixed choices: always `^H ^X`, `^H` only, or DEL.

The key bar below the screen has Esc, Tab, Ctrl and Shift (tap once for the next character or key), arrows, Home, PgUp/PgDn, Ins/Del, InsLn/DelLn, ClrLn/ClrScr and F1 to F16. Tap **Shift** first to send Shift+Fn. A physical keyboard works too (F1 to F12, Ctrl+letter, arrows and so on).

## Profile colours

In a profile, pick a **Text colour** and a **Background colour** from 20 named colours (each shown as a colour dot with its name, plus a text preview). The app warns when the text and background are too similar. The colours are used on the terminal screen and also shown on the **Aa** chip of every tab and on the profile avatar, so you can tell connected sessions apart at a glance.

## Scrollback

Lines that scroll off the top of the screen are kept (up to 5,000 lines per session), so a long error message or a long `ls` / `ll` listing can be read again:

- **Touch:** drag down on the screen to look further up (with a fling). Drag the **scroll bar** on the right edge to jump far.
- **External keyboard:** **Ctrl + ↑ / ↓** one line, **Ctrl or Shift + PgUp / PgDn** one page, **Ctrl + Home** to the oldest line, **Ctrl + End** back to the live screen. A mouse wheel works too.
- **On-screen key bar:** tap **Ctrl**, then **↑ / ↓ / PgUp / PgDn**.
- While you read the history, new lines that arrive do not move the view. The **↓ Latest** button (or typing anything) takes you back to the live screen.

Full-screen programs such as 4GL menus do not scroll the screen; they address the cursor and clear the screen between displays. So whenever the host clears the screen, its contents are saved to the history first (followed by a dim divider line). This lets you look at earlier displays, including error messages. Blank screens and identical repeats are not saved, and partial redraws on top of a screen that is not cleared are not saved either.

## Printing (host printer / "llp")

When the host sends a print job through the terminal's printer port (`ESC d #` ... `^T`, like the `llp` destination in TinyTERM), WyseTerm captures the text and does not show it on screen. The text becomes an A4 PDF (66 lines per page, a monospace font fitted to the width of the report so 132 columns fit on one page) and is handled according to the profile setting **When the server sends a print job**:

- **Ask every time:** a dialog with Print, Save PDF or Discard.
- **Android print dialog:** opens the Android print system directly. There you pick an installed printer, or **Save as PDF**.
- **Save PDF directly:** saves to `Download/WyseTerm` without asking.

Network printers must be set up in Android (Settings > Connected devices > Printing) or through your printer maker's print service plugin.

## Get File (fetch a report from the server)

Tap **↓ Get** on the top bar of the terminal screen. Fill in:

- **Protocol:** FTP or SFTP (over SSH). SFTP is recommended because it is encrypted; FTP sends the password as plain text, so use FTP only on a trusted internal network.
- **Remote host name**, or tick *Use current host*. The port, username and password follow (the password is not stored). For FTP, an empty username means anonymous.
- **Source file**, for example `/path/report.txt`. Hosts and paths you used before are suggested again.
- **Save as** and **Save folder**. The default is `Download/WyseTerm` on the device (no storage permission needed). Tap *Choose folder* to pick another folder.
- **ASCII or Binary.** Use ASCII for text reports (line endings are saved as CR LF, like an ASCII FTP transfer) and Binary for other files. In ASCII mode a name without an extension gets `.txt` so it is easy to open.

When it finishes, the **Open** button opens the file in another app. A transfer can be cancelled, and a half-finished file is deleted. FTP uses passive mode and always reconnects to the same host (not the address announced by the server), so it works behind NAT.

## Send File (upload from Android to the server)

Tap **↑ Send** on the top bar of the terminal screen. The server, port, username and host history are shared with Get File. Fill in:

- **Choose file** on the device (the Android file picker, no storage permission needed).
- **Save on the server:** a full file path (`/tmp/data.txt`) or a folder ending with `/` (`/home/user/`, the original file name is used). Empty means your login folder. With SFTP, a path that is a folder is also recognised on its own.
- **ASCII or Binary.** ASCII converts Windows line endings (CR LF) to Unix style (LF) for text files; use Binary for anything else.
- **Replace.** By default an existing file on the server is **not** replaced; tick *Replace* to overwrite it.
- The file name is cleaned for Unix servers (spaces become `_`, odd characters are dropped). The password is not stored. If the transfer is cancelled or drops halfway, a half-written file may be left on the server.

## What is supported

Codes from the host (reconstructed from the `wy50` / `wy60` terminfo entries):

| Code | Function |
| --- | --- |
| `ESC = r c` | Cursor address (row and column + 0x20) |
| `ESC G x` | Attribute: 0 normal, 1 blank, 2 blink, 4 reverse, 8 underline, `p` dim (can be combined) |
| `ESC T` / `ESC t` | Erase to end of line |
| `ESC Y` / `ESC y` | Erase to end of screen |
| `ESC +` `*` `:` `;`, `^Z` | Clear the screen and go to the top left |
| `ESC E` / `ESC R` | Insert / delete line |
| `ESC Q` / `ESC W` | Insert / delete character |
| `ESC q` / `ESC r` | Insert mode on / off |
| `ESC j` | Reverse index |
| `ESC H 0x02` / `ESC H 0x03` | Wyse 50 graphics mode on / off (boxes, lines) |
| `ESC c E` / `ESC c D` | Wyse 60 graphics mode on / off |
| `ESC {` | Home (Wyse 60) |
| `ESC a row R column C` | Decimal cursor address (132-column screen) |
| ``ESC ` 6`` / ``ESC ` 7`` with `ESC )` / `ESC (` | Normal Wyse 50 "protect" attribute: reverse or dim |
| ``ESC ` :`` / ``ESC ` ;`` | 80 / 132 column screen |
| `ESC 1` `2` `0` | Set tab / clear tab / clear all tabs; `ESC I` is back tab |
| `ESC F ... CR`, `ESC z x ... CR` | Host message on the status bar |
| ``ESC ` 0`` / ``ESC ` 1`` | Cursor hidden / shown |
| ``ESC ` 8`` / ``ESC ` 9`` | Reverse / normal screen |
| `^G ^H ^I ^J ^K ^L ^M ^^ ^_` | Bell, left, tab, down, up, right, CR, home, new line |

Keys sent to the host: F1..F16 send `SOH @..O CR`, Shift+F1..F16 send `SOH P.._ CR`, arrows send `^K ^J ^H ^L`, Home sends `^^`.

## Limitations

- **The Wyse codes were reconstructed from terminfo, not from the Wyse manual.** Unknown codes are ignored and recorded in `WyseEmulator.unknownSequences()`. If an application screen looks broken, that is a hint that a code is missing; send me the code and I will add it.
- Protect fields do not block editing (only the Wyse 50 attribute display is modelled). There is no page display. Host printing is supported (see Printing).
- In Wyse 50 (cookie) mode, a cookie attribute only reaches the end of the same line.
- Characters are shown as ISO-8859-1 (one byte per character). The graphics character set (boxes and lines) is mapped from the terminfo wy50 and wy60 tables.
- SSH: the host key is trusted on first use, and the connection is refused if the key changes. There is no private-key authentication, only passwords.

## Tests

The core (`core/`) is plain Kotlin with no Android dependencies. Its tests include a real Telnet socket and a fake FTP server (binary and ASCII downloads and uploads, wrong password, missing file, command injection):

```
./gradlew :core:selfTest
```

The Android app (`app/`) is compiled by GitHub Actions (`.github/workflows/build.yml`) on every push. The display, keyboard and SSH can only be tested on a real device.
