import benteng.client.GameClient;

/**
 * Entry point praktis untuk menjalankan Klien & Lobby Benteng Klasik MVP 1.1 (6 Modul Prognet)
 * langsung melalui tombol Run di VS Code.
 *
 * Kelas-kelas utama lain sesuai Rancangan Teknis 6 Modul:
 * - Server Mandiri : benteng.server.GameServer
 * - Klien Mandiri  : benteng.client.GameClient
 * - Bot Jaringan   : benteng.test.BotClient
 * - Tes Aturan MVP : benteng.test.RuleScenarioTest
 * - Demo Modul 4   : benteng.test.RaceDemo & benteng.test.DeadlockDemo
 */
public class BentenganNusantara {
    // Jalankan klien Swing melalui satu titik masuk.
    public static void main(String[] args) {
        GameClient.main(args);
    }
}
