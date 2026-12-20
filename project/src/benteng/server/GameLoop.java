package benteng.server;

import benteng.common.Player;
import benteng.common.Protocol;
import benteng.common.Snapshot;
import benteng.common.Team;
import benteng.io.MatchLogger;
import benteng.io.ReplayWriter;
import benteng.io.ResultStore;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Modul 3 (Thread - implements Runnable dengan jadwal absolut System.nanoTime()):
 * Satu-satunya thread yang memodifikasi GameState room-nya selama pertandingan berjalan (Prinsip D4).
 * Setiap Room menjalankan GameLoop sendiri, sehingga beberapa pertandingan bisa paralel.
 */
public final class GameLoop implements Runnable, RuleEngine.TickEventListener {
    private final Room room;
    private final GameState state;
    private final RuleEngine engine;
    private final UdpBroadcaster broadcaster;
    private final AtomicLong tickCounter;
    private final AtomicInteger latestScoreZ;
    private final AtomicInteger latestScoreX;

    private volatile boolean loopRunning = true;
    private MatchLogger matchLogger;
    private ReplayWriter replayWriter;
    private final ServerBotAI botAI;

    public GameLoop(
            Room room,
            GameState state,
            RuleEngine engine,
            UdpBroadcaster broadcaster,
            AtomicLong tickCounter,
            AtomicInteger latestScoreZ,
            AtomicInteger latestScoreX
    ) {
        this.room = room;
        this.state = state;
        this.engine = engine;
        this.broadcaster = broadcaster;
        this.tickCounter = tickCounter;
        this.latestScoreZ = latestScoreZ;
        this.latestScoreX = latestScoreX;
        this.engine.setListener(this);
        this.engine.setEnforceUdpTimeout(true);
        ServerBotAI candidateAI = new ServerBotAI(state);
        this.botAI = candidateAI.hasBots() ? candidateAI : null;
    }

    // Ubah flag volatile agar permintaan berhenti terlihat oleh thread game loop.
    public void stopLoop() {
        loopRunning = false;
    }

    @Override
    public void run() {
        tickCounter.set(0L);
        broadcaster.resetSeq();

        try {
            matchLogger = new MatchLogger();
            matchLogger.logEvent(0, "START",
                    "map=" + state.map.name
                            + " mode=" + state.config.modeTimeSeconds
                            + " players=" + state.totalPlayers
                            + " T=" + state.numberT,
                    true);
        } catch (IOException e) {
            room.log("Peringatan: gagal membuat MatchLogger: " + e.getMessage());
        }

        try {
            replayWriter = new ReplayWriter(
                    state.map, state.config.snapshotRate, state.maxTeamSize, state.players
            );
        } catch (IOException e) {
            room.log("Peringatan: gagal membuat ReplayWriter: " + e.getMessage());
        }

        final int tickRate = Math.max(10, state.config.tickRate);
        final int snapRate = Math.max(1, Math.min(tickRate, state.config.snapshotRate));
        final int snapshotEvery = Math.max(1, tickRate / snapRate);
        final long tickNanos = 1_000_000_000L / tickRate;

        // Jadwal tick memakai waktu monoton agar jeda simulasi dapat dihitung secara konsisten.
        long next = System.nanoTime();
        // Kirim snapshot awal (tick 0) agar semua klien langsung menampilkan posisi di benteng
        sendAndRecordSnapshot(0);

        try {
            while (loopRunning && room.isRunning() && !state.ended) {
                long currentTick = tickCounter.get();
                if (botAI != null) {
                    botAI.update(currentTick, room.getInputQueue());
                }
                engine.tick(currentTick);
                long afterTick = tickCounter.incrementAndGet();

                latestScoreZ.set(state.scoreBoard.computeScore(Team.Z, state.players, state.config));
                latestScoreX.set(state.scoreBoard.computeScore(Team.X, state.players, state.config));

                if (afterTick % snapshotEvery == 0 || state.ended) {
                    sendAndRecordSnapshot((int) afterTick);
                }

                if (state.ended) {
                    break;
                }

                next += tickNanos;
                long sleepNanos = next - System.nanoTime();
                if (sleepNanos > 1_000_000L) {
                    try {
                        Thread.sleep(sleepNanos / 1_000_000L, (int) (sleepNanos % 1_000_000L));
                    } catch (InterruptedException ie) {
                        break;
                    }
                } else if (sleepNanos < -tickNanos * 3) {
                    // Jika tertinggal jauh, sesuaikan jadwal tanpa menumpuk burst berlebihan (Bagian 8.2)
                    next = System.nanoTime();
                }
            }
        } finally {
            closeOutputs();
            room.onMatchLoopFinished();
        }
    }

