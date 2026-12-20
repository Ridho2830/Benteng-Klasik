package benteng.test;

import benteng.client.InputState;
import benteng.client.TcpClient;
import benteng.client.UdpClient;
import benteng.common.Circle;
import benteng.common.GameConfig;
import benteng.common.MapData;
import benteng.common.Protocol;
import benteng.common.Rect;
import benteng.common.Snapshot;
import benteng.common.Status;
import benteng.common.Team;
import benteng.io.MapLoader;

import java.util.Random;

/**
 * Fase 7 (Bagian 12.2 Rancangan Teknis):
 * Klien Bot tanpa tampilan yang membuka koneksi TCP + UDP sungguhan ke GameServer.
 * Digunakan untuk uji integrasi beban jaringan (1v1 sampai 5v5) maupun teman/lawan otomatis.
 */
public final class BotClient implements Runnable, TcpClient.Listener {
    private final String host;
    private final int tcpPort;
    private final String botName;
    private final Team preferredTeam;

    private final GameConfig config = new GameConfig();
    private final InputState input = new InputState();
    private final TcpClient tcp;
    private final UdpClient udp;
    private final Random rng = new Random();

    private volatile boolean active = true;
    private volatile int myId = -1;
    private volatile int myToken = 0;
    private volatile int serverUdpPort = 5001;
    private volatile Team myTeam;
    private volatile MapData map;
    private String pendingMap;
    private volatile int teamSize = 3;
    private volatile int numberT = 7;

    private Thread aiThread;

    public BotClient(String host, int tcpPort, String botName, Team preferredTeam) {
        this.host = host;
        this.tcpPort = tcpPort;
        this.botName = botName;
        this.preferredTeam = preferredTeam;
        this.myTeam = preferredTeam != null ? preferredTeam : Team.Z;
        this.tcp = new TcpClient(this);
        this.udp = new UdpClient(input, 30);
    }

    // Jalankan bot tanpa antarmuka pada thread terpisah agar TCP dan UDP tetap aktif.
    public void startAsync() {
        aiThread = new Thread(this, "BotClient-" + botName);
        aiThread.setDaemon(true);
        aiThread.start();
    }

    public void stopBot() {
        active = false;
        if (aiThread != null) aiThread.interrupt();
        udp.stop();
        tcp.disconnect();
    }

    @Override
    public void run() {
        try {
            tcp.connect(host, tcpPort, botName);
            while (active && tcp.isConnected()) {
                updateTacticalInput();
                Thread.sleep(60L);
            }
        } catch (InterruptedException ignored) {
        } catch (Exception e) {
            // Bot berhenti jika server ditutup
        } finally {
            udp.stop();
            tcp.disconnect();
        }
    }

    // Tangani tahap WELCOME, konfigurasi, dan START seperti klien pemain.
    @Override
    public void onTcpLine(String line) {
        String[] p = line.split("\\s+", 3);
        String cmd = p[0].toUpperCase();

        try {
            switch (cmd) {
                case Protocol.WELCOME: {
                    String[] w = line.split("\\s+");
                    myId = Integer.parseInt(w[1]);
                    myToken = Integer.parseInt(w[2]);
                    if (w.length >= 5) serverUdpPort = Integer.parseInt(w[4]);
                    udp.start(host, serverUdpPort, myToken);
                    tcp.sendLine(Protocol.UDPPORT + " " + udp.getLocalPort());
                    if (preferredTeam != null) {
                        tcp.sendLine(Protocol.TEAM + " " + preferredTeam.name());
                    }
                    tcp.sendLine(Protocol.READY + " 1");
                    break;
                }
                case Protocol.LOBBY: {
                    // Pastikan bot selalu READY jika direset seusai pertandingan
                    if (line.contains(myId + ":" + botName + ":Z:0")
                            || line.contains(myId + ":" + botName + ":X:0")) {
                        tcp.sendLine(Protocol.READY + " 1");
                    }
                    if (line.contains(myId + ":" + botName + ":Z:")) myTeam = Team.Z;
                    else if (line.contains(myId + ":" + botName + ":X:")) myTeam = Team.X;
                    break;
                }
                case Protocol.MAPSYNC: {
                    map = null;
                    pendingMap = line.substring(Protocol.MAPSYNC.length()).trim();
                    break;
                }
                case Protocol.CONFIG: {
                    String[] c = line.split("\\s+");
                    Protocol.readDisplayConfig(c, config);
                    numberT = Integer.parseInt(c[5]);
                    teamSize = Integer.parseInt(c[6]);
                    map = MapLoader.decodeCompact(pendingMap, config);
                    pendingMap = null;
                    break;
                }
                case Protocol.START: {
                    if (map == null) throw new IllegalStateException("Peta tidak diterima");
                    udp.resetSnapshotsForNewMatch(Integer.parseInt(p[2]));
                    break;
                }
                case Protocol.END: {
                    map = null;
                    input.resetAll();
                    break;
                }
                default:
                    break;
            }
        } catch (Exception e) {
            System.err.println("Sesi bot gagal: " + e.getMessage());
            stopBot();
        }
    }

