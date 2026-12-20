package benteng.server;

import benteng.common.Protocol;

/**
 * Modul 3 (Daemon Thread - setDaemon(true)):
 * Setiap 1 detik mengirim sisa waktu dan skor terbaru lewat TCP ke anggota
 * setiap room yang sedang bertanding. Nilai tick & skor dibaca dari Atomic
 * milik room (Modul 4), jadi thread ini tidak perlu mengunci GameState.
 */
public final class TimeBroadcaster extends Thread {
    private final GameServer server;

    public TimeBroadcaster(GameServer server) {
        super("TimeBroadcaster");
        setDaemon(true); // Wajib daemon thread sesuai Modul 3 (Bagian 8.1 & 8.3)
        this.server = server;
    }

    // Baca penghitung atomik tiap room untuk mengirim waktu dan skor melalui TCP.
    @Override
    public void run() {
        while (server.isRunning() && !isInterrupted()) {
            try {
                Thread.sleep(1000L);
            } catch (InterruptedException e) {
                return;
            }

            int tickRate = Math.max(1, server.getConfig().tickRate);
            int modeTime = server.getConfig().modeTimeSeconds;

            for (Room room : server.snapshotRooms()) {
                if (!room.isMatchInProgress()) continue;
                long currentTick = room.getTickCounter().get();
                int remainingSec = 0;
                if (modeTime > 0) {
                    int elapsedSec = (int) (currentTick / tickRate);
                    remainingSec = Math.max(0, modeTime - elapsedSec);
                }
                room.broadcastTcp(Protocol.TIME + " " + remainingSec);
                room.broadcastTcp(Protocol.SCORE + " " + room.getLatestScoreZ() + " " + room.getLatestScoreX());
            }
        }
    }
}
