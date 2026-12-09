package benteng.client;

/**
 * Menyimpan state input keyboard lokal pemain:
 * - WASD atau Tombol Panah untuk arah 8-penjuru (input berlawanan saling meniadakan -> 0, MVP 1.1 05.3).
 * - SHIFT atau SPACE ditahan untuk Hold-to-Sprint (MVP 1.1 08.2).
 */
public class InputState {
    private volatile boolean up, down, left, right;
    private volatile boolean shiftSprint, spaceSprint;

    public void setKey(int keyCode, boolean pressed) {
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
                break;
        }
    }

    public void resetAll() {
        up = down = left = right = false;
        shiftSprint = spaceSprint = false;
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
