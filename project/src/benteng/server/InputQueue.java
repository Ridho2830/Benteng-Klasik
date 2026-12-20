package benteng.server;

import java.util.ArrayList;
import java.util.List;

/**
 * Modul 4 (Sinkronisasi): Antrean perintah dari UdpReceiver dan ClientHandler menuju GameLoop.
 * Memakai satu objek kunci khusus (inputLock - urutan kunci #3) dan pola penukaran buffer cepat
 * pada drain() sehingga GameLoop tidak menahan kunci selama pemrosesan tick.
 */
public class InputQueue {
    public enum CommandType {
        MOVE,
        SURRENDER
    }

    public static class Command {
        public final CommandType type;
        public final int playerId;
        public final byte dirX;
        public final byte dirY;
        public final boolean flag; // sprintHeld untuk MOVE, voteActive untuk SURRENDER

        private Command(CommandType type, int playerId, byte dirX, byte dirY, boolean flag) {
            this.type = type;
            this.playerId = playerId;
            this.dirX = dirX;
            this.dirY = dirY;
            this.flag = flag;
        }

        public static Command move(int playerId, byte dirX, byte dirY, boolean sprintHeld) {
            return new Command(CommandType.MOVE, playerId, dirX, dirY, sprintHeld);
        }

        public static Command surrender(int playerId, boolean voteActive) {
            return new Command(CommandType.SURRENDER, playerId, (byte) 0, (byte) 0, voteActive);
        }
    }

    private final Object inputLock = new Object();
    private List<Command> buffer = new ArrayList<>();

    public Object getLock() {
        return inputLock;
    }

    public void add(Command cmd) {
        if (cmd == null) return;
        synchronized (inputLock) {
            buffer.add(cmd);
        }
    }

    // Tukar buffer ketika kunci dipegang agar produsen dapat mengisi antrean baru selama tick diproses.
    public List<Command> drain() {
        synchronized (inputLock) {
            List<Command> out = buffer;
            buffer = new ArrayList<>();
            return out;
        }
    }

    public void clear() {
        synchronized (inputLock) {
            buffer.clear();
        }
    }
}
