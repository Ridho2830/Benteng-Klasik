package benteng.client;

import benteng.common.GameConfig;
import benteng.common.MapData;
import benteng.common.Player;
import benteng.common.Protocol;
import benteng.common.Team;
import benteng.io.ConfigLoader;
import benteng.io.MapLoader;
import benteng.server.GameServer;
import benteng.server.Room;

import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Jendela Utama Klien Benteng Klasik MVP 1.1 dengan UX bersih:
 *   1. MainMenuPanel  : Hanya 3 tombol -> PLAY VS BOT, PLAY ONLINE, EXIT.
 *   2. BotSetupPanel  : Pengaturan ringkas lawan Bot (tanpa konfigurasi teknis server).
 *   3. OnlineLobbyPanel: Ruang tunggu online yang otomatis terhubung ke server dari game.properties.
 *   4. GamePanel      : Arena bermain penuh 2D Pixel Art.
 */
@SuppressWarnings("serial")
public final class GameClient extends JFrame implements TcpClient.Listener {
    private static final String SCREEN_MAIN_MENU = "MAIN_MENU";
    private static final String SCREEN_BOT_SETUP = "BOT_SETUP";
    private static final String SCREEN_ONLINE_LOBBY = "ONLINE_LOBBY";
    private static final String SCREEN_GAME = "GAME";

    private enum SessionMode {
        NONE,
        VS_BOT,
        ONLINE
    }

    private final GameConfig config;
    private final InputState inputState = new InputState();
    private final TcpClient tcpClient = new TcpClient(this);
    private final UdpClient udpClient;

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel rootContainer = new JPanel(cardLayout);

    private final MainMenuPanel mainMenuPanel;
    private final BotSetupPanel botSetupPanel;
    private final OnlineLobbyPanel onlineLobbyPanel;
    private final GamePanel gamePanel;

    private SessionMode sessionMode = SessionMode.NONE;
    private String savedPlayerName = "Siswa";

    // Menyimpan pilihan terakhir Play vs Bot untuk fitur "Main Lagi"
    private Team lastBotTeam = Team.Z;
    private int lastBotTeamSize = 3;
    private int lastBotDurationSec = 180;

    // Server lokal tidak terlihat (ephemeral port) khusus saat pemain memilih "Play vs Bot"
    private volatile GameServer localBotServer;
    private final AtomicInteger sessionGen = new AtomicInteger(0);
    private boolean waitingForBotStart;

    private volatile String activeServerHost = "127.0.0.1";
    private volatile int myPlayerId = -1;
    private volatile int myUdpToken = 0;
    private volatile int serverUdpPort = 5001;
    private volatile boolean amIRoomLeader = false;
    private volatile boolean serverRoomsMode = false;
    private volatile String currentRoomCode = null;

    // Alamat UDP publik (tunnel playit.gg) dari config/game.properties; kosong = pakai host & port WELCOME
    private volatile String udpPublicHost = "";
    private volatile int udpPublicPort = 0;
    private volatile Team myTeam = Team.Z;

    // Override alamat server sementara lewat tombol "Atur Server" saat demo LAN/kelas
    private volatile boolean hasCustomServerOverride = false;
    private volatile String customServerHost = "127.0.0.1";
    private volatile int customTcpPort = 5000;
    private volatile String customUdpPublicHost = "";
    private volatile int customUdpPublicPort = 0;
    private volatile int activeTcpPort = 5000;

    private String pendingMap;
    private MapData syncedMap;
    private volatile int matchModeTime = 180;
    private volatile int matchNumberT = 7;
    private volatile int matchTeamSize = 3;
    private final Map<Integer, String> lobbyNames = new ConcurrentHashMap<>();

    public GameClient(GameConfig config) {
        this.config = config;
        this.udpClient = new UdpClient(inputState, config.inputRate);

        setTitle("Benteng Klasik — Edisi Halaman Sekolah");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1240, 780);
        setMinimumSize(new Dimension(980, 660));
        setLocationRelativeTo(null);