    // Kirim snapshot sesuai perspektif tim dan simpan snapshot penuh untuk replay.
    private void sendAndRecordSnapshot(int tick) {
        int seq = broadcaster.nextSeq();
        broadcaster.broadcastFilteredSnapshots(state, seq, tick);
        if (replayWriter != null) {
            try {
                Snapshot full = state.bushVisibility.buildObserverSnapshot(state, seq, tick);
                replayWriter.writeFrame(full);
            } catch (IOException e) {
                room.log("Perekaman replay dihentikan: " + e.getMessage());
                replayWriter = null;
            }
        }
    }

    // Tutup penyimpanan setelah loop selesai, termasuk saat pertandingan dihentikan.
    private void closeOutputs() {
        if (matchLogger != null) {
            matchLogger.close();
        }
        if (replayWriter != null) {
            try {
                replayWriter.close();
            } catch (IOException e) {
                room.log("Gagal menyelesaikan replay: " + e.getMessage());
            }
        }
    }

    // IMPLEMENTASI CALLBACK KEJADIAN PENTING (LOG + BROADCAST TCP EVENT/END)
    @Override
    public void onPlayerExitedFortress(long tick, Player player) {
        if (matchLogger != null) {
            matchLogger.logEvent(tick, "EXIT",
                    player.name + "(id=" + player.id + ") number=" + player.number, false);
        }
    }

    @Override
    public void onCapture(long tick, int captorId, Player victim, int victimPrevNumber, Team captorTeam) {
        if (matchLogger != null) {
            matchLogger.logEvent(tick, "CAPTURE",
                    "captor=" + captorId + "->" + victim.name + "(id=" + victim.id
                            + ") victimNumber=" + victimPrevNumber,
                    true);
        }
        room.broadcastTcp(
                Protocol.EVENT + " " + Protocol.EVT_CAPTURE + " "
                        + captorId + " " + victim.id + " " + tick
        );
    }

    @Override
    public void onLiberated(long tick, List<Player> freedPlayers) {
        StringBuilder ids = new StringBuilder();
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < freedPlayers.size(); i++) {
            if (i > 0) {
                ids.append(',');
                names.append(',');
            }
            ids.append(freedPlayers.get(i).id);
            names.append(freedPlayers.get(i).name);
        }
        if (matchLogger != null) {
            matchLogger.logEvent(tick, "FREE",
                    names + " chain=" + freedPlayers.size(), true);
        }
        room.broadcastTcp(
                Protocol.EVENT + " " + Protocol.EVT_FREE + " " + ids + " " + tick
        );
    }

    @Override
    public void onSurrenderVoteChanged(long tick, Team team, int currentVotes, int neededVotes) {
        room.broadcastTcp(
                Protocol.EVENT + " " + Protocol.EVT_SURRENDERVOTE + " "
                        + team.name() + " " + currentVotes + " " + neededVotes
        );
    }

    @Override
    public void onMatchEnded(long tick, String result, String reason, int scoreZ, int scoreX) {
        latestScoreZ.set(scoreZ);
        latestScoreX.set(scoreX);

        if (matchLogger != null) {
            matchLogger.logEvent(tick, "END",
                    "result=" + result + " reason=" + reason
                            + " scoreZ=" + scoreZ + " scoreX=" + scoreX,
                    true);
        }

        double durationSec = (tick + 1) / (double) Math.max(1, state.config.tickRate);
        try {
            ResultStore.appendResult(
                    ResultStore.defaultCsvFile(),
                    state.map.name,
                    state.config.modeTimeSeconds,
                    state.totalPlayers,
                    result,
                    reason,
                    scoreZ,
                    scoreX,
                    durationSec
            );
        } catch (IOException e) {
            room.log("Gagal menyimpan results.csv: " + e.getMessage());
        }

        room.broadcastTcp(
                Protocol.END + " " + result + " " + reason + " " + scoreZ + " " + scoreX
        );
    }
}
