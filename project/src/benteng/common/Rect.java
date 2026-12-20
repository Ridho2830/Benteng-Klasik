package benteng.common;

/**
 * Geometri persegi panjang untuk penjara, semak, dan tembok.
 */
public class Rect {
    public final float x;
    public final float y;
    public final float w;
    public final float h;

    public Rect(float x, float y, float w, float h) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
    }

    public boolean containsPoint(float px, float py, float eps) {
        return px >= x - eps && px <= x + w + eps && py >= y - eps && py <= y + h + eps;
    }

    public boolean touchesCircle(Circle c, float eps) {
        float closestX = Math.max(x, Math.min(c.cx, x + w));
        float closestY = Math.max(y, Math.min(c.cy, y + h));
        double dx = (double) c.cx - closestX;
        double dy = (double) c.cy - closestY;
        double limit = (double) c.r + eps;
        return (dx * dx + dy * dy) <= (limit * limit);
    }

    // Pastikan seluruh hitbox pemain berada di dalam area, termasuk radiusnya.
    public boolean containsCircleFully(Circle c, float eps) {
        return (c.cx - c.r >= x - eps)
                && (c.cx + c.r <= x + w + eps)
                && (c.cy - c.r >= y - eps)
                && (c.cy + c.r <= y + h + eps);
    }

    public boolean intersectsOrTouches(Rect other, float eps) {
        return !(other.x > this.x + this.w + eps
                || other.x + other.w < this.x - eps
                || other.y > this.y + this.h + eps
                || other.y + other.h < this.y - eps);
    }

    /**
     * Mengecek apakah garis lurus antara dua titik pusat pemain memotong bagian dalam persegi tembok.
     * Mencegah penangkapan/pembebasan menembus tembok tipis (Bagian 05.4 & K37).
     */
    public boolean blocksSegment(float x1, float y1, float x2, float y2) {
        float minX = x + 0.5f;
        float maxX = x + w - 0.5f;
        float minY = y + 0.5f;
        float maxY = y + h - 0.5f;
        if (minX >= maxX || minY >= maxY) return false;

        float t0 = 0.0f;
        float t1 = 1.0f;
        float dx = x2 - x1;
        float dy = y2 - y1;

        float[] p = {-dx, dx, -dy, dy};
        float[] q = {x1 - minX, maxX - x1, y1 - minY, maxY - y1};

        for (int i = 0; i < 4; i++) {
            if (Math.abs(p[i]) < 1e-6f) {
                if (q[i] < 0) return false;
            } else {
                float t = q[i] / p[i];
                if (p[i] < 0) {
                    if (t > t1) return false;
                    if (t > t0) t0 = t;
                } else {
                    if (t < t0) return false;
                    if (t < t1) t1 = t;
                }
            }
        }
        return t0 <= t1;
    }
}
