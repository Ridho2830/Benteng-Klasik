package benteng.server;

import benteng.common.Circle;
import benteng.common.GameConfig;
import benteng.common.MapData;
import benteng.common.MoveState;
import benteng.common.Player;
import benteng.common.Rect;
import benteng.common.Status;
import benteng.common.Team;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Menyimpan seluruh keadaan pertandingan otoritatif di server (Prinsip D4: selama pertandingan
 * berlangsung, hanya thread GameLoop yang mengubah isi GameState).
 */
public class GameState {
    public final GameConfig config;
    public MapData map;

    public int teamSizeZ = 0;
    public int teamSizeX = 0;
    public int maxTeamSize = 1;
    public int totalPlayers = 0; // N
    public int numberT = 1;      // T = N + 1 (Bagian 02 MVP 1.1)

    public final List<Player> players = new ArrayList<>();
    // Daftar berurutan ID Pemain Luar: indeks 0 adalah yang terbaru keluar benteng -> nomor 1
    public final List<Integer> outsideOrder = new ArrayList<>();

    // Geometri aktif setelah diskalakan menurut jumlah anggota per tim
    public Circle fortressZ;
    public Circle fortressX;
    public Circle regenZoneZ;
    public Circle regenZoneX;
    public Rect prisonZ;
    public Rect prisonX;

    public final ScoreBoard scoreBoard = new ScoreBoard();
    public final SurrenderVote surrenderVote = new SurrenderVote();
    public final BushVisibility bushVisibility = new BushVisibility();
    public final Random rng;

    public boolean matchStarted = false;
    public boolean ended = false;
    public String endResult = ""; // WIN_Z, WIN_X, DRAW
    public String endReason = ""; // TOUCH, SURRENDER, TIMEUP
    public long endTick = -1L;

    public GameState(GameConfig config, MapData map) {
        this(config, map, new Random());
    }

    public GameState(GameConfig config, MapData map, Random rng) {
        this.config = config;
        this.map = map;
        this.rng = rng;
    }

    public Player findPlayerById(int id) {
        for (Player p : players) {
            if (p.id == id) return p;
        }
        return null;
    }

    public Circle getFortress(Team t) {
        return t == Team.Z ? fortressZ : fortressX;
    }

    public Circle getRegenZone(Team t) {
        return t == Team.Z ? regenZoneZ : regenZoneX;
    }

    public Rect getPrisonOwnedBy(Team ownerTeam) {
        return ownerTeam == Team.Z ? prisonZ : prisonX;
    }

    /**
     * Inisialisasi seluruh pemain pada awal pertandingan sesuai Bagian 03.3 & 19.2 MVP 1.1:
     * - Semua bebas, Pemain Benteng, nomor 0, stamina 100, diam.
     * - Posisi awal berbeda, tidak bertumpuk, tidak di dalam objek benteng, seluruhnya menyentuh benteng sendiri.
     * - Penjara kosong, tangkapan 0, daftar pemain luar kosong, suara menyerah tidak aktif.
     * Siapkan roster, geometri, penomoran, posisi awal, serta penghitung pertandingan.
     */
    public void initializeMatch() {
        List<Player> teamZList = new ArrayList<>();
        List<Player> teamXList = new ArrayList<>();
        for (Player p : players) {
            if (p.team == Team.Z) teamZList.add(p);
            else teamXList.add(p);
        }

        this.teamSizeZ = teamZList.size();
        this.teamSizeX = teamXList.size();
        this.maxTeamSize = Math.max(1, Math.max(teamSizeZ, teamSizeX));
        this.totalPlayers = players.size();
        this.numberT = this.totalPlayers + 1;

        this.fortressZ = map.getFortress(Team.Z, config, maxTeamSize);
        this.fortressX = map.getFortress(Team.X, config, maxTeamSize);
        this.regenZoneZ = map.getRegenZone(Team.Z, config, maxTeamSize);
        this.regenZoneX = map.getRegenZone(Team.X, config, maxTeamSize);
        this.prisonZ = map.getPrison(Team.Z, config, maxTeamSize);
        this.prisonX = map.getPrison(Team.X, config, maxTeamSize);

        // Bagian 11.3 & K21: pastikan tiap penjara punya minimal N slot spawn terjamin
        // sebelum pertandingan dimulai. Gagal di sini = kesalahan desain map, bukan runtime.
        validatePrisonCapacity(Team.Z, prisonZ);
        validatePrisonCapacity(Team.X, prisonX);

        this.outsideOrder.clear();
        this.scoreBoard.reset();
        this.surrenderVote.reset(Math.max(1, teamSizeZ), Math.max(1, teamSizeX));

        placeInitialTeamOnFortress(teamZList, fortressZ, true);
        placeInitialTeamOnFortress(teamXList, fortressX, false);

        this.bushVisibility.initialize(map, players, config.playerRadius);

        this.matchStarted = true;
        this.ended = false;
        this.endResult = "";
        this.endReason = "";
        this.endTick = -1L;
    }

