package benteng.server;

import benteng.common.GameConfig;
import benteng.common.MapData;
import benteng.common.Player;
import benteng.common.Protocol;
import benteng.io.ConfigLoader;
import benteng.io.MapLoader;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.ServerSocket;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Server utama Benteng Klasik (Modul 3, 4, 5, & 6).
 *
 * Dua mode:
 *  - SINGLE (bawaan, dipakai Play vs Bot & LAN lama): semua pemain otomatis masuk satu room.
 *  - ROOMS  (--rooms, untuk server online publik): pemain masuk lobby utama dulu, lalu
 *    membuat room / gabung lewat kode / diundang. Tiap room bertanding paralel.
 */
public class GameServer {
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // tanpa O/0/I/1
    private static final int CODE_LENGTH = 5;

    private final GameConfig config;
    private volatile MapData activeMap;

    private final ClientRegistry registry = new ClientRegistry();
    private final Object roomsLock = new Object();
    private final List<ClientHandler> connections = new ArrayList<>();
    private final Map<String, Room> rooms = new LinkedHashMap<>();
    private final SecureRandom codeRng = new SecureRandom();
    private Room defaultRoom; // hanya mode SINGLE

    private ServerSocket tcpServerSocket;
    private DatagramSocket udpSocket;
    private TcpAcceptor tcpAcceptor;
    private UdpReceiver udpReceiver;
    private TimeBroadcaster timeBroadcaster;

    private volatile boolean running = false;

    public GameServer(GameConfig config, MapData map) {
        this.config = config;
        this.activeMap = map;
    }

    public GameConfig getConfig() {
        return config;
    }

    public boolean isRoomsMode() {
        return config.roomsMode;
    }

    public MapData getActiveMap() {
        return activeMap;
    }

    public void setActiveMap(MapData map) {
        if (!isMatchInProgress() && map != null) {
            this.activeMap = map;
        }
    }

    public ClientRegistry getRegistry() {
        return registry;
    }

    public boolean isRunning() {
        return running;
    }

    /** true jika ada room mana pun yang sedang bertanding. */
    public boolean isMatchInProgress() {
        for (Room r : snapshotRooms()) {
            if (r.isMatchInProgress()) return true;
        }
        return false;
    }

    public int getActualTcpPort() {
        return tcpServerSocket != null ? tcpServerSocket.getLocalPort() : config.tcpPort;
    }

    public int getActualUdpPort() {
        return udpSocket != null ? udpSocket.getLocalPort() : config.udpPort;
    }

    // Buka port TCP dan UDP, lalu jalankan thread penerima dan penyiar waktu.
    public void startServer() throws IOException {
        if (running) return;
        tcpServerSocket = new ServerSocket(config.tcpPort);
        udpSocket = new DatagramSocket(config.udpPort);
        running = true;

        if (!config.roomsMode) {
            defaultRoom = new Room("MAIN", this, config, udpSocket);
            synchronized (roomsLock) {
                rooms.put(defaultRoom.getCode(), defaultRoom);
            }
        }

        tcpAcceptor = new TcpAcceptor(tcpServerSocket, this);
        udpReceiver = new UdpReceiver(udpSocket, this);
        timeBroadcaster = new TimeBroadcaster(this);

        tcpAcceptor.start();
        udpReceiver.start();
        timeBroadcaster.start();

        logServer("Server aktif (" + (config.roomsMode ? "mode ROOM online" : "mode SINGLE") + ") -> TCP port "
                + getActualTcpPort() + ", UDP port " + getActualUdpPort()
                + " | " + MapLoader.summarize(activeMap));
    }

    // Catat socket sejak diterima agar koneksi sebelum HELLO juga dapat ditutup.
    boolean trackConnection(ClientHandler handler) {
        synchronized (connections) {
            if (!running) return false;
            connections.add(handler);
            return true;
        }
    }

