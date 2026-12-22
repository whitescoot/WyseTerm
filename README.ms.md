# WyseTerm

[English](README.md) · **Bahasa Melayu**

Emulator terminal Wyse 50 / Wyse 60 untuk Android (Kotlin). Sambung ke server melalui **telnet** atau **SSH**.

Tiada pustaka natif (.so), jadi ia berjalan sebagai aplikasi 64-bit pada tab Android moden.

## Bina

Cara paling mudah: setiap push ke GitHub dibina oleh GitHub Actions. Buka tab **Actions**, pilih binaan terbaru dan muat turun artifact `WyseTerm-debug-apk` (nyahzip, kemudian pasang `app-debug.apk`).

Untuk membina sendiri:

1. Pasang Android Studio (versi terkini).
2. File > Open, pilih folder `WyseTerm`, tunggu Gradle sync.
3. Sambung tab (USB debugging) lalu tekan Run, atau Build > Build APK(s).

Keperluan: Android 8.0 (API 26) ke atas. Gradle wrapper tidak disertakan; Android Studio akan memuat turun Gradle yang sesuai.

## Guna

**Tetapan aplikasi** (ikon ⚙ di senarai profil): bahasa (Bahasa Melayu, English atau ikut sistem) dan tema (terang, gelap atau ikut sistem). Perubahan berkuat kuasa serta-merta.

Skrin pertama ialah **senarai profil**. Tekan **+** untuk menambah profil (nama, hos, port, protokol, emulasi, saiz, warna teks dan latar, Backspace) dan **Simpan**. Ketik profil untuk membuka sesi; ketik **⋮** (atau tekan lama) untuk Edit, Duplikat atau Padam.

- **Tab:** setiap sambungan dibuka sebagai tab di skrin terminal. Profil yang sama boleh dibuka berkali-kali. Butang **+** di sebelah tab membuka senarai profil untuk tab baharu. Setiap tab ada titik status (hijau = bersambung, kuning = menyambung, merah = terputus), label **TELNET** atau **SSH**, dan **✕** untuk menutupnya. Bila sambungan terputus atau tamat masa, bar merah muncul dengan butang **Sambung semula** (SSH bertanya kata laluan semula; ia tidak disimpan). Butang Back hanya keluar ke senarai dan sesi terus berjalan (selagi Android tidak mematikan aplikasi).
- **Kata laluan** tidak disimpan. SSH akan bertanya setiap kali menyambung; untuk telnet, server biasanya minta login sendiri di skrin.
- Tetapan tunggal versi lama ditukar menjadi satu profil secara automatik.

- **Emulasi:** Wyse 60 atau Wyse 50 (atribut `ESC G` disimpan pada setiap aksara, tidak memakan sel; atribut protect Wyse 50 turut dipaparkan), atau **Wyse 50 (cookie)** untuk hos yang benar-benar guna magic cookie (terminfo `wy50-mc`, atribut memakan satu sel).
- **Nama terminal:** nilai TERM untuk SSH, atau jenis terminal yang dilaporkan melalui telnet. Tukar kepada `wy60` / `wy50` kalau server anda guna nama terminfo itu.
- **SSH lama:** tandakan jika server lama gagal berunding algoritma (SCO, AIX dan sebagainya).
- **Kekunci Backspace:** "Automatik" (lalai) hantar `^H` lalu `^X` selagi skrin borang 4GL aktif (hos alamatkan kursor dengan `ESC =`), dan `^H` sahaja di shell. Penanda `ESC & o` pada prompt atau arahan padam skrin menamatkan mod borang. Menu **⋮** di bar atas boleh menukar mod Backspace antara Auto, 4GL dan Shell. Pilihan tetap lain: `^H ^X` sentiasa, `^H` sahaja, atau DEL.

Bar kekunci di bawah skrin ada Esc, Tab, Ctrl dan Shift (sekali tekan untuk aksara/kekunci seterusnya), anak panah, Home, PgUp/PgDn, Ins/Del, InsLn/DelLn, ClrLn/ClrScr dan F1 hingga F16. Tekan **Shift** dahulu untuk menghantar Shift+Fn. Papan kekunci fizikal juga disokong (F1 hingga F12, Ctrl+huruf, anak panah dan sebagainya).

## Cetak (printer hos / "llp")

