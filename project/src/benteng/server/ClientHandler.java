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
    private Thread writerThread;

    public ClientHandler(Socket socket, GameServer server, int seq) {
        super("ClientHandler-" + seq);
        this.socket = socket;
        this.server = server;
    }

    public Player getPlayer() {
        return player;
    }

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
                handleCommand(line);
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

    private void handleCommand(String line) {
        String[] parts = line.split("\\s+");
        String cmd = parts[0].toUpperCase();

        if (player == null && !Protocol.HELLO.equals(cmd)) {
            enqueueSend(Protocol.ERR + " Kirim_HELLO_terlebih_dahulu");
            return;
        }

        switch (cmd) {
            case Protocol.HELLO: {
                if (player != null) {
                    enqueueSend(Protocol.ERR + " Sudah_terdaftar");
                    return;
                }
                if (server.isMatchInProgress()) {
                    enqueueSend(Protocol.ERR + " Pertandingan_sedang_berlangsung");
                    return;
                }
                if (parts.length < 2) {
                    enqueueSend(Protocol.ERR + " Format_HELLO_<nama>");
                    return;
                }
                String cleanName = sanitizeName(parts[1]);
                player = server.getRegistry().registerNewPlayer(this, cleanName);
                setName("ClientHandler-P" + player.id + "-" + cleanName);
                boolean isHost = server.getRegistry().isHost(this);
                enqueueSend(Protocol.WELCOME + " " + player.id + " " + player.udpToken
                        + " " + (isHost ? "1" : "0") + " " + server.getActualUdpPort());
                server.broadcastLobbyUpdate();
                break;
            }
            case Protocol.UDPPORT: {
                if (parts.length < 2) {
                    enqueueSend(Protocol.ERR + " Format_UDPPORT_<port>");
                    return;
                }
                try {
                    int port = Integer.parseInt(parts[1]);
                    if (port <= 0 || port > 65535) throw new NumberFormatException();
                    player.udpAddr = new InetSocketAddress(socket.getInetAddress(), port);
                    enqueueSend(Protocol.OK);
                } catch (NumberFormatException ex) {
                    enqueueSend(Protocol.ERR + " Port_UDP_tidak_valid");
                }
                break;
            }
            case Protocol.TEAM: {
                if (server.isMatchInProgress()) {
                    enqueueSend(Protocol.ERR + " Tidak_bisa_pindah_tim_saat_pertandingan");
                    return;
                }
                if (parts.length < 2) {
                    enqueueSend(Protocol.ERR + " Format_TEAM_<Z|X>");
                    return;
                }
                try {
                    Team t = Team.valueOf(parts[1].toUpperCase());
                    synchronized (server.getRegistry().getLobbyLock()) {
                        player.team = t;
                        player.ready = false;
                    }
                    server.broadcastLobbyUpdate();
                } catch (IllegalArgumentException ex) {
                    enqueueSend(Protocol.ERR + " Tim_harus_Z_atau_X");
                }
                break;
            }
            case Protocol.READY: {
                if (server.isMatchInProgress()) {
                    enqueueSend(Protocol.ERR + " Pertandingan_sudah_dimulai");
                    return;
                }
                synchronized (server.getRegistry().getLobbyLock()) {
                    if (parts.length >= 2) {
                        player.ready = "1".equals(parts[1]) || "TRUE".equalsIgnoreCase(parts[1]);
                    } else {
                        player.ready = !player.ready;
                    }
                }
                server.broadcastLobbyUpdate();
                break;
            }
            case Protocol.START: {
                if (!server.getRegistry().isHost(this)) {
                    enqueueSend(Protocol.ERR + " Hanya_host_yang_boleh_START");
                    return;
                }
                String err = server.tryStartMatchFromLobby();
                if (err != null) {
                    enqueueSend(Protocol.ERR + " " + err);
                }
                break;
            }
            case Protocol.SURRENDER: {
                if (!server.isMatchInProgress()) {
                    enqueueSend(Protocol.ERR + " Pertandingan_belum_mulai");
                    return;
                }
                server.getInputQueue().add(InputQueue.Command.surrender(player.id, true));
                break;
            }
            case Protocol.UNSURRENDER: {
                if (!server.isMatchInProgress()) {
                    enqueueSend(Protocol.ERR + " Pertandingan_belum_mulai");
                    return;
                }
                server.getInputQueue().add(InputQueue.Command.surrender(player.id, false));
                break;
            }
            case Protocol.CHAT: {
                String msg = line.length() > 5 ? line.substring(5).trim() : "";
                if (!msg.isEmpty()) {
                    server.getRegistry().broadcastTcp(Protocol.CHATFROM + " " + player.name + " " + msg);
                }
                break;
            }
            default:
                enqueueSend(Protocol.ERR + " Perintah_tidak_dikenal_" + cmd);
                break;
        }
    }

    private static String sanitizeName(String raw) {
        String cleaned = raw.replaceAll("[^a-zA-Z0-9_-]", "");
        if (cleaned.isEmpty()) cleaned = "Pemain";
        if (cleaned.length() > 16) cleaned = cleaned.substring(0, 16);
        return cleaned;
    }
}
