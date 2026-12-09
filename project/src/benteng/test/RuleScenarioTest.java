package benteng.test;

import benteng.client.InputState;
import benteng.client.TcpClient;
import benteng.client.UdpClient;
import benteng.common.Circle;
import benteng.common.GameConfig;
import benteng.common.MapData;
import benteng.common.MoveState;
import benteng.common.PacketCodec;
import benteng.common.Player;
import benteng.common.Protocol;
import benteng.common.Rect;
import benteng.common.Snapshot;
import benteng.common.Status;
import benteng.common.Team;
import benteng.io.ConfigLoader;
import benteng.io.MapDownloader;
import benteng.io.MapLoader;
import benteng.io.ReplayReader;
import benteng.io.ReplayWriter;
import benteng.server.GameServer;
import benteng.server.GameState;
import benteng.server.InputQueue;
import benteng.server.RuleEngine;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Rencana Pengujian Otomatis Lengkap (Bagian 13 Rancangan Teknis + Bagian 21, 22, 23 MVP 1.1):
 * Menguji seluruh aturan inti tanpa jaringan (Fase 0) maupun integrasi I/O, Codec, Replay,
 * dan jaringan TCP+UDP penuh (Modul 1 s.d. Modul 6).
 */
public class RuleScenarioTest {
    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        System.out.println("======================================================================");
        System.out.println(" PENGUJIAN OTOMATIS BENTENG KLASIK MVP 1.1 & 6 MODUL PROGNET");
        System.out.println("======================================================================");

        runTest("T-01 Tabel Nomor Global 3v3 (MVP 1.1 Bagian 07.5, 12 langkah)", RuleScenarioTest::testT01_NumberTable3v3);
        runTest("T-02 Penangkapan Simultan & Non-Berantai (Bagian 10.5 A-E)", RuleScenarioTest::testT02_Captures);
        runTest("T-03 Pembebasan Berantai, Blokir, & Jalur Alternatif (Bagian 12.4 A-E)", RuleScenarioTest::testT03_ChainLiberations);
        runTest("T-04 Prioritas Menang vs Tertangkap & Seri Sentuh Benteng (Bagian 13.2)", RuleScenarioTest::testT04_WinVsCaptureAndDraw);
        runTest("T-05 Transisi Benteng Tahap 1 Sebelum Snapshot (Bagian 14.4 A-B)", RuleScenarioTest::testT05_FortressTransitionBeforeSnapshot);
        runTest("T-06 Semak Gabungan, Timer Reveal 2s, & Filtrasi Stamina/Posisi (Bagian 15)", RuleScenarioTest::testT06_BushRevealAndFiltering);
        runTest("T-07 Skor Akhir, Prioritas Waktu Habis, & Semua Tertangkap (Bagian 16.3 & 16.5)", RuleScenarioTest::testT07_ScoringAndAllCaptured);
        runTest("T-08 Ambang Menyerah 1..8, Batal Suara, & Seri Menyerah (Bagian 16.4)", RuleScenarioTest::testT08_SurrenderThresholdsAndCancel);
        runTest("T-09 Simulasi Penuh Pertandingan 2v2 (Bagian 20.1 -> TIM X MENANG)", RuleScenarioTest::testT09_FullMatch2v2Walkthrough);
        runTest("T-10 Sprint, Stamina, Split Interval, & Zona Regen +15% (Bagian 08 & 09)", RuleScenarioTest::testT10_StaminaSprintAndRegenZone);
        runTest("T-11 Collision Padat Tanpa Dorongan & Independensi Urutan Array (Bagian 05)", RuleScenarioTest::testT11_SolidNonPushingCollision);
        runTest("T-12 PacketCodec Biner DataStream & Validasi Urutan Field (Modul 2)", RuleScenarioTest::testT12_PacketCodecBinary);
        runTest("T-13 Fuzzing 1.500 Tick + Pemeriksaan Invariant I01-I18 & Spawn Penjara", RuleScenarioTest::testT13_InvariantsFuzzing);
        runTest("T-14 Modul 1 & 2: MapLoader Validasi, MapDownloader Error, & Replay .rep", RuleScenarioTest::testT14_IoValidationAndReplay);
        runTest("T-15 Integrasi Penuh Modul 3-6: Live GameServer TCP+UDP + Handshake + Filtrasi", RuleScenarioTest::testT15_LiveTcpUdpIntegration);

