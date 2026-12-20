package benteng.client;

/**
 * Menyimpan state input keyboard lokal pemain:
 * - WASD atau Tombol Panah untuk arah 8-penjuru (input berlawanan saling meniadakan -> 0, MVP 1.1 05.3).
 * - SHIFT atau SPACE ditahan untuk Hold-to-Sprint (MVP 1.1 08.2).
 */
public class InputState {
    // EDT menyimpan keadaan tombol dan thread UDP membacanya untuk mengirim input.
    private volatile boolean up, down, left, right;
    private volatile boolean shiftSprint, spaceSprint;
    private volatile Runnable onChangeListener;

    public void setOnChangeListener(Runnable listener) {
        this.onChangeListener = listener;
    }

    public void setKey(int keyCode, boolean pressed) {
        byte prevX = getDirX();
        byte prevY = getDirY();
        boolean prevSprint = isSprintHeld();
        switch (keyCode) {
            case java.awt.event.KeyEvent.VK_W:
            case java.awt.event.KeyEvent.VK_UP:
                up = pressed;
                break;
            case java.awt.event.KeyEvent.VK_S:
            case java.awt.event.KeyEvent.VK_DOWN:
                down = pressed;
                break;
            case java.awt.event.KeyEvent.VK_A:
            case java.awt.event.KeyEvent.VK_LEFT:
                left = pressed;
                break;
            case java.awt.event.KeyEvent.VK_D:
            case java.awt.event.KeyEvent.VK_RIGHT:
                right = pressed;
                break;
            case java.awt.event.KeyEvent.VK_SHIFT:
                shiftSprint = pressed;
                break;
            case java.awt.event.KeyEvent.VK_SPACE:
                spaceSprint = pressed;
                break;
            default:
                return;
        }
        if (prevX != getDirX() || prevY != getDirY() || prevSprint != isSprintHeld()) {
            notifyChanged();
        }
    }

    // Netralisasi tombol saat fokus hilang atau sesi berakhir agar pemain tidak terus bergerak.
    public void resetAll() {
        byte prevX = getDirX();
        byte prevY = getDirY();
        boolean prevSprint = isSprintHeld();
        up = down = left = right = false;
        shiftSprint = spaceSprint = false;
        if (prevX != 0 || prevY != 0 || prevSprint) {
            notifyChanged();
        }
    }

    private void notifyChanged() {
        Runnable l = onChangeListener;
        if (l != null) {
            l.run();
        }
    }

    public byte getDirX() {
        int dx = (right ? 1 : 0) - (left ? 1 : 0);
        return (byte) dx;
    }

    public byte getDirY() {
        int dy = (down ? 1 : 0) - (up ? 1 : 0);
        return (byte) dy;
    }

    public boolean isSprintHeld() {
        return shiftSprint || spaceSprint;
    }
}
