package benteng.server;

import benteng.common.Team;

import java.util.HashSet;
import java.util.Set;

/**
 * Modul 4 (Sinkronisasi - synchronized method) & Bagian 16.4 MVP 1.1:
 * Menghitung suara menyerah per tim secara thread-safe.
 * - Ambang menyerah > 50%: floor(teamSize / 2) + 1.
 * - Suara menggunakan Set ID pemain agar klik ganda tidak dihitung ganda.
 * - Suara dapat dibatalkan selama syarat akhir pertandingan belum ditetapkan.
 */
public final class SurrenderVote {
    private final int[] teamSize = new int[2];
    private final Set<Integer> votersZ = new HashSet<>();
    private final Set<Integer> votersX = new HashSet<>();

    private Set<Integer> setFor(Team t) {
        return t == Team.Z ? votersZ : votersX;
    }

    public synchronized void reset(int sizeZ, int sizeX) {
        teamSize[Team.Z.ordinal()] = Math.max(1, sizeZ);
        teamSize[Team.X.ordinal()] = Math.max(1, sizeX);
        votersZ.clear();
        votersX.clear();
    }

    /**
     * Mengubah status suara menyerah seorang pemain (active=true memilih menyerah,
     * active=false membatalkan suara). Mengembalikan true jika tim mencapai ambang.
     * Set menyimpan ID unik. Kunci yang sama melindungi perubahan dan pembacaan suara.
     */
    public synchronized boolean setVote(Team team, int playerId, boolean active) {
        Set<Integer> set = setFor(team);
        if (active) {
            set.add(playerId);
        } else {
            set.remove(playerId);
        }
        return set.size() >= getNeededVotes(team);
    }

    public synchronized boolean vote(Team team, int playerId) {
        return setVote(team, playerId, true);
    }

    public synchronized int getVoteCount(Team team) {
        return setFor(team).size();
    }

    public synchronized boolean hasVoted(Team team, int playerId) {
        return setFor(team).contains(playerId);
    }

    public synchronized int getNeededVotes(Team team) {
        return (teamSize[team.ordinal()] / 2) + 1;
    }

    public synchronized boolean hasReachedThreshold(Team team) {
        return getVoteCount(team) >= getNeededVotes(team);
    }
}
