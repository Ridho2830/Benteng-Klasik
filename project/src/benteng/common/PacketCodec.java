package benteng.common;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * Modul 2 & Modul 6: Encode dan Decode paket biner UDP serta frame Replay menggunakan
 * DataOutputStream dan DataInputStream (urutan field baca = persis urutan field tulis).
 */
public final class PacketCodec {
    public static final byte TYPE_HELLO = 0;
    public static final byte TYPE_INPUT = 1;
    public static final byte TYPE_SNAPSHOT = 2;

    private PacketCodec() {
    }

    public static class ClientPacket {
        public byte type;
        public int token;
        public int seq;
        public byte dirX;
        public byte dirY;
        public boolean sprintHeld;
    }

    // -------------------------------------------------------------------------
    // Tipe 0: HELLO UDP (Klien -> Server, ack manual pendaftaran alamat UDP)
    // -------------------------------------------------------------------------
    public static byte[] encodeHello(int token) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(8);
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeByte(TYPE_HELLO);
            out.writeInt(token);
            out.flush();
        }
        return bos.toByteArray();
    }

    // -------------------------------------------------------------------------
    // Tipe 1: INPUT UDP (Klien -> Server, arah gerak + hold-to-sprint)
    // -------------------------------------------------------------------------
    public static byte[] encodeInput(int token, int seq, byte dirX, byte dirY, boolean sprintHeld)
            throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(16);
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeByte(TYPE_INPUT);
            out.writeInt(token);
            out.writeInt(seq);
            out.writeByte(dirX);
            out.writeByte(dirY);
            out.writeByte(sprintHeld ? 1 : 0);
            out.flush();
        }
        return bos.toByteArray();
    }

    public static ClientPacket decodeClientPacket(byte[] data, int len) throws IOException {
        if (data == null || len < 5) {
            throw new IOException("Paket UDP terlalu pendek: " + len);
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data, 0, len))) {
            ClientPacket p = new ClientPacket();
            p.type = in.readByte();
            p.token = in.readInt();
            if (p.type == TYPE_HELLO) {
                return p;
            } else if (p.type == TYPE_INPUT) {
                if (len < 12) {
                    throw new IOException("Paket INPUT kurang dari 12 byte: " + len);
                }
                p.seq = in.readInt();
                p.dirX = clampDir(in.readByte());
                p.dirY = clampDir(in.readByte());
                p.sprintHeld = (in.readByte() & 1) != 0;
                return p;
            } else {
                throw new IOException("Tipe paket klien tidak dikenal: " + p.type);
            }
        }
    }

    private static byte clampDir(byte v) {
        return (byte) (v < 0 ? -1 : (v > 0 ? 1 : 0));
    }

    // -------------------------------------------------------------------------
    // Tipe 2: SNAPSHOT UDP (Server -> Klien, difilter per tim)
    // -------------------------------------------------------------------------
    public static byte[] encodeSnapshot(Snapshot s) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(256);
        try (DataOutputStream out = new DataOutputStream(bos)) {
            writeSnapshotToStream(out, s);
            out.flush();
        }
        return bos.toByteArray();
    }

    public static void writeSnapshotToStream(DataOutputStream out, Snapshot s) throws IOException {
        out.writeByte(TYPE_SNAPSHOT);
        out.writeInt(s.snapSeq);
        out.writeInt(s.tick);
        out.writeByte(s.players.size());
        for (Snapshot.PlayerView p : s.players) {
            out.writeByte(p.id);
            out.writeByte(p.teamOrdinal);
            out.writeFloat(p.x);
            out.writeFloat(p.y);
            out.writeByte(p.statusOrdinal);
            out.writeByte(p.number);
            byte packedFlags = (byte) ((p.sprinting ? 1 : 0) | ((p.facingDir & 0x03) << 1));
            out.writeByte(packedFlags);
            out.writeShort(p.staminaTenths);
        }
        out.writeShort(s.capturesZ);
        out.writeShort(s.capturesX);
        out.writeInt(s.revealedBushBitmask);
    }

    public static Snapshot decodeSnapshot(byte[] data, int len) throws IOException {
        if (data == null || len < 18) {
            throw new IOException("Paket SNAPSHOT terlalu pendek: " + len);
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data, 0, len))) {
            return readSnapshotFromStream(in);
        }
    }

    public static Snapshot readSnapshotFromStream(DataInputStream in) throws IOException {
        byte type = in.readByte();
        if (type != TYPE_SNAPSHOT) {
            throw new IOException("Bukan paket SNAPSHOT: " + type);
        }
        Snapshot s = new Snapshot();
        s.snapSeq = in.readInt();
        s.tick = in.readInt();
        int n = in.readUnsignedByte();
        for (int i = 0; i < n; i++) {
            Snapshot.PlayerView pv = new Snapshot.PlayerView();
            pv.id = in.readByte();
            pv.teamOrdinal = in.readByte();
            pv.x = in.readFloat();
            pv.y = in.readFloat();
            pv.statusOrdinal = in.readByte();
            pv.number = in.readByte();
            byte packedFlags = in.readByte();
            pv.sprinting = (packedFlags & 1) != 0;
            pv.facingDir = (byte) ((packedFlags >> 1) & 0x03);
            pv.staminaTenths = in.readShort();
            s.players.add(pv);
        }
        s.capturesZ = in.readShort();
        s.capturesX = in.readShort();
        s.revealedBushBitmask = in.readInt();
        return s;
    }
}
