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

        default void dispatch(Runnable event) {
            event.run();
        }
    }

    private Socket socket;
    private PrintWriter out;
    private Thread readerThread;
    private volatile boolean connected = false;
    private volatile boolean closing = false;
    // Nomor generasi membedakan koneksi aktif dari permintaan yang sudah dibatalkan.
    private volatile int connectionGen = 0;
    private final Listener listener;

    public TcpClient(Listener listener) {
        this.listener = listener;
    }

    public boolean isConnected() {
        return connected;
    }

    // Tetapkan nomor sesi sebelum thread koneksi dijalankan.
    public synchronized int prepareConnection() {
        disconnect();
        return connectionGen;
    }

    public void connect(String host, int port, String playerName) throws IOException {
        connect(prepareConnection(), host, port, playerName);
    }

    public void connect(int myGen, String host, int port, String playerName) throws IOException {
        if (myGen != connectionGen) return;
        Socket newSocket = new Socket();
        try {
            newSocket.connect(new InetSocketAddress(host, port), 5000);
            newSocket.setTcpNoDelay(true);
            PrintWriter newOut = new PrintWriter(
                    new OutputStreamWriter(newSocket.getOutputStream(), StandardCharsets.UTF_8), true);
            synchronized (this) {
                if (myGen != connectionGen) {
                    newSocket.close();
                    return;
                }
                closing = false;
                socket = newSocket;
                out = newOut;
                connected = true;
                readerThread = new Thread(() -> readLoop(newSocket, myGen), "TcpClientReader-" + myGen);
                readerThread.setDaemon(true);
                readerThread.start();
            }
            newOut.println(Protocol.HELLO + " " + sanitizeName(playerName));
        } catch (IOException e) {
            newSocket.close();
            throw e;
        }
    }

    // Pembacaan TCP dapat menunggu data, sehingga berjalan pada thread tersendiri.
    private void readLoop(Socket mySocket, int myGen) {
        String reason = "Server menutup koneksi.";
        try (Scanner in = new Scanner(mySocket.getInputStream(), StandardCharsets.UTF_8.name())) {
            while (connected && !mySocket.isClosed() && in.hasNextLine()) {
                synchronized (this) {
                    if (connectionGen != myGen) return;
                }
                String line = in.nextLine().trim();
                if (line.isEmpty()) continue;
                if (Protocol.BYE.equalsIgnoreCase(line)) {
                    break;
                }
                if (listener != null) {
                    // Periksa generasi ketika callback dijalankan, termasuk callback yang tertunda di EDT.
                    listener.dispatch(() -> {
                        if (connectionGen == myGen) listener.onTcpLine(line);
                    });
                }
            }
        } catch (Exception e) {
            reason = "Koneksi TCP terputus: " + e.getMessage();
        } finally {
            boolean notify = false;
            synchronized (this) {
                if (connectionGen == myGen) {
                    notify = connected && !closing;
                    connected = false;
                    if (socket == mySocket) {
                        socket = null;
                        out = null;
                    }
                }
            }
            try {
                mySocket.close();
            } catch (IOException ignored) {
            }
            if (notify && listener != null) {
                final String message = reason;
                listener.dispatch(() -> {
                    if (connectionGen == myGen) listener.onTcpDisconnected(message);
                });
            }
        }
    }

    // Perintah dari peluncur lama tidak boleh dikirim melalui koneksi baru.
    public synchronized void sendLine(int generation, String line) {
        if (generation == connectionGen) sendLine(line);
    }

    public synchronized void sendLine(String line) {
        if (!connected || out == null || line == null) return;
        out.println(line);
    }

    public synchronized void disconnect() {
        connectionGen++;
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
