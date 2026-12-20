package benteng.server;

import benteng.common.Circle;
import benteng.common.GameConfig;
import benteng.common.MapData;
import benteng.common.Player;
import benteng.common.Rect;
import benteng.common.Status;
import benteng.common.Team;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * AI Bot yang dikelola langsung oleh server di dalam satu Room (dijalankan di thread GameLoop).
 *
 * Keunggulan desain ini:
 * - Tidak membuat socket/port/thread jaringan tambahan per bot.
 * - Tetap 100% patuh aturan MVP 1.1: hanya membaca musuh yang terlihat oleh timnya lewat
 *   BushVisibility (tidak pernah curang melihat musuh di dalam semak), dan hanya mengirim
 *   perintah arah + sprint lewat InputQueue seperti pemain manusia.
 */
public final class ServerBotAI {
    private static final int DECISION_INTERVAL_TICKS = 3; // ~20 Hz pada 60 tick/s

    private final GameState state;
    private final Random rng;
    private final Map<Integer, Boolean> lastBotSurrenderVote = new HashMap<>();

    public ServerBotAI(GameState state) {
        this.state = state;
        this.rng = new Random(System.nanoTime());
    }

    public boolean hasBots() {
        for (Player p : state.players) {
            if (p.isBot) return true;
        }
        return false;
    }

    // Masukkan keputusan bot ke InputQueue agar diproses melalui aturan yang sama dengan pemain manusia.
    public void update(long tick, InputQueue queue) {
        syncCooperativeSurrender(queue);
        if (tick % DECISION_INTERVAL_TICKS != 0) {
            return;
        }
        for (Player bot : state.players) {
            if (!bot.isBot) continue;
            decideForBot(bot, tick, queue);
        }
    }

    /**
     * Jika sebuah tim berisi campuran manusia + bot dan SELURUH manusia di tim tersebut
     * sepakat menyerah, bot di tim itu ikut menyetujui (dan ikut membatalkan jika ada manusia
     * yang membatalkan), agar pemain manusia tidak pernah terjebak kuorum oleh bot.
     */
    private void syncCooperativeSurrender(InputQueue queue) {
        for (Team team : Team.values()) {
            int humanCount = 0;
            int humanVotes = 0;
            boolean hasTeamBot = false;
            for (Player p : state.players) {
                if (p.team != team) continue;
                if (p.isBot) {
                    hasTeamBot = true;
                } else {
                    humanCount++;
                    if (state.surrenderVote.hasVoted(team, p.id)) {
                        humanVotes++;
                    }
                }
            }
            if (!hasTeamBot || humanCount == 0) continue;

            boolean botsShouldAgree = (humanVotes == humanCount);
            for (Player p : state.players) {
                if (!p.isBot || p.team != team) continue;
                Boolean prev = lastBotSurrenderVote.get(p.id);
                if (prev == null || prev != botsShouldAgree) {
                    lastBotSurrenderVote.put(p.id, botsShouldAgree);
                    queue.add(InputQueue.Command.surrender(p.id, botsShouldAgree));
                }
            }
        }
    }

