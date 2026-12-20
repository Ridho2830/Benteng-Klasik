package benteng.client;

import benteng.common.PacketCodec;
import benteng.common.Snapshot;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;

/**
 * Modul 6 (Socket UDP - Klien):
 * - Melakukan handshake ack manual (mengirim HELLO UDP berisi token tiap 500 ms sampai snapshot pertama tiba).
 * - Mengirim paket INPUT arah gerak & status sprint 30 kali per detik dengan nomor urut naik.
 * - Menerima paket SNAPSHOT dari server, membuang paket terlambat/duplikat berdasarkan snapSeq,
 *   dan menyimpannya ke referensi volatile latestSnapshot untuk digambar oleh EDT Swing.
 */
public class UdpClient {
    private DatagramSocket socket;
    private InetSocketAddress serverAddr;
    private int token;
    private final InputState inputState;
    private final int inputRateHz;
    private final Object sendLock = new Object();
    private int inputSeq = 0;

    private volatile boolean running = false;
    // Referensi volatile membuat snapshot terbaru terlihat oleh EDT yang menggambar arena.
    private volatile Snapshot latestSnapshot = null;
    private volatile int lastSnapSeq = -1;
    private int activeMatch;
    private volatile long lastSnapshotTimeMs = 0L;

    private Thread receiverThread;
    private Thread senderThread;

    public UdpClient(InputState inputState, int inputRateHz) {
        this.inputState = inputState;
        this.inputRateHz = Math.max(10, inputRateHz);
    }

    public void start(String serverHost, int serverUdpPort, int token) throws IOException {
        stop();
        this.token = token;
        this.serverAddr = new InetSocketAddress(InetAddress.getByName(serverHost), serverUdpPort);
        this.socket = new DatagramSocket();
        resetSnapshotsForNewMatch(0);
        synchronized (sendLock) {
            this.inputSeq = 0;
        }
        this.running = true;
        this.inputState.setOnChangeListener(this::sendInputImmediately);

        receiverThread = new Thread(this::receiveLoop, "UdpClientReceiver");
        receiverThread.setDaemon(true);
        receiverThread.start();

        senderThread = new Thread(this::sendLoop, "UdpInputSender");
        senderThread.setDaemon(true);
        senderThread.start();
    }

    public int getLocalPort() {
        return socket != null ? socket.getLocalPort() : -1;
    }

    public Snapshot getLatestSnapshot() {
        return latestSnapshot;
    }

    public long getMillisSinceLastSnapshot() {
        long t = lastSnapshotTimeMs;
        return t == 0L ? Long.MAX_VALUE : (System.currentTimeMillis() - t);
    }

    // Reset identitas laga, urutan paket, dan waktu tunggu dalam satu bagian kritis.
    public synchronized void resetSnapshotsForNewMatch(int matchId) {
        activeMatch = matchId;
        latestSnapshot = null;
        lastSnapSeq = -1;
        lastSnapshotTimeMs = System.currentTimeMillis();
    }

    // Periksa endpoint, identitas laga, dan urutan sebelum menerbitkan snapshot.
    private void receiveLoop() {
        byte[] buf = new byte[1024];
        DatagramPacket in = new DatagramPacket(buf, buf.length);

        while (running && socket != null && !socket.isClosed()) {
            try {
                in.setLength(buf.length); // Reset panjang buffer penuh sebelum receive berikutnya!
                socket.receive(in);
                if (!serverAddr.equals(in.getSocketAddress())) continue;
                Snapshot snap = PacketCodec.decodeSnapshot(in.getData(), in.getLength());
                synchronized (this) {
                    if (activeMatch == 0 || snap.matchId != activeMatch || snap.snapSeq <= lastSnapSeq) continue;
                    lastSnapSeq = snap.snapSeq;
                    lastSnapshotTimeMs = System.currentTimeMillis();
                    latestSnapshot = snap;
                }
            } catch (IOException e) {
                if (!running) break;
            }
        }
    }

    /**
     * Kirim paket INPUT segera begitu tombol gerak/sprint berubah (event-driven),
     * memotong jeda tunggu interval heartbeat agar kontrol terasa instan.
     */
    public void sendInputImmediately() {
        if (!running) return;
        sendCurrentInputPacket();
    }

    // Kunci pengiriman menjaga nomor urut saat heartbeat dan perubahan tombol terjadi bersamaan.
    private void sendCurrentInputPacket() {
        DatagramSocket sock = this.socket;
        InetSocketAddress addr = this.serverAddr;
        if (!running || sock == null || sock.isClosed() || addr == null) return;
        synchronized (sendLock) {
            if (!running || sock.isClosed()) return;
            try {
                byte[] inputBytes = PacketCodec.encodeInput(
                        token,
                        ++inputSeq,
                        inputState.getDirX(),
                        inputState.getDirY(),
                        inputState.isSprintHeld()
                );
                sock.send(new DatagramPacket(inputBytes, inputBytes.length, addr));
            } catch (IOException ignored) {
            }
        }
    }

    private void sendLoop() {
        long intervalMs = Math.max(10L, 1000L / inputRateHz);
        long lastHelloMs = 0L;

        while (running && socket != null && !socket.isClosed()) {
            try {
                long now = System.currentTimeMillis();
                // Bagian 11.2: Ack manual - kirim HELLO UDP tiap 500 ms sampai snapshot pertama tiba
                if (latestSnapshot == null && (now - lastHelloMs >= 500L)) {
                    byte[] helloBytes = PacketCodec.encodeHello(token);
                    synchronized (sendLock) {
                        if (socket != null && !socket.isClosed()) {
                            socket.send(new DatagramPacket(helloBytes, helloBytes.length, serverAddr));
                        }
                    }
                    lastHelloMs = now;
                }

                // Kirim heartbeat paket INPUT arah gerak + hold-to-sprint
                sendCurrentInputPacket();

                Thread.sleep(intervalMs);
            } catch (InterruptedException ie) {
                break;
            } catch (IOException ignored) {
                if (!running) break;
            }
        }
    }

    // Tutup socket untuk membebaskan receive() yang menunggu, lalu tunggu thread pekerja.
    public void stop() {
        running = false;
        inputState.setOnChangeListener(null);
        if (senderThread != null) senderThread.interrupt();
        if (socket != null) {
            socket.close();
        }
        if (receiverThread != null && receiverThread != Thread.currentThread()) {
            try {
                receiverThread.join(500L);
            } catch (InterruptedException ignored) {
            }
        }
        if (senderThread != null && senderThread != Thread.currentThread()) {
            try {
                senderThread.join(500L);
            } catch (InterruptedException ignored) {
            }
        }
        socket = null;
    }
}
