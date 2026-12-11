# Benteng Klasik — MVP 1.1 & Implementasi 6 Modul Prognet

Implementasi prototipe multiplayer LAN **Benteng Klasik** berbasis Java murni (JDK + Swing + 2D Pixel Art Tema Halaman Sekolah) yang mematuhi:
1. **Dokumen Aturan & Logika Permainan MVP 1.1** (`aturan_game_benteng_klasik_MVP_1.1.txt`)
2. **Rancangan Teknis 6 Modul Pemrograman Internet** (`rancangan_teknis_benteng_6_modul.txt`)

## Cara Kompilasi & Menjalankan (dari folder `project/`)

### 1. Kompilasi Bersih Semua Kelas (Disarankan hapus `bin/` lama dulu saat habis update)
```powershell
Remove-Item -Recurse -Force bin -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Path bin | Out-Null
$files = Get-ChildItem -Path "src" -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }
javac -encoding UTF-8 -Xlint:all -d "bin" $files
```

**Linux / macOS (bash) atau Git Bash:**
```bash
rm -rf bin && mkdir -p bin
javac -encoding UTF-8 -Xlint:all -d bin $(find src -name "*.java")
```

**Windows CMD:**
```bat
if exist bin rmdir /s /q bin
mkdir bin
dir /s /b src\*.java > sources.txt
javac -encoding UTF-8 -Xlint:all -d bin @sources.txt
```

> Folder `bin/`, `logs/`, `replays/`, dan `results/` tidak ikut di-commit (lihat `.gitignore`).
> `bin/` dibuat oleh `javac`, sisanya dibuat otomatis saat game berjalan.
> Perintah `java -cp "bin" ...` di bawah sama untuk PowerShell, CMD, dan bash.

### 2. Menjalankan Klien & Lobby Swing (Bisa Main Cepat vs Bot, Host LAN, Join LAN, Unduh Map, & Putar Replay)
```powershell
java -cp "bin" benteng.client.GameClient
# atau lewat launcher utama:
java -cp "bin" BentenganNusantara
```

### 3. Menjalankan Server Mandiri & Klien Bot (Uji Terminal / LAN)
```powershell
java -cp "bin" benteng.server.GameServer 5000 5001 maps/lapangan_sekolah.txt 180
java -cp "bin" benteng.test.BotClient 127.0.0.1 5000 Bot_1 Z
```

### 3b. Server Multi-Room (LAN / Hotspot Kelas & Online Lewat Internet)

Mode ini cocok untuk **demonstrasi di kelas (LAN / Hotspot HP)** maupun **main bareng lewat internet**.
Pemain cukup klik **PLAY ONLINE**, masuk **Lobby Utama**, lalu bisa **Buat Room** (kode 5 karakter),
**Undang** pemain dari daftar *Pemain Online*, atau **Gabung Room** pakai kode. Tiap room bertanding
paralel (1v1 sampai 5v5) dengan `GameLoop`, `InputQueue`, chat, dan snapshot UDP terpisah.

Jalankan server dengan argumen `--rooms`:
```powershell
java -cp "bin" benteng.server.GameServer 5000 5001 maps/lapangan_sekolah.txt 180 --rooms
```
Tanpa `--rooms` server tetap mode `SINGLE` (satu ruang tunggu), dan mode **Play vs Bot** tidak berubah.

**Fitur Bot Campuran di Dalam Room (1v1 s.d. 5v5):**
- Ketua room dapat menekan **`+ Bot Biru`**, **`+ Bot Merah`**, **`Seimbangkan Bot`** (mis. 3 orang 2v1
  otomatis ditambah 1 bot menjadi 2v2), atau tombol **`×`** untuk menghapus bot tertentu.
- Bot dikelola langsung oleh server (`ServerBotAI`) tanpa socket tambahan dan tetap patuh visibilitas semak MVP 1.1.

**Demo di Kelas (LAN / Hotspot HP — paling stabil & tanpa delay):**
1. Hubungkan laptop server dan laptop pemain ke Wi-Fi / Hotspot HP yang sama.
2. Cek IP laptop server (`ipconfig` → IPv4 Address, mis. `192.168.43.10`).
3. Jalankan server dengan `--rooms` di laptop server.
4. Di laptop pemain, klik **PLAY ONLINE** → klik tombol **`Atur Server`** → isi IP laptop server & port TCP `5000` (biarkan UDP Public Port = `0`).

**Membuka server ke internet (opsional, via tunnel UDP seperti playit.gg):**
Game ini butuh TCP (lobby/event) **dan** UDP (gerak/snapshot). ngrok tidak mendukung UDP, jadi gunakan tunnel UDP seperti playit.gg:
1. Install agent playit.gg di laptop server, buat tunnel TCP → `5000` dan UDP → `5001`.
2. Catat alamat publiknya, lalu isi di `config/game.properties` (atau lewat tombol **`Atur Server`**):
   ```properties
   server.host=contoh.gl.joinmc.link
   tcp.port=41234
   udp.public.host=147.185.221.10
   udp.public.port=45678
   ```
   Jika UDP memakai host yang sama dengan TCP, `udp.public.host` boleh dikosongkan.
3. Server mempelajari alamat UDP tiap pemain dari paket yang benar-benar diterima
   (bukan IP lokal dari `UDPPORT`), sehingga tetap berfungsi di balik NAT/tunnel.

**Optimalisasi Anti-Delay:**
- Input UDP dikirim segera (*event-driven*) begitu tombol gerak/sprint berubah + heartbeat 60 Hz.
- Snapshot UDP 60 Hz dengan penghalusan posisi render di `GamePanel` (tetap *snap* instan saat teleport penjara/muncul dari semak).

**Protokol tambahan mode room, bot, & ganti nama (Modul 5):**
`RENAME <namaBaru>`, `ROOMCREATE`, `ROOMJOIN <kode>`, `ROOMLEAVE`, `INVITE <id>`, `INVITEDECLINE <id>`, `ONLINE`,
`ADDBOT <Z|X>`, `REMOVEBOT <idBot>`, `AUTOBOT` (klien → server) dan `ROOM <kode|->`,
`ONLINE id:nama:L|R|M;...`, `INVITEFROM <id> <nama> <kode>`, `INFO <pesan>` (server → klien).
`WELCOME` mendapat field ke-6: `R` (mode room) atau `S` (single); role `LOBBY` mendukung `H` (ketua), `P` (pemain), `B` (bot).

### 4. Menjalankan Pengujian Otomatis MVP 1.1 (T-01 s.d. T-18) & Demo Sinkronisasi Modul 4
```powershell
java -cp "bin" benteng.test.RuleScenarioTest
java -cp "bin" benteng.test.RaceDemo
java -cp "bin" benteng.test.DeadlockDemo
```