        this.mainMenuPanel = new MainMenuPanel(this);
        this.botSetupPanel = new BotSetupPanel(this);
        this.onlineLobbyPanel = new OnlineLobbyPanel(this);
        this.gamePanel = new GamePanel(this, inputState, config);

        rootContainer.add(mainMenuPanel, SCREEN_MAIN_MENU);
        rootContainer.add(botSetupPanel, SCREEN_BOT_SETUP);
        rootContainer.add(onlineLobbyPanel, SCREEN_ONLINE_LOBBY);
        rootContainer.add(gamePanel, SCREEN_GAME);

        add(rootContainer);
        cardLayout.show(rootContainer, SCREEN_MAIN_MENU);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdownActiveSessionSync();
            }
        });
    }

    public void setSavedPlayerName(String name) {
        if (name != null && !name.trim().isEmpty()) {
            this.savedPlayerName = name.trim();
        }
    }

    // NAVIGASI 3 TOMBOL MENU UTAMA: PLAY VS BOT, PLAY ONLINE, EXIT
    public void showMainMenu() {
        shutdownActiveSessionAsync();
        botSetupPanel.setLoading(false, "");
        gamePanel.clearLoadingOverlay();
        cardLayout.show(rootContainer, SCREEN_MAIN_MENU);
    }

    public void openBotSetupScreen() {
        shutdownActiveSessionAsync();
        botSetupPanel.setLoading(false, "");
        botSetupPanel.syncPlayerName(savedPlayerName);
        cardLayout.show(rootContainer, SCREEN_BOT_SETUP);
    }

    public void openOnlineLobbyScreen() {
        shutdownActiveSessionAsync();
        sessionMode = SessionMode.ONLINE;
        onlineLobbyPanel.syncPlayerName(savedPlayerName);
        onlineLobbyPanel.clearChat();
        cardLayout.show(rootContainer, SCREEN_ONLINE_LOBBY);
        connectOnlineSilently();
    }

    public void reconnectOnlineLobby() {
        savedPlayerName = onlineLobbyPanel.getEnteredPlayerName();
        sessionGen.incrementAndGet();
        shutdownNetworkOnly();
        sessionMode = SessionMode.ONLINE;
        connectOnlineSilently();
    }

    /** Mengganti nama langsung di server tanpa memutus koneksi maupun keluar dari room. */
    public void renameInOnlineLobby(String newName) {
        if (newName == null || newName.trim().isEmpty()) return;
        String clean = newName.trim().replaceAll("[^a-zA-Z0-9_-]", "");
        if (clean.isEmpty()) clean = "Siswa";
        if (clean.length() > 16) clean = clean.substring(0, 16);
        this.savedPlayerName = clean;
        onlineLobbyPanel.syncPlayerName(clean);
        if (tcpClient.isConnected()) {
            tcpClient.sendLine(Protocol.RENAME + " " + clean);
        } else {
            onlineLobbyPanel.appendChatMessage("Info: Nama disimpan sebagai " + clean + " (akan dipakai saat terhubung).");
        }
    }

    public void leaveOnlineToMainMenu() {
        showMainMenu();
    }

    public void exitApplication() {
        shutdownActiveSessionSync();
        dispose();
        System.exit(0);
    }

    // PELUNCURAN PLAY VS BOT & PLAY ONLINE (NON-BLOCKING + LOADING FEEDBACK)
    public void launchBotMatch(String playerName, Team chosenTeam, int teamSize, int durationSec) {
        launchBotMatch(playerName, chosenTeam, teamSize, durationSec, false);
    }

    // Persiapkan server lokal pada thread terpisah agar EDT tetap dapat menangani tampilan.
    private void launchBotMatch(String playerName, Team chosenTeam, int teamSize, int durationSec, boolean isRematch) {
        final int myGen = sessionGen.incrementAndGet();
        final GameServer oldServer = detachOldBotServer();
        shutdownNetworkOnly();
        final int attemptId = tcpClient.prepareConnection();
        waitingForBotStart = true;

        this.savedPlayerName = playerName;
        this.lastBotTeam = chosenTeam;
        this.lastBotTeamSize = teamSize;
        this.lastBotDurationSec = durationSec;
        this.sessionMode = SessionMode.VS_BOT;
        activeServerHost = "127.0.0.1";

        if (isRematch) {
            gamePanel.showLoadingOverlay("Menyiapkan pertandingan baru...");
            cardLayout.show(rootContainer, SCREEN_GAME);
        } else {
            botSetupPanel.setLoading(true, "Menyiapkan arena & bot (" + teamSize + "v" + teamSize + ")...");
        }

        Thread launcher = new Thread(() -> {
            GameServer newServer = null;
            try {
                if (oldServer != null) {
                    oldServer.stopServer();
                }
                if (sessionGen.get() != myGen) return;

                GameConfig botServerCfg = ConfigLoader.load("config/game.properties");
                botServerCfg.tcpPort = 0; // Port otomatis lokal di balik layar
                botServerCfg.udpPort = 0;
                botServerCfg.roomsMode = false;
                botServerCfg.modeTimeSeconds = durationSec;

                MapData map = MapLoader.load(botServerCfg.defaultMapPath, botServerCfg);
                newServer = new GameServer(botServerCfg, map);
                newServer.startServer();

                if (!attachBotServer(myGen, newServer)) {
                    newServer.stopServer();
                    return;
                }

                // Tambahkan bot server-side langsung ke room bawaan (tanpa socket tambahan -> instan & bebas freeze!)
                Room room = newServer.getDefaultRoom();
                Team enemyTeam = chosenTeam.opposite();
                for (int i = 1; i < teamSize; i++) {
                    String err = room.addBot(chosenTeam, "Teman_" + i);
                    if (err != null) throw new IllegalStateException(err);
                }
                for (int i = 1; i <= teamSize; i++) {
                    String err = room.addBot(enemyTeam, "Lawan_" + i);
                    if (err != null) throw new IllegalStateException(err);
                }

                int localPort = newServer.getActualTcpPort();
                if (sessionGen.get() != myGen) return;
                tcpClient.connect(attemptId, "127.0.0.1", localPort, playerName);

                // Tunggu hingga WELCOME selesai diproses di EDT (myPlayerId > 0 & UDP aktif)
                for (int i = 0; i < 100 && myPlayerId < 0; i++) {
                    if (sessionGen.get() != myGen) return;
                    Thread.sleep(25L);
                }
                if (myPlayerId < 0 || sessionGen.get() != myGen) {
                    throw new IllegalStateException("Koneksi lokal timeout saat menyiapkan pertandingan.");
                }

                tcpClient.sendLine(attemptId, Protocol.TEAM + " " + chosenTeam.name());
                tcpClient.sendLine(attemptId, Protocol.READY + " 1");

                // Tunggu konfirmasi server bahwa pemain manusia sudah READY & di tim yang dipilih
                for (int attempt = 0; attempt < 60; attempt++) {
                    if (sessionGen.get() != myGen) return;
                    List<Player> humans = room.snapshotMemberPlayers();
                    if (!humans.isEmpty() && humans.get(0).ready && humans.get(0).team == chosenTeam) {
                        break;
                    }
                    Thread.sleep(25L);
                }
                if (sessionGen.get() != myGen) return;

                tcpClient.sendLine(attemptId, Protocol.START);
            } catch (Exception ex) {
                if (newServer != null && !newServer.isRunning()) newServer.stopServer();
                if (sessionGen.get() != myGen) return;
                SwingUtilities.invokeLater(() -> {
                    if (sessionGen.get() == myGen) failBotStart(ex.getMessage());
                });
            }
        }, "BotMatchLauncher-" + myGen);
        launcher.setDaemon(true);
        launcher.start();
    }

    // Hentikan sesi bot yang gagal dan pulihkan layar pengaturan agar pemain dapat mencoba lagi.
    private void failBotStart(String message) {
        openBotSetupScreen();
        gamePanel.clearLoadingOverlay();
        JOptionPane.showMessageDialog(this, message, "Permainan Gagal Dimulai", JOptionPane.ERROR_MESSAGE);
    }

    private void connectOnlineSilently() {
        // Reload config/game.properties setiap kali buka Play Online kecuali user memakai override "Atur Server"
        String host = config.serverHost;
        int port = config.tcpPort;
        udpPublicHost = config.udpPublicHost;
        udpPublicPort = config.udpPublicPort;
        if (hasCustomServerOverride) {
            host = customServerHost;
            port = customTcpPort;
            udpPublicHost = customUdpPublicHost;
            udpPublicPort = customUdpPublicPort;
        } else {
            try {
                GameConfig latest = ConfigLoader.load("config/game.properties");
                host = latest.serverHost;
                port = latest.tcpPort;
                udpPublicHost = latest.udpPublicHost;
                udpPublicPort = latest.udpPublicPort;
            } catch (Exception ignored) {
            }
        }

        final int myGen = sessionGen.get();
        final int attemptId = tcpClient.prepareConnection();
        final String targetHost = host;
        final int targetPort = port;
        this.activeServerHost = targetHost;
        this.activeTcpPort = targetPort;
        onlineLobbyPanel.setOnlineState(false, false,
                "Menghubungkan ke server " + targetHost + ":" + targetPort + "...");

        Thread connector = new Thread(() -> {
            try {
                tcpClient.connect(attemptId, targetHost, targetPort, savedPlayerName);
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    if (sessionGen.get() == myGen && sessionMode == SessionMode.ONLINE) {
                        onlineLobbyPanel.setOnlineState(
                                false, false,
                                "Server " + targetHost + ":" + targetPort
                                        + " belum aktif. Cek server / klik 'Atur Server'."
                        );
                    }
                });
            }
        }, "OnlineConnector");
        connector.setDaemon(true);
        connector.start();
    }

    public String getActiveServerHost() {
        return activeServerHost;
    }

    public int getActiveTcpPort() {
        return activeTcpPort;
    }

    public String getUdpPublicHost() {
        return udpPublicHost;
    }

    public int getUdpPublicPort() {
        return udpPublicPort;
    }

    public void applyServerOverrideAndReconnect(String host, int tcpPort, String udpHost, int udpPort) {
        this.hasCustomServerOverride = true;
        this.customServerHost = (host == null || host.trim().isEmpty()) ? "127.0.0.1" : host.trim();
        this.customTcpPort = (tcpPort > 0 && tcpPort <= 65535) ? tcpPort : 5000;
        this.customUdpPublicHost = (udpHost == null) ? "" : udpHost.trim();
        this.customUdpPublicPort = (udpPort >= 0 && udpPort <= 65535) ? udpPort : 0;
        reconnectOnlineLobby();
    }

    // Pengiriman perintah lobby dan permainan melalui TCP.
    public void sendLobbyCommand(String cmd) {
        tcpClient.sendLine(cmd);
    }

    // ---- Perintah lobby utama / room (mode online --rooms) ----
    public void createRoom() {
        tcpClient.sendLine(Protocol.ROOMCREATE);
    }

    public void joinRoom(String code) {
        tcpClient.sendLine(Protocol.ROOMJOIN + " " + code);
    }

    public void leaveRoom() {
        tcpClient.sendLine(Protocol.ROOMLEAVE);
    }

    public void invitePlayer(int playerId) {
        tcpClient.sendLine(Protocol.INVITE + " " + playerId);
    }

    // ---- Perintah manajemen Bot di dalam Room (khusus ketua room) ----
    public void addBot(Team team) {
        tcpClient.sendLine(Protocol.ADDBOT + " " + team.name());
    }

    public void removeBot(int botId) {
        tcpClient.sendLine(Protocol.REMOVEBOT + " " + botId);
    }

    public void autoBalanceBots() {
        tcpClient.sendLine(Protocol.AUTOBOT);
    }

    public void sendSurrenderVote(boolean active) {
        tcpClient.sendLine(active ? Protocol.SURRENDER : Protocol.UNSURRENDER);
    }

    public void sendChat(String text) {
        tcpClient.sendLine(Protocol.CHAT + " " + text);
    }

    public void exitMatchScreen() {
        gamePanel.stopRendering();
        if (sessionMode == SessionMode.ONLINE && tcpClient.isConnected()) {
            // Jika keluar di tengah pertandingan online, putus dan kembali ke menu utama
            showMainMenu();
        } else {
            showMainMenu();
        }
    }

    // Hapus data koneksi dan arena lama sebelum berpindah sesi.
    private void shutdownNetworkOnly() {
        waitingForBotStart = false;
        gamePanel.stopRendering();
        udpClient.stop();
        tcpClient.disconnect();
        pendingMap = null;
        syncedMap = null;
        myPlayerId = -1;
        amIRoomLeader = false;
        currentRoomCode = null;
        serverRoomsMode = false;
    }

    // Terima server lokal hanya jika peluncurnya masih berasal dari sesi aktif.
    private synchronized boolean attachBotServer(int generation, GameServer server) {
        if (sessionGen.get() != generation) return false;
        localBotServer = server;
        return true;
    }

    private synchronized GameServer detachOldBotServer() {
        GameServer old = this.localBotServer;
        this.localBotServer = null;
        return old;
    }

    private void shutdownActiveSessionAsync() {
        sessionGen.incrementAndGet();
        sessionMode = SessionMode.NONE;
        shutdownNetworkOnly();
        GameServer old = detachOldBotServer();
        if (old != null) {
            Thread stopper = new Thread(old::stopServer, "LocalServerStopper");
            stopper.setDaemon(true);
            stopper.start();
        }
    }

    private void shutdownActiveSessionSync() {
        sessionGen.incrementAndGet();
        sessionMode = SessionMode.NONE;
        shutdownNetworkOnly();
        GameServer old = detachOldBotServer();
        if (old != null) {
            old.stopServer();
        }
    }

    // PEMROSESAN PESAN SERVER DI EDT SWING
    @Override
    public void dispatch(Runnable event) {
        SwingUtilities.invokeLater(event);
    }

    @Override
    public void onTcpLine(String line) {
        handleServerLineOnEdt(line);
    }

    @Override
    public void onTcpDisconnected(String reason) {
        if (waitingForBotStart) {
            failBotStart(reason);
        } else if (sessionMode == SessionMode.ONLINE) {
            shutdownNetworkOnly();
            cardLayout.show(rootContainer, SCREEN_ONLINE_LOBBY);
            onlineLobbyPanel.setOnlineState(false, false, "Terputus dari server online.");
        } else if (sessionMode == SessionMode.VS_BOT) {
            showMainMenu();
        }
    }

    // Proses pesan TCP pada Event Dispatch Thread (EDT), yaitu thread yang mengelola komponen Swing.
    private void handleServerLineOnEdt(String line) {
        String[] parts = line.split("\\s+");
        String cmd = parts[0].toUpperCase();

        try {
            switch (cmd) {
                case Protocol.WELCOME: {
                    myPlayerId = Integer.parseInt(parts[1]);
                    myUdpToken = Integer.parseInt(parts[2]);
                    amIRoomLeader = (parts.length >= 4 && "1".equals(parts[3]));
                    serverUdpPort = (parts.length >= 5) ? Integer.parseInt(parts[4]) : config.udpPort;
                    serverRoomsMode = parts.length >= 6 && Protocol.MODE_ROOMS.equals(parts[5]);

                    // Lewat tunnel (playit.gg) port UDP publik berbeda dari port lokal server
                    String udpHost = activeServerHost;
                    int udpPort = serverUdpPort;
                    if (sessionMode == SessionMode.ONLINE && udpPublicPort > 0) {
                        udpPort = udpPublicPort;
                        if (udpPublicHost != null && !udpPublicHost.isEmpty()) udpHost = udpPublicHost;
                    }
                    udpClient.start(udpHost, udpPort, myUdpToken);
                    tcpClient.sendLine(Protocol.UDPPORT + " " + udpClient.getLocalPort());

                    if (sessionMode == SessionMode.ONLINE && serverRoomsMode) {
                        onlineLobbyPanel.setOnlineState(true, false,
                                "Terhubung — Buat room atau gabung pakai kode dari temanmu");
                        onlineLobbyPanel.setRoomsMode(true);
                        onlineLobbyPanel.updateOnlineList("", myPlayerId);
                    } else if (sessionMode == SessionMode.ONLINE) {
                        onlineLobbyPanel.setRoomsMode(false);
                        onlineLobbyPanel.setOnlineState(
                                true,
                                amIRoomLeader,
                                amIRoomLeader
                                        ? "Terhubung — Kamu Ketua Room (pastikan kedua tim seimbang & SIAP)"
                                        : "Terhubung — Pilih tim dan tekan SIAP BERMAIN"
                        );
                    }
                    break;
                }
                case Protocol.LOBBY: {
                    String payload = line.length() > 6 ? line.substring(6).trim() : "";
                    parseLobbyNamesAndLeader(payload);
                    if (sessionMode == SessionMode.ONLINE && serverRoomsMode) {
                        if (currentRoomCode != null) {
                            onlineLobbyPanel.showRoom(currentRoomCode, amIRoomLeader);
                            onlineLobbyPanel.updateRoster(payload, myPlayerId);
                        }
                    } else if (sessionMode == SessionMode.ONLINE) {
                        onlineLobbyPanel.setOnlineState(
                                true,
                                amIRoomLeader,
                                amIRoomLeader
                                        ? "Terhubung — Kamu Ketua Room (pastikan kedua tim seimbang & SIAP)"
                                        : "Terhubung — Pilih tim dan tekan SIAP BERMAIN"
                        );
                        onlineLobbyPanel.updateRoster(payload, myPlayerId);
                    }
                    break;
                }
                case Protocol.ROOM: {
                    if (sessionMode != SessionMode.ONLINE || parts.length < 2) break;
                    if ("-".equals(parts[1])) {
                        currentRoomCode = null;
                        amIRoomLeader = false;
                        onlineLobbyPanel.showMainLobby();
                        onlineLobbyPanel.clearChat();
                    } else {
                        currentRoomCode = parts[1];
                        amIRoomLeader = parts.length >= 3 && "1".equals(parts[2]);
                        onlineLobbyPanel.clearChat();
                        onlineLobbyPanel.showRoom(currentRoomCode, amIRoomLeader);
                    }
                    break;
                }
                case Protocol.ONLINE: {
                    String payload = line.length() > 7 ? line.substring(7).trim() : "";
                    onlineLobbyPanel.updateOnlineList(payload, myPlayerId);
                    break;
                }
                case Protocol.INVITEFROM: {
                    if (sessionMode != SessionMode.ONLINE || parts.length < 4) break;
                    String fromId = parts[1];
                    String fromName = parts[2];
                    String code = parts[3];
                    if (onlineLobbyPanel.isInRoom()) {
                        tcpClient.sendLine(Protocol.INVITEDECLINE + " " + fromId);
                        break;
                    }
                    int choice = JOptionPane.showOptionDialog(
                            this,
                            fromName + " mengajak kamu main di room " + code + ".",
                            "Undangan Bermain",
                            JOptionPane.YES_NO_OPTION,
                            JOptionPane.QUESTION_MESSAGE,
                            null,
                            new String[]{"Terima", "Tolak"},
                            "Terima"
                    );
                    if (choice == JOptionPane.YES_OPTION) {
                        tcpClient.sendLine(Protocol.ROOMJOIN + " " + code);
                    } else {
                        tcpClient.sendLine(Protocol.INVITEDECLINE + " " + fromId);
                    }
                    break;
                }
                case Protocol.INFO: {
                    String humanMsg = line.length() > 5 ? line.substring(5).replace('_', ' ') : "";
                    if (sessionMode == SessionMode.ONLINE) {
                        onlineLobbyPanel.appendChatMessage("Info: " + humanMsg);
                    }
                    break;
                }
                // Tunda pembentukan arena sampai CONFIG dari pertandingan ini diterima.
                case Protocol.MAPSYNC: {
                    syncedMap = null;
                    pendingMap = line.substring(Protocol.MAPSYNC.length()).trim();
                    break;
                }
                // Gunakan konfigurasi server agar ukuran dan posisi objek arena konsisten.
                case Protocol.CONFIG: {
                    syncedMap = null;
                    if (pendingMap == null) throw new IllegalStateException("MAPSYNC belum diterima");
                    Protocol.readDisplayConfig(parts, config);
                    matchModeTime = Integer.parseInt(parts[2]);
                    config.scoreWeightPrison = Integer.parseInt(parts[3]);
                    config.scoreWeightCapture = Integer.parseInt(parts[4]);
                    matchNumberT = Integer.parseInt(parts[5]);
                    matchTeamSize = Integer.parseInt(parts[6]);
                    syncedMap = MapLoader.decodeCompact(pendingMap, config);
                    pendingMap = null;
                    break;
                }
                // Reset penyaring UDP dan mulai render menggunakan arena yang sudah disinkronkan.
                case Protocol.START: {
                    waitingForBotStart = false;
                    botSetupPanel.setLoading(false, "");
                    gamePanel.clearLoadingOverlay();
                    if (syncedMap == null) throw new IllegalStateException("Data arena belum lengkap");
                    udpClient.resetSnapshotsForNewMatch(Integer.parseInt(parts[2]));
                    MapData m = syncedMap;
                    syncedMap = null;
                    gamePanel.startLiveMatch(
                            m, udpClient, myPlayerId, myTeam,
                            matchModeTime, matchNumberT, matchTeamSize, lobbyNames
                    );
                    cardLayout.show(rootContainer, SCREEN_GAME);
                    gamePanel.requestFocusInWindow();
                    break;
                }
                case Protocol.TIME: {
                    gamePanel.updateTimeAndScore(Integer.parseInt(parts[1]), null, null);
                    break;
                }
                case Protocol.SCORE: {
                    gamePanel.updateTimeAndScore(null, Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
                    break;
                }
                case Protocol.EVENT: {
                    handleGameEvent(parts);
                    break;
                }
                case Protocol.CHATFROM: {
                    String sender = parts.length >= 2 ? parts[1] : "Pemain";
                    String msg = line.substring(Math.min(line.length(),
                            Protocol.CHATFROM.length() + 1 + sender.length())).trim();
                    onlineLobbyPanel.appendChatMessage(sender + ": " + msg);
                    gamePanel.pushFeed(sender + ": " + msg);
                    break;
                }
                case Protocol.END: {
                    String res = parts[1];
                    String reason = parts[2];
                    int sz = Integer.parseInt(parts[3]);
                    int sx = Integer.parseInt(parts[4]);
                    gamePanel.updateTimeAndScore(null, sz, sx);
                    handleMatchEndedDialog(res, reason, sz, sx);
                    break;
                }
                case Protocol.ERR: {
                    String humanMsg = line.substring(4).replace('_', ' ');
                    if (waitingForBotStart) {
                        failBotStart(humanMsg);
                        break;
                    }
                    if (sessionMode == SessionMode.ONLINE && myPlayerId < 0) {
                        shutdownNetworkOnly();
                        onlineLobbyPanel.setOnlineState(false, false, humanMsg);
                        break;
                    }
                    if (sessionMode == SessionMode.ONLINE) {
                        onlineLobbyPanel.appendChatMessage("Info: " + humanMsg);
                    }
                    gamePanel.pushFeed(humanMsg);
                    break;
                }
                default:
                    break;
            }
        } catch (Exception ex) {
            if (Protocol.WELCOME.equals(cmd) || Protocol.MAPSYNC.equals(cmd)
                    || Protocol.CONFIG.equals(cmd) || Protocol.START.equals(cmd)) {
                showMainMenu();
                JOptionPane.showMessageDialog(this, cmd + " gagal: " + ex.getMessage(),
                        "Gagal menyiapkan sesi", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void parseLobbyNamesAndLeader(String payload) {
        lobbyNames.clear();
        if (payload.isEmpty()) return;
        for (String item : payload.split(";")) {
            String[] f = item.split(":");
            if (f.length >= 4) {
                int id = Integer.parseInt(f[0]);
                lobbyNames.put(id, f[1]);
                if (id == myPlayerId) {
                    myTeam = "X".equalsIgnoreCase(f[2]) ? Team.X : Team.Z;
                    if (f.length >= 5) {
                        amIRoomLeader = "H".equals(f[4]);
                    }
                }
            }
        }
    }

    private void handleGameEvent(String[] parts) {
        if (parts.length < 2) return;
        String sub = parts[1];
        if (Protocol.EVT_CAPTURE.equals(sub) && parts.length >= 4) {
            int capId = Integer.parseInt(parts[2]);
            int vicId = Integer.parseInt(parts[3]);
            gamePanel.pushFeed(lobbyNames.getOrDefault(capId, "P" + capId)
                    + " menangkap " + lobbyNames.getOrDefault(vicId, "P" + vicId) + "!");
        } else if (Protocol.EVT_FREE.equals(sub) && parts.length >= 3) {
            String[] ids = parts[2].split(",");
            StringBuilder names = new StringBuilder();
            for (int i = 0; i < ids.length; i++) {
                if (i > 0) names.append(", ");
                names.append(lobbyNames.getOrDefault(Integer.parseInt(ids[i]), "P" + ids[i]));
            }
            gamePanel.pushFeed(names + " berhasil dibebaskan!");
        } else if (Protocol.EVT_SURRENDERVOTE.equals(sub) && parts.length >= 5) {
            Team t = Team.valueOf(parts[2]);
            int v = Integer.parseInt(parts[3]);
            int need = Integer.parseInt(parts[4]);
            gamePanel.updateSurrenderStatus(t, v, need);
        }
    }

    private void handleMatchEndedDialog(String res, String reason, int sz, int sx) {
        gamePanel.stopRendering();

        String title = Protocol.RES_WIN_Z.equals(res) ? "TIM BIRU MENANG!"
                : (Protocol.RES_WIN_X.equals(res) ? "TIM MERAH MENANG!" : "PERTANDINGAN SERI!");
        String reasonDesc = Protocol.REASON_TOUCH.equals(reason) ? "Berhasil menyentuh Pohon Benteng lawan!"
                : (Protocol.REASON_SURRENDER.equals(reason) ? "Tim lawan memilih menyerah."
                        : "Waktu habis — penentuan lewat skor akhir.");

        String summary = reasonDesc
                + "\n\nSkor Akhir:"
                + "\n• Tim Biru : " + sz
                + "\n• Tim Merah : " + sx;

        if (sessionMode == SessionMode.VS_BOT) {
            int choice = JOptionPane.showOptionDialog(
                    this,
                    summary + "\n\nIngin bermain lagi?",
                    title,
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.INFORMATION_MESSAGE,
                    null,
                    new String[]{"Main Lagi", "Menu Utama"},
                    "Main Lagi"
            );
            if (choice == JOptionPane.YES_OPTION) {
                launchBotMatch(savedPlayerName, lastBotTeam, lastBotTeamSize, lastBotDurationSec, true);
            } else {
                showMainMenu();
            }
        } else {
            JOptionPane.showMessageDialog(this, summary, title, JOptionPane.INFORMATION_MESSAGE);
            cardLayout.show(rootContainer, SCREEN_ONLINE_LOBBY);
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }
            GameConfig cfg;
            try {
                cfg = ConfigLoader.load("config/game.properties");
            } catch (Exception e) {
                cfg = new GameConfig();
            }
            GameClient client = new GameClient(cfg);
            client.setVisible(true);
        });
    }
}
