package benteng.server;

import benteng.common.Circle;
import benteng.common.GameConfig;
import benteng.common.MapData;
import benteng.common.MoveState;
import benteng.common.Player;
import benteng.common.Protocol;
import benteng.common.Rect;
import benteng.common.Status;
import benteng.common.Team;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

/**
 * FASE 0 - INTI LOGIKA PERMAINAN BENTENG KLASIK MVP 1.1.
 *
 * Mengimplementasikan secara presisi urutan 11 langkah satu tick (Bagian 14.2 MVP 1.1):
 *   0. Hentikan jika pertandingan sudah terminal.
 *   1. Ambil input semua pemain & suara menyerah dari antrean.
 *   2. Hitung kondisi gerak & perubahan stamina terhadap waktu (termasuk split interval E=0 / E=10 & zona regen +15%).
 *   3. Simulasikan pergerakan simultan dengan sliding collision padat tanpa dorongan (independen urutan array/ID).
 *   4. Catat seluruh kontak aktual sepanjang substep lintasan (pemain-pemain, pemain-benteng, pemain-semak).
 *   5. Proses seluruh transisi benteng sendiri sesuai urutan waktu substep (acak sekali jika keluar bersamaan) -> Nomor Tahap 1.
 *   6. Buat SNAPSHOT status & nomor hasil Langkah 5 (tidak berubah selama evaluasi kejadian).
 *   7. Hitung kandidat kejadian dari snapshot: Menang, Pasangan Tangkap, Blokir Penjaga, & Graf BFS Pembebasan Berantai.
 *   8. Selesaikan konflik dengan prioritas: MENANG > TERTANGKAP > DIBEBASKAN.
 *   9. Terapkan hasil bersamaan, alokasi spawn penjara acak valid tanpa overlap, & rapikan Nomor Tahap 2.
 *  10. Perbarui visibilitas & timer reveal semak 2 detik (termasuk kontak yang diakhiri teleportasi).
 *  11. Evaluasi akhir pertandingan dengan prioritas: SENTUH BENTENG LAWAN > MENYERAH > WAKTU HABIS.
 */
public class RuleEngine {
    public static final float CONTACT_EPS = 0.35f;
    public static final int PHYSICS_SUBSTEPS = 4;

    public interface TickEventListener {
        void onPlayerExitedFortress(long tick, Player player);

        void onCapture(long tick, int captorId, Player victim, int victimPrevNumber, Team captorTeam);

        void onLiberated(long tick, List<Player> freedPlayers);

        void onSurrenderVoteChanged(long tick, Team team, int currentVotes, int neededVotes);

        void onMatchEnded(long tick, String result, String reason, int scoreZ, int scoreX);
    }

    public static class FrozenPlayer {
        public final int id;
        public final Team team;
        public final Status status;
        public final int number;

        public FrozenPlayer(Player p) {
            this.id = p.id;
            this.team = p.team;
            this.status = p.status;
            this.number = p.number;
        }
    }

    private final GameState state;
    private final InputQueue inputQueue;
    private TickEventListener listener;
    private boolean enforceUdpTimeout = false;

    public RuleEngine(GameState state, InputQueue inputQueue) {
        this.state = state;
        this.inputQueue = inputQueue;
    }

    public void setListener(TickEventListener listener) {
        this.listener = listener;
    }

    public void setEnforceUdpTimeout(boolean enforceUdpTimeout) {
        this.enforceUdpTimeout = enforceUdpTimeout;
    }

    public GameState getState() {
        return state;
    }