    private void decideForBot(Player me, long tick, InputQueue queue) {
        GameConfig cfg = state.config;
        MapData m = state.map;
        Team team = me.team;

        Player nearestWeakerEnemy = null;
        double weakerDist = Double.MAX_VALUE;
        Player nearestStrongerEnemy = null;
        double strongerDist = Double.MAX_VALUE;
        Player nearestGuardEnemy = null;
        double guardDist = Double.MAX_VALUE;
        Player jailedAlly = null;
        double jailedAllyDist = Double.MAX_VALUE;
        Player nearestFreeAlly = null;
        double freeAllyDist = Double.MAX_VALUE;

        for (Player other : state.players) {
            if (other.id == me.id) continue;
            // Wajib hormati aturan visibilitas semak (Bagian 15 MVP 1.1)
            if (!state.bushVisibility.isPlayerVisibleTo(other, team, m, cfg.playerRadius)) {
                continue;
            }
            double d = Math.hypot(other.x - me.x, other.y - me.y);
            if (other.team == team) {
                if (other.status == Status.TAHANAN && d < jailedAllyDist) {
                    jailedAllyDist = d;
                    jailedAlly = other;
                } else if (other.status.isFree() && d < freeAllyDist) {
                    freeAllyDist = d;
                    nearestFreeAlly = other;
                }
            } else {
                if (other.status == Status.TAHANAN) continue;
                if (other.number < state.numberT && d < guardDist) {
                    guardDist = d;
                    nearestGuardEnemy = other;
                }
                if (other.number < me.number && d < strongerDist) {
                    strongerDist = d;
                    nearestStrongerEnemy = other;
                } else if (me.number < other.number && me.number < state.numberT && d < weakerDist) {
                    weakerDist = d;
                    nearestWeakerEnemy = other;
                }
            }
        }

        Circle ownFort = state.getFortress(team);
        Circle enemyFort = state.getFortress(team.opposite());
        Rect myJail = state.getPrisonOwnedBy(team.opposite());

        float targetX;
        float targetY;
        boolean wantSprint = false;

        if (me.status == Status.TAHANAN) {
            // Di dalam penjara: bergerak menuju rekan bebas terdekat (atau tepi penjara arah rumah),
            // sambil menghindar dari penjaga lawan (< T) yang mendekat.
            if (nearestGuardEnemy != null && guardDist < 85) {
                targetX = me.x + (me.x - nearestGuardEnemy.x) * 2.0f;
                targetY = me.y + (me.y - nearestGuardEnemy.y) * 2.0f;
                wantSprint = (me.stamina >= 20);
            } else if (nearestFreeAlly != null && freeAllyDist < 360) {
                targetX = nearestFreeAlly.x;
                targetY = nearestFreeAlly.y;
                wantSprint = (freeAllyDist < 140 && me.stamina >= 15);
            } else {
                targetX = (team == Team.Z) ? (myJail.x + 18) : (myJail.x + myJail.w - 18);
                targetY = myJail.y + myJail.h / 2.0f + (float) Math.sin(tick * 0.05 + me.id) * 38.0f;
            }
        } else if (me.status == Status.MANTAN) {
            double distEnemyFort = Math.hypot(enemyFort.cx - me.x, enemyFort.cy - me.y) - enemyFort.r;
            if (distEnemyFort < 180 && (nearestStrongerEnemy == null || strongerDist > distEnemyFort + 35)) {
                // Dekat banget ke benteng lawan dan aman -> langsung serbu menang!
                targetX = enemyFort.cx;
                targetY = enemyFort.cy;
                wantSprint = (me.stamina >= 10);
            } else {
                // Pulang ke benteng sendiri untuk reset nomor ke 0
                targetX = ownFort.cx;
                targetY = ownFort.cy;
                wantSprint = (me.stamina >= 15);
            }
        } else if (nearestStrongerEnemy != null && strongerDist < 225 && me.status != Status.BENTENG) {
            // Ada lawan lebih kuat di dekat kita -> mundur ke benteng sendiri
            targetX = ownFort.cx;
            targetY = ownFort.cy;
            wantSprint = (strongerDist < 170 && me.stamina >= 10);
        } else if (me.status == Status.BENTENG) {
            // Baru di benteng (nomor 0): keluar menyerang lewat jalur bervariasi
            targetX = enemyFort.cx;
            targetY = Math.max(80, Math.min(m.height - 80, enemyFort.cy + ((me.id % 3) - 1) * 170.0f));
            wantSprint = false;
        } else if (jailedAlly != null && (me.id % 2 == 0 || jailedAllyDist < 420)) {
            // Selamatkan teman yang ditahan
            targetX = jailedAlly.x;
            targetY = jailedAlly.y;
            wantSprint = (jailedAllyDist < 230 && me.stamina >= 22);
        } else if (nearestWeakerEnemy != null && weakerDist < 320) {
            // Kejar lawan bernomor lebih besar
            targetX = nearestWeakerEnemy.x;
            targetY = nearestWeakerEnemy.y;
            wantSprint = (weakerDist < 230 && me.stamina >= 15);
        } else if (me.number > state.maxTeamSize + 1 && rng.nextDouble() < 0.04) {
            // Nomor sudah tua -> sesekali pulang perbarui nomor
            targetX = ownFort.cx;
            targetY = ownFort.cy;
        } else {
            // Serang benteng lawan lewat jalur atas/tengah/bawah
            float laneOffset = ((me.id % 3) - 1) * 210.0f;
            targetX = enemyFort.cx;
            targetY = Math.max(80, Math.min(m.height - 80, enemyFort.cy + laneOffset));
            // Jalur samping hanya untuk mendekati benteng.
            if (Math.abs(enemyFort.cx - me.x) < 120) targetY = enemyFort.cy;
            double distToGoal = Math.hypot(enemyFort.cx - me.x, enemyFort.cy - me.y);
            wantSprint = (distToGoal < 360 && me.stamina >= 20);
        }

        float dx = targetX - me.x;
        float dy = targetY - me.y;

        // Hindari tembok padat dengan probe sederhana
        for (Rect w : m.walls) {
            Circle probe = new Circle(
                    me.x + Math.signum(dx) * 26.0f,
                    me.y + Math.signum(dy) * 26.0f,
                    cfg.playerRadius + 4.0f
            );
            if (w.touchesCircle(probe, 2.0f)) {
                float wallMidY = w.y + w.h / 2.0f;
                dy = (me.y < wallMidY) ? -70.0f : 70.0f;
            }
        }

        byte bx = (byte) (Math.abs(dx) > 10.0f ? (dx > 0 ? 1 : -1) : 0);
        byte by = (byte) (Math.abs(dy) > 10.0f ? (dy > 0 ? 1 : -1) : 0);
        queue.add(InputQueue.Command.move(me.id, bx, by, wantSprint));
    }
}
