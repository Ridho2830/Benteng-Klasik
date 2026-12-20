package benteng.io;

import benteng.common.GameConfig;
import benteng.common.MapData;
import benteng.common.PacketCodec;
import benteng.common.Snapshot;
import benteng.common.Team;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Modul 2 (DataInputStream): Membaca kembali file biner .rep dengan urutan field
 * yang identik terhadap ReplayWriter untuk diputar ulang di GamePanel.
 */
public final class ReplayReader {
    private ReplayReader() {
    }

    public static class ReplayData {
        public int snapshotRate;
        public int teamSize;
        public MapData map;
        public final Map<Integer, String> playerNames = new HashMap<>();
        public final Map<Integer, Team> playerTeams = new HashMap<>();
        public final List<Snapshot> frames = new ArrayList<>();
    }

    public static ReplayData read(File file, GameConfig cfg) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            int magic = in.readInt();
            if (magic != ReplayWriter.MAGIC) {
                throw new IOException("File bukan format replay Benteng Klasik yang valid");
            }
            byte ver = in.readByte();
            if (ver != ReplayWriter.FORMAT_VERSION) {
                throw new IOException("Versi format replay tidak didukung: " + ver);
            }

            ReplayData data = new ReplayData();
            data.snapshotRate = in.readInt();
            data.teamSize = in.readInt();
            String compactMap = in.readUTF();
            data.map = MapLoader.decodeCompact(compactMap, cfg);

            int playerCount = in.readInt();
            for (int i = 0; i < playerCount; i++) {
                int id = in.readByte();
                String name = in.readUTF();
                Team team = (in.readByte() == 0) ? Team.Z : Team.X;
                data.playerNames.put(id, name);
                data.playerTeams.put(id, team);
            }

            // Setiap frame diawali penanda 1, sedangkan penanda 0 mengakhiri replay.
            while (true) {
                int marker = in.read();
                if (marker == -1) throw new EOFException("Replay terpotong sebelum penanda akhir");
                if (marker == 0) break;
                if (marker != 1) throw new IOException("Penanda frame replay tidak valid");
                data.frames.add(PacketCodec.readSnapshotFromStream(in));
            }
            return data;
        }
    }
}
