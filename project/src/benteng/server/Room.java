package benteng.server;

import benteng.common.GameConfig;
import benteng.common.MapData;
import benteng.common.Player;
import benteng.common.Protocol;
import benteng.common.Team;
import benteng.io.MapLoader;

import java.net.DatagramSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Satu room = satu ruang tunggu + satu pertandingan (Modul 3 & 4).
 *
 * Setiap room punya GameState, GameLoop, InputQueue, dan penghitung tick sendiri,
 * sehingga beberapa pertandingan bisa berjalan paralel di satu server tanpa saling
 * mengganggu. Prinsip D4 tetap: hanya thread GameLoop milik room yang mengubah
 * GameState room tersebut.
 *
 * Urutan kunci (Modul 4, mencegah deadlock):
 *   GameServer.roomsLock -> Room.roomLock -> ClientRegistry.registryLock -> InputQueue.inputLock
 * Pengiriman TCP selalu dilakukan di luar blok synchronized (daftar anggota disalin dulu).
 */
public class Room {
    public static final int MAX_MEMBERS = 10; // kapasitas uji MVP: 5v5
    private static final AtomicInteger NEXT_MATCH = new AtomicInteger();

    private final String code;
    private final GameServer server;
    private final GameConfig config;
    private final DatagramSocket udpSocket;

    private final Object roomLock = new Object();
    private final List<ClientHandler> members = new ArrayList<>(); // indeks 0 = ketua room
    private final List<Player> bots = new ArrayList<>();           // bot yang dikelola server
    private int botSeq = 0;

    private final InputQueue inputQueue = new InputQueue();
    private final AtomicLong tickCounter = new AtomicLong(0L);
    private final AtomicInteger latestScoreZ = new AtomicInteger(0);
    private final AtomicInteger latestScoreX = new AtomicInteger(0);

    private volatile boolean matchInProgress = false;
    private volatile boolean closed = false;
    private GameLoop currentLoop;
    private Thread currentLoopThread;

    public Room(String code, GameServer server, GameConfig config, DatagramSocket udpSocket) {
        this.code = code;
        this.server = server;
        this.config = config;
        this.udpSocket = udpSocket;
    }

    public String getCode() {
        return code;
    }

    public GameConfig getConfig() {
        return config;
    }

    public InputQueue getInputQueue() {
        return inputQueue;
    }

    public AtomicLong getTickCounter() {
        return tickCounter;
    }

    public int getLatestScoreZ() {
        return latestScoreZ.get();
    }

    public int getLatestScoreX() {
        return latestScoreX.get();
    }

    public boolean isMatchInProgress() {
        return matchInProgress;
    }

    public boolean isRunning() {
        return server.isRunning() && !closed;
    }

    public void log(String msg) {
        server.logServer("[Room " + code + "] " + msg);
    }

    // KEANGGOTAAN

    /** @return null jika berhasil, atau alasan penolakan (format kata_dengan_garis_bawah). */
    public String addMember(ClientHandler handler) {
        Player p = handler.getPlayer();
        if (p == null) return "Kirim_HELLO_terlebih_dahulu";
        synchronized (roomLock) {
            if (closed) return "Room_sudah_ditutup";
            if (matchInProgress) return "Room_sedang_bertanding";
            if (members.contains(handler)) return null;
            if (members.size() + bots.size() >= MAX_MEMBERS) {
                return "Room_penuh_(maks_" + MAX_MEMBERS + "_pemain)";
            }

            // Seimbangkan tim otomatis saat masuk (hitung manusia + bot)
            int countZ = 0, countX = 0;
            for (ClientHandler h : members) {
                Player m = h.getPlayer();
                if (m == null) continue;
                if (m.team == Team.Z) countZ++;
                else countX++;
            }
            for (Player b : bots) {
                if (b.team == Team.Z) countZ++;
                else countX++;
            }
            p.team = (countZ <= countX) ? Team.Z : Team.X;
            p.ready = false;
            p.connected = true;
            p.dirX = 0;
            p.dirY = 0;
            p.sprintHeld = false;
            members.add(handler);
            handler.setRoom(this);
        }
        return null;
    }