Bila hos menghantar cetakan melalui port printer terminal (`ESC d #` ... `^T`, seperti destinasi `llp` dalam TinyTERM), WyseTerm menangkap teks itu dan tidak memaparkannya di skrin. Teks dijadikan PDF A4 (muka surat 66 baris, fon monospace dimuatkan ikut lebar laporan, 132 lajur muat dalam satu muka) dan dilayan mengikut tetapan profil **Bila server hantar cetakan**:

- **Tanya setiap kali:** dialog dengan Cetak, Simpan PDF atau Buang.
- **Dialog cetak Android:** terus buka sistem cetak Android. Di sana anda pilih printer yang dipasang, atau **Simpan sebagai PDF**.
- **Simpan PDF terus:** simpan ke `Download/WyseTerm` tanpa soalan.

Printer rangkaian perlu dipasang dalam Android (Tetapan > Sambungan > Cetak) atau melalui pemalam perkhidmatan cetak pengeluar printer anda.

## Get File (ambil laporan dari server)

Tekan **↓ Get** pada bar atas skrin terminal. Isi:

- **Protokol:** FTP atau SFTP (melalui SSH). SFTP disyorkan kerana disulitkan; FTP menghantar kata laluan sebagai teks biasa, jadi guna FTP hanya dalam rangkaian dalaman yang dipercayai.
- **Nama hos jauh**, atau tandakan *Guna hos semasa*. Port, nama pengguna dan kata laluan diisi di bawahnya (kata laluan tidak disimpan). Untuk FTP, nama pengguna kosong bermaksud anonymous.
- **Fail sumber**, contohnya `/path/laporan.txt`. Hos dan laluan yang pernah digunakan dicadangkan semula.
- **Simpan sebagai** dan **Folder simpanan**. Lalai ialah `Download/WyseTerm` pada peranti (tiada kebenaran storan diperlukan). Tekan *Pilih folder* untuk memilih folder lain.
- **ASCII atau Binary.** Gunakan ASCII untuk laporan teks (hujung baris disimpan sebagai CR LF, sama seperti pemindahan FTP ASCII) dan Binary untuk fail lain. Pada mod ASCII, nama tanpa sambungan diberi `.txt` supaya mudah dibuka.

Selepas siap, butang **Buka** membuka fail dengan aplikasi lain. Pemindahan boleh dibatalkan, dan fail yang separuh siap dipadam. FTP guna mod pasif dan sentiasa menyambung semula ke hos yang sama (bukan alamat yang diumumkan oleh server), jadi ia berfungsi di belakang NAT.

## Warna setiap profil

Dalam profil, pilih **Warna teks** dan **Warna latar** daripada 20 warna bernama (setiap satu ditunjukkan dengan bulatan warna dan namanya, serta pratonton teks). Aplikasi memberi amaran jika teks dan latar terlalu serupa. Warna itu digunakan pada skrin terminal, dan ditunjukkan juga pada kotak **Aa** di setiap tab dan pada avatar profil, supaya mudah membezakan sesi yang sedang disambungkan.

## Skrol ke atas (scrollback)

Baris yang tergulung keluar dari bahagian atas skrin disimpan (sehingga 5,000 baris bagi setiap sesi), supaya mesej ralat atau output `ls` / `ll` yang panjang boleh dibaca semula:

- **Sentuh:** seret jari ke bawah pada skrin untuk melihat ke atas (ada kesan luncur). Seret **bar skrol** di tepi kanan untuk melompat jauh.
- **Papan kekunci luar:** **Ctrl + ↑ / ↓** satu baris, **Ctrl atau Shift + PgUp / PgDn** satu halaman, **Ctrl + Home** ke baris paling lama, **Ctrl + End** kembali ke skrin semasa. Roda tetikus juga berfungsi.
- **Bar kekunci pada skrin:** tekan **Ctrl** kemudian **↑ / ↓ / PgUp / PgDn**.
- Semasa melihat sejarah, baris baharu yang tiba tidak menggerakkan paparan anda. Butang **↓ Ke bawah** (atau menaip apa-apa) membawa anda kembali ke skrin semasa.

Program skrin penuh seperti menu 4GL tidak menggulung skrin; ia melukis dengan alamat kursor dan mengosongkan skrin antara paparan. Jadi setiap kali skrin dikosongkan, isinya disimpan ke sejarah (diikuti garis pemisah malap). Dengan itu paparan terdahulu, termasuk mesej ralat, boleh dilihat semula. Skrin kosong dan paparan yang sama berulang-ulang tidak disimpan. Lukisan semula separa di atas skrin yang tidak dikosongkan tidak disimpan.

