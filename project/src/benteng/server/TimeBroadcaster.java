package benteng.server;

import benteng.common.Protocol;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Modul 3 (Daemon Thread - setDaemon(true)) & Modul 4 (Atomic):
 * Mengirimkan sisa waktu pertandingan dan skor terbaru setiap 1 detik lewat TCP.
 */
public final class TimeBroadcaster extends Thread {
    private final GameServer server;
    private final AtomicLong tickCounter;
    private final AtomicInteger latestScoreZ;
    private final AtomicInteger latestScoreX;

    public TimeBroadcaster(GameServer server, AtomicLong tickCounter,
                           AtomicInteger latestScoreZ, AtomicInteger latestScoreX) {
        super("TimeBroadcaster");
        setDaemon(true); // Wajib daemon thread sesuai Modul 3 (Bagian 8.1 & 8.3)
        this.server = server;
        this.tickCounter = tickCounter;
        this.latestScoreZ = latestScoreZ;
        this.latestScoreX = latestScoreX;
    }

    @Override
    public void run() {
        while (server.isRunning() && !isInterrupted()) {
            try {
                Thread.sleep(1000L);
            } catch (InterruptedException e) {
                return;
            }

            if (!server.isMatchInProgress()) continue;

            int tickRate = Math.max(1, server.getConfig().tickRate);
            int modeTime = server.getConfig().modeTimeSeconds;
            long currentTick = tickCounter.get();

            int remainingSec = 0;
            if (modeTime > 0) {
                int elapsedSec = (int) (currentTick / tickRate);
                remainingSec = Math.max(0, modeTime - elapsedSec);
            }

            ClientRegistry reg = server.getRegistry();
            reg.broadcastTcp(Protocol.TIME + " " + remainingSec);
            reg.broadcastTcp(Protocol.SCORE + " " + latestScoreZ.get() + " " + latestScoreX.get());
        }
    }
}
