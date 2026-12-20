package benteng.io;

import benteng.common.Circle;
import benteng.common.GameConfig;
import benteng.common.MapData;
import benteng.common.Rect;
import benteng.common.Team;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;

/**
 * Modul 1 (Stream I/O): Membaca dan memvalidasi file map teks baris per baris
 * menggunakan BufferedReader + InputStreamReader UTF-8 + try-with-resources.
 */
public final class MapLoader {
    private MapLoader() {
    }

    public static MapData load(String path, GameConfig cfg) throws IOException {
        File resolved = resolvePath(path);
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(resolved), StandardCharsets.UTF_8))) {
            MapData map = parseReader(br);
            validate(map, cfg);
            return map;
        }
    }

    public static File resolvePath(String path) {
        File f = new File(path);
        if (f.isFile()) return f;
        File inProject = new File("project", path);
        if (inProject.isFile()) return inProject;
        return f;
    }

    // Pakai parser map yang sama untuk teks lokal dan data arena dari jaringan.
    public static MapData parseFromText(String text, GameConfig cfg) throws IOException {
        try (BufferedReader br = new BufferedReader(new StringReader(text))) {
            MapData map = parseReader(br);
            validate(map, cfg);
            return map;
        }
    }

    private static MapData parseReader(BufferedReader br) throws IOException {
        MapData m = new MapData();
        boolean hasSize = false;
        int fortZCount = 0, fortXCount = 0;
        int prisZCount = 0, prisXCount = 0;

        String line;
        int lineNo = 0;
        while ((line = br.readLine()) != null) {
            lineNo++;
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;

            String[] t = line.split("\\s+");
            try {
                switch (t[0].toUpperCase()) {
                    case "NAME":
                        if (t.length < 2) throw new IOException("NAME butuh nama map (baris " + lineNo + ")");
                        m.name = t[1];
                        break;
                    case "SIZE":
                        if (t.length < 3) throw new IOException("SIZE butuh lebar & tinggi (baris " + lineNo + ")");
                        m.width = Integer.parseInt(t[1]);
                        m.height = Integer.parseInt(t[2]);
                        hasSize = true;
                        break;
                    case "FORTRESS": {
                        if (t.length < 5) throw new IOException("FORTRESS kurang argumen (baris " + lineNo + ")");
                        Team team = Team.valueOf(t[1].toUpperCase());
                        float cx = Float.parseFloat(t[2]);
                        float cy = Float.parseFloat(t[3]);
                        float r = Float.parseFloat(t[4]);
                        float extra = (t.length >= 6) ? Float.parseFloat(t[5]) : -1.0f;
                        if (team == Team.Z) {
                            m.baseFortressZ = new Circle(cx, cy, r);
                            m.regenExtraZ = extra;
                            fortZCount++;
                        } else {
                            m.baseFortressX = new Circle(cx, cy, r);
                            m.regenExtraX = extra;
                            fortXCount++;
                        }
                        break;
                    }
                    case "PRISON": {
                        if (t.length < 6) throw new IOException("PRISON kurang argumen (baris " + lineNo + ")");
                        Team team = Team.valueOf(t[1].toUpperCase());
                        Rect pr = new Rect(
                                Float.parseFloat(t[2]), Float.parseFloat(t[3]),
                                Float.parseFloat(t[4]), Float.parseFloat(t[5])
                        );
                        if (team == Team.Z) {
                            m.basePrisonZ = pr;
                            prisZCount++;
                        } else {
                            m.basePrisonX = pr;
                            prisXCount++;
                        }
                        break;
                    }
                    case "BUSH": {
                        if (t.length < 5) throw new IOException("BUSH kurang argumen (baris " + lineNo + ")");
                        m.rawBushes.add(new Rect(
                                Float.parseFloat(t[1]), Float.parseFloat(t[2]),
                                Float.parseFloat(t[3]), Float.parseFloat(t[4])
                        ));
                        break;
                    }
                    case "WALL": {
                        if (t.length < 5) throw new IOException("WALL kurang argumen (baris " + lineNo + ")");
                        m.walls.add(new Rect(
                                Float.parseFloat(t[1]), Float.parseFloat(t[2]),
                                Float.parseFloat(t[3]), Float.parseFloat(t[4])
                        ));
                        break;
                    }
                    default:
                        throw new IOException("Baris tidak dikenal (baris " + lineNo + "): " + line);
                }
            } catch (IllegalArgumentException ex) {
                throw new IOException("Format angka/tim tidak valid pada baris " + lineNo + ": " + line, ex);
            }
        }

        if (!hasSize) throw new IOException("Map tidak memiliki baris SIZE");
        if (fortZCount != 1 || fortXCount != 1) {
            throw new IOException("Map wajib memiliki tepat 1 FORTRESS Z dan 1 FORTRESS X");
        }
        if (prisZCount != 1 || prisXCount != 1) {
            throw new IOException("Map wajib memiliki tepat 1 PRISON Z dan 1 PRISON X");
        }

        m.rebuildLogicalBushes();
        return m;
    }

    public static void validate(MapData m, GameConfig cfg) throws IOException {
        GameConfig c = (cfg != null) ? cfg : new GameConfig();
        if (m.width < 400 || m.height < 300) {
            throw new IOException("Ukuran map terlalu kecil: " + m.width + "x" + m.height);
        }

        // Validasi skala sampai 5v5 agar map aman di semua konfigurasi prototipe
        int checkTeamSize = 5;
        Circle fZ = m.getFortress(Team.Z, c, checkTeamSize);
        Circle fX = m.getFortress(Team.X, c, checkTeamSize);
        Circle regZ = m.getRegenZone(Team.Z, c, checkTeamSize);
        Circle regX = m.getRegenZone(Team.X, c, checkTeamSize);
        Rect pZ = m.getPrison(Team.Z, c, checkTeamSize);
        Rect pX = m.getPrison(Team.X, c, checkTeamSize);

        // 1. Benteng di dalam batas map
        checkCircleInsideArena(fZ, m.width, m.height, "FORTRESS Z");
        checkCircleInsideArena(fX, m.width, m.height, "FORTRESS X");

        // 2. Jarak antar benteng > rZ + rX + 2*playerRadius + toleransi (agar nomor 0 lawan tak bisa kontak)
        double distFort = Math.hypot(fZ.cx - fX.cx, fZ.cy - fX.cy);
        double minFortDist = fZ.r + fX.r + 2.0 * c.playerRadius + 24.0;
        if (distFort <= minFortDist) {
            throw new IOException("Benteng Z dan X terlalu dekat (" + String.format("%.1f", distFort)
                    + " <= " + String.format("%.1f", minFortDist) + ")");
        }

        // 3. Kedua zona regenerasi tidak boleh saling bertumpuk (Bagian 09.1 MVP 1.1)
        if (regZ.touchesOrOverlaps(regX, 0.0f)) {
            throw new IOException("Zona regenerasi Z dan X saling bertumpuk");
        }

        // 4. Penjara berada di dalam arena & di luar zona regenerasi mana pun (Bagian 04.4 & 09.1)
        checkRectInsideArena(pZ, m.width, m.height, "PRISON Z");
        checkRectInsideArena(pX, m.width, m.height, "PRISON X");
        if (pZ.touchesCircle(regZ, 0.0f) || pZ.touchesCircle(regX, 0.0f)) {
            throw new IOException("PRISON Z bertumpuk dengan zona regenerasi benteng");
        }
        if (pX.touchesCircle(regZ, 0.0f) || pX.touchesCircle(regX, 0.0f)) {
            throw new IOException("PRISON X bertumpuk dengan zona regenerasi benteng");
        }

        // 5. Semak di dalam arena, cukup besar menampung hitbox, & tidak bertumpuk zona regen (Bagian 04.5 & 19.5)
        for (int i = 0; i < m.rawBushes.size(); i++) {
            Rect b = m.rawBushes.get(i);
            checkRectInsideArena(b, m.width, m.height, "BUSH #" + (i + 1));
            if (b.w < c.playerRadius * 2 || b.h < c.playerRadius * 2) {
                throw new IOException("BUSH #" + (i + 1) + " terlalu sempit untuk hitbox pemain");
            }
            if (b.touchesCircle(regZ, 0.0f) || b.touchesCircle(regX, 0.0f)) {
                throw new IOException("BUSH #" + (i + 1) + " tidak boleh bertumpuk dengan zona regenerasi");
            }
        }

        // 6. Tembok tidak menimpa benteng atau penjara
        for (int i = 0; i < m.walls.size(); i++) {
            Rect w = m.walls.get(i);
            checkRectInsideArena(w, m.width, m.height, "WALL #" + (i + 1));
            if (w.touchesCircle(fZ, 2.0f) || w.touchesCircle(fX, 2.0f)) {
                throw new IOException("WALL #" + (i + 1) + " menimpa objek benteng");
            }
            if (w.intersectsOrTouches(pZ, 0.0f) || w.intersectsOrTouches(pX, 0.0f)) {
                throw new IOException("WALL #" + (i + 1) + " memotong area penjara");
            }
        }
    }

    private static void checkCircleInsideArena(Circle c, int w, int h, String label) throws IOException {
        if (c.cx - c.r < 0 || c.cx + c.r > w || c.cy - c.r < 0 || c.cy + c.r > h) {
            throw new IOException(label + " keluar dari batas ukuran map");
        }
    }

    private static void checkRectInsideArena(Rect r, int w, int h, String label) throws IOException {
        if (r.w <= 0 || r.h <= 0 || r.x < 0 || r.y < 0 || r.x + r.w > w || r.y + r.h > h) {
            throw new IOException(label + " keluar dari batas ukuran map");
        }
    }

    /**
     * Mengemas MapData menjadi satu baris teks (dipakai pada pesan TCP MAPSYNC & header Replay).
     * Gabungkan baris map dalam satu pesan MAPSYNC karena TCP membaca pesan per baris.
     */
    public static String encodeCompact(MapData m) {
        StringBuilder sb = new StringBuilder();
        sb.append("NAME ").append(m.name).append("|");
        sb.append("SIZE ").append(m.width).append(" ").append(m.height).append("|");
        sb.append("FORTRESS Z ").append(m.baseFortressZ.cx).append(" ").append(m.baseFortressZ.cy)
            .append(" ").append(m.baseFortressZ.r).append(" ").append(m.regenExtraZ).append("|");
        sb.append("FORTRESS X ").append(m.baseFortressX.cx).append(" ").append(m.baseFortressX.cy)
            .append(" ").append(m.baseFortressX.r).append(" ").append(m.regenExtraX).append("|");
        sb.append("PRISON Z ").append(m.basePrisonZ.x).append(" ").append(m.basePrisonZ.y)
            .append(" ").append(m.basePrisonZ.w).append(" ").append(m.basePrisonZ.h).append("|");
        sb.append("PRISON X ").append(m.basePrisonX.x).append(" ").append(m.basePrisonX.y)
            .append(" ").append(m.basePrisonX.w).append(" ").append(m.basePrisonX.h);
        for (Rect b : m.rawBushes) {
            sb.append("|BUSH ").append(b.x).append(" ").append(b.y).append(" ").append(b.w).append(" ").append(b.h);
        }
        for (Rect w : m.walls) {
            sb.append("|WALL ").append(w.x).append(" ").append(w.y).append(" ").append(w.w).append(" ").append(w.h);
        }
        return sb.toString();
    }

    public static MapData decodeCompact(String compact, GameConfig cfg) throws IOException {
        String multiLine = compact.replace('|', '\n');
        return parseFromText(multiLine, cfg);
    }

    public static String summarize(MapData m) {
        return String.format("Map '%s' (%dx%d): 2 benteng, 2 penjara, %d persegi semak (%d area logis), %d tembok",
                m.name, m.width, m.height, m.rawBushes.size(), m.logicalBushes.size(), m.walls.size());
    }
}
