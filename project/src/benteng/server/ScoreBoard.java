package benteng.server;

import benteng.common.GameConfig;
import benteng.common.Player;
import benteng.common.Status;
import benteng.common.Team;

import java.util.List;

/**
 * Perhitungan skor mode berbatas waktu (Bagian 16.3 Dokumen Aturan MVP 1.1):
 * Skor tim = (jumlah tahanan lawan yang MASIH di penjara tim * BOBOT_TAHANAN)
 *          + (total penangkapan kumulatif oleh tim * BOBOT_TANGKAP).
 */
public class ScoreBoard {
    private int totalCapturesZ = 0;
    private int totalCapturesX = 0;

    public void reset() {
        totalCapturesZ = 0;
        totalCapturesX = 0;
    }

    public void addCapture(Team captorTeam) {
        if (captorTeam == Team.Z) {
            totalCapturesZ++;
        } else {
            totalCapturesX++;
        }
    }

    public int getTotalCaptures(Team t) {
        return t == Team.Z ? totalCapturesZ : totalCapturesX;
    }

    public int countActivePrisonersHeldBy(Team ownerTeam, List<Player> players) {
        Team enemy = ownerTeam.opposite();
        int held = 0;
        for (Player p : players) {
            if (p.team == enemy && p.status == Status.TAHANAN) {
                held++;
            }
        }
        return held;
    }

    // Hitung poin dari tahanan aktif serta total penangkapan menggunakan bobot konfigurasi.
    public int computeScore(Team team, List<Player> players, GameConfig cfg) {
        int activePrisoners = countActivePrisonersHeldBy(team, players);
        int captures = getTotalCaptures(team);
        return activePrisoners * cfg.scoreWeightPrison + captures * cfg.scoreWeightCapture;
    }
}
