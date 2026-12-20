package benteng.io;

import benteng.common.MapData;
import benteng.common.PacketCodec;
import benteng.common.Player;
import benteng.common.Snapshot;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Modul 2 (DataOutputStream): Merekam seluruh snapshot pertandingan ke file biner replays/<waktu>.rep.
 */
public class ReplayWriter implements AutoCloseable {
    public static final int MAGIC = 0x42544731; // "BTG1"
    public static final byte FORMAT_VERSION = 1;
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final AtomicInteger FILE_SEQ = new AtomicInteger(0);

    private final File replayFile;
    private final DataOutputStream out;
    private boolean closed = false;

    public ReplayWriter(MapData map, int snapshotRate, int teamSize, List<Player> roster) throws IOException {
        this(defaultReplaysDir(), map, snapshotRate, teamSize, roster);
    }

    public ReplayWriter(File dir, MapData map, int snapshotRate, int teamSize, List<Player> roster)
            throws IOException {
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Gagal membuat folder replays: " + dir.getAbsolutePath());
        }
        this.replayFile = new File(dir, "replay-" + LocalDateTime.now().format(TS) + "-" + FILE_SEQ.incrementAndGet() + ".rep");
        this.out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(this.replayFile)));

        try {
            // Header biner replay (urutan tulis harus sama persis dengan ReplayReader)
            out.writeInt(MAGIC);
            out.writeByte(FORMAT_VERSION);
            out.writeInt(snapshotRate);
            out.writeInt(teamSize);
            out.writeUTF(MapLoader.encodeCompact(map));

            out.writeInt(roster.size());
            for (Player p : roster) {
                out.writeByte(p.id);
                out.writeUTF(p.name);
                out.writeByte(p.team.ordinal());
            }
            out.flush();
        } catch (IOException e) {
            out.close();
            throw e;
        }
    }

    private static File defaultReplaysDir() {
        File inProject = new File("project");
        if (inProject.isDirectory() && new File(inProject, "src").isDirectory()) {
            return new File(inProject, "replays");
        }
        return new File("replays");
    }

    public File getReplayFile() {
        return replayFile;
    }

    // Tulis penanda dan isi frame. Jika gagal, hentikan stream agar replay rusak tidak dilanjutkan.
    public synchronized void writeFrame(Snapshot fullObserverSnapshot) throws IOException {
        if (closed) return;
        try {
            out.writeBoolean(true);
            PacketCodec.writeSnapshotToStream(out, fullObserverSnapshot);
        } catch (IOException e) {
            closed = true;
            out.close();
            throw e;
        }
    }

    // Tulis penanda akhir sebelum menutup stream.
    @Override
    public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        try {
            out.writeBoolean(false);
        } finally {
            out.close();
        }
    }
}
