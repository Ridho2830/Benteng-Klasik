package benteng.server;

import benteng.common.PacketCodec;
import benteng.common.Player;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;

/**
 * Modul 3 (Thread - extends Thread) & Modul 6 (Socket UDP):
 * Menerima paket HELLO UDP (ack pendaftaran alamat) dan INPUT arah gerak + sprint dari klien.
 * Selalu mereset panjang DatagramPacket ke ukuran buffer penuh sebelum receive() berikutnya
 * untuk menghindari jebakan pemotongan paket di Java (Bagian 11.3 Rancangan Teknis).
 */
public class UdpReceiver extends Thread {
    private final DatagramSocket socket;
    private final GameServer server;

    public UdpReceiver(DatagramSocket socket, GameServer server) {
        super("UdpReceiver");
        this.socket = socket;
        this.server = server;
    }

    @Override
    public void run() {
        byte[] buf = new byte[512];
        DatagramPacket inPacket = new DatagramPacket(buf, buf.length);

        while (server.isRunning() && !socket.isClosed()) {
            try {
                inPacket.setLength(buf.length); // Reset panjang buffer penuh!
                socket.receive(inPacket);

                PacketCodec.ClientPacket pkt;
                try {
                    pkt = PacketCodec.decodeClientPacket(inPacket.getData(), inPacket.getLength());
                } catch (IOException malformed) {
                    // Abaikan paket sampah/rusak agar tidak menjatuhkan server (Bagian 11.7)
                    continue;
                }

                Player pl = server.getRegistry().findPlayerByToken(pkt.token);
                if (pl == null) continue; // Token tidak dikenal -> abaikan

                // Perbarui alamat UDP pengirim dari paket aktual
                pl.udpAddr = new InetSocketAddress(inPacket.getAddress(), inPacket.getPort());

                if (pkt.type == PacketCodec.TYPE_INPUT && pkt.seq > pl.lastInputSeq) {
                    pl.lastInputSeq = pkt.seq;
                    server.getInputQueue().add(
                            InputQueue.Command.move(pl.id, pkt.dirX, pkt.dirY, pkt.sprintHeld)
                    );
                } else if (pkt.type == PacketCodec.TYPE_HELLO && !server.isMatchInProgress()) {
                    // Saat masih di lobby, balas ack ringan jika diperlukan, atau saat game berjalan snapshot langsung mengalir
                }
            } catch (IOException e) {
                if (server.isRunning()) {
                    server.logServer("UdpReceiver berhenti: " + e.getMessage());
                }
                break;
            }
        }
    }
}