    /**
     * Mengeluarkan anggota. Jika pertandingan sedang berjalan, pemain tetap ada di GameState
     * (arah 0, tidak mengubah N/T, tetap dihitung untuk ambang menyerah) sesuai usul Q1.
     *
     * @return false bila keluar sukarela ditolak karena pertandingan sudah mulai.
     */
    public boolean removeMember(ClientHandler handler, boolean disconnected) {
        synchronized (roomLock) {
            if (matchInProgress && !disconnected) return false;
            if (!members.remove(handler)) return false;
            handler.setRoom(null);
            Player p = handler.getPlayer();
            if (matchInProgress) {
                p.connected = false; // GameLoop menetralkan arah setelah drain.
            } else {
                p.ready = false;
            }
            if (members.isEmpty()) {
                bots.clear();
                if (server.isRoomsMode()) closed = true;
                if (currentLoop != null) currentLoop.stopLoop();
            }
            return true;
        }
    }

    // Periksa room dan status laga di bawah kunci yang sama sebelum memasukkan input.
    public void queueMove(ClientHandler handler, byte dx, byte dy, boolean sprint) {
        synchronized (roomLock) {
            if (matchInProgress && !closed && handler.getRoom() == this) {
                inputQueue.add(InputQueue.Command.move(handler.getPlayer().id, dx, dy, sprint));
            }
        }
    }

    public boolean isLeader(ClientHandler handler) {
        synchronized (roomLock) {
            return !members.isEmpty() && members.get(0) == handler;
        }
    }

    public int memberCount() {
        synchronized (roomLock) {
            return members.size();
        }
    }

    public List<ClientHandler> snapshotMembers() {
        synchronized (roomLock) {
            return new ArrayList<>(members);
        }
    }

    public List<Player> snapshotMemberPlayers() {
        List<Player> list = new ArrayList<>();
        for (ClientHandler h : snapshotMembers()) {
            if (h.getPlayer() != null) list.add(h.getPlayer());
        }
        return list;
    }

    /** Mengubah tim/ready di bawah roomLock agar tidak bentrok dengan START. */
    public String setTeam(ClientHandler handler, Team team) {
        synchronized (roomLock) {
            if (matchInProgress) return "Tidak_bisa_pindah_tim_saat_pertandingan";
            Player p = handler.getPlayer();
            p.team = team;
            p.ready = false;
            return null;
        }
    }

    public String setReady(ClientHandler handler, Boolean value) {
        synchronized (roomLock) {
            if (matchInProgress) return "Pertandingan_sudah_dimulai";
            Player p = handler.getPlayer();
            p.ready = (value != null) ? value : !p.ready;
            return null;
        }
    }

    // SIARAN TCP KE ANGGOTA ROOM
    public void broadcastTcp(String line) {
        for (ClientHandler h : snapshotMembers()) {
            h.enqueueSend(line);
        }
    }

    /** Menambah 1 bot yang dikelola server ke tim Z atau X (maksimal total 10 pemain / 5v5). */
    public String addBot(Team team) {
        return addBot(team, null);
    }

    /** Menambah 1 bot dengan nama kustom opsional (dipakai juga oleh mode Play vs Bot). */
    public String addBot(Team team, String customName) {
        synchronized (roomLock) {
            if (closed) return "Room_sudah_ditutup";
            if (matchInProgress) return "Tidak_bisa_ubah_bot_saat_pertandingan";
            if (members.size() + bots.size() >= MAX_MEMBERS) {
                return "Room_penuh_(maks_" + MAX_MEMBERS + "_pemain)";
            }
            int seq = ++botSeq;
            String name = (customName != null && !customName.trim().isEmpty())
                    ? customName.trim()
                    : ("Bot_" + team.name() + seq);
            Player bot = server.getRegistry().createBotPlayer(name, team);
            bots.add(bot);
            return null;
        }
    }

