package benteng.server;

import benteng.common.Player;
import benteng.common.Team;
import java.net.InetSocketAddress;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/**
 * Modul 4 (Sinkronisasi): Mengelola daftar klien aktif dengan aturan urutan kunci tetap
 * untuk mencegah deadlock (Bagian 9.4 Rancangan Teknis):
 *   1) lobbyLock  ->  2) registryLock  ->  3) inputLock
 *
 * Operasi pengiriman jaringan TIDAK pernah dilakukan di dalam blok synchronized:
 * daftar handler disalin terlebih dahulu, kunci dilepas, lalu pesan dikirim.
 */
public class ClientRegistry {
    private final Object lobbyLock = new Object();
    private final Object registryLock = new Object();
    private final SecureRandom tokenRng = new SecureRandom();

    private final List<ClientHandler> handlers = new ArrayList<>();
    private int nextPlayerId = 1;

    public Object getLobbyLock() {
        return lobbyLock;
    }

    public Object getRegistryLock() {
        return registryLock;
    }

    public Player registerNewPlayer(ClientHandler handler, String playerName) {
        synchronized (lobbyLock) {
            synchronized (registryLock) {
                int id = nextPlayerId++;
                // Seimbangkan tim awal secara otomatis
                int countZ = 0, countX = 0;
                for (ClientHandler h : handlers) {
                    Player p = h.getPlayer();
                    if (p != null) {
                        if (p.team == Team.Z) countZ++;
                        else countX++;
                    }
                }
                Team initialTeam = (countZ <= countX) ? Team.Z : Team.X;
                Player p = new Player(id, playerName, initialTeam);
                p.udpToken = generateUniqueTokenLocked();
                handlers.add(handler);
                return p;
            }
        }
    }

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

    public void removeHandler(ClientHandler handler, boolean matchInProgress) {
        synchronized (lobbyLock) {
            synchronized (registryLock) {
                handlers.remove(handler);
                Player p = handler.getPlayer();
                if (p != null && matchInProgress) {
                    // Saat pertandingan berlangsung, pemain tetap di GameState (arah 0, tidak mengubah N/T)
                    p.connected = false;
                    p.dirX = 0;
                    p.dirY = 0;
                    p.sprintHeld = false;
                }
            }
        }
    }

    public boolean isHost(ClientHandler handler) {
        synchronized (registryLock) {
            for (ClientHandler h : handlers) {
                if (h.getPlayer() != null) {
                    return h == handler;
                }
            }
            return false;
        }
    }

    public Player findPlayerByToken(int token) {
        synchronized (registryLock) {
            for (ClientHandler h : handlers) {
                Player p = h.getPlayer();
                if (p != null && p.udpToken == token) {
                    return p;
                }
            }
            return null;
        }
    }

    public void updateUdpAddress(int token, InetSocketAddress addr) {
        synchronized (registryLock) {
            for (ClientHandler h : handlers) {
                Player p = h.getPlayer();
                if (p != null && p.udpToken == token) {
                    p.udpAddr = addr;
                    return;
                }
            }
        }
    }

    public List<ClientHandler> snapshotHandlers() {
        synchronized (registryLock) {
            return new ArrayList<>(handlers);
        }
    }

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

    public String buildLobbyStatusLine() {
        List<ClientHandler> copy;
        synchronized (registryLock) {
            copy = new ArrayList<>(handlers);
        }
        StringBuilder sb = new StringBuilder("LOBBY ");
        boolean first = true;
        for (int i = 0; i < copy.size(); i++) {
            Player p = copy.get(i).getPlayer();
            if (p == null) continue;
            if (!first) sb.append(';');
            first = false;
            boolean hostFlag = (i == 0);
            sb.append(p.id).append(':')
              .append(p.name).append(':')
              .append(p.team.name()).append(':')
              .append(p.ready ? '1' : '0').append(':')
              .append(hostFlag ? 'H' : 'P');
        }
        return sb.toString();
    }

    public void broadcastTcp(String line) {
        List<ClientHandler> copy = snapshotHandlers();
        for (ClientHandler h : copy) {
            h.enqueueSend(line);
        }
    }
}
