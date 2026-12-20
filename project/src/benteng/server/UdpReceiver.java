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

                ClientHandler owner = server.getRegistry().findHandlerByToken(pkt.token);
                if (owner == null || owner.getPlayer() == null) continue; // Token tidak dikenal -> abaikan
                Player pl = owner.getPlayer();

                // Perbarui alamat UDP pengirim dari paket aktual. Ini yang membuat UDP tetap
                // jalan lewat NAT/tunnel (playit.gg): alamat yang dilihat server adalah alamat
                // publik/tunnel, bukan IP lokal yang dilaporkan klien lewat UDPPORT.
                pl.udpAddr = new InetSocketAddress(inPacket.getAddress(), inPacket.getPort());

                // Input gerak hanya diteruskan ke antrean room milik pemain itu sendiri
                Room room = owner.getRoom();
                // Nomor urut mencegah INPUT lama atau duplikat menggantikan input yang lebih baru.
                if (pkt.type == PacketCodec.TYPE_INPUT && pkt.seq > pl.lastInputSeq) {
                    pl.lastInputSeq = pkt.seq;
                    if (room != null) room.queueMove(owner, pkt.dirX, pkt.dirY, pkt.sprintHeld);
                }
                // TYPE_HELLO cukup memperbarui alamat UDP di atas (ack manual Modul 6)
            } catch (IOException e) {
                if (server.isRunning()) {
                    server.logServer("UdpReceiver berhenti: " + e.getMessage());
                }
                break;
            }
        }
    }
}
