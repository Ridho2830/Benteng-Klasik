package benteng.client;

import benteng.common.Protocol;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;

/**
 * Modul 5 (Socket TCP - Klien):
 * Menghubungkan klien ke GameServer, mengirim perintah lobby/chat/menyerah lewat PrintWriter auto-flush,
 * dan menjalankan thread pembaca Scanner terpisah agar EDT Swing tidak pernah membeku (Bagian 10.6).
 */
public class TcpClient {
    public interface Listener {
        void onTcpLine(String line);

        void onTcpDisconnected(String reason);
    }

    private Socket socket;
    private PrintWriter out;
    private Thread readerThread;
    private volatile boolean connected = false;
    private volatile boolean closing = false;
    private final Listener listener;

    public TcpClient(Listener listener) {
        this.listener = listener;
    }

    public boolean isConnected() {
        return connected;
    }

    public void connect(String host, int port, String playerName) throws IOException {
        disconnect();
        closing = false;

        socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), 5000);
        socket.setTcpNoDelay(true);
        out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
        connected = true;

        readerThread = new Thread(this::readLoop, "TcpClientReader");
        readerThread.setDaemon(true);
        readerThread.start();

        sendLine(Protocol.HELLO + " " + sanitizeName(playerName));
    }

    private void readLoop() {
        try (Scanner in = new Scanner(socket.getInputStream(), StandardCharsets.UTF_8.name())) {
            while (connected && in.hasNextLine()) {
                String line = in.nextLine().trim();
                if (line.isEmpty()) continue;
                if (Protocol.BYE.equalsIgnoreCase(line)) {
                    break;
                }
                if (listener != null) {
                    listener.onTcpLine(line);
                }
            }
        } catch (Exception e) {
            if (!closing && listener != null) {
                listener.onTcpDisconnected("Koneksi TCP terputus: " + e.getMessage());
            }
        } finally {
            boolean notify = connected && !closing;
            connected = false;
            try { if (socket != null) socket.close(); } catch (IOException ignored) {}
            if (notify && listener != null) {
                listener.onTcpDisconnected("Server menutup koneksi.");
            }
        }
    }

    public synchronized void sendLine(String line) {
        if (!connected || out == null || line == null) return;
        out.println(line);
    }

    public synchronized void disconnect() {
        closing = true;
        if (connected && out != null) {
            try {
                out.println(Protocol.BYE);
            } catch (Exception ignored) {
            }
        }
        connected = false;
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
        }
        socket = null;
        out = null;
    }

    private static String sanitizeName(String raw) {
        if (raw == null) return "Siswa";
        String c = raw.trim().replaceAll("[^a-zA-Z0-9_-]", "");
        if (c.isEmpty()) c = "Siswa";
        return c.length() > 16 ? c.substring(0, 16) : c;
    }
}
