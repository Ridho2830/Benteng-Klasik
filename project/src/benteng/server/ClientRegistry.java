package benteng.server;

import benteng.common.Player;
import benteng.common.Team;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/**
 * Modul 4 (Sinkronisasi): daftar SEMUA klien yang terhubung ke server, baik yang masih
 * di lobby utama maupun yang sudah masuk room.
 *
 * Urutan kunci tetap untuk mencegah deadlock (Bagian 9.4 Rancangan Teknis, diperluas):
 *   GameServer.roomsLock -> Room.roomLock -> registryLock -> InputQueue.inputLock
 *
 * Operasi pengiriman jaringan TIDAK pernah dilakukan di dalam blok synchronized:
 * daftar handler disalin terlebih dahulu, kunci dilepas, lalu pesan dikirim.
 */
public class ClientRegistry {
    private final Object registryLock = new Object();
    private final SecureRandom tokenRng = new SecureRandom();

    private final List<ClientHandler> handlers = new ArrayList<>();
    private int nextPlayerId = 1;

    public Object getRegistryLock() {
        return registryLock;
    }

    /** Mendaftarkan pemain baru. Tim final ditentukan Room saat pemain masuk room. */
    public Player registerNewPlayer(ClientHandler handler, String playerName) {
        synchronized (registryLock) {
            int id = nextPlayerId++;
            Player p = new Player(id, playerName, Team.Z);
            p.udpToken = generateUniqueTokenLocked();
            handlers.add(handler);
            return p;
        }
    }

    /** Membuat entitas pemain Bot yang dikelola server di dalam suatu Room (tanpa socket). */
    public Player createBotPlayer(String botName, Team team) {
        synchronized (registryLock) {
            int id = nextPlayerId++;
            Player p = new Player(id, botName, team);
            p.isBot = true;
            p.ready = true;
            p.connected = true;
            return p;
        }
    }

    // Token membedakan pemain pada jalur UDP. Method ini dipanggil saat kunci registry dipegang.
    private int generateUniqueTokenLocked() {
        while (true) {
            int candidate = tokenRng.nextInt();
            if (candidate == 0) continue;
            boolean clash = false;
            for (ClientHandler h : handlers) {
                Player p = h.getPlayer();
                if (p != null && p.udpToken == candidate) {
                    clash = true;
                    break;
                }
            }
            if (!clash) return candidate;
        }
    }

    public void removeHandler(ClientHandler handler) {
        synchronized (registryLock) {
            handlers.remove(handler);
        }
    }

    public ClientHandler findHandlerByToken(int token) {
        synchronized (registryLock) {
            for (ClientHandler h : handlers) {
                Player p = h.getPlayer();
                if (p != null && p.udpToken == token) {
                    return h;
                }
            }
            return null;
        }
    }

    public ClientHandler findHandlerById(int playerId) {
        synchronized (registryLock) {
            for (ClientHandler h : handlers) {
                Player p = h.getPlayer();
                if (p != null && p.id == playerId) {
                    return h;
                }
            }
            return null;
        }
    }

    public Player findPlayerByToken(int token) {
        ClientHandler h = findHandlerByToken(token);
        return h == null ? null : h.getPlayer();
    }

    // Salin daftar handler agar dapat digunakan setelah kunci registry dilepas.
    public List<ClientHandler> snapshotHandlers() {
        synchronized (registryLock) {
            return new ArrayList<>(handlers);
        }
    }

    /** Semua pemain yang terdaftar (dipakai Play vs Bot untuk mengecek kesiapan bot). */
    public List<Player> snapshotLobbyPlayers() {
        synchronized (registryLock) {
            List<Player> list = new ArrayList<>();
            for (ClientHandler h : handlers) {
                if (h.getPlayer() != null) {
                    list.add(h.getPlayer());
                }
            }
            return list;
        }
    }

    /**
     * Daftar pemain online untuk lobby utama: ONLINE id:nama:status;...
     * Status L = di lobby utama (bisa diundang), R = di room menunggu, M = sedang bertanding.
     */
    public String buildOnlineLine() {
        StringBuilder sb = new StringBuilder("ONLINE ");
        boolean first = true;
        for (ClientHandler h : snapshotHandlers()) {
            Player p = h.getPlayer();
            if (p == null) continue;
            Room r = h.getRoom();
            char status = (r == null) ? 'L' : (r.isMatchInProgress() ? 'M' : 'R');
            if (!first) sb.append(';');
            first = false;
            sb.append(p.id).append(':').append(p.name).append(':').append(status);
        }
        return sb.toString();
    }

    public void broadcastTcp(String line) {
        for (ClientHandler h : snapshotHandlers()) {
            h.enqueueSend(line);
        }
    }

    /** Kirim hanya ke pemain yang masih di lobby utama (belum masuk room). */
    public void broadcastTcpToMainLobby(String line) {
        for (ClientHandler h : snapshotHandlers()) {
            if (h.getPlayer() != null && h.getRoom() == null) {
                h.enqueueSend(line);
            }
        }
    }
}