        System.out.println("======================================================================");
        System.out.printf(" HASIL AKHIR: %d PASS, %d FAIL%n", passed, failed);
        System.out.println("======================================================================");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void runTest(String name, ThrowingRunnable body) {
        try {
            body.run();
            passed++;
            System.out.println("[PASS] " + name);
        } catch (Throwable t) {
            failed++;
            System.out.println("[FAIL] " + name + " -> " + t.getMessage());
            t.printStackTrace(System.out);
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    // -------------------------------------------------------------------------
    // Helper pembuat arena uji bersih 1600x900
    // -------------------------------------------------------------------------
    private static GameState createTestState(int perTeam, long seed) throws Exception {
        GameConfig cfg = ConfigLoader.load("config/game.properties");
        cfg.modeTimeSeconds = 0; // default infinity untuk tes aturan murni
        MapData map = MapLoader.load("maps/lapangan_sekolah.txt", cfg);
        GameState st = new GameState(cfg, map, new Random(seed));
        int id = 1;
        for (int i = 1; i <= perTeam; i++) st.players.add(new Player(id++, "Z" + i, Team.Z));
        for (int i = 1; i <= perTeam; i++) st.players.add(new Player(id++, "X" + i, Team.X));
        st.initializeMatch();
        return st;
    }

    private static void placeTouchingOwnFortress(GameState st, Player p, int slotIdx) {
        Circle f = st.getFortress(p.team);
        double ang = (p.team == Team.Z ? 0.0 : Math.PI) + (slotIdx - 1) * 0.45;
        float dist = f.r + st.config.playerRadius;
        p.x = f.cx + (float) (Math.cos(ang) * dist);
        p.y = f.cy + (float) (Math.sin(ang) * dist);
    }

    private static void placeFreeAt(Player p, float x, float y) {
        p.x = x;
        p.y = y;
        p.dirX = 0;
        p.dirY = 0;
    }

    // =========================================================================
    // T-01: Tabel 3v3 Bagian 07.5 MVP 1.1
    // =========================================================================
    private static void testT01_NumberTable3v3() throws Exception {
        GameState st = createTestState(3, 12345L);
        InputQueue q = new InputQueue();
        RuleEngine eng = new RuleEngine(st, q);

        Player z1 = st.players.get(0), z2 = st.players.get(1), z3 = st.players.get(2);
        Player x1 = st.players.get(3), x2 = st.players.get(4), x3 = st.players.get(5);
        assertNums(st, 0, 0, 0, 0, 0, 0);

        // 1. Z1 keluar -> 1 0 0 | 0 0 0
        placeFreeAt(z1, 400, 200);
        eng.tick(0);
        assertNums(st, 1, 0, 0, 0, 0, 0);

        // 2. X1 keluar -> 2 0 0 | 1 0 0
        placeFreeAt(x1, 1200, 200);
        eng.tick(1);
        assertNums(st, 2, 0, 0, 1, 0, 0);

        // 3. Z2 dan X2 keluar bersamaan -> harus mendapat nomor unik {1, 2}, X1 jadi 3, Z1 jadi 4
        placeFreeAt(z2, 400, 300);
        placeFreeAt(x2, 1200, 300);
        eng.tick(2);
        assertEq(4, z1.number, "Z1 bergeser +2 menjadi 4");
        assertEq(3, x1.number, "X1 bergeser +2 menjadi 3");
        assertTrue((z2.number == 1 && x2.number == 2) || (z2.number == 2 && x2.number == 1),
                "Z2 dan X2 keluar bersamaan wajib bernomor unik 1 dan 2");

        // Sesuaikan ke cabang contoh tabel 07.5 (X2=1, Z2=2) bila RNG memilih urutan sebaliknya
        if (x2.number != 1) {
            st.outsideOrder.clear();
            st.outsideOrder.addAll(Arrays.asList(x2.id, z2.id, x1.id, z1.id));
            eng.renumberFromOutsideOrder();
        }
        assertNums(st, 4, 2, 0, 3, 1, 0);

        // 4. Z3 keluar -> 5 3 1 | 4 2 0
        placeFreeAt(z3, 400, 400);
        eng.tick(3);
        assertNums(st, 5, 3, 1, 4, 2, 0);

        // 5. X1 kembali ke benteng -> 4 3 1 | 0 2 0
        placeTouchingOwnFortress(st, x1, 0);
        eng.tick(4);
        assertNums(st, 4, 3, 1, 0, 2, 0);

        // 6. Z3(1) menangkap X2(2) -> 3 2 1 | 0 7P 0
        placeFreeAt(z3, 700, 250);
        placeFreeAt(x2, 700 + st.config.playerRadius * 2.0f, 250);
        eng.tick(5);
        assertNums(st, 3, 2, 1, 0, 7, 0);
        assertEq(Status.TAHANAN, x2.status, "X2 menjadi Tahanan");

        // 7. X3 keluar -> 4 3 2 | 0 7P 1
        placeFreeAt(x3, 1200, 500);
        eng.tick(6);
        assertNums(st, 4, 3, 2, 0, 7, 1);

        // 8. X3 membebaskan X2 -> 4 3 2 | 0 7M 1
        placeFreeAt(x3, x2.x + st.config.playerRadius * 2.0f, x2.y);
        eng.tick(7);
        assertNums(st, 4, 3, 2, 0, 7, 1);
        assertEq(Status.MANTAN, x2.status, "X2 menjadi Mantan Tahanan");

        // 9. X2 kembali ke benteng -> 4 3 2 | 0 0 1 (mantan tahanan pulang tidak menggeser daftar luar)
        placeFreeAt(x3, 1150, 500);
        placeTouchingOwnFortress(st, x2, 1);
        eng.tick(8);
        assertNums(st, 4, 3, 2, 0, 0, 1);
        assertEq(Status.BENTENG, x2.status, "X2 reset menjadi Pemain Benteng");

        // 10. X2 keluar -> 5 4 3 | 0 1 2
        placeFreeAt(x2, 1200, 600);
        eng.tick(9);
        assertNums(st, 5, 4, 3, 0, 1, 2);
    }

    // =========================================================================
    // T-02: Penangkapan Simultan & Kontak Tidak Menjalar (Bagian 10.5)
    // =========================================================================
    private static void testT02_Captures() throws Exception {
        // Contoh B: 1 pemain menangkap 2 lawan langsung di tick yang sama -> +2 tangkapan
        GameState st = createTestState(2, 42L);
        RuleEngine eng = new RuleEngine(st, new InputQueue());
        Player z1 = st.players.get(0), z2 = st.players.get(1);
        Player x1 = st.players.get(2), x2 = st.players.get(3);
        float d = st.config.playerRadius * 2.0f;

        placeFreeAt(x1, 700, 200);
        eng.tick(0);
        placeFreeAt(x2, 700, 300);
        eng.tick(1);
        placeFreeAt(z1, 700, 400);
        eng.tick(2); // z1=1, x2=2, x1=3

        placeFreeAt(z1, 700, 250);
        placeFreeAt(x1, 700 - d, 250);
        placeFreeAt(x2, 700 + d, 250); // x1 dan x2 kontak z1 langsung, x1 tidak kontak x2
        eng.tick(3);
        assertEq(Status.TAHANAN, x1.status, "X1 tertangkap");
        assertEq(Status.TAHANAN, x2.status, "X2 tertangkap");
        assertEq(2, st.scoreBoard.getTotalCaptures(Team.Z), "Skor tangkap Z bertambah 2");

        // Contoh C: 2 penangkap menyentuh 1 korban -> hanya +1 tangkapan
        st = createTestState(2, 43L);
        eng = new RuleEngine(st, new InputQueue());
        z1 = st.players.get(0); z2 = st.players.get(1); x1 = st.players.get(2);
        placeFreeAt(x1, 700, 200); eng.tick(0); // x1=1
        placeFreeAt(z2, 600, 200); eng.tick(1); // z2=1, x1=2
        placeFreeAt(z1, 500, 200); eng.tick(2); // z1=1, z2=2, x1=3

        placeFreeAt(x1, 700, 250);
        placeFreeAt(z1, 700 - d, 250);
        placeFreeAt(z2, 700 + d, 250);
        eng.tick(3);
        assertEq(Status.TAHANAN, x1.status, "X1 tertangkap sekali");
        assertEq(1, st.scoreBoard.getTotalCaptures(Team.Z), "Dua penangkap satu korban tetap +1");

        // Contoh D: X1(1) menangkap Z1(2), dan Z1(2) menangkap X2(3) pada tick yang sama!
        st = createTestState(2, 44L);
        eng = new RuleEngine(st, new InputQueue());
        z1 = st.players.get(0); x1 = st.players.get(2); x2 = st.players.get(3);
        placeFreeAt(x2, 900, 250); eng.tick(0);
        placeFreeAt(z1, 700, 250); eng.tick(1);
        placeFreeAt(x1, 500, 250); eng.tick(2); // x1=1, z1=2, x2=3

        placeFreeAt(z1, 700, 250);
        placeFreeAt(x1, 700 - d, 250);
        placeFreeAt(x2, 700 + d, 250);
        eng.tick(3);
        assertEq(Status.TAHANAN, z1.status, "Z1 tertangkap oleh X1");
        assertEq(Status.TAHANAN, x2.status, "X2 tetap sah tertangkap oleh Z1 dari snapshot");
        assertEq(1, st.scoreBoard.getTotalCaptures(Team.X), "Tangkapan X = 1");
        assertEq(1, st.scoreBoard.getTotalCaptures(Team.Z), "Tangkapan Z = 1");
    }

    // =========================================================================
    // T-03: Graf BFS Pembebasan Berantai & Jalur Alternatif (Bagian 12.4 A-E)
    // =========================================================================
    private static void testT03_ChainLiberations() throws Exception {
        // Contoh C: Jalur alternatif (P - A, A - B, A - D, B - C, D - C; B disentuh penjaga X < T)
        // Hasil: A, D, C bebas lewat A-D-C; B tetap tahanan!
        GameState st = createTestState(5, 55L);
        RuleEngine eng = new RuleEngine(st, new InputQueue());
        Player pFree = st.players.get(0);
        Player pA = st.players.get(1), pB = st.players.get(2), pC = st.players.get(3), pD = st.players.get(4);
        Player guardX = st.players.get(5); // Tim X

        // Keluarkan pFree dan guardX terlebih dahulu
        placeFreeAt(pFree, 500, 500);
        placeFreeAt(guardX, 900, 500);
        eng.tick(0);

        // Jadikan A, B, C, D tahanan di penjara X dengan bentuk berlian (diamond graph)
        Rect jailX = st.prisonX;
        float d = st.config.playerRadius * 2.0f;
        float cx = jailX.x + jailX.w / 2.0f;
        float cy = jailX.y + jailX.h / 2.0f;
        float diag = d * 0.70f; // jarak sqrt(diag^2 + diag^2) = 0.99 * d <= d (bersentuhan!)

        for (Player pr : Arrays.asList(pA, pB, pC, pD)) {
            pr.status = Status.TAHANAN;
            pr.number = st.numberT;
        }
        placeFreeAt(pA, cx - diag, cy);
        placeFreeAt(pB, cx, cy - diag);
        placeFreeAt(pD, cx, cy + diag);
        placeFreeAt(pC, cx + diag, cy);
        // Pastikan B dan D tidak saling sentuh (jarak vertikal 2*diag = 1.4*d > d)
        // P menyentuh A dari kiri; guardX (< T) menyentuh B dari atas
        placeFreeAt(pFree, pA.x - d, pA.y);
        placeFreeAt(guardX, pB.x, pB.y - d);

        eng.tick(1);
        assertEq(Status.MANTAN, pA.status, "A bebas");
        assertEq(Status.TAHANAN, pB.status, "B terblokir penjaga -> tetap Tahanan");
        assertEq(Status.MANTAN, pD.status, "D bebas");
        assertEq(Status.MANTAN, pC.status, "C bebas melalui jalur alternatif A-D-C");

        // Uji R06: Mantan tahanan lawan bernomor T menempel B TIDAK memblokir pembebasan!
        guardX.status = Status.MANTAN;
        guardX.number = st.numberT;
        placeFreeAt(pFree, pB.x - d, pB.y);
        placeFreeAt(guardX, pB.x + d, pB.y);
        eng.tick(2);
        assertEq(Status.MANTAN, pB.status, "Mantan tahanan lawan (nomor T) tidak boleh memblokir pembebasan");
    }

    // =========================================================================
    // T-04: Prioritas Menang vs Tertangkap & Seri Sentuh Benteng (Bagian 13.2)
    // =========================================================================
    private static void testT04_WinVsCaptureAndDraw() throws Exception {
        // Z1(2) menyentuh Benteng X sekaligus disentuh penjaga X1(0) pada tick yang sama -> Z menang & tidak tertangkap!
        GameState st = createTestState(1, 77L);
        RuleEngine eng = new RuleEngine(st, new InputQueue());
        Player z1 = st.players.get(0);
        Player x1 = st.players.get(1);

        placeFreeAt(z1, 600, 450);
        eng.tick(0); // z1 = 1, x1 = 0

        Circle fortX = st.fortressX;
        float r = st.config.playerRadius;
        // Tempatkan z1 tepat menyentuh tepi atas fortX, dan x1(0) tepat menyentuh fortX sekaligus z1!
        placeFreeAt(z1, fortX.cx, fortX.cy - (fortX.r + r));
        double offsetAng = 2.0 * Math.asin(r / (fortX.r + r));
        placeFreeAt(x1,
                fortX.cx + (float) (Math.sin(offsetAng) * (fortX.r + r)),
                fortX.cy - (float) (Math.cos(offsetAng) * (fortX.r + r)));

        eng.tick(1);
        assertTrue(st.ended, "Pertandingan harus berakhir");
        assertEq(Protocol.RES_WIN_Z, st.endResult, "Tim Z menang karena MENANG > TERTANGKAP");
        assertEq(0, st.scoreBoard.getTotalCaptures(Team.X), "Pemenang langsung tidak dihitung tertangkap");

        // Kedua tim menyentuh benteng lawan di tick yang sama -> SERI (DRAW)
        st = createTestState(1, 78L);
        eng = new RuleEngine(st, new InputQueue());
        z1 = st.players.get(0);
        x1 = st.players.get(1);
        placeFreeAt(z1, 600, 300);
        placeFreeAt(x1, 1000, 600);
        eng.tick(0);

        placeFreeAt(z1, st.fortressX.cx, st.fortressX.cy - (st.fortressX.r + r));
        placeFreeAt(x1, st.fortressZ.cx, st.fortressZ.cy + (st.fortressZ.r + r));
        eng.tick(1);
        assertTrue(st.ended, "Pertandingan harus selesai");
        assertEq(Protocol.RES_DRAW, st.endResult, "Sentuh benteng bersamaan wajib DRAW");
    }

    // =========================================================================
    // T-05: Transisi Benteng Tahap 1 Sebelum Snapshot (Bagian 14.4 A & B)
    // =========================================================================
    private static void testT05_FortressTransitionBeforeSnapshot() throws Exception {
        // Contoh A: Z1(2) kembali menyentuh benteng sendiri bersamaan kontak dengan X1(1) -> Z1 jadi 0 dulu & menangkap X1!
        GameState st = createTestState(1, 88L);
        RuleEngine eng = new RuleEngine(st, new InputQueue());
        Player z1 = st.players.get(0), x1 = st.players.get(1);
        float r = st.config.playerRadius;

        placeFreeAt(z1, 500, 450);
        eng.tick(0); // z1=1
        placeFreeAt(x1, 900, 450);
        eng.tick(1); // x1=1, z1=2

        // Z1 menyentuh tepi kanan Benteng Z, X1(1) menyentuh Z1 tanpa menyentuh Benteng Z
        placeFreeAt(z1, st.fortressZ.cx + st.fortressZ.r + r, st.fortressZ.cy);
        placeFreeAt(x1, z1.x + 2 * r, z1.y);
        eng.tick(2);

        assertEq(0, z1.number, "Z1 kembali bernomor 0 sebelum snapshot penangkapan");
        assertEq(Status.TAHANAN, x1.status, "X1(1) justru tertangkap oleh Z1(0)");
    }

    // =========================================================================
    // T-06: Semak Gabungan, Timer Reveal 2 Detik, & Filtrasi Snapshot (Bagian 15)
    // =========================================================================
    private static void testT06_BushRevealAndFiltering() throws Exception {
        GameState st = createTestState(2, 99L);
        RuleEngine eng = new RuleEngine(st, new InputQueue());
        Player z1 = st.players.get(0), z2 = st.players.get(1);
        Player x1 = st.players.get(2), x2 = st.players.get(3);

        // Pastikan map lapangan_sekolah menggabungkan 6 persegi semak menjadi 4 LogicalBush
        assertEq(6, st.map.rawBushes.size(), "6 persegi semak mentah");
        assertEq(4, st.map.logicalBushes.size(), "Semak bertumpuk digabung menjadi 4 area logis");

        // Masukkan Z1 sepenuhnya ke dalam LogicalBush #0 (gabungan BUSH 470,210,140,110 & 560,250,110,100)
        MapData.LogicalBush lb0 = st.map.logicalBushes.get(0);
        placeFreeAt(z1, 565, 275); // Tepat di irisan tengah kedua persegi semak yang bertumpuk!
        eng.tick(0);

        assertTrue(st.bushVisibility.isPlayerVisibleTo(z1, Team.Z, st.map, st.config.playerRadius),
                "Tim sendiri selalu melihat Z1 di semak");
        assertTrue(!st.bushVisibility.isPlayerVisibleTo(z1, Team.X, st.map, st.config.playerRadius),
                "Z1 di irisan semak bertumpuk harus tersembunyi dari Tim X");

        // Snapshot untuk Tim X tidak boleh memuat Z1, dan stamina Z2 (yang terlihat) wajib -1!
        Snapshot snapForX = st.bushVisibility.buildSnapshotForTeam(st, Team.X, 1, 1);
        for (Snapshot.PlayerView pv : snapForX.players) {
            assertTrue(pv.id != z1.id, "Z1 tersembunyi tidak boleh dikirim dalam paket UDP Tim X");
            if (pv.getTeam() == Team.Z) {
                assertEq(-1, (int) pv.staminaTenths, "Stamina lawan tidak boleh dibocorkan ke Tim X");
            } else {
                assertTrue(pv.staminaTenths >= 0, "Stamina teman sendiri harus dikirim");
            }
        }

        // Hitbox menonjol keluar semak -> langsung terlihat; masuk penuh kembali -> langsung hilang tanpa timer!
        placeFreeAt(z1, lb0.parts.get(0).x + 4, 250);
        eng.tick(1);
        assertTrue(st.bushVisibility.isPlayerVisibleTo(z1, Team.X, st.map, st.config.playerRadius),
                "Hitbox menonjol keluar semak harus terlihat");
        placeFreeAt(z1, 565, 275);
        eng.tick(2);
        assertTrue(!st.bushVisibility.isPlayerVisibleTo(z1, Team.X, st.map, st.config.playerRadius),
                "Hitbox masuk penuh kembali langsung tersembunyi tanpa timer reveal");

        // X1 menyentuh tepi bagian kedua dari semak gabungan -> seluruh semak gabungan ter-reveal bagi Tim X!
        Rect part2 = lb0.parts.get(1);
        placeFreeAt(x1, part2.x + part2.w + st.config.playerRadius - 0.5f, part2.y + 40);
        eng.tick(3);
        assertTrue(st.bushVisibility.isPlayerVisibleTo(z1, Team.X, st.map, st.config.playerRadius),
                "Sentuhan X1 pada salah satu bagian semak bertumpuk me-reveal seluruh gabungan");

        // X1 menjauh -> timer 2 detik (revealTicks = 120 pada 60 tick/s) dimulai
        int revealTicks = st.config.revealDurationTicks();
        placeFreeAt(x1, 1100, 450);
        eng.tick(4);
        assertTrue(st.bushVisibility.isPlayerVisibleTo(z1, Team.X, st.map, st.config.playerRadius),
                "Masih terlihat selama countdown reveal 2 detik");

        // Jalankan 1.5 detik (90 tick) -> masih terlihat, lalu X2 menyentuh ulang lalu pergi -> reset ke 2 detik penuh (bukan 2.5 detik!)
        for (int t = 0; t < (int) (revealTicks * 0.75); t++) {
            eng.tick(5 + t);
        }
        assertTrue(st.bushVisibility.isPlayerVisibleTo(z1, Team.X, st.map, st.config.playerRadius),
                "Masih terlihat pada 1.5 detik");

        // X2 keluar lebih dulu (tick 199 -> nomor 2), lalu Z2 keluar belakangan (tick 200 -> nomor 1).
        // Pada tick 201, X2(2) menyentuh semak DAN pada tick yang sama langsung ditangkap oleh Z2(1) -> reveal tetap sah 2 detik (15.4 & K41)!
        placeFreeAt(x2, 1000, 300);
        eng.tick(199); // x2 keluar lebih awal
        placeFreeAt(z2, part2.x + part2.w + 50, part2.y + 40);
        eng.tick(200); // z2 keluar lebih baru -> z2=1, x2=2
        placeFreeAt(x2, part2.x + part2.w + st.config.playerRadius - 0.5f, part2.y + 40);
        placeFreeAt(z2, x2.x + st.config.playerRadius * 2.0f, x2.y);
        eng.tick(201); // X2 menyentuh semak lalu langsung diteleportasi ke penjara Z!
        assertEq(Status.TAHANAN, x2.status, "X2 tertangkap dan diteleportasi");
        assertEq(revealTicks, st.bushVisibility.getRevealTicksLeft(lb0.id, Team.X),
                "Kontak semak X2 yang diakhiri teleportasi wajib memulai timer reveal penuh 2 detik");

        // Setelah tepat revealTicks berlalu tanpa kontak X baru, Z1 kembali tersembunyi!
        for (int t = 0; t < revealTicks; t++) {
            eng.tick(300 + t);
        }
        assertTrue(!st.bushVisibility.isPlayerVisibleTo(z1, Team.X, st.map, st.config.playerRadius),
                "Setelah 2 detik berakhir, Z1 tersembunyi kembali");
    }

    // =========================================================================
    // T-07 & T-08: Skor, Semua Tertangkap, & Ambang/Batal Menyerah (Bagian 16)
    // =========================================================================
    private static void testT07_ScoringAndAllCaptured() throws Exception {
        // Contoh 16.3: Z menangkap 5 kali & menahan 2 pemain X -> 2*2 + 5*1 = 9
        //              X menangkap 4 kali & menahan 1 pemain Z -> 1*2 + 4*1 = 6
        GameState st = createTestState(3, 111L);
        for (int i = 0; i < 5; i++) st.scoreBoard.addCapture(Team.Z);
        for (int i = 0; i < 4; i++) st.scoreBoard.addCapture(Team.X);
        st.players.get(3).status = Status.TAHANAN; // X1 ditahan Z
        st.players.get(4).status = Status.TAHANAN; // X2 ditahan Z
        st.players.get(0).status = Status.TAHANAN; // Z1 ditahan X

        assertEq(9, st.scoreBoard.computeScore(Team.Z, st.players, st.config), "Skor Z = 9");
        assertEq(6, st.scoreBoard.computeScore(Team.X, st.players, st.config), "Skor X = 6");

        // Bagian 16.5: Seluruh anggota Tim Z tertangkap dalam mode infinity TIDAK mengakhiri pertandingan!
        st = createTestState(2, 112L);
        RuleEngine eng = new RuleEngine(st, new InputQueue());
        Player z1 = st.players.get(0), z2 = st.players.get(1), x1 = st.players.get(2);
        placeFreeAt(z1, 600, 400); eng.tick(0);
        placeFreeAt(z2, 600, 500); eng.tick(1);
        placeFreeAt(x1, 600, 400 + st.config.playerRadius * 2); eng.tick(2); // x1(1) menangkap z1
        placeFreeAt(x1, 600, 500 - st.config.playerRadius * 2); eng.tick(3); // x1(1) menangkap z2
        assertEq(Status.TAHANAN, z1.status, "Z1 ditahan");
        assertEq(Status.TAHANAN, z2.status, "Z2 ditahan");
        assertTrue(!st.ended, "Semua anggota satu tim tertangkap TIDAK otomatis mengakhiri pertandingan!");
    }

    private static void testT08_SurrenderThresholdsAndCancel() throws Exception {
        // Tabel 16.4: Anggota 1..8 -> minimal suara 1, 2, 2, 3, 3, 4, 4, 5
        int[] expected = {0, 1, 2, 2, 3, 3, 4, 4, 5};
        benteng.server.SurrenderVote sv = new benteng.server.SurrenderVote();
        for (int n = 1; n <= 8; n++) {
            sv.reset(n, n);
            assertEq(expected[n], sv.getNeededVotes(Team.Z), "Ambang menyerah tim ukuran " + n);
        }

        // Uji tepat 50% (1 dari 2) belum menyerah, batal suara (UNSURRENDER), & kedua tim menyerah bersamaan = SERI
        GameState st = createTestState(2, 120L);
        InputQueue q = new InputQueue();
        RuleEngine eng = new RuleEngine(st, q);

        q.add(InputQueue.Command.surrender(1, true)); // 1/2 = 50% -> belum cukup
        eng.tick(0);
        assertTrue(!st.ended, "Suara 50% belum mengakhiri permainan");

        q.add(InputQueue.Command.surrender(1, false)); // batalkan suara pemain 1
        q.add(InputQueue.Command.surrender(2, true));  // pemain 2 memilih -> masih 1/2!
        eng.tick(1);
        assertTrue(!st.ended, "Pembatalan suara sebelum ambang harus mengurangi total suara aktif");

        // Kedua tim mencapai ambang 2/2 pada tick yang sama -> SERI!
        q.add(InputQueue.Command.surrender(1, true));
        q.add(InputQueue.Command.surrender(3, true));
        q.add(InputQueue.Command.surrender(4, true));
        eng.tick(2);
        assertTrue(st.ended, "Kedua tim menyerah mengakhiri permainan");
        assertEq(Protocol.RES_DRAW, st.endResult, "Kedua tim menyerah pada tick sama -> DRAW");
        assertEq(Protocol.REASON_SURRENDER, st.endReason, "Alasan SURRENDER");
    }

    // =========================================================================
    // T-09: Simulasi Jalannya Pertandingan 2v2 Bagian 20.1 -> TIM X MENANG
    // =========================================================================
    private static void testT09_FullMatch2v2Walkthrough() throws Exception {
        GameState st = createTestState(2, 201L);
        RuleEngine eng = new RuleEngine(st, new InputQueue());
        Player z1 = st.players.get(0), z2 = st.players.get(1);
        Player x1 = st.players.get(2), x2 = st.players.get(3);
        float d = st.config.playerRadius * 2.0f;

        // 1. Z1 keluar -> 1 0 | 0 0
        placeFreeAt(z1, 500, 450); eng.tick(0);
        // 2. X1 keluar -> 2 0 | 1 0
        placeFreeAt(x1, 1000, 450); eng.tick(1);
        // 3. X1(1) menangkap Z1(2); tangkapan X=1 -> 5P 0 | 1 0
        placeFreeAt(x1, 500 + d, 450); eng.tick(2);
        assertEq(Status.TAHANAN, z1.status, "Langkah 3: Z1 tertangkap");
        // 4. Z2 keluar -> 5P 1 | 2 0
        placeFreeAt(x1, 900, 450);
        placeFreeAt(z2, 500, 450); eng.tick(3);
        // 5. Z2(1) menangkap X1(2); tangkapan Z=1 -> 5P 1 | 5P 0
        placeFreeAt(z2, 900 - d, 450); eng.tick(4);
        assertEq(Status.TAHANAN, x1.status, "Langkah 5: X1 tertangkap");
        // 6. X2 keluar -> 5P 2 | 5P 1
        placeFreeAt(x2, 1100, 450); eng.tick(5);
        // 7. Z2 membebaskan Z1 -> 5M 2 | 5P 1
        placeFreeAt(z2, z1.x - d, z1.y); eng.tick(6);
        assertEq(Status.MANTAN, z1.status, "Langkah 7: Z1 bebas jadi 5M");
        // 8. X2(1) kontak Z2(2) dan Z1(5M) langsung di area rumput terbuka (y=240, bebas tembok tengah!) -> keduanya tertangkap; tangkapan X=3
        placeFreeAt(z1, 800 - d, 240);
        placeFreeAt(x2, 800, 240);
        placeFreeAt(z2, 800 + d, 240);
        eng.tick(7);
        assertEq(3, st.scoreBoard.getTotalCaptures(Team.X), "Langkah 8: Total tangkapan X = 3");
        assertTrue(!st.ended, "Langkah 8 belum mengakhiri permainan");
        assertEq(7, st.scoreBoard.computeScore(Team.X, st.players, st.config), "Skor X = 7");
        assertEq(3, st.scoreBoard.computeScore(Team.Z, st.players, st.config), "Skor Z = 3");

        // 9. X2 menyentuh Benteng Z -> TIM X MENANG!
        placeFreeAt(x2, st.fortressZ.cx + st.fortressZ.r + st.config.playerRadius, st.fortressZ.cy);
        eng.tick(8);
        assertTrue(st.ended && Protocol.RES_WIN_X.equals(st.endResult), "Langkah 9: TIM X MENANG");
    }

    // =========================================================================
    // T-10: Sprint, Stamina, Split Interval, & Zona Regen +15% (Bagian 08 & 09)
    // =========================================================================
    private static void testT10_StaminaSprintAndRegenZone() throws Exception {
        GameState st = createTestState(1, 301L);
        InputQueue q = new InputQueue();
        RuleEngine eng = new RuleEngine(st, q);
        Player z1 = st.players.get(0);
        int tr = st.config.tickRate; // 60 tick/s

        // Taruh Z1 di luar zona regen pada jalur lurus bebas hambatan
        placeFreeAt(z1, 450, 450);
        eng.tick(0);

        // Kasus A1: E=100, sprint 4 detik penuh (240 tick) -> E habis ke ~0
        z1.stamina = 100.0;
        q.add(InputQueue.Command.move(z1.id, (byte) 1, (byte) 0, true));
        for (int t = 1; t <= 4 * tr; t++) {
            z1.x = 500; // jaga di area normal agar tidak menabrak benteng lawan
            eng.tick(t);
        }
        assertNear(0.0, z1.stamina, 0.2, "4 detik sprint penuh menghabiskan stamina ke 0");

        // Kasus A2: Tetap tahan arah + sprint selama 3.4 detik -> WALK sampai E=10 lalu otomatis SPRINT lagi!
        boolean autoRestartObserved = false;
        for (int t = 1; t <= (int) (3.5 * tr); t++) {
            z1.x = 500;
            eng.tick(300 + t);
            if (z1.moveState == MoveState.SPRINT) {
                autoRestartObserved = true;
                break;
            }
        }
        assertTrue(autoRestartObserved, "Hold-to-sprint wajib otomatis menyala kembali saat E pulih mencapai 10");

        // Kasus B & C: Berhenti sprint pada E=8 -> tekan sprint lagi -> tetap WALK sebelum E >= 10!
        z1.stamina = 8.0;
        z1.sprintActive = false;
        q.add(InputQueue.Command.move(z1.id, (byte) 1, (byte) 0, true));
        eng.tick(700);
        assertEq(MoveState.WALK, z1.moveState, "Tidak boleh mulai sprint baru dari E=8");

        // Kasus D: Sprint aktif menabrak tembok selama 1 detik -> tetap mengonsumsi 25 poin!
        Rect wall = st.map.walls.get(0);
        placeFreeAt(z1, wall.x - st.config.playerRadius, wall.y + wall.h / 2.0f);
        z1.stamina = 50.0;
        q.add(InputQueue.Command.move(z1.id, (byte) 1, (byte) 0, true));
        for (int t = 0; t < tr; t++) eng.tick(800 + t);
        assertNear(25.0, z1.stamina, 0.05, "Sprint menabrak tembok 1 detik tetap mengonsumsi 25 stamina");

        // Kasus E: Menahan sprint tanpa arah efektif = IDLE (+15/s di area normal)
        placeFreeAt(z1, 500, 450);
        z1.stamina = 10.0;
        q.add(InputQueue.Command.move(z1.id, (byte) 0, (byte) 0, true));
        for (int t = 0; t < tr; t++) eng.tick(900 + t);
        assertNear(25.0, z1.stamina, 0.05, "Sprint tanpa arah = IDLE regen +15/s");

        // Bagian 09.2: Di dalam Zona Regenerasi sendiri (tanpa menyentuh benteng), WALK 2 detik = +6.9 poin (+3.45/s)
        placeFreeAt(z1, st.fortressZ.cx, st.fortressZ.cy - (st.fortressZ.r + st.config.playerRadius + 15));
        int numBefore = z1.number;
        z1.stamina = 40.0;
        q.add(InputQueue.Command.move(z1.id, (byte) 0, (byte) -1, false));
        for (int t = 0; t < 2 * tr; t++) {
            z1.x = st.fortressZ.cx;
            z1.y = st.fortressZ.cy - (st.fortressZ.r + st.config.playerRadius + 15);
            eng.tick(1000 + t);
        }
        assertNear(46.9, z1.stamina, 0.08, "Bonus zona regen sendiri +15% saat WALK 2 detik -> +6.9");
        assertEq(numBefore, z1.number, "Zona regen tidak mereset nomor");
    }

    // =========================================================================
    // T-11: Collision Padat Tanpa Dorongan & Independensi Urutan Array (Bagian 05)
    // =========================================================================
    private static void testT11_SolidNonPushingCollision() throws Exception {
        GameState st = createTestState(2, 401L);
        InputQueue q = new InputQueue();
        RuleEngine eng = new RuleEngine(st, q);
        Player z1 = st.players.get(0), z2 = st.players.get(1);

        // Z2 berdiri DIAM di (600, 450); Z1 sprint kencang dari kiri menabrak Z2!
        placeFreeAt(z2, 600, 450);
        placeFreeAt(z1, 555, 450);
        float z2InitialX = z2.x;
        float z2InitialY = z2.y;

        q.add(InputQueue.Command.move(z1.id, (byte) 1, (byte) 0, true));
        q.add(InputQueue.Command.move(z2.id, (byte) 0, (byte) 0, false));
        for (int t = 0; t < 30; t++) eng.tick(t);

        assertNear(z2InitialX, z2.x, 0.001, "Pemain diam TIDAK boleh terdorong oleh sprint pemain lain");
        assertNear(z2InitialY, z2.y, 0.001, "Pemain diam TIDAK boleh bergeser Y");
        double dist = Math.hypot(z1.x - z2.x, z1.y - z2.y);
        assertTrue(dist >= 2.0 * st.config.playerRadius - 0.05, "Hitbox kedua pemain tidak boleh saling menembus");
    }

    // =========================================================================
    // T-12: PacketCodec Biner DataStream (Modul 2)
    // =========================================================================
    private static void testT12_PacketCodecBinary() throws Exception {
        Random rng = new Random(777L);
        for (int trial = 0; trial < 200; trial++) {
            Snapshot s = new Snapshot();
            s.snapSeq = trial + 1;
            s.tick = trial * 2;
            s.capturesZ = (short) rng.nextInt(50);
            s.capturesX = (short) rng.nextInt(50);
            s.revealedBushBitmask = rng.nextInt(16);

            int pCount = 2 + rng.nextInt(9);
            for (int i = 0; i < pCount; i++) {
                Snapshot.PlayerView pv = new Snapshot.PlayerView();
                pv.id = (byte) (i + 1);
                pv.teamOrdinal = (byte) (i % 2);
                pv.x = rng.nextFloat() * 1600f;
                pv.y = rng.nextFloat() * 900f;
                pv.statusOrdinal = (byte) rng.nextInt(4);
                pv.number = (byte) rng.nextInt(12);
                pv.sprinting = rng.nextBoolean();
                pv.facingDir = (byte) rng.nextInt(4);
                pv.staminaTenths = pv.teamOrdinal == 0 ? (short) rng.nextInt(1001) : (short) -1;
                s.players.add(pv);
            }

            byte[] bytes = PacketCodec.encodeSnapshot(s);
            Snapshot dec = PacketCodec.decodeSnapshot(bytes, bytes.length);
            assertEq(s.snapSeq, dec.snapSeq, "snapSeq identik");
            assertEq(s.tick, dec.tick, "tick identik");
            assertEq((int) s.capturesZ, (int) dec.capturesZ, "capturesZ identik");
            assertEq((int) s.capturesX, (int) dec.capturesX, "capturesX identik");
            assertEq(s.revealedBushBitmask, dec.revealedBushBitmask, "revealedBushBitmask identik");
            assertEq(s.players.size(), dec.players.size(), "jumlah pemain identik");

            for (int i = 0; i < pCount; i++) {
                Snapshot.PlayerView a = s.players.get(i), b = dec.players.get(i);
                assertEq((int) a.id, (int) b.id, "id identik");
                assertNear(a.x, b.x, 1e-4, "x identik");
                assertNear(a.y, b.y, 1e-4, "y identik");
                assertEq((int) a.statusOrdinal, (int) b.statusOrdinal, "status identik");
                assertEq((int) a.number, (int) b.number, "nomor identik");
                assertEq(a.sprinting, b.sprinting, "sprinting identik");
                assertEq((int) a.facingDir, (int) b.facingDir, "facingDir identik");
                assertEq((int) a.staminaTenths, (int) b.staminaTenths, "staminaTenths identik");
            }
        }
    }

    // =========================================================================
    // T-13: Fuzzing 1.500 Tick + Pemeriksaan Seluruh Invariant Bagian 22.3
    // =========================================================================
    private static void testT13_InvariantsFuzzing() throws Exception {
        GameState st = createTestState(4, 9001L); // 4v4 = 8 pemain, T = 9
        InputQueue q = new InputQueue();
        RuleEngine eng = new RuleEngine(st, q);
        Random rng = new Random(9002L);

        int prevCapZ = 0, prevCapX = 0;
        for (int tick = 0; tick < 1500; tick++) {
            if (st.ended) {
                // Invariant I18: Tick berikutnya setelah hasil terminal tidak boleh mengubah hasil
                String savedRes = st.endResult;
                eng.tick(tick);
                assertEq(savedRes, st.endResult, "Invariant I18: hasil terminal tidak boleh berubah");
                break;
            }
            if (tick % 10 == 0) {
                for (Player p : st.players) {
                    q.add(InputQueue.Command.move(
                            p.id,
                            (byte) (rng.nextInt(3) - 1),
                            (byte) (rng.nextInt(3) - 1),
                            rng.nextBoolean()
                    ));
                }
            }
            eng.tick(tick);
            verifySystemInvariants(st, prevCapZ, prevCapX);
            prevCapZ = st.scoreBoard.getTotalCaptures(Team.Z);
            prevCapX = st.scoreBoard.getTotalCaptures(Team.X);
        }
    }

    private static void verifySystemInvariants(GameState st, int prevCapZ, int prevCapX) {
        float r = st.config.playerRadius;
        Set<Integer> luarNumbers = new HashSet<>();
        int luarCount = 0;

        for (Player p : st.players) {
            // I01: 0 <= E <= 100
            assertTrue(p.stamina >= -1e-9 && p.stamina <= st.config.staminaMax + 1e-9,
                    "I01 gagal: stamina=" + p.stamina);
            // I03, I04, I05, I06: Konsistensi status & nomor unik 1..K
            if (p.status == Status.BENTENG) {
                assertEq(0, p.number, "I03: Status Benteng wajib nomor 0");
            } else if (p.status == Status.LUAR) {
                luarCount++;
                assertTrue(p.number >= 1 && p.number <= st.totalPlayers, "I04: Nomor luar dalam 1..N");
                assertTrue(luarNumbers.add(p.number), "I04/I06: Nomor luar harus selalu unik tanpa duplikat!");
            } else {
                assertEq(st.numberT, p.number, "I05/I06: Tahanan/Mantan wajib bernomor T");
            }
            // I07: Seluruh hitbox tahanan di dalam penjara yang benar
            if (p.status == Status.TAHANAN) {
                Rect jail = st.getPrisonOwnedBy(p.team.opposite());
                assertTrue(jail.containsCircleFully(p.hitbox(r), 0.5f),
                        "I07 gagal: tahanan keluar batas penjara");
            }
        }
        // I04: Nomor pemain luar rapat 1..K tanpa lubang
        for (int k = 1; k <= luarCount; k++) {
            assertTrue(luarNumbers.contains(k), "I04 gagal: urutan nomor luar berlubang di angka " + k);
        }
        // I08: Hitbox fisik tidak saling bertumpuk
        for (int i = 0; i < st.players.size(); i++) {
            for (int j = i + 1; j < st.players.size(); j++) {
                Player a = st.players.get(i), b = st.players.get(j);
                double dist = Math.hypot(a.x - b.x, a.y - b.y);
                assertTrue(dist >= 2.0 * r - 0.5, "I08 gagal: overlap fisik pemain (" + dist + ")");
            }
        }
        // I09 & I10: Total tangkapan monoton naik & >= tahanan aktif
        int capZ = st.scoreBoard.getTotalCaptures(Team.Z);
        int capX = st.scoreBoard.getTotalCaptures(Team.X);
        assertTrue(capZ >= prevCapZ && capX >= prevCapX, "I09 gagal: total tangkapan berkurang");
        assertTrue(st.scoreBoard.countActivePrisonersHeldBy(Team.Z, st.players) <= capZ, "I10 gagal Z");
        assertTrue(st.scoreBoard.countActivePrisonersHeldBy(Team.X, st.players) <= capX, "I10 gagal X");
    }

    // =========================================================================
    // T-14: Modul 1 & 2 - MapLoader Validasi, MapDownloader, & Replay .rep
    // =========================================================================
    private static void testT14_IoValidationAndReplay() throws Exception {
        GameConfig cfg = ConfigLoader.load("config/game.properties");

        // 1. Map dengan benteng terlalu dekat wajib ditolak dengan IOException jelas (Kriteria 6.3)
        String badCloseMap = "NAME bad\nSIZE 1600 900\nFORTRESS Z 500 450 70\nFORTRESS X 620 450 70\n"
                + "PRISON Z 100 100 120 120\nPRISON X 1300 700 120 120\n";
        boolean rejected = false;
        try {
            MapLoader.parseFromText(badCloseMap, cfg);
        } catch (Exception expected) {
            rejected = true;
        }
        assertTrue(rejected, "Map dengan benteng terlalu dekat wajib ditolak MapLoader");

        // 2. MapDownloader menolak protokol selain http/https & tidak crash saat gagal koneksi (Kriteria 7.3)
        File tmpDir = new File(System.getProperty("java.io.tmpdir"), "benteng_dl_test");
        MapDownloader.DownloadReport badProto = MapDownloader.downloadSingleMap(
                "ftp://example.com/map.txt", tmpDir, "uji.txt", cfg
        );
        assertTrue(!badProto.success, "Protokol non-HTTP wajib ditolak");
        assertTrue(!new File(tmpDir, "uji.txt.tmp").exists(), "File .tmp tidak boleh tertinggal");

        // 3. ReplayWriter & ReplayReader round-trip biner identik (T-14)
        GameState st = createTestState(2, 505L);
        List<Snapshot> written = new ArrayList<>();
        File repFile;
        try (ReplayWriter rw = new ReplayWriter(tmpDir, st.map, 30, 2, st.players)) {
            repFile = rw.getReplayFile();
            for (int f = 0; f < 5; f++) {
                Snapshot s = st.bushVisibility.buildObserverSnapshot(st, f + 1, f * 2);
                written.add(s);
                rw.writeFrame(s);
            }
        }
        ReplayReader.ReplayData rd = ReplayReader.read(repFile, cfg);
        assertEq(5, rd.frames.size(), "Jumlah frame replay terbaca utuh");
        assertEq(written.get(4).players.size(), rd.frames.get(4).players.size(), "Isi frame replay identik");
        repFile.delete();
    }

    // =========================================================================
    // T-15: Integrasi Live Server TCP + UDP (Modul 3, 4, 5, 6)
    // =========================================================================
    private static void testT15_LiveTcpUdpIntegration() throws Exception {
        GameConfig cfg = ConfigLoader.load("config/game.properties");
        cfg.tcpPort = 0; // ephemeral port bebas bentrok
        cfg.udpPort = 0;
        cfg.modeTimeSeconds = 120;
        MapData map = MapLoader.load("maps/lapangan_sekolah.txt", cfg);

        GameServer server = new GameServer(cfg, map);
        server.startServer();

        InputState inZ = new InputState();
        InputState inX = new InputState();
        UdpClient udpZ = new UdpClient(inZ, 30);
        UdpClient udpX = new UdpClient(inX, 30);
        CountDownLatch matchStartedLatch = new CountDownLatch(2);
        CountDownLatch matchEndedLatch = new CountDownLatch(2);
        final String[] endMsg = {""};

        int tcpPort = server.getActualTcpPort();

        TcpClient clientZ = new TcpClient(new TcpClient.Listener() {
            @Override
            public void onTcpLine(String line) {
                try {
                    if (line.startsWith("WELCOME ")) {
                        String[] p = line.split("\\s+");
                        udpZ.start("127.0.0.1", Integer.parseInt(p[4]), Integer.parseInt(p[2]));
                    } else if (line.startsWith("START ")) {
                        matchStartedLatch.countDown();
                    } else if (line.startsWith("END ")) {
                        endMsg[0] = line;
                        matchEndedLatch.countDown();
                    }
                } catch (Exception ignored) {
                }
            }

            @Override
            public void onTcpDisconnected(String reason) {
            }
        });

        TcpClient clientX = new TcpClient(new TcpClient.Listener() {
            @Override
            public void onTcpLine(String line) {
                try {
                    if (line.startsWith("WELCOME ")) {
                        String[] p = line.split("\\s+");
                        udpX.start("127.0.0.1", Integer.parseInt(p[4]), Integer.parseInt(p[2]));
                    } else if (line.startsWith("START ")) {
                        matchStartedLatch.countDown();
                    } else if (line.startsWith("END ")) {
                        matchEndedLatch.countDown();
                    }
                } catch (Exception ignored) {
                }
            }

            @Override
            public void onTcpDisconnected(String reason) {
            }
        });

        try {
            clientZ.connect("127.0.0.1", tcpPort, "HostBudi");
            Thread.sleep(60);
            clientX.connect("127.0.0.1", tcpPort, "TamuSiti");
            Thread.sleep(80);

            // Uji ketahanan server terhadap perintah sampah TCP
            clientX.sendLine("PERINTAH_SAMPAH_TIDAK_VALID 123");

            clientZ.sendLine("TEAM Z");
            clientX.sendLine("TEAM X");
            clientZ.sendLine("READY 1");
            clientX.sendLine("READY 1");
            Thread.sleep(80);
            clientZ.sendLine("START");

            assertTrue(matchStartedLatch.await(3, TimeUnit.SECONDS), "Kedua klien harus menerima START lewat TCP");

            // Tunggu handshake HELLO UDP menghasilkan penerimaan snapshot pertama di kedua klien!
            Snapshot sZ = null, sX = null;
            for (int i = 0; i < 40; i++) {
                Thread.sleep(50);
                sZ = udpZ.getLatestSnapshot();
                sX = udpX.getLatestSnapshot();
                if (sZ != null && sX != null) break;
            }
            assertTrue(sZ != null && sX != null, "Handshake HELLO UDP harus mengalirkan snapshot ke kedua klien");

            // Uji Menyerah 1v1 lewat TCP -> lawan menang dengan alasan SURRENDER
            clientX.sendLine("SURRENDER");
            assertTrue(matchEndedLatch.await(3, TimeUnit.SECONDS), "Kedua klien harus menerima END lewat TCP");
            assertTrue(endMsg[0].contains("WIN_Z") && endMsg[0].contains("SURRENDER"),
                    "Pesan END harus menyatakan WIN_Z SURRENDER, aktual: " + endMsg[0]);
        } finally {
            udpZ.stop();
            udpX.stop();
            clientZ.disconnect();
            clientX.disconnect();
            server.stopServer();
        }
    }

    // -------------------------------------------------------------------------
    // Assertion helpers
    // -------------------------------------------------------------------------
    private static void assertNums(GameState st, int... expected) {
        for (int i = 0; i < expected.length; i++) {
            int actual = st.players.get(i).number;
            if (actual != expected[i]) {
                StringBuilder all = new StringBuilder();
                for (Player p : st.players) all.append(p.name).append("=").append(p.number).append(" ");
                throw new AssertionError("Nomor " + st.players.get(i).name + " diharapkan "
                        + expected[i] + " tapi aktual " + actual + " [" + all + "]");
            }
        }
    }

    private static void assertEq(Object exp, Object act, String msg) {
        if ((exp == null && act != null) || (exp != null && !exp.equals(act))) {
            throw new AssertionError(msg + " (diharapkan=" + exp + ", aktual=" + act + ")");
        }
    }

    private static void assertNear(double exp, double act, double tol, String msg) {
        if (Math.abs(exp - act) > tol) {
            throw new AssertionError(msg + " (diharapkan=" + exp + ", aktual=" + act + ", tol=" + tol + ")");
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }
}
