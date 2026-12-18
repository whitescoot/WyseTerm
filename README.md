# WyseTerm

Emulator terminal Wyse 50 / Wyse 60 untuk Android (Kotlin). Sambung ke server melalui **telnet** atau **SSH**.

Tiada pustaka natif (.so), jadi ia berjalan sebagai aplikasi 64-bit pada tab Android moden.

## Bina

1. Pasang Android Studio (versi terkini).
2. File > Open, pilih folder `WyseTerm`, tunggu Gradle sync.
3. Sambung tab (USB debugging) lalu tekan Run, atau Build > Build APK(s).

Keperluan: Android 8.0 (API 26) ke atas. Gradle wrapper tidak disertakan; Android Studio akan memuat turun Gradle yang sesuai.

## Guna

Isi hos, port dan protokol. Untuk SSH, isi nama pengguna dan kata laluan. Untuk telnet, server biasanya minta login sendiri di skrin.

- **Emulasi:** Wyse 60 (atribut pada setiap sel aksara) atau Wyse 50 (atribut "cookie" yang memakan satu sel, seperti terminfo `wy50`).
- **Nama terminal:** nilai TERM untuk SSH, atau jenis terminal yang dilaporkan melalui telnet. Tukar kepada `wy60` / `wy50` kalau server anda guna nama terminfo itu.
- **SSH lama:** tandakan jika server lama gagal berunding algoritma (SCO, AIX dan sebagainya).
- **Backspace hantar DEL:** tandakan jika Backspace tidak berfungsi pada hos Unix/Linux anda.

Bar kekunci di bawah skrin ada Esc, Tab, Ctrl dan Shift (sekali tekan untuk aksara/kekunci seterusnya), anak panah, Home, PgUp/PgDn, Ins/Del, InsLn/DelLn, ClrLn/ClrScr dan F1 hingga F16. Tekan **Shift** dahulu untuk menghantar Shift+Fn. Papan kekunci fizikal juga disokong (F1 hingga F12, Ctrl+huruf, anak panah dan sebagainya).

## Apa yang disokong

Kod dari hos (disusun semula daripada entri terminfo `wy50` / `wy60`):

| Kod | Fungsi |
| --- | --- |
| `ESC = r c` | Alamat kursor (baris dan lajur + 0x20) |
| `ESC G x` | Atribut: 0 biasa, 1 kosong, 2 kelip, 4 terbalik, 8 garis bawah, `p` malap (boleh digabung) |
| `ESC T` / `ESC t` | Padam hingga hujung baris |
| `ESC Y` / `ESC y` | Padam hingga hujung skrin |
| `ESC +` `*` `:` `;`, `^Z` | Kosongkan skrin dan ke atas-kiri |
| `ESC E` / `ESC R` | Sisip / buang baris |
| `ESC Q` / `ESC W` | Sisip / buang aksara |
| `ESC q` / `ESC r` | Mod sisip hidup / mati |
| `ESC j` | Reverse index |
| `ESC 1` `2` `0` | Set tab / padam tab / padam semua tab; `ESC I` ialah back tab |
| `ESC F ... CR`, `ESC z x ... CR` | Mesej hos pada bar status |
| ``ESC ` 0`` / ``ESC ` 1`` | Kursor sembunyi / papar |
| ``ESC ` 8`` / ``ESC ` 9`` | Skrin terbalik / biasa |
| `^G ^H ^I ^J ^K ^L ^M ^^ ^_` | Bell, kiri, tab, bawah, atas, kanan, CR, home, baris baru |

Kekunci ke hos: F1..F16 hantar `SOH @..O CR`, Shift+F1..F16 hantar `SOH P.._ CR`, anak panah `^K ^J ^H ^L`, Home `^^`.

## Had yang perlu anda tahu

- **Kod Wyse disusun daripada terminfo, bukan manual Wyse.** Kod yang tidak dikenali diabaikan dan dicatat dalam `WyseEmulator.unknownSequences()`. Kalau skrin aplikasi anda rosak, itu petunjuk kod yang tertinggal. Beritahu saya kod tersebut dan saya tambah.
- Tiada medan protect, tiada pertukaran 80/132 lajur oleh hos (pilih saiz pada skrin sambungan), tiada paparan halaman, tiada cetakan.
- Pada mod Wyse 50, atribut cookie hanya sampai hujung baris yang sama.
- Aksara dipaparkan sebagai ISO-8859-1 (satu bait satu aksara). Set aksara grafik Wyse belum dipetakan.
- SSH: kunci hos dipercayai pada sambungan pertama (trust on first use) dan sambungan ditolak jika kunci berubah. Tiada pengesahan dengan kunci peribadi, hanya kata laluan.

## Ujian

Teras (`core/`) ialah Kotlin biasa tanpa kebergantungan Android, dan ada ujian termasuk soket telnet sebenar:

```
./gradlew :core:selfTest
```

Ujian ini telah dijalankan semasa projek dibina (93 semakan lulus). Bahagian Android (`app/`: skrin, papan kekunci, SSH melalui JSch) **belum dikompil atau diuji** kerana persekitaran pembinaan tiada Android SDK. Jika ada ralat kompil, hantarkan mesejnya.
