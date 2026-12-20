package benteng.server;

import benteng.common.PacketCodec;
import benteng.common.Player;
import benteng.common.Snapshot;
import benteng.common.Team;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Modul 6 (Socket UDP): Membangun dan menyiarkan snapshot penuh yang sudah difilter per tim
 * (lawan tersembunyi di semak & stamina lawan tidak ikut dikirim ke tim lawan).
 */
public class UdpBroadcaster {
    private final DatagramSocket socket;
    private final AtomicInteger snapSeqGenerator = new AtomicInteger(0);

    // Opsi simulasi kehilangan paket untuk pengujian ketahanan UDP (Bagian 11.7)
    private volatile double simulatedDropProbability = 0.0;

    private final int matchId;

    public UdpBroadcaster(DatagramSocket socket, int matchId) {
        this.socket = socket;
        this.matchId = matchId;
    }

    public void setSimulatedDropProbability(double prob) {
        this.simulatedDropProbability = Math.max(0.0, Math.min(0.95, prob));
    }

    public int nextSeq() {
        return snapSeqGenerator.incrementAndGet();
    }

    public void resetSeq() {
        snapSeqGenerator.set(0);
    }

    public void broadcastFilteredSnapshots(GameState state, int snapSeq, int tick) {
        if (socket == null || socket.isClosed()) return;

        try {
            Snapshot snapZ = state.bushVisibility.buildSnapshotForTeam(state, Team.Z, snapSeq, tick);
            Snapshot snapX = state.bushVisibility.buildSnapshotForTeam(state, Team.X, snapSeq, tick);

            // Sertakan identitas laga pada kedua paket untuk menyaring snapshot lama.
            snapZ.matchId = snapX.matchId = matchId;
            byte[] bytesZ = PacketCodec.encodeSnapshot(snapZ);
            byte[] bytesX = PacketCodec.encodeSnapshot(snapX);

            // Penerima = pemain pertandingan room ini saja (room lain tidak menerima snapshot ini)
            for (Player p : state.players) {
                InetSocketAddress addr = p.udpAddr;
                if (addr == null || !p.connected) continue;
                if (simulatedDropProbability > 0.0 && Math.random() < simulatedDropProbability) {
                    continue;
                }
                byte[] payload = (p.team == Team.Z) ? bytesZ : bytesX;
                DatagramPacket packet = new DatagramPacket(payload, payload.length, addr);
                socket.send(packet);
            }
        } catch (IOException ignored) {
        }
    }
}
