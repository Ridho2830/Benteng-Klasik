package benteng.server;

import benteng.common.Player;
import benteng.common.Protocol;
import benteng.common.Team;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.NoSuchElementException;
import java.util.Scanner;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Modul 3 (Thread - extends Thread) & Modul 5 (Socket TCP):
 * Menangani komunikasi TCP satu klien menggunakan Scanner (baca baris) dan PrintWriter auto-flush.
 * Dilengkapi antrean kirim per klien berkapasitas 500 pesan (Bagian 10.5) agar GameLoop tidak pernah
 * terhambat oleh klien yang jaringannya lambat.
 */
public class ClientHandler extends Thread {
    private static final int OUTBOUND_QUEUE_LIMIT = 500;

    private final Socket socket;
    private final GameServer server;
    private final LinkedBlockingQueue<String> outboundQueue = new LinkedBlockingQueue<>(OUTBOUND_QUEUE_LIMIT);

    private volatile boolean active = true;
    private volatile Player player;
    private volatile Room room; // null = masih di lobby utama (mode ROOMS)
    private Thread writerThread;

    public ClientHandler(Socket socket, GameServer server, int seq) {
        super("ClientHandler-" + seq);
        this.socket = socket;
        this.server = server;
    }

    public Player getPlayer() {
        return player;
    }

    public Room getRoom() {
        return room;
    }

    void setRoom(Room room) {
        this.room = room;
    }

    // Masukkan pesan ke antrean tanpa menunggu klien membacanya.
    public void enqueueSend(String line) {
        if (!active || line == null) return;
        if (!outboundQueue.offer(line)) {
            // Antrean penuh (> 500 pesan): klien dianggap macet dan diputus (Bagian 10.5)
            closeConnection();
        }
    }

