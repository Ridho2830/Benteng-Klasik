package benteng.server;

import benteng.common.GameConfig;
import benteng.common.MapData;
import benteng.common.Player;
import benteng.common.Protocol;
import benteng.common.Team;
import benteng.io.ConfigLoader;
import benteng.io.MapLoader;
import java.io.IOException;
import java.net.DatagramSocket;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Server utama Benteng Klasik (Modul 3, 4, 5, & 6).
 * Dapat dijalankan mandiri lewat terminal (main) maupun di-host langsung dari jendela klien Swing.
 */
public class GameServer {
    private final GameConfig config;
    private volatile MapData activeMap;

    private final ClientRegistry registry = new ClientRegistry();
    private final InputQueue inputQueue = new InputQueue();
    private final AtomicLong tickCounter = new AtomicLong(0L);
    private final AtomicInteger latestScoreZ = new AtomicInteger(0);
    private final AtomicInteger latestScoreX = new AtomicInteger(0);

    private ServerSocket tcpServerSocket;
    private DatagramSocket udpSocket;
    private TcpAcceptor tcpAcceptor;
    private UdpReceiver udpReceiver;
    private UdpBroadcaster udpBroadcaster;
    private TimeBroadcaster timeBroadcaster;

    private volatile boolean running = false;
    private volatile boolean matchInProgress = false;
    private GameLoop currentLoop;
    private Thread currentLoopThread;

    public GameServer(GameConfig config, MapData map) {
        this.config = config;
        this.activeMap = map;
    }

    public GameConfig getConfig() {
        return config;
    }

    public MapData getActiveMap() {
        return activeMap;
    }

    public void setActiveMap(MapData map) {
        if (!matchInProgress && map != null) {
            this.activeMap = map;
        }
    }

    public ClientRegistry getRegistry() {
        return registry;
    }

    public InputQueue getInputQueue() {
        return inputQueue;
    }

    public boolean isRunning() {
        return running;
    }

    public boolean isMatchInProgress() {
        return matchInProgress;
    }

    public int getActualTcpPort() {
        return tcpServerSocket != null ? tcpServerSocket.getLocalPort() : config.tcpPort;
    }

    public int getActualUdpPort() {
        return udpSocket != null ? udpSocket.getLocalPort() : config.udpPort;
    }

    public void startServer() throws IOException {
        if (running) return;
        tcpServerSocket = new ServerSocket(config.tcpPort);
        udpSocket = new DatagramSocket(config.udpPort);
        running = true;

        udpBroadcaster = new UdpBroadcaster(udpSocket, registry);
        tcpAcceptor = new TcpAcceptor(tcpServerSocket, this);
        udpReceiver = new UdpReceiver(udpSocket, this);
        timeBroadcaster = new TimeBroadcaster(this, tickCounter, latestScoreZ, latestScoreX);

        tcpAcceptor.start();
        udpReceiver.start();
        timeBroadcaster.start();

        logServer("Server aktif -> TCP port " + getActualTcpPort()
                + ", UDP port " + getActualUdpPort()
                + " | " + MapLoader.summarize(activeMap));
    }

    public void stopServer() {
        running = false;
        matchInProgress = false;

        if (currentLoop != null) {
            currentLoop.stopLoop();
        }
        if (currentLoopThread != null) {
            currentLoopThread.interrupt();
        }

        // Tutup socket terlebih dahulu agar accept() dan receive() yang blocking segera keluar (Bagian 8.3)
        try { if (tcpServerSocket != null) tcpServerSocket.close(); } catch (IOException ignored) {}
        if (udpSocket != null) udpSocket.close();

        for (ClientHandler ch : registry.snapshotHandlers()) {
            ch.closeConnection();
        }

        // join() thread pekerja non-daemon dengan batas waktu (Modul 3 Bagian 8.3)
        joinQuietly(tcpAcceptor, 1000L);
        joinQuietly(udpReceiver, 1000L);
        joinQuietly(currentLoopThread, 1500L);
        if (timeBroadcaster != null) {
            timeBroadcaster.interrupt();
        }
        logServer("Server berhenti dengan bersih.");
    }