    /** Menghapus 1 bot berdasarkan ID pemainnya. */
    public String removeBot(int botId) {
        synchronized (roomLock) {
            if (closed) return "Room_sudah_ditutup";
            if (matchInProgress) return "Tidak_bisa_ubah_bot_saat_pertandingan";
            for (int i = 0; i < bots.size(); i++) {
                if (bots.get(i).id == botId) {
                    bots.remove(i);
                    return null;
                }
            }
            return "Bot_tidak_ditemukan";
        }
    }

    /**
     * Otomatis menambah bot secukupnya ke tim yang lebih sedikit agar jumlah tim Z dan X seimbang
     * (misal 3 pemain 2v1 -> tambah 1 bot jadi 2v2; 1 pemain sendiri -> tambah 1 bot lawan jadi 1v1).
     */
    public String autoBalanceWithBots() {
        synchronized (roomLock) {
            if (closed) return "Room_sudah_ditutup";
            if (matchInProgress) return "Tidak_bisa_ubah_bot_saat_pertandingan";
            int countZ = 0, countX = 0;
            for (ClientHandler h : members) {
                Player p = h.getPlayer();
                if (p == null) continue;
                if (p.team == Team.Z) countZ++;
                else countX++;
            }
            for (Player b : bots) {
                if (b.team == Team.Z) countZ++;
                else countX++;
            }
            int total = countZ + countX;
            if (total == 0) return "Room_kosong";
            if (countZ == countX) {
                return "Tim_sudah_seimbang_(" + countZ + "v" + countX + ")";
            }
            int diff = Math.abs(countZ - countX);
            if (total + diff > MAX_MEMBERS) {
                return "Tidak_cukup_slot_untuk_menyeimbangkan_tim_(maks_" + MAX_MEMBERS + "_pemain)";
            }
            Team targetTeam = (countZ < countX) ? Team.Z : Team.X;
            for (int i = 0; i < diff; i++) {
                String name = "Bot_" + targetTeam.name() + (++botSeq);
                bots.add(server.getRegistry().createBotPlayer(name, targetTeam));
            }
            return null;
        }
    }

    public List<Player> snapshotBots() {
        synchronized (roomLock) {
            return new ArrayList<>(bots);
        }
    }

    // Susun satu baris LOBBY untuk memperbarui tampilan anggota.
    public String buildLobbyStatusLine() {
        List<ClientHandler> copyMembers;
        List<Player> copyBots;
        synchronized (roomLock) {
            copyMembers = new ArrayList<>(members);
            copyBots = new ArrayList<>(bots);
        }
        StringBuilder sb = new StringBuilder(Protocol.LOBBY).append(' ');
        boolean first = true;
        for (int i = 0; i < copyMembers.size(); i++) {
            Player p = copyMembers.get(i).getPlayer();
            if (p == null) continue;
            if (!first) sb.append(';');
            first = false;
            sb.append(p.id).append(':')
                .append(p.name).append(':')
                .append(p.team.name()).append(':')
                .append(p.ready ? '1' : '0').append(':')
                .append(i == 0 ? 'H' : 'P');
        }
        for (Player b : copyBots) {
            if (!first) sb.append(';');
            first = false;
            sb.append(b.id).append(':')
                .append(b.name).append(':')
                .append(b.team.name()).append(':')
                .append('1').append(':')
                .append('B');
        }
        return sb.toString();
    }

    public void broadcastLobbyUpdate() {
        broadcastTcp(buildLobbyStatusLine());
    }

    // MULAI & SELESAI PERTANDINGAN

