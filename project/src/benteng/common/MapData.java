package benteng.common;

import java.util.ArrayList;
import java.util.List;

/**
 * Representasi seluruh komponen geometri map permainan (Bagian 04 & 15.2 MVP 1.1).
 * Semak yang saling bertumpuk otomatis digabung menjadi satu LogicalBush (area logis semak).
 */
public class MapData {
    public String name = "lapangan_sekolah";
    public int width = 1600;
    public int height = 900;

    public Circle baseFortressZ;
    public Circle baseFortressX;
    public float regenExtraZ = -1.0f; // <0 berarti memakai GameConfig.regenRadiusExtra
    public float regenExtraX = -1.0f;

    public Rect basePrisonZ; // Penjara milik Tim Z (menahan pemain Tim X)
    public Rect basePrisonX; // Penjara milik Tim X (menahan pemain Tim Z)

    public final List<Rect> rawBushes = new ArrayList<>();
    public final List<LogicalBush> logicalBushes = new ArrayList<>();
    public final List<Rect> walls = new ArrayList<>();

    /**
     * Satu area logis semak hasil penggabungan satu atau lebih persegi semak yang bertumpuk (Bagian 15.2).
     */
    public static class LogicalBush {
        public final int id;
        public final List<Rect> parts;
        public final Rect bounds;

        public LogicalBush(int id, List<Rect> parts) {
            this.id = id;
            this.parts = parts;
            float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
            for (Rect r : parts) {
                minX = Math.min(minX, r.x);
                minY = Math.min(minY, r.y);
                maxX = Math.max(maxX, r.x + r.w);
                maxY = Math.max(maxY, r.y + r.h);
            }
            this.bounds = new Rect(minX, minY, maxX - minX, maxY - minY);
        }

        public boolean touchesCircle(Circle c, float eps) {
            if (!bounds.touchesCircle(c, eps)) return false;
            for (Rect r : parts) {
                if (r.touchesCircle(c, eps)) return true;
            }
            return false;
        }

        /**
         * Memeriksa apakah seluruh lingkaran hitbox pemain berada di dalam gabungan persegi semak ini.
         */
        public boolean containsCircleFully(Circle c, float eps) {
            if (!bounds.containsCircleFully(c, eps)) return false;
            if (parts.size() == 1) {
                return parts.get(0).containsCircleFully(c, eps);
            }
            // Cek titik pusat + 32 titik keliling + 16 titik cincin tengah terhadap gabungan persegi
            if (!isPointInUnion(c.cx, c.cy, eps)) return false;
            for (int i = 0; i < 32; i++) {
                double ang = (Math.PI * 2.0 * i) / 32.0;
                float px = c.cx + (float) (Math.cos(ang) * c.r);
                float py = c.cy + (float) (Math.sin(ang) * c.r);
                if (!isPointInUnion(px, py, eps)) return false;
            }
            for (int i = 0; i < 16; i++) {
                double ang = (Math.PI * 2.0 * i) / 16.0;
                float px = c.cx + (float) (Math.cos(ang) * (c.r * 0.55f));
                float py = c.cy + (float) (Math.sin(ang) * (c.r * 0.55f));
                if (!isPointInUnion(px, py, eps)) return false;
            }
            return true;
        }

        private boolean isPointInUnion(float px, float py, float eps) {
            for (Rect r : parts) {
                if (r.containsPoint(px, py, eps)) return true;
            }
            return false;
        }
    }

    /**
     * Membangun daftar area logis semak menggunakan connected components (BFS)
     * atas persegi semak yang saling bertumpuk/bersentuhan.
     */
    public void rebuildLogicalBushes() {
        logicalBushes.clear();
        int n = rawBushes.size();
        boolean[] visited = new boolean[n];
        int nextId = 0;

        for (int i = 0; i < n; i++) {
            if (visited[i]) continue;
            List<Rect> comp = new ArrayList<>();
            List<Integer> queue = new ArrayList<>();
            queue.add(i);
            visited[i] = true;

            int head = 0;
            while (head < queue.size()) {
                int curr = queue.get(head++);
                Rect rc = rawBushes.get(curr);
                comp.add(rc);
                for (int j = 0; j < n; j++) {
                    if (!visited[j] && rc.intersectsOrTouches(rawBushes.get(j), 0.01f)) {
                        visited[j] = true;
                        queue.add(j);
                    }
                }
            }
            logicalBushes.add(new LogicalBush(nextId++, comp));
        }
    }

    public Circle getFortress(Team t, GameConfig cfg, int teamSize) {
        Circle base = (t == Team.Z) ? baseFortressZ : baseFortressX;
        return new Circle(base.cx, base.cy, cfg.scaledFortressRadius(base.r, teamSize));
    }

    // Zona regenerasi dihitung dari benteng, radius pemain, dan jarak tambahan.
    public Circle getRegenZone(Team t, GameConfig cfg, int teamSize) {
        Circle fort = getFortress(t, cfg, teamSize);
        float extra = (t == Team.Z) ? regenExtraZ : regenExtraX;
        if (extra < 0) extra = cfg.regenRadiusExtra;
        return new Circle(fort.cx, fort.cy, fort.r + cfg.playerRadius + extra);
    }

    public Rect getPrison(Team ownerTeam, GameConfig cfg, int teamSize) {
        Rect base = (ownerTeam == Team.Z) ? basePrisonZ : basePrisonX;
        float sw = cfg.scaledPrisonWidth(base.w, teamSize);
        float sh = cfg.scaledPrisonHeight(base.h, teamSize);
        // Jaga posisi sudut penjara agar tidak keluar batas arena saat diskalakan
        float px = Math.max(10.0f, Math.min(width - sw - 10.0f, base.x));
        float py = Math.max(10.0f, Math.min(height - sh - 10.0f, base.y));
        return new Rect(px, py, sw, sh);
    }
}