    private static void joinQuietly(Thread t, long timeoutMs) {
        if (t != null && t.isAlive() && t != Thread.currentThread()) {
            try {
                t.join(timeoutMs);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public void onClientDisconnected(ClientHandler handler) {
        Player p = handler.getPlayer();
        registry.removeHandler(handler, matchInProgress);
        if (p != null) {
            logServer("Klien keluar/terputus: " + p.name + " (id=" + p.id + ")");
            if (!matchInProgress) {
                broadcastLobbyUpdate();
            }
        }
    }

    public void broadcastLobbyUpdate() {
        registry.broadcastTcp(registry.buildLobbyStatusLine());
    }

    /**
     * Memvalidasi syarat START di lobby (Bagian 10.3) lalu memulai GameLoop:
     * - Kedua tim punya pemain & jumlah anggota kedua tim sama.
     * - Seluruh pemain sudah menekan READY.
     */
    public String tryStartMatchFromLobby() {
        List<Player> matchPlayers;
        synchronized (registry.getLobbyLock()) {
            if (matchInProgress) {
                return "Pertandingan_sedang_berjalan";
            }
            List<Player> lobby = registry.snapshotLobbyPlayers();
            if (lobby.size() < 2) {
                return "Minimal_2_pemain_diperlukan";
            }

            int countZ = 0, countX = 0;
            for (Player p : lobby) {
                if (!p.ready) {
                    return "Semua_pemain_harus_READY_(" + p.name + "_belum_siap)";
                }
                if (p.team == Team.Z) countZ++;
                else countX++;
            }
            if (countZ == 0 || countX == 0) {
                return "Kedua_tim_Z_dan_X_harus_terisi";
            }
            if (countZ != countX) {
                return "Jumlah_pemain_Tim_Z_(" + countZ + ")_dan_Tim_X_(" + countX + ")_harus_sama";
            }

            matchPlayers = new ArrayList<>(lobby);
            matchInProgress = true;
            inputQueue.clear();
        }

        GameState state = new GameState(config, activeMap);
        state.players.addAll(matchPlayers);
        state.initializeMatch();

        // Kirim konfigurasi, definisi map aktif, dan aba-aba START ke semua klien lewat TCP
        registry.broadcastTcp(Protocol.MAPSYNC + " " + MapLoader.encodeCompact(activeMap));
        registry.broadcastTcp(Protocol.CONFIG + " " + activeMap.name + " "
                + config.modeTimeSeconds + " "
                + config.scoreWeightPrison + " "
                + config.scoreWeightCapture + " "
                + state.numberT + " "
                + state.maxTeamSize);
        registry.broadcastTcp(Protocol.START + " 0");

        RuleEngine engine = new RuleEngine(state, inputQueue);
        currentLoop = new GameLoop(this, state, engine, udpBroadcaster, tickCounter, latestScoreZ, latestScoreX);
        currentLoopThread = new Thread(currentLoop, "GameLoop");
        currentLoopThread.start();
        logServer("Pertandingan dimulai (" + state.teamSizeZ + "v" + state.teamSizeX + ", T=" + state.numberT + ")");
        return null;
    }

    public void onMatchLoopFinished() {
        synchronized (registry.getLobbyLock()) {
            matchInProgress = false;
            for (Player p : registry.snapshotLobbyPlayers()) {
                p.ready = false;
                p.dirX = 0;
                p.dirY = 0;
                p.sprintHeld = false;
            }
        }
        broadcastLobbyUpdate();
    }

    public void logServer(String msg) {
        System.out.println("[" + Thread.currentThread().getName() + "] [SERVER] " + msg);
    }

    public static void main(String[] args) {
        try {
            GameConfig cfg = ConfigLoader.load("config/game.properties");
            if (args.length >= 1) cfg.tcpPort = Integer.parseInt(args[0]);
            if (args.length >= 2) cfg.udpPort = Integer.parseInt(args[1]);
            if (args.length >= 3) cfg.defaultMapPath = args[2];
            if (args.length >= 4) cfg.modeTimeSeconds = Integer.parseInt(args[3]);

            MapData map = MapLoader.load(cfg.defaultMapPath, cfg);
            GameServer server = new GameServer(cfg, map);
            Runtime.getRuntime().addShutdownHook(new Thread(server::stopServer, "ServerShutdownHook"));
            server.startServer();
        } catch (Exception e) {
            System.err.println("Gagal menjalankan GameServer: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
