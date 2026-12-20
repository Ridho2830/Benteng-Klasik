package benteng.common;

/**
 * Geometri lingkaran untuk hitbox pemain, objek padat benteng, dan zona regenerasi.
 * Sentuhan di tepi tetap sah (jarak <= jumlah radius + toleransi numerik kecil).
 */
public class Circle {
    public float cx;
    public float cy;
    public float r;

    public Circle(float cx, float cy, float r) {
        this.cx = cx;
        this.cy = cy;
        this.r = r;
    }

    // Uji kontak dengan jumlah radius dan toleransi untuk titik di tepi.
    public boolean touchesOrOverlaps(Circle other, float eps) {
        double dx = (double) this.cx - other.cx;
        double dy = (double) this.cy - other.cy;
        double limit = (double) this.r + other.r + eps;
        return (dx * dx + dy * dy) <= (limit * limit);
    }

    public boolean containsPoint(float px, float py, float eps) {
        double dx = (double) this.cx - px;
        double dy = (double) this.cy - py;
        double limit = (double) this.r + eps;
        return (dx * dx + dy * dy) <= (limit * limit);
    }
}