## Send File (hantar fail dari Android ke server)

Tekan **↑ Send** pada bar atas skrin terminal. Pelayan, port, nama pengguna dan sejarah hos dikongsi dengan Get File. Isi:

- **Pilih fail** daripada peranti (pemilih fail Android, tiada kebenaran storan diperlukan).
- **Simpan di server:** laluan fail penuh (`/tmp/data.txt`) atau folder yang berakhir dengan `/` (`/home/user/`, nama fail asal digunakan). Kosong bermaksud folder log masuk. Pada SFTP, laluan yang ialah folder juga dikenali sendiri.
- **ASCII atau Binary.** ASCII menukar hujung baris Windows (CR LF) kepada gaya Unix (LF) untuk fail teks; guna Binary untuk fail lain.
- **Timpa.** Secara lalai fail yang sudah wujud di server **tidak** diganti; tandakan *Timpa* untuk menggantikannya.
- Nama fail dibersihkan untuk server Unix (ruang menjadi `_`, aksara pelik dibuang). Kata laluan tidak disimpan. Jika dibatalkan atau terputus di tengah jalan, fail yang separuh siap mungkin tertinggal di server.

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
| `ESC H 0x02` / `ESC H 0x03` | Mod grafik Wyse 50 hidup / mati (kotak, garisan) |
| `ESC c E` / `ESC c D` | Mod grafik Wyse 60 hidup / mati |
| `ESC {` | Home (Wyse 60) |
| `ESC a baris R lajur C` | Alamat kursor perpuluhan (skrin 132 lajur) |
| ``ESC ` 6`` / ``ESC ` 7`` dengan `ESC )` / `ESC (` | Atribut "protect" Wyse 50 biasa: terbalik atau malap |
| ``ESC ` :`` / ``ESC ` ;`` | Skrin 80 / 132 lajur |
| `ESC 1` `2` `0` | Set tab / padam tab / padam semua tab; `ESC I` ialah back tab |
| `ESC F ... CR`, `ESC z x ... CR` | Mesej hos pada bar status |
| ``ESC ` 0`` / ``ESC ` 1`` | Kursor sembunyi / papar |
| ``ESC ` 8`` / ``ESC ` 9`` | Skrin terbalik / biasa |
| `^G ^H ^I ^J ^K ^L ^M ^^ ^_` | Bell, kiri, tab, bawah, atas, kanan, CR, home, baris baru |

Kekunci ke hos: F1..F16 hantar `SOH @..O CR`, Shift+F1..F16 hantar `SOH P.._ CR`, anak panah `^K ^J ^H ^L`, Home `^^`.

## Had yang perlu anda tahu

- **Kod Wyse disusun daripada terminfo, bukan manual Wyse.** Kod yang tidak dikenali diabaikan dan dicatat dalam `WyseEmulator.unknownSequences()`. Kalau skrin aplikasi anda rosak, itu petunjuk kod yang tertinggal. Beritahu saya kod tersebut dan saya tambah.
- Medan protect tidak menghalang suntingan (hanya paparan atribut Wyse 50 yang dimodelkan). Tiada paparan halaman. Cetakan hos disokong (lihat bahagian Cetak).
- Pada mod Wyse 50 (cookie), atribut cookie hanya sampai hujung baris yang sama.
- Aksara dipaparkan sebagai ISO-8859-1 (satu bait satu aksara). Set aksara grafik (kotak dan garisan) dipetakan ikut jadual terminfo wy50 dan wy60.
- SSH: kunci hos dipercayai pada sambungan pertama (trust on first use) dan sambungan ditolak jika kunci berubah. Tiada pengesahan dengan kunci peribadi, hanya kata laluan.

## Ujian

Teras (`core/`) ialah Kotlin biasa tanpa kebergantungan Android. Ujiannya termasuk soket telnet sebenar dan pelayan FTP palsu (muat turun binari dan ASCII, kata laluan salah, fail tiada, suntikan arahan):

```
./gradlew :core:selfTest
```

Aplikasi Android (`app/`) dikompil oleh GitHub Actions (`.github/workflows/build.yml`) pada setiap push. Paparan, papan kekunci dan SSH hanya boleh diuji pada peranti sebenar.