    @Override
    public void onTcpDisconnected(String reason) {
        active = false;
    }

    /**
     * Taktik AI Bot berdasarkan aturan MVP 1.1:
     * - Nomor lebih KECIL menangkap nomor lebih BESAR (0 terkuat, T terlemah).
     * - Mengelola stamina (menyimpan cadangan & memakai sprint saat mengejar/menghindar).
     */
    private void updateTacticalInput() {
        Snapshot snap = udp.getLatestSnapshot();
        MapData m = this.map;
        if (snap == null || m == null) return;

        Snapshot.PlayerView me = null;
        Snapshot.PlayerView nearestWeakerEnemy = null;
        double weakerDist = Double.MAX_VALUE;
        Snapshot.PlayerView nearestStrongerEnemy = null;
        double strongerDist = Double.MAX_VALUE;
        Snapshot.PlayerView jailedAlly = null;
        double jailedAllyDist = Double.MAX_VALUE;

        for (Snapshot.PlayerView pv : snap.players) {
            if ((pv.id & 0xFF) == myId || pv.id == myId) {
                me = pv;
            }
        }
        if (me == null) return;

        Team team = me.getTeam();
        Status myStatus = me.getStatus();
        int myNum = me.number & 0xFF;
        double myStamina = me.staminaTenths >= 0 ? (me.staminaTenths / 10.0) : 50.0;

        for (Snapshot.PlayerView pv : snap.players) {
            if (pv == me) continue;
            double d = Math.hypot(pv.x - me.x, pv.y - me.y);
            if (pv.getTeam() == team) {
                if (pv.getStatus() == Status.TAHANAN && d < jailedAllyDist) {
                    jailedAllyDist = d;
                    jailedAlly = pv;
                }
            } else {
                if (pv.getStatus() == Status.TAHANAN) continue;
                int enemyNum = pv.number & 0xFF;
                if (enemyNum < myNum && d < strongerDist) {
                    strongerDist = d;
                    nearestStrongerEnemy = pv;
                } else if (myNum < enemyNum && myNum < numberT && d < weakerDist) {
                    weakerDist = d;
                    nearestWeakerEnemy = pv;
                }
            }
        }

        Circle ownFort = m.getFortress(team, config, teamSize);
        Circle enemyFort = m.getFortress(team.opposite(), config, teamSize);
        Rect myJail = m.getPrison(team.opposite(), config, teamSize);

        float targetX;
        float targetY;
        boolean wantSprint = false;

        if (myStatus == Status.TAHANAN) {
            // Di dalam penjara: mendekat ke tepi penjara arah teman agar mudah dibebaskan
            targetX = (team == Team.Z) ? (myJail.x + 16) : (myJail.x + myJail.w - 16);
            targetY = myJail.y + myJail.h / 2.0f + (float) Math.sin(snap.tick * 0.05 + myId) * 35.0f;
            wantSprint = (nearestStrongerEnemy != null && strongerDist < 90 && myStamina > 25);
        } else if (myStatus == Status.MANTAN) {
            // Mantan tahanan (nomor T): segera pulang ke benteng sendiri untuk mereset nomor ke 0!
            targetX = ownFort.cx;
            targetY = ownFort.cy;
            wantSprint = (myStamina >= 15);
        } else if (nearestStrongerEnemy != null && strongerDist < 230 && myStatus != Status.BENTENG) {
            // Ada lawan bernomor lebih kecil (lebih kuat) di dekat kita -> mundur ke benteng sendiri!
            targetX = ownFort.cx;
            targetY = ownFort.cy;
            wantSprint = (strongerDist < 170 && myStamina >= 10);
        } else if (myStatus == Status.BENTENG) {
            // Baru menyentuh benteng (nomor 0): keluar menyerang atau mengejar lawan
            targetX = enemyFort.cx;
            targetY = enemyFort.cy + ((myId % 3) - 1) * 160.0f;
            wantSprint = false;
        } else if (jailedAlly != null && (myId % 2 == 0 || jailedAllyDist < 420)) {
            // Selamatkan teman yang ditahan
            targetX = jailedAlly.x;
            targetY = jailedAlly.y;
            wantSprint = (jailedAllyDist < 220 && myStamina >= 25);
        } else if (nearestWeakerEnemy != null && weakerDist < 310) {
            // Kejar lawan bernomor lebih besar!
            targetX = nearestWeakerEnemy.x;
            targetY = nearestWeakerEnemy.y;
            wantSprint = (weakerDist < 220 && myStamina >= 15);
        } else if (myNum > teamSize + 1 && rng.nextDouble() < 0.04) {
            // Nomor sudah tua/besar -> sesekali pulang perbarui nomor
            targetX = ownFort.cx;
            targetY = ownFort.cy;
        } else {
            // Serang benteng lawan lewat jalur atas/tengah/bawah
            float laneOffset = ((myId % 3) - 1) * 210.0f;
            targetX = enemyFort.cx;
            targetY = Math.max(80, Math.min(m.height - 80, enemyFort.cy + laneOffset));
            if (Math.abs(enemyFort.cx - me.x) < 120) targetY = enemyFort.cy;
            double distToGoal = Math.hypot(enemyFort.cx - me.x, enemyFort.cy - me.y);
            wantSprint = (distToGoal < 360 && myStamina >= 20);
        }

        float dx = targetX - me.x;
        float dy = targetY - me.y;

        // Hindari tembok padat secara sederhana
        for (Rect w : m.walls) {
            Circle probe = new Circle(me.x + Math.signum(dx) * 26, me.y + Math.signum(dy) * 26, config.playerRadius + 4);
            if (w.touchesCircle(probe, 2.0f)) {
                float wallMidY = w.y + w.h / 2.0f;
                dy = (me.y < wallMidY) ? -60.0f : 60.0f;
            }
        }

        byte bx = (byte) (Math.abs(dx) > 10 ? (dx > 0 ? 1 : -1) : 0);
        byte by = (byte) (Math.abs(dy) > 10 ? (dy > 0 ? 1 : -1) : 0);
        applyVirtualKeys(bx, by, wantSprint);
    }

    private void applyVirtualKeys(byte dx, byte dy, boolean sprint) {
        input.setKey(java.awt.event.KeyEvent.VK_A, dx < 0);
        input.setKey(java.awt.event.KeyEvent.VK_D, dx > 0);
        input.setKey(java.awt.event.KeyEvent.VK_W, dy < 0);
        input.setKey(java.awt.event.KeyEvent.VK_S, dy > 0);
        input.setKey(java.awt.event.KeyEvent.VK_SHIFT, sprint);
    }

    public static void main(String[] args) {
        String host = args.length >= 1 ? args[0] : "127.0.0.1";
        int port = args.length >= 2 ? Integer.parseInt(args[1]) : 5000;
        String name = args.length >= 3 ? args[2] : "Bot_" + (100 + new Random().nextInt(900));
        Team team = args.length >= 4 ? Team.valueOf(args[3].toUpperCase()) : null;

        BotClient bot = new BotClient(host, port, name, team);
        bot.run();
    }
}