    /**
     * Jarak antar-slot spawn penjara. Dua slot berjarak lebih dari 2 * (2r + 1)
     * menjamin satu pemain tidak dapat "menutup" (berjarak <= 2r + 1) dua slot
     * sekaligus. Dengan N slot dan paling banyak N-1 pemain lain, selalu ada
     * minimal satu slot yang bersih (Acuan 11.3, dengan d = 2r).
     */
    public static float prisonSlotSpacing(float playerRadius) {
        return 4.0f * playerRadius + 3.0f;
    }

    /**
     * Grid kandidat spawn yang valid terhadap geometri penjara dan tembok:
     * seluruh hitbox muat di penjara dan tidak menyentuh tembok mana pun.
     */
    public static List<float[]> prisonSlotGrid(Rect prison, float r, List<Rect> walls) {
        List<float[]> slots = new ArrayList<>();
        float minX = prison.x + r, maxX = prison.x + prison.w - r;
        float minY = prison.y + r, maxY = prison.y + prison.h - r;
        if (maxX < minX || maxY < minY) return slots;

        float step = prisonSlotSpacing(r);
        int cols = (int) Math.floor((maxX - minX) / step) + 1;
        int rows = (int) Math.floor((maxY - minY) / step) + 1;
        // Ratakan grid di tengah penjara agar sisa ruang terbagi ke kedua sisi
        float offX = ((maxX - minX) - (cols - 1) * step) / 2.0f;
        float offY = ((maxY - minY) - (rows - 1) * step) / 2.0f;

        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                float cx = minX + offX + col * step;
                float cy = minY + offY + row * step;
                Circle c = new Circle(cx, cy, r);
                boolean hitsWall = false;
                for (Rect wall : walls) {
                    if (wall.touchesCircle(c, 0.5f)) {
                        hitsWall = true;
                        break;
                    }
                }
                if (!hitsWall) slots.add(new float[]{cx, cy});
            }
        }
        return slots;
    }

    private void validatePrisonCapacity(Team owner, Rect prison) {
        int slots = prisonSlotGrid(prison, config.playerRadius, map.walls).size();
        if (slots < totalPlayers) {
            throw new IllegalStateException(String.format(
                    "Penjara tim %s di map '%s' hanya punya %d slot spawn terjamin, butuh %d (N pemain). "
                    + "Perbesar penjara atau kurangi pemain (Bagian 11.3 / K21).",
                    owner, map.name, slots, totalPlayers));
        }
    }

    private void placeInitialTeamOnFortress(List<Player> members, Circle fort, boolean facingRight) {
        int n = members.size();
        if (n == 0) return;

        // Pusat pemain berada tepat menempel permukaan luar benteng: jarak = fort.r + playerRadius
        float ringR = fort.r + config.playerRadius;
        double baseAngle = facingRight ? 0.0 : Math.PI;
        double spread = Math.min(Math.PI * 1.35, Math.max(0.55, (n - 1) * 0.42));

        for (int i = 0; i < n; i++) {
            Player p = members.get(i);
            double offset = (n == 1) ? 0.0 : (-spread / 2.0 + (spread * i) / (n - 1));
            double angle = baseAngle + offset;

            p.x = fort.cx + (float) (Math.cos(angle) * ringR);
            p.y = fort.cy + (float) (Math.sin(angle) * ringR);
            p.status = Status.BENTENG;
            p.moveState = MoveState.IDLE;
            p.number = 0;
            p.stamina = config.staminaMax;
            p.sprintHeld = false;
            p.sprintActive = false;
            p.dirX = 0;
            p.dirY = 0;
            p.facingDir = (byte) (facingRight ? 2 : 1);
        }
    }
}