    // Ambil daftar koneksi di bawah kunci sebelum menutup socket dan thread.
    public void stopServer() {
        List<ClientHandler> open;
        synchronized (connections) {
            running = false;
            open = new ArrayList<>(connections);
        }

        // Tutup socket terlebih dahulu agar accept() dan receive() yang blocking segera keluar (Bagian 8.3)
        try {
            if (tcpServerSocket != null) tcpServerSocket.close();
        } catch (IOException ignored) {
        }
        if (udpSocket != null) udpSocket.close();

        for (Room r : snapshotRooms()) {
            r.close();
        }
        for (ClientHandler ch : open) {
            ch.closeConnection();
        }

        // join() thread pekerja non-daemon dengan batas waktu (Modul 3 Bagian 8.3)
        joinQuietly(tcpAcceptor, 1000L);
        joinQuietly(udpReceiver, 1000L);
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

    // MANAJEMEN ROOM
    public List<Room> snapshotRooms() {
        synchronized (roomsLock) {
            return new ArrayList<>(rooms.values());
        }
    }

    public Room findRoom(String code) {
        if (code == null) return null;
        synchronized (roomsLock) {
            return rooms.get(code.trim().toUpperCase());
        }
    }

    public Room getDefaultRoom() {
        return defaultRoom;
    }

    /** Membuat room baru dengan kode unik dan memasukkan pembuatnya sebagai ketua. */
    public Room createRoomFor(ClientHandler creator) {
        Room room;
        synchronized (roomsLock) {
            String code;
            do {
                StringBuilder sb = new StringBuilder(CODE_LENGTH);
                for (int i = 0; i < CODE_LENGTH; i++) {
                    sb.append(CODE_ALPHABET.charAt(codeRng.nextInt(CODE_ALPHABET.length())));
                }
                code = sb.toString();
            } while (rooms.containsKey(code));
            room = new Room(code, this, config, udpSocket);
            rooms.put(code, room);
        }
        room.addMember(creator);
        room.log("Dibuat oleh " + creator.getPlayer().name);
        return room;
    }

    /** Hapus room kosong (mode ROOMS). Room bawaan mode SINGLE tidak pernah dihapus. */
    public void removeRoomIfEmpty(Room room) {
        if (room == null || room == defaultRoom) return;
        boolean removed = false;
        synchronized (roomsLock) {
            if (room.memberCount() == 0 && !room.isMatchInProgress() && rooms.get(room.getCode()) == room) {
                rooms.remove(room.getCode());
                removed = true;
            }
        }
        if (removed) {
            room.close();
            room.log("Ditutup (kosong)");
        }
    }

    /**
     * Mengeluarkan pemain dari room-nya, lalu memperbarui roster room & daftar online.
     * Jika room kosong dan tidak sedang bertanding, room dihapus.
     */
    public boolean leaveRoom(ClientHandler handler, boolean disconnected) {
        Room room = handler.getRoom();
        if (room == null || !room.removeMember(handler, disconnected)) return false;
        if (room.memberCount() == 0) {
            // MAIN dipakai lagi sesudah loop lama berhenti.
            if (room != defaultRoom) {
                synchronized (roomsLock) {
                    rooms.remove(room.getCode(), room);
                }
                room.close();
            }
        } else {
            room.broadcastLobbyUpdate();
        }
        return true;
    }

    // KONEKSI KLIEN
    public void onClientDisconnected(ClientHandler handler) {
        Player p = handler.getPlayer();
        synchronized (connections) {
            connections.remove(handler);
        }
        leaveRoom(handler, true);
        registry.removeHandler(handler);
        if (p != null) {
            logServer("Klien keluar/terputus: " + p.name + " (id=" + p.id + ")");
            broadcastOnlineList();
        }
    }

    /** Daftar pemain online dikirim ke semua klien (hanya mode ROOMS). */
    public void broadcastOnlineList() {
        if (!config.roomsMode || !running) return;
        registry.broadcastTcp(registry.buildOnlineLine());
    }

    public void sendOnlineList(ClientHandler to) {
        if (!config.roomsMode) return;
        to.enqueueSend(registry.buildOnlineLine());
    }

    /** Pesan chat dari pemain yang belum masuk room diteruskan ke lobby utama. */
    public void broadcastMainLobbyChat(String senderName, String msg) {
        registry.broadcastTcpToMainLobby(Protocol.CHATFROM + " " + senderName + " " + msg);
    }

    public void logServer(String msg) {
        System.out.println("[" + Thread.currentThread().getName() + "] [SERVER] " + msg);
    }

    /**
     * Pemakaian:
     *   java -cp bin benteng.server.GameServer [tcpPort] [udpPort] [map] [durasiDetik] [--rooms]
     * Tambahkan --rooms untuk server online (lobby utama + room + undangan).
     */
    public static void main(String[] args) {
        try {
            GameConfig cfg = ConfigLoader.load("config/game.properties");
            List<String> positional = new ArrayList<>();
            for (String a : args) {
                if ("--rooms".equalsIgnoreCase(a)) cfg.roomsMode = true;
                else positional.add(a);
            }
            if (positional.size() >= 1) cfg.tcpPort = Integer.parseInt(positional.get(0));
            if (positional.size() >= 2) cfg.udpPort = Integer.parseInt(positional.get(1));
            if (positional.size() >= 3) cfg.defaultMapPath = positional.get(2);
            if (positional.size() >= 4) cfg.modeTimeSeconds = Integer.parseInt(positional.get(3));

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