    /**
     * Memvalidasi syarat START (Bagian 10.3 Rancangan Teknis) lalu menjalankan GameLoop room ini.
     * @return null jika berhasil, atau alasan penolakan.
     */
    public String tryStartMatch() {
        List<Player> matchPlayers;
        MapData map = server.getActiveMap();
        synchronized (roomLock) {
            if (matchInProgress) return "Pertandingan_sedang_berjalan";
            if (closed) return "Room_sudah_ditutup";

            List<Player> lobby = new ArrayList<>();
            for (ClientHandler h : members) {
                if (h.getPlayer() != null) lobby.add(h.getPlayer());
            }
            for (Player b : bots) {
                b.ready = true;
                b.connected = true;
                b.dirX = 0;
                b.dirY = 0;
                b.sprintHeld = false;
                lobby.add(b);
            }
            if (lobby.size() < 2) return "Minimal_2_pemain_diperlukan";

            int countZ = 0, countX = 0;
            for (Player p : lobby) {
                if (!p.ready) return "Semua_pemain_harus_READY_(" + p.name + "_belum_siap)";
                if (p.team == Team.Z) countZ++;
                else countX++;
            }
            if (countZ == 0 || countX == 0) return "Kedua_tim_Z_dan_X_harus_terisi";
            if (countZ != countX) {
                return "Jumlah_pemain_Tim_Z_(" + countZ + ")_dan_Tim_X_(" + countX + ")_harus_sama";
            }

            // Tetapkan daftar peserta dan tandai pertandingan aktif di bawah kunci room.
            matchPlayers = lobby;
            matchInProgress = true;
            inputQueue.clear();
        }

        GameState state = new GameState(config, map);
        state.players.addAll(matchPlayers);
        try {
            state.initializeMatch();
        } catch (IllegalStateException mapInvalid) {
            synchronized (roomLock) {
                matchInProgress = false;
            }
            log("START ditolak: " + mapInvalid.getMessage());
            return "Map_tidak_valid_untuk_" + matchPlayers.size() + "_pemain_(penjara_terlalu_kecil)";
        }

        broadcastTcp(Protocol.MAPSYNC + " " + MapLoader.encodeCompact(map));
        broadcastTcp(Protocol.CONFIG + " " + map.name + " "
                + config.modeTimeSeconds + " "
                + config.scoreWeightPrison + " "
                + config.scoreWeightCapture + " "
                + state.numberT + " "
                + state.maxTeamSize + " " + Protocol.displayConfig(config));
        // Identitas baru memungkinkan klien membedakan snapshot dari laga sebelumnya.
        int matchId = NEXT_MATCH.incrementAndGet();
        broadcastTcp(Protocol.START + " 0 " + matchId);

        RuleEngine engine = new RuleEngine(state, inputQueue);
        UdpBroadcaster broadcaster = new UdpBroadcaster(udpSocket, matchId);
        synchronized (roomLock) {
            if (members.isEmpty() || closed) {
                matchInProgress = false;
                inputQueue.clear();
                return "Room_kosong";
            }
            currentLoop = new GameLoop(this, state, engine, broadcaster, tickCounter, latestScoreZ, latestScoreX);
            currentLoopThread = new Thread(currentLoop, "GameLoop-" + code);
            currentLoopThread.start();
        }
        log("Pertandingan dimulai (" + state.teamSizeZ + "v" + state.teamSizeX + ", T=" + state.numberT + ")");
        server.broadcastOnlineList();
        return null;
    }

    /** Dipanggil thread GameLoop room ini saat pertandingan selesai. */
    public void onMatchLoopFinished() {
        synchronized (roomLock) {
            matchInProgress = false;
            inputQueue.clear();
            currentLoop = null;
            currentLoopThread = null;
            for (ClientHandler h : members) {
                Player p = h.getPlayer();
                if (p == null) continue;
                p.ready = false;
                p.dirX = 0;
                p.dirY = 0;
                p.sprintHeld = false;
                p.connected = true;
            }
            for (Player b : bots) {
                b.ready = true;
                b.dirX = 0;
                b.dirY = 0;
                b.sprintHeld = false;
                b.connected = true;
            }
        }
        broadcastLobbyUpdate();
        server.broadcastOnlineList();
        server.removeRoomIfEmpty(this);
    }

    /** Menutup room: hentikan GameLoop (jika ada) dan tunggu sebentar (Modul 3 join). */
    public void close() {
        GameLoop loop;
        Thread t;
        synchronized (roomLock) {
            closed = true;
            loop = currentLoop;
            t = currentLoopThread;
        }
        if (loop != null) loop.stopLoop();
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
            try {
                t.join(1500L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
