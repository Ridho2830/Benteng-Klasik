package benteng.common;

/**
 * Seluruh parameter konfigurasi permainan (Rancangan Teknis 4.3 + Stamina MVP 1.1 Bagian 08.1).
 */
public class GameConfig {
    public int tickRate = 60;
    public int snapshotRate = 60;
    public int inputRate = 60;

    public float playerRadius = 14.0f;
    public float playerSpeed = 160.0f;

    // Parameter Sprint & Stamina yang disepakati di MVP 1.1 Bagian 08.1 & 09.1
    public double staminaMax = 100.0;
    public double sprintMultiplier = 1.5;
    public double sprintCostPerSec = 25.0;
    public double regenWalkPerSec = 3.0;
    public double regenIdlePerSec = 15.0;
    public double sprintMinStart = 10.0;
    public double fortressRegenBonus = 0.15;

    // Semak & Reveal (Bagian 15.3)
    public double revealSeconds = 2.0;

    // Jaringan TCP & UDP (dikonfigurasi lewat config/game.properties)
    public String serverHost = "127.0.0.1";
    public int tcpPort = 5000;
    public int udpPort = 5001;
    public long udpTimeoutMs = 3000L;

    // Alamat UDP publik (mis. tunnel playit.gg). Port publik tunnel UDP biasanya beda dari
    // port lokal server, jadi klien perlu tahu ke mana mengirim paket. Kosong/0 = pakai
    // server.host dan port UDP yang dikirim server lewat WELCOME (perilaku LAN lama).
    public String udpPublicHost = "";
    public int udpPublicPort = 0;

    // Mode server multi-room (lobby utama + room + undangan). Hanya diaktifkan lewat argumen
    // --rooms pada GameServer.main, sehingga server lokal Play vs Bot & LAN lama tidak berubah.
    public boolean roomsMode = false;

    // Map, Mode Waktu, & Bobot Skor (Bagian 16.3)
    public String defaultMapPath = "maps/lapangan_sekolah.txt";
    public int mapWidth = 1600;
    public int mapHeight = 900;
    public int modeTimeSeconds = 180; // 0 = tanpa batas waktu (infinity), >0 = detik
    public int scoreWeightPrison = 2; // wajib > scoreWeightCapture
    public int scoreWeightCapture = 1;

    // Skala ukuran benteng, zona regen, dan penjara per jumlah anggota 1 tim
    public float fortressRadiusBase = 64.0f;
    public float fortressRadiusPerPlayer = 6.0f;
    public float regenRadiusExtra = 58.0f;
    public float prisonSizeBase = 120.0f;
    public float prisonSizePerPlayer = 16.0f;

    // URL daftar map eksternal untuk Modul 2 (MapDownloader)
    public String mapIndexUrl = "";

    // Skala ukuran benteng mengikuti jumlah pemain per tim.
    public float scaledFortressRadius(float mapBaseRadius, int teamSize) {
        return mapBaseRadius + fortressRadiusPerPlayer * Math.max(1, teamSize);
    }

    public float scaledPrisonWidth(float mapBaseWidth, int teamSize) {
        return mapBaseWidth + prisonSizePerPlayer * Math.max(1, teamSize);
    }

    public float scaledPrisonHeight(float mapBaseHeight, int teamSize) {
        return mapBaseHeight + prisonSizePerPlayer * Math.max(1, teamSize);
    }

    public int revealDurationTicks() {
        return Math.max(1, (int) Math.round(revealSeconds * tickRate));
    }
}
