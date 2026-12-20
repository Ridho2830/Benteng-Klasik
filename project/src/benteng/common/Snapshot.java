package benteng.common;

import java.util.ArrayList;
import java.util.List;

/**
 * Representasi satu snapshot permainan untuk satu perspektif tim (Prinsip D3 & D5 Rancangan Teknis,
 * serta Tabel Visibilitas Informasi Bagian 15.5 MVP 1.1).
 *
 * - Lawan yang tersembunyi di semak tidak dimasukkan ke dalam daftar players.
 * - Stamina lawan tidak dikirim ke klien lawan (bernilai -1 pada PlayerView lawan).
 */
public class Snapshot {
    public int matchId; // Hanya untuk paket UDP, tidak disimpan dalam frame replay.
    public int snapSeq;
    public int tick;
    public final List<PlayerView> players = new ArrayList<>();
    public short capturesZ;
    public short capturesX;
    public int revealedBushBitmask; // Bit i = 1 jika LogicalBush ke-i sedang revealed bagi tim penerima

    // Representasi pemain untuk dikirim kepada klien sesuai informasi yang boleh dilihat.
    public static class PlayerView {
        public byte id;
        public byte teamOrdinal; // 0 = Z, 1 = X
        public float x;
        public float y;
        public byte statusOrdinal; // 0=BENTENG, 1=LUAR, 2=MANTAN, 3=TAHANAN
        public byte number;        // 0, 1..K, atau T
        public boolean sprinting;
        public byte facingDir;     // 0=down, 1=left, 2=right, 3=up
        public short staminaTenths; // 0..1000 (0.0..100.0) untuk tim sendiri; -1 jika lawan (15.5 MVP 1.1)

        public Team getTeam() {
            return teamOrdinal == 0 ? Team.Z : Team.X;
        }

        public Status getStatus() {
            Status[] vals = Status.values();
            if (statusOrdinal >= 0 && statusOrdinal < vals.length) {
                return vals[statusOrdinal];
            }
            return Status.LUAR;
        }
    }
}