    public void closeConnection() {
        active = false;
        if (writerThread != null) {
            writerThread.interrupt();
        }
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    @Override
    public void run() {
        try (Scanner in = new Scanner(socket.getInputStream(), StandardCharsets.UTF_8.name());
                PrintWriter out = new PrintWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)) {

            startWriterLoop(out);

            while (active && server.isRunning() && in.hasNextLine()) {
                String line = in.nextLine();
                if (line.length() > Protocol.MAX_LINE_LENGTH) {
                    enqueueSend(Protocol.ERR + " Baris_terlalu_panjang");
                    continue;
                }
                line = line.trim();
                if (line.isEmpty()) continue;

                if (Protocol.BYE.equalsIgnoreCase(line)) {
                    out.println(Protocol.BYE);
                    break;
                }
                handleCommand(line, out);
            }
        } catch (NoSuchElementException ignored) {
            // Klien putus tiba-tiba tanpa BYE (Bagian 10.2)
        } catch (IOException e) {
            if (active && server.isRunning()) {
                server.logServer("Koneksi TCP klien terputus: " + e.getMessage());
            }
        } finally {
            active = false;
            if (writerThread != null) {
                writerThread.interrupt();
            }
            server.onClientDisconnected(this);
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    // Pisahkan pengiriman TCP dari pembacaan agar pesan game loop dapat diproses melalui antrean.
    private void startWriterLoop(PrintWriter out) {
        writerThread = new Thread(() -> {
            try {
                while (active && !Thread.currentThread().isInterrupted()) {
                    String msg = outboundQueue.take();
                    out.println(msg);
                    if (out.checkError()) {
                        closeConnection();
                        break;
                    }
                }
            } catch (InterruptedException ignored) {
            }
        }, getName() + "-Writer");
        writerThread.setDaemon(true);
        writerThread.start();
    }

    // Pisahkan perintah berdasarkan kata pertama sesuai konstanta Protocol.
    private void handleCommand(String line, PrintWriter out) {
        String[] parts = line.split("\\s+");
        String cmd = parts[0].toUpperCase();

        if (player == null && !Protocol.HELLO.equals(cmd)) {
            enqueueSend(Protocol.ERR + " Kirim_HELLO_terlebih_dahulu");
            return;
        }

        switch (cmd) {
            case Protocol.HELLO:
                handleHello(parts, out);
                break;
            case Protocol.RENAME:
                handleRename(parts);
                break;
            case Protocol.UDPPORT:
                handleUdpPort(parts);
                break;
            case Protocol.ONLINE:
                server.sendOnlineList(this);
                break;

            // ---------------- Perintah room (mode --rooms) ----------------
            case Protocol.ROOMCREATE:
                handleRoomCreate();
                break;
            case Protocol.ROOMJOIN:
                handleRoomJoin(parts);
                break;
            case Protocol.ROOMLEAVE:
                handleRoomLeave();
                break;
            case Protocol.INVITE:
                handleInvite(parts);
                break;
            case Protocol.INVITEDECLINE:
                handleInviteDecline(parts);
                break;

            // ---------------- Perintah di dalam room ----------------
            case Protocol.TEAM: {
                Room r = requireRoom();
                if (r == null) return;
                if (parts.length < 2) {
                    enqueueSend(Protocol.ERR + " Format_TEAM_<Z|X>");
                    return;
                }
                Team t;
                try {
                    t = Team.valueOf(parts[1].toUpperCase());
                } catch (IllegalArgumentException ex) {
                    enqueueSend(Protocol.ERR + " Tim_harus_Z_atau_X");
                    return;
                }
                String err = r.setTeam(this, t);
                if (err != null) {
                    enqueueSend(Protocol.ERR + " " + err);
                    return;
                }
                r.broadcastLobbyUpdate();
                break;
            }
            case Protocol.READY: {
                Room r = requireRoom();
                if (r == null) return;
                Boolean value = null;
                if (parts.length >= 2) {
                    value = "1".equals(parts[1]) || "TRUE".equalsIgnoreCase(parts[1]);
                }
                String err = r.setReady(this, value);
                if (err != null) {
                    enqueueSend(Protocol.ERR + " " + err);
                    return;
                }
                r.broadcastLobbyUpdate();
                break;
            }
            case Protocol.START: {
                Room r = requireRoom();
                if (r == null) return;
                if (!r.isLeader(this)) {
                    enqueueSend(Protocol.ERR + " Hanya_ketua_room_yang_boleh_START");
                    return;
                }
                String err = r.tryStartMatch();
                if (err != null) {
                    enqueueSend(Protocol.ERR + " " + err);
                }
                break;
            }
            case Protocol.ADDBOT: {
                Room r = requireRoom();
                if (r == null) return;
                if (!r.isLeader(this)) {
                    enqueueSend(Protocol.ERR + " Hanya_ketua_room_yang_boleh_menambah_bot");
                    return;
                }
                if (parts.length < 2) {
                    enqueueSend(Protocol.ERR + " Format_ADDBOT_<Z|X>");
                    return;
                }
                Team t;
                try {
                    t = Team.valueOf(parts[1].toUpperCase());
                } catch (IllegalArgumentException ex) {
                    enqueueSend(Protocol.ERR + " Tim_harus_Z_atau_X");
                    return;
                }
                String err = r.addBot(t);
                if (err != null) {
                    enqueueSend(Protocol.ERR + " " + err);
                    return;
                }
                r.broadcastLobbyUpdate();
                break;
            }
            case Protocol.REMOVEBOT: {
                Room r = requireRoom();
                if (r == null) return;
                if (!r.isLeader(this)) {
                    enqueueSend(Protocol.ERR + " Hanya_ketua_room_yang_boleh_menghapus_bot");
                    return;
                }
                int botId;
                try {
                    botId = Integer.parseInt(parts.length >= 2 ? parts[1] : "");
                } catch (NumberFormatException ex) {
                    enqueueSend(Protocol.ERR + " Format_REMOVEBOT_<idBot>");
                    return;
                }
                String err = r.removeBot(botId);
                if (err != null) {
                    enqueueSend(Protocol.ERR + " " + err);
                    return;
                }
                r.broadcastLobbyUpdate();
                break;
            }
            case Protocol.AUTOBOT: {
                Room r = requireRoom();
                if (r == null) return;
                if (!r.isLeader(this)) {
                    enqueueSend(Protocol.ERR + " Hanya_ketua_room_yang_boleh_menambah_bot");
                    return;
                }
                String err = r.autoBalanceWithBots();
                if (err != null) {
                    enqueueSend(Protocol.ERR + " " + err);
                    return;
                }
                r.broadcastLobbyUpdate();
                break;
            }
            case Protocol.SURRENDER:
            case Protocol.UNSURRENDER: {
                Room r = room;
                if (r == null || !r.isMatchInProgress()) {
                    enqueueSend(Protocol.ERR + " Pertandingan_belum_mulai");
                    return;
                }
                r.getInputQueue().add(InputQueue.Command.surrender(player.id, Protocol.SURRENDER.equals(cmd)));
                break;
            }
            case Protocol.CHAT: {
                String msg = line.length() > 5 ? line.substring(5).trim() : "";
                if (msg.isEmpty()) return;
                Room r = room;
                if (r != null) {
                    r.broadcastTcp(Protocol.CHATFROM + " " + player.name + " " + msg);
                } else {
                    server.broadcastMainLobbyChat(player.name, msg);
                }
                break;
            }
            default:
                enqueueSend(Protocol.ERR + " Perintah_tidak_dikenal_" + cmd);
                break;
        }
    }

    private Room requireRoom() {
        Room r = room;
        if (r == null) {
            enqueueSend(Protocol.ERR + " Kamu_belum_masuk_room");
        }
        return r;
    }

    // Daftarkan pemain dan kirim token untuk mengenali pengirim paket UDP.
    private void handleHello(String[] parts, PrintWriter out) {
        if (player != null) {
            enqueueSend(Protocol.ERR + " Sudah_terdaftar");
            return;
        }
        if (!server.isRoomsMode() && server.isMatchInProgress()) {
            out.println(Protocol.ERR + " Pertandingan_sedang_berlangsung");
            active = false;
            return;
        }
        if (parts.length < 2) {
            enqueueSend(Protocol.ERR + " Format_HELLO_<nama>");
            return;
        }
        String cleanName = sanitizeName(parts[1]);
        player = server.getRegistry().registerNewPlayer(this, cleanName);
        setName("ClientHandler-P" + player.id + "-" + cleanName);

        if (server.isRoomsMode()) {
            // Mode online: masuk lobby utama dulu, belum punya room
            enqueueSend(Protocol.WELCOME + " " + player.id + " " + player.udpToken
                    + " 0 " + server.getActualUdpPort() + " " + Protocol.MODE_ROOMS);
            server.broadcastOnlineList();
        } else {
            // Mode SINGLE (LAN lama / Play vs Bot): langsung masuk room bawaan
            Room def = server.getDefaultRoom();
            String err = def.addMember(this);
            if (err != null) {
                out.println(Protocol.ERR + " " + err);
                active = false;
                return;
            }
            boolean isLeader = def.isLeader(this);
            enqueueSend(Protocol.WELCOME + " " + player.id + " " + player.udpToken
                    + " " + (isLeader ? "1" : "0") + " " + server.getActualUdpPort() + " " + Protocol.MODE_SINGLE);
            def.broadcastLobbyUpdate();
        }
    }

    private void handleRename(String[] parts) {
        if (parts.length < 2) {
            enqueueSend(Protocol.ERR + " Format_RENAME_<namaBaru>");
            return;
        }
        Room r = room;
        if (r != null && r.isMatchInProgress()) {
            enqueueSend(Protocol.ERR + " Tidak_bisa_ganti_nama_saat_pertandingan");
            return;
        }
        String cleanName = sanitizeName(parts[1]);
        player.name = cleanName;
        setName("ClientHandler-P" + player.id + "-" + cleanName);
        if (r != null) {
            r.broadcastLobbyUpdate();
        }
        server.broadcastOnlineList();
        enqueueSend(Protocol.INFO + " Nama_diubah_menjadi_" + cleanName);
    }

    private void handleUdpPort(String[] parts) {
        if (parts.length < 2) {
            enqueueSend(Protocol.ERR + " Format_UDPPORT_<port>");
            return;
        }
        try {
            int port = Integer.parseInt(parts[1]);
            if (port <= 0 || port > 65535) throw new NumberFormatException();
            // Hanya tebakan awal (LAN). Jika HELLO UDP sudah tiba, alamat asli dari paket
            // (bisa alamat NAT/tunnel) jangan ditimpa dengan IP lokal klien.
            if (player.udpAddr == null) {
                player.udpAddr = new InetSocketAddress(socket.getInetAddress(), port);
            }
            enqueueSend(Protocol.OK);
        } catch (NumberFormatException ex) {
            enqueueSend(Protocol.ERR + " Port_UDP_tidak_valid");
        }
    }

    private boolean requireRoomsMode() {
        if (!server.isRoomsMode()) {
            enqueueSend(Protocol.ERR + " Server_ini_tidak_memakai_mode_room");
            return false;
        }
        return true;
    }

    private void handleRoomCreate() {
        if (!requireRoomsMode()) return;
        if (room != null) {
            enqueueSend(Protocol.ERR + " Keluar_dari_room_sekarang_dulu");
            return;
        }
        Room r = server.createRoomFor(this);
        enqueueSend(Protocol.ROOM + " " + r.getCode() + " 1");
        r.broadcastLobbyUpdate();
        server.broadcastOnlineList();
    }

    private void handleRoomJoin(String[] parts) {
        if (!requireRoomsMode()) return;
        if (parts.length < 2) {
            enqueueSend(Protocol.ERR + " Format_ROOMJOIN_<kode>");
            return;
        }
        if (room != null) {
            enqueueSend(Protocol.ERR + " Keluar_dari_room_sekarang_dulu");
            return;
        }
        Room r = server.findRoom(parts[1]);
        if (r == null) {
            enqueueSend(Protocol.ERR + " Kode_room_tidak_ditemukan");
            return;
        }
        String err = r.addMember(this);
        if (err != null) {
            enqueueSend(Protocol.ERR + " " + err);
            return;
        }
        enqueueSend(Protocol.ROOM + " " + r.getCode() + " " + (r.isLeader(this) ? "1" : "0"));
        r.broadcastTcp(Protocol.INFO + " " + player.name + "_masuk_room");
        r.broadcastLobbyUpdate();
        server.broadcastOnlineList();
    }

    private void handleRoomLeave() {
        if (!requireRoomsMode()) return;
        Room r = room;
        if (r == null) {
            enqueueSend(Protocol.ERR + " Kamu_belum_masuk_room");
            return;
        }
        if (!server.leaveRoom(this, false)) {
            enqueueSend(Protocol.ERR + " Tidak_bisa_keluar_room_saat_pertandingan");
            return;
        }
        enqueueSend(Protocol.ROOM + " -");
        r.broadcastTcp(Protocol.INFO + " " + player.name + "_keluar_room");
        server.broadcastOnlineList();
    }

    private void handleInvite(String[] parts) {
        if (!requireRoomsMode()) return;
        Room r = requireRoom();
        if (r == null) return;
        if (r.isMatchInProgress()) {
            enqueueSend(Protocol.ERR + " Tidak_bisa_mengundang_saat_pertandingan");
            return;
        }
        int targetId;
        try {
            targetId = Integer.parseInt(parts.length >= 2 ? parts[1] : "");
        } catch (NumberFormatException ex) {
            enqueueSend(Protocol.ERR + " Format_INVITE_<idPemain>");
            return;
        }
        if (targetId == player.id) {
            enqueueSend(Protocol.ERR + " Tidak_bisa_mengundang_diri_sendiri");
            return;
        }
        ClientHandler target = server.getRegistry().findHandlerById(targetId);
        if (target == null || target.getPlayer() == null) {
            enqueueSend(Protocol.ERR + " Pemain_sudah_tidak_online");
            return;
        }
        if (target.getRoom() != null) {
            enqueueSend(Protocol.ERR + " " + target.getPlayer().name + "_sudah_ada_di_room_lain");
            return;
        }
        target.enqueueSend(Protocol.INVITEFROM + " " + player.id + " " + player.name + " " + r.getCode());
        enqueueSend(Protocol.INFO + " Undangan_terkirim_ke_" + target.getPlayer().name);
    }

    private void handleInviteDecline(String[] parts) {
        if (!requireRoomsMode()) return;
        try {
            int inviterId = Integer.parseInt(parts.length >= 2 ? parts[1] : "");
            ClientHandler inviter = server.getRegistry().findHandlerById(inviterId);
            if (inviter != null) {
                inviter.enqueueSend(Protocol.INFO + " " + player.name + "_menolak_undangan");
            }
        } catch (NumberFormatException ignored) {
        }
    }

    private static String sanitizeName(String raw) {
        String cleaned = raw.replaceAll("[^a-zA-Z0-9_-]", "");
        if (cleaned.isEmpty()) cleaned = "Pemain";
        if (cleaned.length() > 16) cleaned = cleaned.substring(0, 16);
        return cleaned;
    }
}