    public void tick(long tick) {
        // Langkah 0: Jika pertandingan telah berakhir, jangan proses gameplay baru (I18, E12)
        if (state.ended || !state.matchStarted) {
            return;
        }

        // Langkah 1: Ambil input semua pemain dan suara menyerah untuk tick ini
        applyQueuedCommands(tick);

        int n = state.players.size();
        if (n == 0) return;

        GameConfig cfg = state.config;
        double dt = 1.0 / cfg.tickRate;
        double dtSub = dt / PHYSICS_SUBSTEPS;
        float r = cfg.playerRadius;

        boolean[][] pairContact = new boolean[n][n];
        boolean[] touchedEnemyFortress = new boolean[n];
        int numLogicalBushes = state.map.logicalBushes.size();
        boolean[][] bushTouchedByTeam = new boolean[numLogicalBushes][2];

        // Pelacak transisi benteng sendiri sepanjang substep untuk tiap pemain
        boolean[] wasTouchingOwnFort = new boolean[n];
        boolean[] touchedOwnFortInTick = new boolean[n];
        int[] lastOwnFortLeaveSubstep = new int[n]; // 0 = tidak keluar, 1..SUBSTEPS = waktu keluar terakhir

        // Rekam kontak pada posisi awal tick (substep 0) agar kontak yang terus berlangsung tetap dievaluasi (05.4, K35)
        recordContactsAtCurrentPositions(
                pairContact, touchedEnemyFortress, bushTouchedByTeam, wasTouchingOwnFort, touchedOwnFortInTick
        );

        // Langkah 2, 3, & 4: Substep stamina, gerak simultan + sliding collision tanpa dorong, & deteksi kontak lintasan
        float[] startX = new float[n];
        float[] startY = new float[n];
        float[] candX = new float[n];
        float[] candY = new float[n];

        for (int sub = 1; sub <= PHYSICS_SUBSTEPS; sub++) {
            for (int i = 0; i < n; i++) {
                Player p = state.players.get(i);
                startX[i] = p.x;
                startY[i] = p.y;

                // Hitung perubahan stamina & jarak tempuh substep ini (Bagian 08 & 09)
                double moveDist = advanceStaminaAndComputeStepDistance(p, dtSub);
                if (moveDist > 0.0 && (p.dirX != 0 || p.dirY != 0)) {
                    double len = Math.hypot(p.dirX, p.dirY);
                    double nx = p.dirX / len;
                    double ny = p.dirY / len;
                    updateFacingDir(p);
                    candX[i] = startX[i] + (float) (nx * moveDist);
                    candY[i] = startY[i] + (float) (ny * moveDist);
                } else {
                    if (p.dirX != 0 || p.dirY != 0) updateFacingDir(p);
                    candX[i] = startX[i];
                    candY[i] = startY[i];
                }

                // Clamp kandidat terhadap objek statis (batas arena, batas penjara tahanan, tembok, & benteng padat)
                clampAgainstStaticWorld(i, p, startX[i], startY[i], candX, candY);
            }

            // Resolusi collision simultan antarpemain (Jacobi tanpa dorongan, independen urutan array/ID)
            resolveSimultaneousPlayerCollisions(startX, startY, candX, candY);

            // Terapkan posisi substep & catat kontak aktual pada substep ini
            for (int i = 0; i < n; i++) {
                Player p = state.players.get(i);
                p.x = candX[i];
                p.y = candY[i];
            }

            boolean[] nowTouchingOwn = new boolean[n];
            recordContactsAtCurrentPositions(
                    pairContact, touchedEnemyFortress, bushTouchedByTeam, nowTouchingOwn, touchedOwnFortInTick
            );

            for (int i = 0; i < n; i++) {
                Player p = state.players.get(i);
                if (p.status.isFree()) {
                    if (wasTouchingOwnFort[i] && !nowTouchingOwn[i]) {
                        lastOwnFortLeaveSubstep[i] = sub;
                    } else if (nowTouchingOwn[i]) {
                        // Kembali menyentuh benteng membatalkan status keluar sebelumnya di tick ini
                        lastOwnFortLeaveSubstep[i] = 0;
                    }
                }
                wasTouchingOwnFort[i] = nowTouchingOwn[i];
            }
        }

        // Langkah 5: Proses seluruh transisi benteng sendiri sesuai urutan waktu aktual -> Nomor Tahap 1
        processOwnFortressTransitions(tick, wasTouchingOwnFort, touchedOwnFortInTick, lastOwnFortLeaveSubstep);
        renumberFromOutsideOrder();

        // Langkah 6: Buat SNAPSHOT status dan nomor hasil Langkah 5 (tidak berubah selama Langkah 7-8)
        FrozenPlayer[] snapshot = new FrozenPlayer[n];
        Map<Integer, Integer> idToIndex = new HashMap<>(n * 2);
        for (int i = 0; i < n; i++) {
            Player p = state.players.get(i);
            snapshot[i] = new FrozenPlayer(p);
            idToIndex.put(p.id, i);
        }

        // Langkah 7a: Kandidat pemenang sentuh benteng lawan (Bagian 13)
        Set<Team> winningTeams = new LinkedHashSet<>();
        boolean[] isDirectWinnerPlayer = new boolean[n];
        for (int i = 0; i < n; i++) {
            if (snapshot[i].status.isFree() && touchedEnemyFortress[i]) {
                winningTeams.add(snapshot[i].team);
                isDirectWinnerPlayer[i] = true;
            }
        }

        // Langkah 7b & 8: Kandidat penangkapan dengan prioritas MENANG > TERTANGKAP (Bagian 10 & 13.2)
        // Map victimIndex -> captorId pertama (hanya untuk log; poin dihitung sekali per korban unik)
        Map<Integer, Integer> capturedVictimToCaptorId = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            if (!snapshot[i].status.isFree()) continue;
            for (int j = i + 1; j < n; j++) {
                if (!snapshot[j].status.isFree()) continue;
                if (!pairContact[i][j]) continue;
                if (snapshot[i].team == snapshot[j].team) continue;

                if (snapshot[i].number < snapshot[j].number) {
                    // i menangkap j, KECUALI j memenangkan pertandingan lewat sentuh benteng lawan di tick ini
                    if (!isDirectWinnerPlayer[j]) {
                        capturedVictimToCaptorId.putIfAbsent(j, snapshot[i].id);
                    }
                } else if (snapshot[j].number < snapshot[i].number) {
                    if (!isDirectWinnerPlayer[i]) {
                        capturedVictimToCaptorId.putIfAbsent(i, snapshot[j].id);
                    }
                }
            }
        }

        // Langkah 7c & 7d: Pemblokiran penjaga & Graf BFS Pembebasan Berantai (Bagian 12)
        Set<Integer> liberatedIndices = computeChainLiberations(snapshot, pairContact);

        // Langkah 9: Terapkan hasil secara bersamaan secara logis
        applyCapturesAndLiberations(tick, snapshot, capturedVictimToCaptorId, liberatedIndices, idToIndex);
        // Tahap kedua pembaruan nomor setelah semua korban tangkapan dikeluarkan dari daftar luar
        renumberFromOutsideOrder();

