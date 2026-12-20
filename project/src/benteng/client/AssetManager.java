package benteng.client;

import benteng.common.Team;

import java.awt.image.BufferedImage;
import java.io.File;

import javax.imageio.ImageIO;

/**
 * Memuat seluruh aset 2D Pixel Art bertema Anak Sekolah di Halaman Sekolah
 * (Pohon Besar Benteng Z/X, Zona Regen, Semak + Reveal, Tembok Bata Sekolah, Rumput, Konblok Penjara,
 * serta Spritesheet Siswa & Siswi Tim Z Biru dan Tim X Merah).
 * Dilengkapi fallback otomatis ke gambar bentuk dasar Java 2D jika folder assets tidak tersedia.
 */
public final class AssetManager {
    private static boolean loaded = false;
    private static boolean available = false;
    private static boolean pixelArtEnabled = true;

    public static BufferedImage grassTile;
    public static BufferedImage fortressTreeZ;
    public static BufferedImage fortressTreeX;
    public static BufferedImage regenZoneZ;
    public static BufferedImage regenZoneX;
    public static BufferedImage prisonPavingZ;
    public static BufferedImage prisonPavingX;
    public static BufferedImage bushFoliageTile;
    public static BufferedImage bushMedium;
    public static BufferedImage bushRevealed;
    public static BufferedImage wallBrickTile;
    public static BufferedImage wallPillar;
    public static BufferedImage wallHorizontal;
    public static BufferedImage wallVertical;

    // [direction 0..3][pose 0..3]
    private static BufferedImage[][] zBoy;
    private static BufferedImage[][] zGirl;
    private static BufferedImage[][] xBoy;
    private static BufferedImage[][] xGirl;

    private AssetManager() {
    }

    // Sinkronisasi mencegah dua thread memuat aset yang sama secara bersamaan.
    public static synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;

        File root = findAssetsDir();
        if (root == null) {
            available = false;
            return;
        }
        try {
            grassTile = read(root, "tiles/grass_schoolyard.png");
            fortressTreeZ = read(root, "sprites/fortress/fortress_tree_z.png");
            fortressTreeX = read(root, "sprites/fortress/fortress_tree_x.png");
            regenZoneZ = read(root, "sprites/fortress/regen_zone_z.png");
            regenZoneX = read(root, "sprites/fortress/regen_zone_x.png");
            prisonPavingZ = read(root, "tiles/prison_paving_z.png");
            prisonPavingX = read(root, "tiles/prison_paving_x.png");
            bushFoliageTile = read(root, "tiles/bush_foliage_tile.png");
            bushMedium = read(root, "sprites/props/bush_medium.png");
            bushRevealed = read(root, "sprites/props/bush_revealed.png");
            wallBrickTile = read(root, "tiles/wall_brick_tile.png");
            wallPillar = read(root, "sprites/props/wall_pillar.png");
            wallHorizontal = read(root, "sprites/props/wall_horizontal.png");
            wallVertical = read(root, "sprites/props/wall_vertical.png");

            zBoy = slice4x4(read(root, "sprites/characters/team_z_boy_sheet.png"));
            zGirl = slice4x4(read(root, "sprites/characters/team_z_girl_sheet.png"));
            xBoy = slice4x4(read(root, "sprites/characters/team_x_boy_sheet.png"));
            xGirl = slice4x4(read(root, "sprites/characters/team_x_girl_sheet.png"));

            available = (grassTile != null && fortressTreeZ != null && zBoy != null);
        } catch (Exception e) {
            available = false;
        }
    }

    public static boolean usePixelArt() {
        ensureLoaded();
        return available && pixelArtEnabled;
    }

    public static boolean togglePixelArt() {
        ensureLoaded();
        if (!available) return false;
        pixelArtEnabled = !pixelArtEnabled;
        return pixelArtEnabled;
    }

    public static BufferedImage getKidSprite(Team team, int playerId, int dirIdx, int poseIdx) {
        ensureLoaded();
        if (!available) return null;
        boolean girlVariant = (Math.abs(playerId) % 2 == 0);
        BufferedImage[][] grid = (team == Team.Z)
                ? (girlVariant ? zGirl : zBoy)
                : (girlVariant ? xGirl : xBoy);
        if (grid == null) return null;
        return grid[Math.max(0, Math.min(3, dirIdx))][Math.max(0, Math.min(3, poseIdx))];
    }

    private static File findAssetsDir() {
        String[] paths = {"assets", "project/assets", "../assets"};
        for (String p : paths) {
            File dir = new File(p);
            if (dir.isDirectory() && new File(dir, "tiles/grass_schoolyard.png").isFile()) {
                return dir;
            }
        }
        return null;
    }

    private static BufferedImage read(File root, String rel) throws Exception {
        File f = new File(root, rel);
        return f.isFile() ? ImageIO.read(f) : null;
    }

    private static BufferedImage[][] slice4x4(BufferedImage sheet) {
        if (sheet == null) return null;
        int cw = sheet.getWidth() / 4;
        int ch = sheet.getHeight() / 4;
        BufferedImage[][] out = new BufferedImage[4][4];
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                out[r][c] = sheet.getSubimage(c * cw, r * ch, cw, ch);
            }
        }
        return out;
    }
}
