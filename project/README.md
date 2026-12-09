# Benteng Klasik — MVP 1.1 & Implementasi 6 Modul Prognet

Implementasi prototipe multiplayer LAN **Benteng Klasik** berbasis Java murni (JDK + Swing + 2D Pixel Art Tema Halaman Sekolah) yang mematuhi:
1. **Dokumen Aturan & Logika Permainan MVP 1.1** (`aturan_game_benteng_klasik_MVP_1.1.txt`)
2. **Rancangan Teknis 6 Modul Pemrograman Internet** (`rancangan_teknis_benteng_6_modul.txt`)

## Cara Kompilasi & Menjalankan (dari folder `project/`)

### 1. Kompilasi Semua Kelas
```powershell
$files = Get-ChildItem -Path "src" -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }
javac -encoding UTF-8 -Xlint:all -d "bin" $files
```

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

### 4. Menjalankan Pengujian Otomatis MVP 1.1 & Demo Sinkronisasi Modul 4
```powershell
java -cp "bin" benteng.test.RuleScenarioTest
java -cp "bin" benteng.test.RaceDemo
java -cp "bin" benteng.test.DeadlockDemo
```