        // Langkah 10: Perbarui visibilitas & timer reveal semak 2 detik (termasuk efek akhir kontak teleportasi)
        state.bushVisibility.updateAfterTick(
                state.map, state.players, r, bushTouchedByTeam, cfg.revealDurationTicks()
        );

        // Langkah 11: Evaluasi akhir pertandingan sesuai prioritas Bagian 16.2:
        // 1) Sentuh Benteng Lawan > 2) Menyerah > 3) Waktu Habis
        evaluateMatchTermination(tick, winningTeams);
    }

    // =========================================================================
    // LANGKAH 1: INPUT & TIMEOUT UDP
    // =========================================================================
    private void applyQueuedCommands(long tick) {
        List<InputQueue.Command> cmds = inputQueue.drain();
        long nowMs = System.currentTimeMillis();

        for (InputQueue.Command c : cmds) {
            Player p = state.findPlayerById(c.playerId);
            if (p == null) continue;
            if (c.type == InputQueue.CommandType.MOVE) {
                p.dirX = c.dirX;
                p.dirY = c.dirY;
                p.sprintHeld = c.flag;
                p.lastUdpTimeMs = nowMs;
            } else if (c.type == InputQueue.CommandType.SURRENDER) {
                state.surrenderVote.setVote(p.team, p.id, c.flag);
                if (listener != null) {
                    listener.onSurrenderVoteChanged(
                            tick, p.team,
                            state.surrenderVote.getVoteCount(p.team),
                            state.surrenderVote.getNeededVotes(p.team)
                    );
                }
            }
        }

        if (enforceUdpTimeout && state.config.udpTimeoutMs > 0) {
            for (Player p : state.players) {
                if (p.lastUdpTimeMs > 0 && (nowMs - p.lastUdpTimeMs) > state.config.udpTimeoutMs) {
                    p.dirX = 0;
                    p.dirY = 0;
                    p.sprintHeld = false;
                }
            }
        }
    }

    // =========================================================================
    // LANGKAH 2: STAMINA, SPRINT, & ZONA REGENERASI (+15%)
    // =========================================================================
    private double advanceStaminaAndComputeStepDistance(Player p, double dtSub) {
        GameConfig cfg = state.config;
        Circle ownRegen = state.getRegenZone(p.team);
        // Bagian 09.1: Penentu zona regenerasi adalah TITIK TENGAH pemain, bukan tepi hitbox
        boolean inOwnRegen = ownRegen.containsPoint(p.x, p.y, 0.05f);
        double regenFactor = inOwnRegen ? (1.0 + cfg.fortressRegenBonus) : 1.0;

        boolean hasDir = (p.dirX != 0 || p.dirY != 0);
        if (!hasDir) {
            // Bagian 08.2 & 08.3: Menahan sprint tanpa arah efektif = IDLE, regen cepat
            p.sprintActive = false;
            p.moveState = MoveState.IDLE;
            double rate = cfg.regenIdlePerSec * regenFactor;
            p.stamina = clampStamina(p.stamina + rate * dtSub, cfg.staminaMax);
            return 0.0;
        }

        double vWalk = cfg.playerSpeed;
        double vSprint = vWalk * cfg.sprintMultiplier;

        if (!p.sprintHeld) {
            p.sprintActive = false;
            p.moveState = MoveState.WALK;
            double rate = cfg.regenWalkPerSec * regenFactor;
            p.stamina = clampStamina(p.stamina + rate * dtSub, cfg.staminaMax);
            return vWalk * dtSub;
        }

        // Tombol sprint ditahan + ada arah efektif
        boolean canSprintNow = (p.stamina >= cfg.sprintMinStart - 1e-9)
                || (p.sprintActive && p.stamina > 1e-12);

        if (canSprintNow) {
            p.sprintActive = true;
            double cost = cfg.sprintCostPerSec;
            double maxSprintTime = p.stamina / cost;

            if (maxSprintTime >= dtSub) {
                // Cukup stamina untuk sprint sepanjang dtSub penuh (zona sendiri tidak memberi bonus saat sprint)
                p.stamina = clampStamina(p.stamina - cost * dtSub, cfg.staminaMax);
                if (p.stamina <= 1e-9) {
                    p.stamina = 0.0;
                    p.sprintActive = false;
                }
                p.moveState = MoveState.SPRINT;
                return vSprint * dtSub;
            } else {
                // Bagian 08.4 (Kasus G & K31): Stamina habis di tengah interval -> split t_sprint dan t_sisa WALK
                double tSprint = Math.max(0.0, maxSprintTime);
                double tWalk = Math.max(0.0, dtSub - tSprint);
                p.stamina = 0.0;
                p.sprintActive = false;

                double walkRegenRate = cfg.regenWalkPerSec * regenFactor;
                p.stamina = clampStamina(walkRegenRate * tWalk, cfg.staminaMax);
                if (p.stamina >= cfg.sprintMinStart - 1e-9) {
                    p.sprintActive = true;
                    p.moveState = MoveState.SPRINT;
                } else {
                    p.moveState = MoveState.WALK;
                }
                return vSprint * tSprint + vWalk * tWalk;
            }
        } else {
            // Stamina < 10 dan sebelumnya tidak sedang sprint -> WALK sampai mencapai 10 lalu otomatis SPRINT
            double walkRegenRate = cfg.regenWalkPerSec * regenFactor;
            double needed = cfg.sprintMinStart - p.stamina;
            double tToStart = needed / walkRegenRate;

            if (tToStart < dtSub) {
                double tSprint = dtSub - tToStart;
                p.sprintActive = true;
                p.moveState = MoveState.SPRINT;
                p.stamina = clampStamina(cfg.sprintMinStart - cfg.sprintCostPerSec * tSprint, cfg.staminaMax);
                if (p.stamina <= 1e-9) {
                    p.stamina = 0.0;
                    p.sprintActive = false;
                }
                return vWalk * tToStart + vSprint * tSprint;
            } else {
                p.sprintActive = false;
                p.moveState = MoveState.WALK;
                p.stamina = clampStamina(p.stamina + walkRegenRate * dtSub, cfg.staminaMax);
                return vWalk * dtSub;
            }
        }
    }

    private static double clampStamina(double val, double max) {
        if (val < 0.0) return 0.0;
        if (val > max) return max;
        return val;
    }

    private static void updateFacingDir(Player p) {
        if (p.dirX < 0) p.facingDir = 1;
        else if (p.dirX > 0) p.facingDir = 2;
        else if (p.dirY < 0) p.facingDir = 3;
        else if (p.dirY > 0) p.facingDir = 0;
    }

    // =========================================================================
    // LANGKAH 3 & 4: FISIKA COLLISION PADAT SIMULTAN & REKAMAN KONTAK
    // =========================================================================
    private void clampAgainstStaticWorld(int idx, Player p, float sx, float sy,
                                         float[] candX, float[] candY) {
        float r = state.config.playerRadius;
        float x = candX[idx];
        float y = candY[idx];

        // 1. Jika TAHANAN, seluruh hitbox wajib tetap di dalam penjara yang menahannya (Bagian 11.1)
        if (p.status == Status.TAHANAN) {
            Rect jail = state.getPrisonOwnedBy(p.team.opposite());
            x = Math.max(jail.x + r, Math.min(jail.x + jail.w - r, x));
            y = Math.max(jail.y + r, Math.min(jail.y + jail.h - r, y));
        }

        // 2. Batas luar arena
        x = Math.max(r, Math.min(state.map.width - r, x));
        y = Math.max(r, Math.min(state.map.height - r, y));

        // 3. Tembok padat (sliding per sumbu X lalu Y agar bisa meluncur menyusuri permukaan tembok)
        for (Rect wall : state.map.walls) {
            if (wall.touchesCircle(new Circle(x, y, r - 0.02f), 0.0f)) {
                // Coba tahan X saja
                boolean xOnlyClear = !wall.touchesCircle(new Circle(sx, y, r - 0.02f), 0.0f);
                boolean yOnlyClear = !wall.touchesCircle(new Circle(x, sy, r - 0.02f), 0.0f);
                if (xOnlyClear && !yOnlyClear) {
                    x = pushCircleAxisOutOfRectX(sx, y, r, x, wall);
                } else if (yOnlyClear && !xOnlyClear) {
                    y = pushCircleAxisOutOfRectY(x, sy, r, y, wall);
                } else {
                    float[] pushed = pushCircleOutOfRect(x, y, r, wall);
                    x = pushed[0];
                    y = pushed[1];
                }
            }
        }

        // 4. Objek padat kedua Benteng (lingkaran padat, mendukung gerak mengelilingi permukaan)
        float[] pZ = pushCircleOutOfCircle(x, y, r, state.fortressZ);
        x = pZ[0];
        y = pZ[1];
        float[] pX = pushCircleOutOfCircle(x, y, r, state.fortressX);
        x = pX[0];
        y = pX[1];

        // Jaga batas akhir sekali lagi
        if (p.status == Status.TAHANAN) {
            Rect jail = state.getPrisonOwnedBy(p.team.opposite());
            x = Math.max(jail.x + r, Math.min(jail.x + jail.w - r, x));
            y = Math.max(jail.y + r, Math.min(jail.y + jail.h - r, y));
        }
        x = Math.max(r, Math.min(state.map.width - r, x));
        y = Math.max(r, Math.min(state.map.height - r, y));

        candX[idx] = x;
        candY[idx] = y;
    }

    private static float pushCircleAxisOutOfRectX(float sx, float y, float r, float targetX, Rect rect) {
        if (targetX > sx && sx <= rect.x) {
            return Math.min(targetX, rect.x - r);
        } else if (targetX < sx && sx >= rect.x + rect.w) {
            return Math.max(targetX, rect.x + rect.w + r);
        }
        return sx;
    }

    private static float pushCircleAxisOutOfRectY(float x, float sy, float r, float targetY, Rect rect) {
        if (targetY > sy && sy <= rect.y) {
            return Math.min(targetY, rect.y - r);
        } else if (targetY < sy && sy >= rect.y + rect.h) {
            return Math.max(targetY, rect.y + rect.h + r);
        }
        return sy;
    }

    private static float[] pushCircleOutOfRect(float cx, float cy, float r, Rect rect) {
        float closestX = Math.max(rect.x, Math.min(cx, rect.x + rect.w));
        float closestY = Math.max(rect.y, Math.min(cy, rect.y + rect.h));
        float dx = cx - closestX;
        float dy = cy - closestY;
        float distSq = dx * dx + dy * dy;
        if (distSq >= r * r) {
            return new float[]{cx, cy};
        }
        float dist = (float) Math.sqrt(distSq);
        if (dist > 1e-4f) {
            float push = r - dist;
            return new float[]{cx + (dx / dist) * push, cy + (dy / dist) * push};
        }
        // Pusat berada di dalam persegi: dorong ke tepi terdekat
        float dLeft = Math.abs(cx - rect.x);
        float dRight = Math.abs((rect.x + rect.w) - cx);
        float dTop = Math.abs(cy - rect.y);
        float dBot = Math.abs((rect.y + rect.h) - cy);
        float min = Math.min(Math.min(dLeft, dRight), Math.min(dTop, dBot));
        if (min == dLeft) return new float[]{rect.x - r, cy};
        if (min == dRight) return new float[]{rect.x + rect.w + r, cy};
        if (min == dTop) return new float[]{cx, rect.y - r};
        return new float[]{cx, rect.y + rect.h + r};
    }

    private static float[] pushCircleOutOfCircle(float cx, float cy, float r, Circle solid) {
        float dx = cx - solid.cx;
        float dy = cy - solid.cy;
        float minDist = r + solid.r;
        float distSq = dx * dx + dy * dy;
        if (distSq >= minDist * minDist) {
            return new float[]{cx, cy};
        }
        float dist = (float) Math.sqrt(distSq);
        if (dist < 1e-4f) {
            return new float[]{solid.cx + minDist, solid.cy};
        }
        float push = minDist - dist;
        return new float[]{cx + (dx / dist) * push, cy + (dy / dist) * push};
    }

    /**
     * Solver Jacobi simultan untuk collision antarpemain tanpa dorongan/knockback (Bagian 05.2 & 05.3).
     * Pemain yang diam (approach == 0) menerima bobot koreksi 0 sehingga tidak pernah terdorong
     * oleh pemain lain yang menabraknya; hasil sepenuhnya simetris dan independen dari urutan array/ID.
     */
    private void resolveSimultaneousPlayerCollisions(float[] startX, float[] startY,
                                                     float[] candX, float[] candY) {
        int n = state.players.size();
        float minDist = 2.0f * state.config.playerRadius;
        float[] corrX = new float[n];
        float[] corrY = new float[n];
        int[] corrCount = new int[n];

        for (int iter = 0; iter < 5; iter++) {
            boolean anyOverlap = false;
            for (int i = 0; i < n; i++) {
                corrX[i] = 0.0f;
                corrY[i] = 0.0f;
                corrCount[i] = 0;
            }

            for (int i = 0; i < n; i++) {
                for (int j = i + 1; j < n; j++) {
                    float dx = candX[i] - candX[j];
                    float dy = candY[i] - candY[j];
                    float distSq = dx * dx + dy * dy;
                    if (distSq >= (minDist - 1e-4f) * (minDist - 1e-4f)) continue;

                    anyOverlap = true;
                    float dist = (float) Math.sqrt(distSq);
                    float nx, ny;
                    if (dist > 1e-4f) {
                        nx = dx / dist;
                        ny = dy / dist;
                    } else {
                        float sdx = startX[i] - startX[j];
                        float sdy = startY[i] - startY[j];
                        float sdist = (float) Math.hypot(sdx, sdy);
                        nx = sdist > 1e-4f ? (sdx / sdist) : 1.0f;
                        ny = sdist > 1e-4f ? (sdy / sdist) : 0.0f;
                    }

                    float overlap = minDist - dist;
                    // Hitung komponen gerak maju masing-masing menuju lawan pada substep ini
                    float moveIx = candX[i] - startX[i];
                    float moveIy = candY[i] - startY[i];
                    float moveJx = candX[j] - startX[j];
                    float moveJy = candY[j] - startY[j];

                    float appI = Math.max(0.0f, -(moveIx * nx + moveIy * ny));
                    float appJ = Math.max(0.0f, (moveJx * nx + moveJy * ny));
                    float sumApp = appI + appJ;

                    float wI, wJ;
                    if (sumApp > 1e-5f) {
                        wI = appI / sumApp;
                        wJ = appJ / sumApp;
                    } else {
                        // Jika awalnya sudah bersinggungan, tahan hanya pihak yang bergerak pada substep ini
                        float magI = (float) Math.hypot(moveIx, moveIy);
                        float magJ = (float) Math.hypot(moveJx, moveJy);
                        if (magI + magJ > 1e-5f) {
                            wI = magI / (magI + magJ);
                            wJ = magJ / (magI + magJ);
                        } else {
                            wI = 0.5f;
                            wJ = 0.5f;
                        }
                    }

                    if (wI > 0.0f) {
                        corrX[i] += nx * (overlap * wI);
                        corrY[i] += ny * (overlap * wI);
                        corrCount[i]++;
                    }
                    if (wJ > 0.0f) {
                        corrX[j] -= nx * (overlap * wJ);
                        corrY[j] -= ny * (overlap * wJ);
                        corrCount[j]++;
                    }
                }
            }

            if (!anyOverlap) break;

            for (int i = 0; i < n; i++) {
                if (corrCount[i] > 0) {
                    candX[i] += corrX[i];
                    candY[i] += corrY[i];
                    clampAgainstStaticWorld(i, state.players.get(i), startX[i], startY[i], candX, candY);
                }
            }
        }
    }

    private void recordContactsAtCurrentPositions(
            boolean[][] pairContact,
            boolean[] touchedEnemyFortress,
            boolean[][] bushTouchedByTeam,
            boolean[] outTouchingOwnFort,
            boolean[] touchedOwnFortInTick
    ) {
        int n = state.players.size();
        float r = state.config.playerRadius;

        for (int i = 0; i < n; i++) {
            Player pi = state.players.get(i);
            Circle hbi = pi.hitbox(r);

            Circle ownFort = state.getFortress(pi.team);
            Circle enemyFort = state.getFortress(pi.team.opposite());

            boolean ownTouch = hbi.touchesOrOverlaps(ownFort, CONTACT_EPS);
            outTouchingOwnFort[i] = ownTouch;
            if (ownTouch) {
                touchedOwnFortInTick[i] = true;
            }
            if (hbi.touchesOrOverlaps(enemyFort, CONTACT_EPS)) {
                touchedEnemyFortress[i] = true;
            }

            for (MapData.LogicalBush lb : state.map.logicalBushes) {
                if (lb.touchesCircle(hbi, CONTACT_EPS)) {
                    bushTouchedByTeam[lb.id][pi.team.ordinal()] = true;
                }
            }

            for (int j = i + 1; j < n; j++) {
                Player pj = state.players.get(j);
                if (hbi.touchesOrOverlaps(pj.hitbox(r), CONTACT_EPS)) {
                    if (!isBlockedByWall(pi.x, pi.y, pj.x, pj.y)) {
                        pairContact[i][j] = true;
                        pairContact[j][i] = true;
                    }
                }
            }
        }
    }

    private boolean isBlockedByWall(float x1, float y1, float x2, float y2) {
        for (Rect wall : state.map.walls) {
            if (wall.blocksSegment(x1, y1, x2, y2)) {
                return true;
            }
        }
        return false;
    }

    // =========================================================================
    // LANGKAH 5: TRANSISI BENTENG SENDIRI & PENGACAKAN KELUAR BERSAMAAN
    // =========================================================================
    private void processOwnFortressTransitions(
            long tick,
            boolean[] touchingOwnAtEnd,
            boolean[] touchedOwnInTick,
            int[] lastLeaveSubstep
    ) {
        int n = state.players.size();

        // 1. Semua pemain bebas yang menyentuh benteng sendiri di tick ini (termasuk sebentar)
        //    dilepas dahulu dari posisi urutan lama mereka (Bagian 07.2 R2 & 07.4).
        for (int i = 0; i < n; i++) {
            Player p = state.players.get(i);
            if (!p.status.isFree()) continue;
            if (touchedOwnInTick[i] && touchingOwnAtEnd[i]) {
                state.outsideOrder.remove(Integer.valueOf(p.id));
                p.status = Status.BENTENG;
                p.number = 0;
            }
        }

        // 2. Kelompokkan pemain yang keluar benteng sendiri berdasarkan substep keluar aktual (1..SUBSTEPS).
        //    Substep lebih kecil keluar lebih awal; substep lebih besar keluar lebih akhir (mendapat nomor lebih kecil).
        for (int sub = 1; sub <= PHYSICS_SUBSTEPS; sub++) {
            List<Player> leavingGroup = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Player p = state.players.get(i);
                if (!p.status.isFree()) continue;
                if (!touchingOwnAtEnd[i] && lastLeaveSubstep[i] == sub) {
                    leavingGroup.add(p);
                }
            }
            // Cek juga pemain berstatus BENTENG yang ditempatkan manual di luar benteng pada tes unit
            if (sub == 1) {
                for (int i = 0; i < n; i++) {
                    Player p = state.players.get(i);
                    if (p.status == Status.BENTENG && !touchedOwnInTick[i] && !touchingOwnAtEnd[i]) {
                        leavingGroup.add(p);
                    }
                }
            }

            if (leavingGroup.isEmpty()) continue;

            // Bagian 07.3: Jika beberapa pemain keluar pada waktu yang benar-benar sama, acak urutan mereka sekali!
            if (leavingGroup.size() > 1) {
                Collections.shuffle(leavingGroup, state.rng);
            }

            // Sisipkan ke depan outsideOrder sehingga leavingGroup.get(0) mendapat nomor 1, dst.
            for (int k = leavingGroup.size() - 1; k >= 0; k--) {
                Player leaver = leavingGroup.get(k);
                state.outsideOrder.remove(Integer.valueOf(leaver.id));
                state.outsideOrder.add(0, leaver.id);
                leaver.status = Status.LUAR;
            }

            if (listener != null) {
                renumberFromOutsideOrder();
                for (Player leaver : leavingGroup) {
                    listener.onPlayerExitedFortress(tick, leaver);
                }
            }
        }
    }

    public void renumberFromOutsideOrder() {
        for (int idx = 0; idx < state.outsideOrder.size(); idx++) {
            Player p = state.findPlayerById(state.outsideOrder.get(idx));
            if (p != null && p.status == Status.LUAR) {
                p.number = idx + 1;
            }
        }
        for (Player p : state.players) {
            if (p.status == Status.BENTENG) {
                p.number = 0;
            } else if (p.status == Status.TAHANAN || p.status == Status.MANTAN) {
                p.number = state.numberT;
            }
        }
    }

    // =========================================================================
    // LANGKAH 7c & 7d: GRAF BFS PEMBEBASAN BERANTAI (BAGIAN 12 MVP 1.1)
    // =========================================================================
    private Set<Integer> computeChainLiberations(FrozenPlayer[] snapshot, boolean[][] pairContact) {
        int n = snapshot.length;
        Set<Integer> liberated = new LinkedHashSet<>();

        for (Team team : Team.values()) {
            boolean[] isPrisoner = new boolean[n];
            boolean[] isBlocked = new boolean[n];

            // 1 & 2. Ambil tahanan tim ini & tandai yang disentuh penjaga lawan bebas bernomor < T (12.2)
            for (int i = 0; i < n; i++) {
                if (snapshot[i].team == team && snapshot[i].status == Status.TAHANAN) {
                    isPrisoner[i] = true;
                    for (int j = 0; j < n; j++) {
                        if (!pairContact[i][j]) continue;
                        if (snapshot[j].team != team
                                && snapshot[j].status.isFree()
                                && snapshot[j].number < state.numberT) {
                            isBlocked[i] = true;
                            break;
                        }
                    }
                }
            }

            // 3, 5, & 6. Akar adalah tahanan tak terblokir yang berkontak langsung dengan pembebas sah satu tim
            Queue<Integer> bfs = new ArrayDeque<>();
            boolean[] visited = new boolean[n];
            for (int i = 0; i < n; i++) {
                if (!isPrisoner[i] || isBlocked[i]) continue;
                for (int j = 0; j < n; j++) {
                    if (pairContact[i][j] && snapshot[j].team == team && snapshot[j].status.isFree()) {
                        visited[i] = true;
                        bfs.add(i);
                        break;
                    }
                }
            }

            // Telusuri rantai sesama tahanan yang tidak terblokir (jalur alternatif tetap hidup!)
            while (!bfs.isEmpty()) {
                int curr = bfs.poll();
                liberated.add(curr);
                for (int next = 0; next < n; next++) {
                    if (isPrisoner[next] && !isBlocked[next] && !visited[next] && pairContact[curr][next]) {
                        visited[next] = true;
                        bfs.add(next);
                    }
                }
            }
        }
        return liberated;
    }

    // =========================================================================
    // LANGKAH 9: PENERAPAN TANGKAPAN, SPAWN PENJARA AMAN, & PEMBEBASAN
    // =========================================================================
    private void applyCapturesAndLiberations(
            long tick,
            FrozenPlayer[] snapshot,
            Map<Integer, Integer> capturedVictimToCaptorId,
            Set<Integer> liberatedIndices,
            Map<Integer, Integer> idToIndex
    ) {
        // 1. Kumpulkan semua indeks korban unik
        List<Integer> victimIndices = new ArrayList<>(capturedVictimToCaptorId.keySet());
        // Acak urutan alokasi slot penjara agar tidak ada bias slot awal (Acuan 11.3)
        if (victimIndices.size() > 1) {
            Collections.shuffle(victimIndices, state.rng);
        }

        // 2. Kosongkan posisi lama semua korban terlebih dahulu (Bagian 11.3 Langkah 2)
        Set<Integer> movingSet = new LinkedHashSet<>(victimIndices);
        List<Player> stationaryPlayers = new ArrayList<>();
        for (int i = 0; i < state.players.size(); i++) {
            if (!movingSet.contains(i)) {
                stationaryPlayers.add(state.players.get(i));
            }
        }

        // 3. Alokasikan posisi acak valid tanpa overlap/menempel pada pemain mana pun (11.2 & 11.3)
        List<Player> allocatedSoFar = new ArrayList<>(stationaryPlayers);
        for (int vIdx : victimIndices) {
            Player victim = state.players.get(vIdx);
            int prevNumber = snapshot[vIdx].number;
            Team captorTeam = victim.team.opposite();
            Rect targetPrison = state.getPrisonOwnedBy(captorTeam);

            float[] spawnPos = findValidPrisonSpawnPosition(targetPrison, allocatedSoFar);
            victim.x = spawnPos[0];
            victim.y = spawnPos[1];
            victim.status = Status.TAHANAN;
            victim.number = state.numberT;
            // Bagian 11.4: Teleportasi menghentikan sprint menjadi diam, tetapi mempertahankan nilai stamina E
            victim.sprintActive = false;
            victim.moveState = MoveState.IDLE;

            state.outsideOrder.remove(Integer.valueOf(victim.id));
            state.scoreBoard.addCapture(captorTeam);
            allocatedSoFar.add(victim);

            if (listener != null) {
                int captorId = capturedVictimToCaptorId.get(vIdx);
                listener.onCapture(tick, captorId, victim, prevNumber, captorTeam);
            }
        }

        // 4. Terapkan pembebasan tahanan (tanpa teleportasi, tanpa reset stamina/sprint - Bagian 11.4 & 12.5)
        List<Player> freedList = new ArrayList<>();
        for (int fIdx : liberatedIndices) {
            if (movingSet.contains(fIdx)) continue;
            Player prisoner = state.players.get(fIdx);
            prisoner.status = Status.MANTAN;
            prisoner.number = state.numberT;
            freedList.add(prisoner);
        }
        if (!freedList.isEmpty() && listener != null) {
            listener.onLiberated(tick, freedList);
        }
    }

    private float[] findValidPrisonSpawnPosition(Rect prison, List<Player> occupiedPlayers) {
        float r = state.config.playerRadius;
        float minX = prison.x + r;
        float maxX = prison.x + prison.w - r;
        float minY = prison.y + r;
        float maxY = prison.y + prison.h - r;

        if (maxX < minX) minX = maxX = prison.x + prison.w / 2.0f;
        if (maxY < minY) minY = maxY = prison.y + prison.h / 2.0f;

        // Harus berjarak > 2*r (tidak overlap dan tidak menempel langsung - Bagian 11.2b)
        float requiredClearDist = 2.0f * r + 1.0f;

        // Percobaan sampling acak terlebih dahulu
        for (int attempt = 0; attempt < 120; attempt++) {
            float cx = minX + state.rng.nextFloat() * Math.max(0.0f, maxX - minX);
            float cy = minY + state.rng.nextFloat() * Math.max(0.0f, maxY - minY);
            if (isClearPrisonSlot(cx, cy, requiredClearDist, occupiedPlayers)) {
                return new float[]{cx, cy};
            }
        }

        // Fallback deterministik: pindai grid kandidat acak di dalam penjara (Acuan 11.3 & 19.4)
        List<float[]> candidates = new ArrayList<>();
        float step = Math.max(4.0f, r * 0.7f);
        for (float gy = minY; gy <= maxY + 0.01f; gy += step) {
            for (float gx = minX; gx <= maxX + 0.01f; gx += step) {
                candidates.add(new float[]{Math.min(gx, maxX), Math.min(gy, maxY)});
            }
        }
        Collections.shuffle(candidates, state.rng);

        float[] bestCandidate = new float[]{(minX + maxX) / 2.0f, (minY + maxY) / 2.0f};
        double bestMinDist = -1.0;

        for (float[] cand : candidates) {
            if (isClearPrisonSlot(cand[0], cand[1], requiredClearDist, occupiedPlayers)) {
                return cand;
            }
            double minD = minDistanceToPlayers(cand[0], cand[1], occupiedPlayers);
            if (minD > bestMinDist) {
                bestMinDist = minD;
                bestCandidate = cand;
            }
        }
        return bestCandidate;
    }

    private boolean isClearPrisonSlot(float cx, float cy, float minClearDist, List<Player> others) {
        Circle c = new Circle(cx, cy, state.config.playerRadius);
        for (Rect wall : state.map.walls) {
            if (wall.touchesCircle(c, 0.5f)) return false;
        }
        return minDistanceToPlayers(cx, cy, others) > minClearDist;
    }

    private static double minDistanceToPlayers(float cx, float cy, List<Player> others) {
        double min = Double.MAX_VALUE;
        for (Player p : others) {
            double d = Math.hypot(cx - p.x, cy - p.y);
            if (d < min) min = d;
        }
        return min;
    }

    // =========================================================================
    // LANGKAH 11: PRIORITAS AKHIR PERTANDINGAN (BAGIAN 16.2 MVP 1.1)
    // =========================================================================
    private void evaluateMatchTermination(long tick, Set<Team> winningTeams) {
        // Prioritas 1: Sentuh Benteng Lawan
        if (!winningTeams.isEmpty()) {
            if (winningTeams.size() == 2) {
                finishMatch(tick, Protocol.RES_DRAW, Protocol.REASON_TOUCH);
            } else {
                Team winner = winningTeams.iterator().next();
                finishMatch(tick, winner == Team.Z ? Protocol.RES_WIN_Z : Protocol.RES_WIN_X, Protocol.REASON_TOUCH);
            }
            return;
        }

        // Prioritas 2: Menyerah (> 50% anggota tim; dievaluasi bersama kedua tim pada tick ini)
        boolean zSurrender = state.surrenderVote.hasReachedThreshold(Team.Z);
        boolean xSurrender = state.surrenderVote.hasReachedThreshold(Team.X);
        if (zSurrender || xSurrender) {
            if (zSurrender && xSurrender) {
                finishMatch(tick, Protocol.RES_DRAW, Protocol.REASON_SURRENDER);
            } else if (zSurrender) {
                finishMatch(tick, Protocol.RES_WIN_X, Protocol.REASON_SURRENDER);
            } else {
                finishMatch(tick, Protocol.RES_WIN_Z, Protocol.REASON_SURRENDER);
            }
            return;
        }

        // Prioritas 3: Waktu Habis (khusus mode berbatas waktu: modeTimeSeconds > 0)
        if (state.config.modeTimeSeconds > 0) {
            long maxTicks = (long) state.config.modeTimeSeconds * state.config.tickRate;
            if (tick + 1 >= maxTicks) {
                int scoreZ = state.scoreBoard.computeScore(Team.Z, state.players, state.config);
                int scoreX = state.scoreBoard.computeScore(Team.X, state.players, state.config);
                String res;
                if (scoreZ > scoreX) res = Protocol.RES_WIN_Z;
                else if (scoreX > scoreZ) res = Protocol.RES_WIN_X;
                else res = Protocol.RES_DRAW;
                finishMatch(tick, res, Protocol.REASON_TIMEUP);
            }
        }
    }

    private void finishMatch(long tick, String result, String reason) {
        state.ended = true;
        state.endResult = result;
        state.endReason = reason;
        state.endTick = tick;

        int scoreZ = state.scoreBoard.computeScore(Team.Z, state.players, state.config);
        int scoreX = state.scoreBoard.computeScore(Team.X, state.players, state.config);
        if (listener != null) {
            listener.onMatchEnded(tick, result, reason, scoreZ, scoreX);
        }
    }
}
