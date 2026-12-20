package benteng.server;

import benteng.common.Circle;
import benteng.common.MapData;
import benteng.common.MoveState;
import benteng.common.Player;
import benteng.common.Snapshot;
import benteng.common.Team;

import java.util.List;

/**
 * Bagian 15 Dokumen Aturan MVP 1.1: Visibilitas Semak, Area Logis Semak, Reveal 2 Detik,
 * serta Filtrasi Snapshot Per Tim di Server (Prinsip D5).
 */
public class BushVisibility {
    private static final float TOUCH_EPS = 0.5f;
    private static final float CONTAIN_EPS = 0.5f;

    private int bushCount = 0;
    // [logicalBushId][teamOrdinal]
    private boolean[][] activeContact = new boolean[0][2];
    private int[][] revealTicksLeft = new int[0][2];

    public void initialize(MapData map, List<Player> players, float playerRadius) {
        this.bushCount = map.logicalBushes.size();
        this.activeContact = new boolean[bushCount][2];
        this.revealTicksLeft = new int[bushCount][2];

        for (MapData.LogicalBush lb : map.logicalBushes) {
            for (Team g : Team.values()) {
                activeContact[lb.id][g.ordinal()] = isAnyTeamMemberTouching(lb, g, players, playerRadius);
                revealTicksLeft[lb.id][g.ordinal()] = 0;
            }
        }
    }

    /**
     * Memperbarui state reveal setiap area logis semak per tim pada Langkah 10 tick (Bagian 15.3 & 15.4).
     * touchedDuringTick mencatat sentuhan yang sempat terjadi sepanjang pergerakan tick, termasuk
     * oleh pengintai yang kemudian tertangkap dan diteleportasi ke penjara pada Langkah 9.
     */
    public void updateAfterTick(MapData map, List<Player> players, float playerRadius,
                                boolean[][] touchedDuringTick, int revealDurationTicks) {
        for (MapData.LogicalBush lb : map.logicalBushes) {
            int b = lb.id;
            for (Team g : Team.values()) {
                int t = g.ordinal();
                boolean touchingAtEnd = isAnyTeamMemberTouching(lb, g, players, playerRadius);
                boolean hadTouchInTick = (touchedDuringTick != null
                        && b < touchedDuringTick.length
                        && touchedDuringTick[b][t]);

                if (touchingAtEnd) {
                    // Selama masih ada anggota tim G menyentuh semak S, reveal aktif tanpa countdown
                    activeContact[b][t] = true;
                    revealTicksLeft[b][t] = 0;
                } else if (hadTouchInTick || activeContact[b][t]) {
                    // Sentuhan terakhir baru saja berakhir (termasuk akibat teleportasi) -> mulai 2 detik penuh
                    activeContact[b][t] = false;
                    revealTicksLeft[b][t] = revealDurationTicks;
                } else if (revealTicksLeft[b][t] > 0) {
                    revealTicksLeft[b][t]--;
                }
            }
        }
    }

    private boolean isAnyTeamMemberTouching(MapData.LogicalBush lb, Team team,
                                            List<Player> players, float playerRadius) {
        for (Player p : players) {
            if (p.team == team && lb.touchesCircle(p.hitbox(playerRadius), TOUCH_EPS)) {
                return true;
            }
        }
        return false;
    }

    public boolean isBushRevealedFor(int logicalBushId, Team viewerTeam) {
        if (logicalBushId < 0 || logicalBushId >= bushCount) return false;
        int t = viewerTeam.ordinal();
        return activeContact[logicalBushId][t] || revealTicksLeft[logicalBushId][t] > 0;
    }

    public int getRevealTicksLeft(int logicalBushId, Team viewerTeam) {
        if (logicalBushId < 0 || logicalBushId >= bushCount) return 0;
        return revealTicksLeft[logicalBushId][viewerTeam.ordinal()];
    }

    public int getRevealedBitmaskFor(Team viewerTeam) {
        int mask = 0;
        for (int b = 0; b < Math.min(31, bushCount); b++) {
            if (isBushRevealedFor(b, viewerTeam)) {
                mask |= (1 << b);
            }
        }
        return mask;
    }

    /**
     * Menentukan apakah pemain target terlihat oleh viewerTeam sesuai Bagian 15.1 - 15.5 MVP 1.1.
     */
    public boolean isPlayerVisibleTo(Player target, Team viewerTeam, MapData map, float playerRadius) {
        if (target.team == viewerTeam) {
            return true; // Tim sendiri selalu melihat anggotanya
        }
        Circle hb = target.hitbox(playerRadius);
        for (MapData.LogicalBush lb : map.logicalBushes) {
            if (lb.containsCircleFully(hb, CONTAIN_EPS)) {
                return isBushRevealedFor(lb.id, viewerTeam);
            }
        }
        return true; // Di luar semak atau hitbox menonjol keluar semak -> langsung terlihat
    }

    /**
     * Membangun Snapshot terfilter untuk satu tim (Bagian 15.5 MVP 1.1 & D5 Rancangan Teknis):
     * - Lawan yang tersembunyi tidak dimasukkan ke paket sama sekali.
     * - Stamina lawan diisi -1 (tidak dikirim ke klien lawan).
     * Buat data yang boleh diterima tim ini, termasuk penyaringan lawan yang tersembunyi.
     */
    public Snapshot buildSnapshotForTeam(GameState state, Team viewerTeam, int snapSeq, int tick) {
        Snapshot snap = new Snapshot();
        snap.snapSeq = snapSeq;
        snap.tick = tick;
        snap.capturesZ = (short) state.scoreBoard.getTotalCaptures(Team.Z);
        snap.capturesX = (short) state.scoreBoard.getTotalCaptures(Team.X);
        snap.revealedBushBitmask = getRevealedBitmaskFor(viewerTeam);

        for (Player p : state.players) {
            if (!isPlayerVisibleTo(p, viewerTeam, state.map, state.config.playerRadius)) {
                continue;
            }
            snap.players.add(toPlayerView(p, p.team == viewerTeam));
        }
        return snap;
    }

    /**
     * Snapshot pengamat penuh khusus file Replay (.rep) setelah pertandingan berjalan.
     */
    public Snapshot buildObserverSnapshot(GameState state, int snapSeq, int tick) {
        Snapshot snap = new Snapshot();
        snap.snapSeq = snapSeq;
        snap.tick = tick;
        snap.capturesZ = (short) state.scoreBoard.getTotalCaptures(Team.Z);
        snap.capturesX = (short) state.scoreBoard.getTotalCaptures(Team.X);
        snap.revealedBushBitmask = getRevealedBitmaskFor(Team.Z) | getRevealedBitmaskFor(Team.X);
        for (Player p : state.players) {
            snap.players.add(toPlayerView(p, true));
        }
        return snap;
    }

    private Snapshot.PlayerView toPlayerView(Player p, boolean includeStamina) {
        Snapshot.PlayerView pv = new Snapshot.PlayerView();
        pv.id = (byte) p.id;
        pv.teamOrdinal = (byte) p.team.ordinal();
        pv.x = p.x;
        pv.y = p.y;
        pv.statusOrdinal = (byte) p.status.ordinal();
        pv.number = (byte) p.number;
        pv.sprinting = (p.moveState == MoveState.SPRINT);
        pv.facingDir = p.facingDir;
        pv.staminaTenths = includeStamina ? (short) Math.round(p.stamina * 10.0) : (short) -1;
        return pv;
    }
}
