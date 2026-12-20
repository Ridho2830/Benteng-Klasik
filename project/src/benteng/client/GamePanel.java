package benteng.client;

import benteng.common.Circle;
import benteng.common.GameConfig;
import benteng.common.MapData;
import benteng.common.Rect;
import benteng.common.Snapshot;
import benteng.common.Status;
import benteng.common.Team;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicButtonUI;

/**
 * Layar permainan utama Benteng Klasik MVP 1.1:
 * - Kamera top-down diam yang memperlihatkan seluruh arena halaman sekolah secara utuh.
 * - HUD bersih bergaya game modern (papan skor terpusat, widget stamina & nomor di bawah,
 *   serta tombol Menyerah dan Keluar tanpa tombol/log teknis).
 */
@SuppressWarnings("serial")
public final class GamePanel extends JPanel {
    private static final int HUD_HEIGHT = 60;

    private final GameClient parentClient;
    private final InputState inputState;
    private final GameConfig config;
    private final Timer renderTimer;

    private volatile MapData mapData;
    private volatile UdpClient udpClient;
    private volatile int myPlayerId = -1;
    private volatile Team myTeam = Team.Z;
    private volatile int teamSize = 3;
    private volatile int modeTimeSeconds = 180;
    private volatile int remainingSeconds = 180;
    private volatile int scoreZ = 0;
    private volatile int scoreX = 0;
    private volatile String surrenderInfoZ = "0/2";
    private volatile String surrenderInfoX = "0/2";
    private volatile boolean mySurrenderActive = false;
    private volatile boolean debugHitboxOverlay = false;

    private final Map<Integer, String> playerNames = new ConcurrentHashMap<>();
    private final List<String> eventFeed = new CopyOnWriteArrayList<>();

    // Penghalusan posisi render antarsnapshot (dengan snap instan saat teleportasi / baru muncul dari semak)
    private static final float TELEPORT_SNAP_DIST = 65.0f;
    private static final class RenderPos {
        float x, y;
        Status status;
        RenderPos(float x, float y, Status status) {
            this.x = x;
            this.y = y;
            this.status = status;
        }
    }
    private final Map<Integer, RenderPos> smoothedPositions = new HashMap<>();
    private long lastPaintNanos = 0L;

    private final JButton surrenderBtn;
    private final JButton leaveBtn;
    private final JButton closeHintBtn;
    private final JButton openHintBtn;

    private volatile boolean controlHintVisible = true;
    private volatile String loadingOverlayMessage = null;
    private int loadingDotTick = 0;

    public GamePanel(GameClient parentClient, InputState inputState, GameConfig config) {
        this.parentClient = parentClient;
        this.inputState = inputState;
        this.config = config;

        setLayout(null);
        setFocusable(true);
        setBackground(new Color(14, 22, 18));
        AssetManager.ensureLoaded();

        Font btnFont = new Font("SansSerif", Font.BOLD, 12);
        surrenderBtn = createHudButton("Menyerah", btnFont, new Color(153, 27, 27), Color.WHITE);
        surrenderBtn.setFocusable(false);
        surrenderBtn.addActionListener(e -> toggleSurrenderVote());
        add(surrenderBtn);

        leaveBtn = createHudButton("Keluar", btnFont, new Color(51, 65, 85), Color.WHITE);
        leaveBtn.setFocusable(false);
        leaveBtn.addActionListener(e -> confirmLeaveMatch());
        add(leaveBtn);

        closeHintBtn = createHudButton("×", new Font("SansSerif", Font.BOLD, 12), new Color(71, 85, 105), Color.WHITE);
        closeHintBtn.setFocusable(false);
        closeHintBtn.setBorder(BorderFactory.createLineBorder(new Color(148, 163, 184, 150), 1));
        closeHintBtn.setToolTipText("Sembunyikan petunjuk kontrol");
        closeHintBtn.addActionListener(e -> setControlHintVisible(false));
        add(closeHintBtn);

        openHintBtn = createHudButton("? Kontrol", new Font("SansSerif", Font.BOLD, 11), new Color(30, 41, 59), new Color(253, 224, 71));
        openHintBtn.setFocusable(false);
        openHintBtn.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(245, 158, 11, 160), 1),
                BorderFactory.createEmptyBorder(3, 8, 3, 8)
        ));
        openHintBtn.setToolTipText("Tampilkan petunjuk kontrol");
        openHintBtn.setVisible(false);
        openHintBtn.addActionListener(e -> setControlHintVisible(true));
        add(openHintBtn);

        addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                inputState.resetAll();
            }
        });

        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                int code = e.getKeyCode();
                // Shortcut tersembunyi khusus developer saat debugging (tidak memenuhi UI pemain)
                if (code == KeyEvent.VK_F3) {
                    debugHitboxOverlay = !debugHitboxOverlay;
                    repaint();
                    return;
                }
                if (code == KeyEvent.VK_F4) {
                    AssetManager.togglePixelArt();
                    repaint();
                    return;
                }
                if (code == KeyEvent.VK_ENTER) {
                    inputState.resetAll();
                    promptChatMessage();
                    return;
                }
                inputState.setKey(code, true);
            }

            @Override
            public void keyReleased(KeyEvent e) {
                inputState.setKey(e.getKeyCode(), false);
            }
        });

        renderTimer = new Timer(16, e -> {
            loadingDotTick++;
            repaint();
        });
    }

    private void setControlHintVisible(boolean visible) {
        this.controlHintVisible = visible;
        closeHintBtn.setVisible(visible);
        openHintBtn.setVisible(!visible);
        doLayout();
        repaint();
        requestFocusInWindow();
    }

    public void showLoadingOverlay(String message) {
        this.loadingOverlayMessage = (message == null || message.isEmpty()) ? "Menyiapkan pertandingan..." : message;
        this.smoothedPositions.clear();
        if (!renderTimer.isRunning()) {
            renderTimer.start();
        }
        repaint();
    }

    public void clearLoadingOverlay() {
        this.loadingOverlayMessage = null;
        repaint();
    }

    private static JButton createHudButton(String text, Font font, Color bg, Color fg) {
        JButton b = new JButton(text);
        b.setUI(new BasicButtonUI());
        b.setFont(font);
        b.setOpaque(true);
        b.setBackground(bg);
        b.setForeground(fg);
        b.setFocusPainted(false);
        b.setCursor(new Cursor(Cursor.HAND_CURSOR));
        b.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(255, 255, 255, 50), 1),
                BorderFactory.createEmptyBorder(5, 12, 5, 12)
        ));
        return b;
    }

    @Override
    public void doLayout() {
        super.doLayout();
        int w = getWidth();
        int h = getHeight();
        leaveBtn.setBounds(w - 104, 14, 88, 32);
        surrenderBtn.setBounds(w - 238, 14, 124, 32);

        // Tombol tutup (×) di pojok kanan atas kotak petunjuk kontrol (kanan bawah)
        int hintW = 248;
        int hintH = 56;
        int hx = w - hintW - 14;
        int hy = h - hintH - 8;
        closeHintBtn.setBounds(hx + hintW - 22, hy + 4, 18, 18);
        openHintBtn.setBounds(w - 94, h - 36, 80, 26);
    }

    // Siapkan data arena dan HUD dari server, lalu mulai timer render Swing.
    public void startLiveMatch(
            MapData map,
            UdpClient udp,
            int myPlayerId,
            Team myTeam,
            int modeTimeSec,
            int numberT,
            int teamSize,
            Map<Integer, String> knownNames
    ) {
        this.mapData = map;
        this.udpClient = udp;
        this.myPlayerId = myPlayerId;
        this.myTeam = myTeam;
        this.modeTimeSeconds = modeTimeSec;
        this.remainingSeconds = modeTimeSec;
        this.teamSize = Math.max(1, teamSize);
        this.scoreZ = 0;
        this.scoreX = 0;
        int needed = (this.teamSize / 2) + 1;
        this.surrenderInfoZ = "0/" + needed;
        this.surrenderInfoX = "0/" + needed;
        this.mySurrenderActive = false;

        surrenderBtn.setText("Menyerah");
        surrenderBtn.setBackground(new Color(153, 27, 27));
        surrenderBtn.setEnabled(true);
        leaveBtn.setEnabled(true);
        closeHintBtn.setVisible(controlHintVisible);
        openHintBtn.setVisible(!controlHintVisible);
        this.loadingOverlayMessage = null;

        this.playerNames.clear();
        if (knownNames != null) {
            this.playerNames.putAll(knownNames);
        }
        this.eventFeed.clear();
        this.smoothedPositions.clear();
        this.lastPaintNanos = System.nanoTime();

        inputState.resetAll();
        doLayout();
        renderTimer.start();
    }

    public void stopRendering() {
        renderTimer.stop();
        smoothedPositions.clear();
        inputState.resetAll();
    }

    public void updateTimeAndScore(Integer newTimeSec, Integer newScoreZ, Integer newScoreX) {
        if (newTimeSec != null) this.remainingSeconds = newTimeSec;
        if (newScoreZ != null) this.scoreZ = newScoreZ;
        if (newScoreX != null) this.scoreX = newScoreX;
    }

    public void updateSurrenderStatus(Team t, int votes, int needed) {
        if (t == Team.Z) surrenderInfoZ = votes + "/" + needed;
        else surrenderInfoX = votes + "/" + needed;
    }

    public void pushFeed(String text) {
        if (text == null || text.isEmpty()) return;
        eventFeed.add(text);
        while (eventFeed.size() > 4) {
            eventFeed.remove(0);
        }
    }

    private void toggleSurrenderVote() {
        mySurrenderActive = !mySurrenderActive;
        surrenderBtn.setText(mySurrenderActive ? "Batal Menyerah" : "Menyerah");
        surrenderBtn.setBackground(mySurrenderActive ? new Color(180, 83, 9) : new Color(153, 27, 27));
        parentClient.sendSurrenderVote(mySurrenderActive);
        requestFocusInWindow();
    }

    private void confirmLeaveMatch() {
        inputState.resetAll();
        int ans = JOptionPane.showConfirmDialog(
                this,
                "Keluar dari pertandingan yang sedang berlangsung?",
                "Keluar Pertandingan",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE
        );
        if (ans == JOptionPane.YES_OPTION) {
            parentClient.exitMatchScreen();
        } else {
            requestFocusInWindow();
        }
    }

    private void promptChatMessage() {
        String msg = JOptionPane.showInputDialog(this, "Kirim pesan singkat:", "Obrolan",
                JOptionPane.PLAIN_MESSAGE);
        if (msg != null && !msg.trim().isEmpty()) {
            parentClient.sendChat(msg.trim());
        }
        requestFocusInWindow();
    }

    // Gambar snapshot terakhir dari UDP. Aturan pertandingan dihitung oleh server.
    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        MapData map = this.mapData;
        Snapshot snap = udpClient != null ? udpClient.getLatestSnapshot() : null;

        drawCleanScoreboardHeader(g2, snap);

        if (map != null) {
            int bottomMargin = 66;
            int availW = Math.max(100, getWidth() - 20);
            int availH = Math.max(100, getHeight() - HUD_HEIGHT - bottomMargin);
            double scale = Math.min((double) availW / map.width, (double) availH / map.height);
            int drawW = (int) Math.round(map.width * scale);
            int drawH = (int) Math.round(map.height * scale);
            int offX = (getWidth() - drawW) / 2;
            int offY = HUD_HEIGHT + (availH - drawH) / 2 + 4;

            Graphics2D worldG = (Graphics2D) g2.create();
            worldG.translate(offX, offY);
            worldG.scale(scale, scale);
            worldG.setClip(0, 0, map.width, map.height);

            renderFullArena(worldG, map, snap);
            worldG.dispose();
        }

        drawBottomPlayerHudAndToasts(g2, snap);

        // Indikator loading rapi saat menyiapkan pertandingan atau menunggu snapshot UDP pertama
        String activeLoad = loadingOverlayMessage;
        if (activeLoad == null && map != null && renderTimer.isRunning()) {
            if (udpClient != null && udpClient.getMillisSinceLastSnapshot() >= 5000L) {
                activeLoad = "UDP terputus. Cek jaringan atau klik Keluar";
            } else if (snap == null) {
                activeLoad = "Memuat arena & posisi pemain";
            }
        }
        if (activeLoad != null) {
            drawLoadingOverlay(g2, activeLoad);
        }

        g2.dispose();
    }

    private void drawLoadingOverlay(Graphics2D g2, String message) {
        int w = getWidth();
        int h = getHeight();
        g2.setColor(new Color(8, 15, 12, 175));
        g2.fillRect(0, HUD_HEIGHT, w, Math.max(0, h - HUD_HEIGHT));

        int cw = Math.min(w - 20, 460);
        int ch = 92;
        int cx = (w - cw) / 2;
        int cy = HUD_HEIGHT + (h - HUD_HEIGHT - ch) / 2;

        // Bingkai gaya pixel
        g2.setColor(new Color(0, 0, 0, 140));
        g2.fillRoundRect(cx + 4, cy + 5, cw, ch, 14, 14);
        g2.setColor(new Color(18, 32, 26, 245));
        g2.fillRoundRect(cx, cy, cw, ch, 14, 14);
        g2.setColor(new Color(245, 158, 11));
        g2.setStroke(new BasicStroke(2f));
        g2.drawRoundRect(cx, cy, cw, ch, 14, 14);

        int dotCount = (loadingDotTick / 15) % 4;
        String dots = (dotCount == 0) ? "" : (dotCount == 1 ? "." : (dotCount == 2 ? ".." : "..."));
        String cleanMsg = message.endsWith("...") ? message.substring(0, message.length() - 3) : message;

        g2.setFont(new Font("SansSerif", Font.BOLD, 16));
        g2.setColor(new Color(254, 243, 199));
        FontMetrics fm = g2.getFontMetrics();
        String title = cleanMsg + dots;
        g2.drawString(title, cx + (cw - fm.stringWidth(title)) / 2, cy + 40);

        // Progress bar animasi halus
        int barW = cw - 64;
        int bx = cx + 32;
        int by = cy + 56;
        g2.setColor(new Color(10, 18, 22));
        g2.fillRoundRect(bx, by, barW, 10, 6, 6);
        int segW = 76;
        int travel = barW - segW;
        double phase = (loadingDotTick % 60) / 60.0;
        double pingPong = phase < 0.5 ? (phase * 2.0) : (2.0 - phase * 2.0);
        int segX = bx + (int) Math.round(travel * pingPong);
        g2.setColor(new Color(250, 204, 21));
        g2.fillRoundRect(segX, by, segW, 10, 6, 6);
    }

    // Penggambaran arena dan objek peta.
    private void renderFullArena(Graphics2D g2, MapData map, Snapshot snap) {
        boolean px = AssetManager.usePixelArt();

        // 1. Rumput Halaman Sekolah
        if (px && AssetManager.grassTile != null) {
            BufferedImage gt = AssetManager.grassTile;
            for (int y = 0; y < map.height; y += gt.getHeight()) {
                for (int x = 0; x < map.width; x += gt.getWidth()) {
                    g2.drawImage(gt, x, y, null);
                }
            }
        } else {
            g2.setColor(new Color(82, 154, 65));
            g2.fillRect(0, 0, map.width, map.height);
        }

        // Garis lapangan halaman sekolah
        g2.setColor(new Color(255, 255, 255, 80));
        g2.setStroke(new BasicStroke(3f));
        g2.drawRect(3, 3, map.width - 6, map.height - 6);
        g2.drawLine(map.width / 2, 4, map.width / 2, map.height - 4);

        Circle fZ = map.getFortress(Team.Z, config, teamSize);
        Circle fX = map.getFortress(Team.X, config, teamSize);
        Circle rZ = map.getRegenZone(Team.Z, config, teamSize);
        Circle rX = map.getRegenZone(Team.X, config, teamSize);
        Rect pZ = map.getPrison(Team.Z, config, teamSize);
        Rect pX = map.getPrison(Team.X, config, teamSize);

        drawRegenZone(g2, rZ, Team.Z, px);
        drawRegenZone(g2, rX, Team.X, px);

        drawPrisonArea(g2, pZ, Team.Z, "PENJARA BIRU", px);
        drawPrisonArea(g2, pX, Team.X, "PENJARA MERAH", px);

        for (Rect w : map.walls) {
            drawSchoolWall(g2, w, px);
        }

        drawFortressTree(g2, fZ, Team.Z, "BENTENG BIRU", px);
        drawFortressTree(g2, fX, Team.X, "BENTENG MERAH", px);

        int revealMask = (snap != null) ? snap.revealedBushBitmask : 0;
        for (MapData.LogicalBush lb : map.logicalBushes) {
            boolean revealed = (revealMask & (1 << lb.id)) != 0;
            drawLogicalBush(g2, lb, revealed, px);
        }

        if (snap != null) {
            long nowNs = System.nanoTime();
            double dtSec = (lastPaintNanos == 0L) ? (1.0 / 60.0)
                    : Math.max(0.001, Math.min(0.05, (nowNs - lastPaintNanos) / 1_000_000_000.0));
            lastPaintNanos = nowNs;
            float alpha = 1.0f - (float) Math.exp(-26.0 * dtSec);

            Set<Integer> visibleIds = new HashSet<>(snap.players.size() * 2);
            for (Snapshot.PlayerView pv : snap.players) {
                int pid = pv.id & 0xFF;
                visibleIds.add(pid);
                Status st = pv.getStatus();
                RenderPos rp = smoothedPositions.get(pid);
                if (rp == null || st == Status.TAHANAN && rp.status != Status.TAHANAN
                        || Math.hypot(pv.x - rp.x, pv.y - rp.y) > TELEPORT_SNAP_DIST) {
                    smoothedPositions.put(pid, new RenderPos(pv.x, pv.y, st));
                } else {
                    rp.x += (pv.x - rp.x) * alpha;
                    rp.y += (pv.y - rp.y) * alpha;
                    rp.status = st;
                }
            }
            // Hapus pemain yang sedang tersembunyi di semak agar saat muncul lagi langsung snap (tanpa jejak palsu)
            smoothedPositions.keySet().retainAll(visibleIds);

            List<Snapshot.PlayerView> sorted = new ArrayList<>(snap.players);
            sorted.sort(Comparator.comparingDouble(p -> {
                RenderPos rp = smoothedPositions.get(p.id & 0xFF);
                return rp != null ? rp.y : p.y;
            }));
            for (Snapshot.PlayerView pv : sorted) {
                RenderPos rp = smoothedPositions.get(pv.id & 0xFF);
                float rx = rp != null ? rp.x : pv.x;
                float ry = rp != null ? rp.y : pv.y;
                drawPlayer(g2, pv, rx, ry, snap.tick, px);
            }
        }

        if (debugHitboxOverlay) {
            drawDebugHitboxes(g2, fZ, fX, rZ, rX, snap);
        }
    }

    private void drawRegenZone(Graphics2D g2, Circle reg, Team team, boolean px) {
        BufferedImage img = (team == Team.Z) ? AssetManager.regenZoneZ : AssetManager.regenZoneX;
        if (px && img != null) {
            int d = Math.round(reg.r * 2);
            g2.drawImage(img, Math.round(reg.cx - reg.r), Math.round(reg.cy - reg.r), d, d, null);
        } else {
            g2.setColor(team == Team.Z ? new Color(59, 130, 246, 35) : new Color(239, 68, 68, 35));
            g2.fill(new Ellipse2D.Float(reg.cx - reg.r, reg.cy - reg.r, reg.r * 2, reg.r * 2));
        }
    }

    private void drawPrisonArea(Graphics2D g2, Rect pr, Team owner, String label, boolean px) {
        int x = Math.round(pr.x), y = Math.round(pr.y), w = Math.round(pr.w), h = Math.round(pr.h);
        BufferedImage pav = (owner == Team.Z) ? AssetManager.prisonPavingZ : AssetManager.prisonPavingX;

        if (px && pav != null) {
            Graphics2D pg = (Graphics2D) g2.create();
            pg.setClip(x, y, w, h);
            for (int ty = y; ty < y + h; ty += pav.getHeight()) {
                for (int tx = x; tx < x + w; tx += pav.getWidth()) {
                    pg.drawImage(pav, tx, ty, null);
                }
            }
            pg.dispose();
        } else {
            g2.setColor(new Color(203, 196, 182, 200));
            g2.fillRect(x, y, w, h);
        }

        Color borderCol = (owner == Team.Z) ? new Color(59, 130, 246) : new Color(239, 68, 68);
        float[] dash = {10f, 6f};
        g2.setColor(borderCol);
        g2.setStroke(new BasicStroke(3.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, dash, 0f));
        g2.drawRect(x, y, w, h);
        g2.setStroke(new BasicStroke(1f));

        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        g2.setColor(new Color(15, 23, 42, 210));
        g2.drawString(label, x + 7, y - 5);
        g2.setColor(Color.WHITE);
        g2.drawString(label, x + 6, y - 6);
    }

    private void drawSchoolWall(Graphics2D g2, Rect w, boolean px) {
        int x = Math.round(w.x), y = Math.round(w.y), rw = Math.round(w.w), rh = Math.round(w.h);
        if (px && AssetManager.wallBrickTile != null) {
            Graphics2D wg = (Graphics2D) g2.create();
            wg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            wg.setClip(x, y, rw, rh);
            BufferedImage tile = (rh > rw && AssetManager.wallVertical != null)
                    ? AssetManager.wallVertical
                    : (rw > rh && AssetManager.wallHorizontal != null ? AssetManager.wallHorizontal : AssetManager.wallBrickTile);
            for (int ty = y; ty < y + rh; ty += rh > rw ? 36 : tile.getHeight()) {
                for (int tx = x; tx < x + rw; tx += rw > rh ? 36 : tile.getWidth()) {
                    int dw = (rh > rw) ? rw : Math.min(tile.getWidth(), 48);
                    int dh = (rw > rh) ? rh : Math.min(tile.getHeight(), 48);
                    wg.drawImage(tile, tx, ty, dw, dh, null);
                }
            }
            wg.dispose();
            g2.setColor(new Color(30, 34, 42));
            g2.setStroke(new BasicStroke(2f));
            g2.drawRect(x, y, rw, rh);
        } else {
            g2.setColor(new Color(120, 113, 108));
            g2.fillRect(x, y, rw, rh);
            g2.setColor(new Color(41, 37, 36));
            g2.drawRect(x, y, rw, rh);
        }
    }

    private void drawFortressTree(Graphics2D g2, Circle fort, Team team, String label, boolean px) {
        Color ringCol = (team == Team.Z) ? new Color(59, 130, 246) : new Color(239, 68, 68);
        g2.setColor(new Color(ringCol.getRed(), ringCol.getGreen(), ringCol.getBlue(), 75));
        g2.fill(new Ellipse2D.Float(fort.cx - fort.r, fort.cy - fort.r, fort.r * 2, fort.r * 2));
        g2.setColor(ringCol);
        g2.setStroke(new BasicStroke(3f));
        g2.draw(new Ellipse2D.Float(fort.cx - fort.r, fort.cy - fort.r, fort.r * 2, fort.r * 2));

        BufferedImage tree = (team == Team.Z) ? AssetManager.fortressTreeZ : AssetManager.fortressTreeX;
        if (px && tree != null) {
            Graphics2D tg = (Graphics2D) g2.create();
            tg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            int size = Math.round(fort.r * 2.15f);
            tg.drawImage(tree, Math.round(fort.cx - size / 2.0f), Math.round(fort.cy - size * 0.54f), size, size, null);
            tg.dispose();
        }

        g2.setFont(new Font("SansSerif", Font.BOLD, 13));
        FontMetrics fm = g2.getFontMetrics();
        int tx = Math.round(fort.cx - fm.stringWidth(label) / 2.0f);
        int ty = Math.round(fort.cy + fort.r + 18);
        g2.setColor(new Color(15, 23, 42, 210));
        g2.drawString(label, tx + 1, ty + 1);
        g2.setColor(Color.WHITE);
        g2.drawString(label, tx, ty);
    }

    private void drawLogicalBush(Graphics2D g2, MapData.LogicalBush lb, boolean revealed, boolean px) {
        Graphics2D bg = (Graphics2D) g2.create();
        bg.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, revealed ? 0.58f : 0.88f));

        for (Rect r : lb.parts) {
            int x = Math.round(r.x), y = Math.round(r.y), w = Math.round(r.w), h = Math.round(r.h);
            if (px && AssetManager.bushFoliageTile != null) {
                Graphics2D tg = (Graphics2D) bg.create();
                tg.setClip(x, y, w, h);
                BufferedImage tile = AssetManager.bushFoliageTile;
                for (int ty = y; ty < y + h; ty += tile.getHeight()) {
                    for (int tx = x; tx < x + w; tx += tile.getWidth()) {
                        tg.drawImage(tile, tx, ty, null);
                    }
                }
                tg.dispose();
                bg.setColor(revealed ? new Color(250, 204, 21, 210) : new Color(20, 83, 45, 210));
                bg.setStroke(new BasicStroke(revealed ? 3f : 2f));
                bg.drawRoundRect(x, y, w, h, 14, 14);
            } else {
                bg.setColor(new Color(22, 101, 52));
                bg.fillRoundRect(x, y, w, h, 14, 14);
            }
        }
        bg.dispose();

        if (revealed) {
            int cx = Math.round(lb.bounds.x + lb.bounds.w / 2.0f);
            int cy = Math.round(lb.bounds.y + 14);
            g2.setColor(new Color(250, 204, 21));
            g2.fillRoundRect(cx - 38, cy - 11, 76, 18, 8, 8);
            g2.setColor(new Color(15, 23, 42));
            g2.drawRoundRect(cx - 38, cy - 11, 76, 18, 8, 8);
            g2.setFont(new Font("SansSerif", Font.BOLD, 11));
            g2.drawString("! TERLIHAT", cx - 30, cy + 2);
        }
    }

    private void drawPlayer(Graphics2D g2, Snapshot.PlayerView pv, float drawX, float drawY, int tick, boolean px) {
        Team team = pv.getTeam();
        Status st = pv.getStatus();
        int pid = pv.id & 0xFF;
        boolean isMe = (pid == myPlayerId);

        int poseIdx = pv.sprinting
                ? (((tick / 4) % 2 == 0) ? 3 : 1)
                : (((tick / 10) % 2 == 0) ? 0 : 1);

        BufferedImage sprite = px ? AssetManager.getKidSprite(team, pid, pv.facingDir, poseIdx) : null;
        float r = config.playerRadius;

        if (isMe) {
            g2.setColor(new Color(250, 204, 21, 190));
            g2.setStroke(new BasicStroke(2.2f));
            g2.draw(new Ellipse2D.Float(drawX - r - 4, drawY - r - 4, (r + 4) * 2, (r + 4) * 2));
        }

        if (pv.sprinting) {
            g2.setColor(new Color(255, 255, 255, 130));
            g2.setStroke(new BasicStroke(2f));
            g2.draw(new Ellipse2D.Float(drawX - r - 2, drawY - r - 2, (r + 2) * 2, (r + 2) * 2));
        }

        if (sprite != null) {
            Graphics2D sg = (Graphics2D) g2.create();
            sg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            int size = Math.round(r * 3.1f);
            sg.drawImage(sprite, Math.round(drawX - size / 2.0f), Math.round(drawY - size * 0.68f), size, size, null);
            sg.dispose();
        } else {
            g2.setColor(team == Team.Z ? new Color(37, 99, 235) : new Color(220, 38, 38));
            g2.fill(new Ellipse2D.Float(drawX - r, drawY - r, r * 2, r * 2));
        }

        int num = pv.number & 0xFF;
        // Tahanan menampilkan akhiran 'P' (mis. 7P); mantan tahanan yang sudah bebas tampil angka biasa (mis. 7)
        String numLabel = (st == Status.TAHANAN) ? (num + "P") : String.valueOf(num);

        Color badgeBg = (num == 0) ? new Color(217, 119, 6)
                : (st == Status.TAHANAN ? new Color(71, 85, 105)
                        : (team == Team.Z ? new Color(29, 78, 216) : new Color(185, 28, 28)));

        int bx = Math.round(drawX) - 15;
        int by = Math.round(drawY - r - 27);
        g2.setColor(badgeBg);
        g2.fillRoundRect(bx, by, 30, 16, 8, 8);
        g2.setColor(num == 0 ? new Color(254, 240, 138) : Color.WHITE);
        g2.setStroke(new BasicStroke(1.4f));
        g2.drawRoundRect(bx, by, 30, 16, 8, 8);

        g2.setColor(Color.WHITE);
        g2.setFont(new Font("SansSerif", Font.BOLD, 11));
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(numLabel, Math.round(drawX - fm.stringWidth(numLabel) / 2.0f), by + 12);

        // Stamina bar mini hanya untuk anggota tim sendiri (MVP 1.1 Bagian 15.5)
        if (pv.staminaTenths >= 0) {
            double stam = Math.max(0.0, Math.min(config.staminaMax, pv.staminaTenths / 10.0));
            int sw = 30;
            int sx = Math.round(drawX) - sw / 2;
            int sy = by - 6;
            g2.setColor(new Color(15, 23, 42, 200));
            g2.fillRect(sx, sy, sw, 4);
            Color sCol = (stam < config.sprintMinStart) ? new Color(239, 68, 68)
                    : (pv.sprinting ? new Color(250, 204, 21) : new Color(74, 222, 128));
            g2.setColor(sCol);
            g2.fillRect(sx, sy, (int) Math.round((stam / config.staminaMax) * sw), 4);
        }

        String pname = playerNames.getOrDefault(pid, "P" + pid);
        g2.setFont(new Font("SansSerif", Font.BOLD, 10));
        int nw = g2.getFontMetrics().stringWidth(pname);
        g2.setColor(new Color(15, 23, 42, 190));
        g2.drawString(pname, Math.round(drawX - nw / 2.0f) + 1, Math.round(drawY + r + 13));
        g2.setColor(isMe ? new Color(253, 224, 71) : new Color(241, 245, 249));
        g2.drawString(pname, Math.round(drawX - nw / 2.0f), Math.round(drawY + r + 12));
    }

    private void drawDebugHitboxes(Graphics2D g2, Circle fZ, Circle fX, Circle rZ, Circle rX, Snapshot snap) {
        g2.setStroke(new BasicStroke(1.5f));
        g2.setColor(Color.CYAN);
        g2.draw(new Ellipse2D.Float(fZ.cx - fZ.r, fZ.cy - fZ.r, fZ.r * 2, fZ.r * 2));
        g2.draw(new Ellipse2D.Float(fX.cx - fX.r, fX.cy - fX.r, fX.r * 2, fX.r * 2));
        g2.setColor(Color.YELLOW);
        g2.draw(new Ellipse2D.Float(rZ.cx - rZ.r, rZ.cy - rZ.r, rZ.r * 2, rZ.r * 2));
        g2.draw(new Ellipse2D.Float(rX.cx - rX.r, rX.cy - rX.r, rX.r * 2, rX.r * 2));
        if (snap != null) {
            float r = config.playerRadius;
            for (Snapshot.PlayerView pv : snap.players) {
                g2.setColor(Color.MAGENTA);
                g2.draw(new Ellipse2D.Float(pv.x - r, pv.y - r, r * 2, r * 2));
            }
        }
    }

    // Penggambaran HUD, skor, dan waktu pertandingan.
    private void drawCleanScoreboardHeader(Graphics2D g2, Snapshot snap) {
        int w = getWidth();
        g2.setColor(new Color(16, 26, 20));
        g2.fillRect(0, 0, w, HUD_HEIGHT);
        g2.setColor(new Color(255, 255, 255, 28));
        g2.drawLine(0, HUD_HEIGHT - 1, w, HUD_HEIGHT - 1);

        int capZ = snap != null ? snap.capturesZ : 0;
        int capX = snap != null ? snap.capturesX : 0;

        // Papan Skor Terpusat di Atas
        int boardW = 540;
        int bx = Math.max(12, (w - boardW) / 2 - 40);

        // Sayap Tim Biru
        g2.setColor(new Color(29, 64, 158));
        g2.fillRoundRect(bx, 9, 200, 42, 12, 12);
        g2.setColor(new Color(147, 197, 253));
        g2.setFont(new Font("SansSerif", Font.BOLD, 11));
        g2.drawString("TIM BIRU  •  Tangkap: " + capZ, bx + 12, 24);
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("SansSerif", Font.BOLD, 16));
        g2.drawString("Skor: " + scoreZ, bx + 12, 43);

        // Jam Pertandingan Tengah
        String timeTxt = modeTimeSeconds <= 0
                ? "∞"
                : String.format("%02d:%02d", remainingSeconds / 60, remainingSeconds % 60);
        g2.setColor(new Color(26, 36, 46));
        g2.fillRoundRect(bx + 208, 9, 124, 42, 12, 12);
        g2.setColor(new Color(245, 158, 11, 160));
        g2.drawRoundRect(bx + 208, 9, 124, 42, 12, 12);
        g2.setColor(new Color(253, 224, 71));
        g2.setFont(new Font("SansSerif", Font.BOLD, 21));
        FontMetrics tfm = g2.getFontMetrics();
        g2.drawString(timeTxt, bx + 208 + (124 - tfm.stringWidth(timeTxt)) / 2, 37);

        // Sayap Tim Merah
        g2.setColor(new Color(142, 29, 34));
        g2.fillRoundRect(bx + 340, 9, 200, 42, 12, 12);
        g2.setColor(new Color(252, 165, 165));
        g2.setFont(new Font("SansSerif", Font.BOLD, 11));
        g2.drawString("TIM MERAH  •  Tangkap: " + capX, bx + 352, 24);
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("SansSerif", Font.BOLD, 16));
        g2.drawString("Skor: " + scoreX, bx + 352, 43);

        // Info suara menyerah aktif jika ada yang memilih menyerah
        if (!surrenderInfoZ.startsWith("0/") || !surrenderInfoX.startsWith("0/")) {
            g2.setFont(new Font("SansSerif", Font.BOLD, 11));
            g2.setColor(new Color(253, 224, 71));
            g2.drawString("Menyerah  Biru " + surrenderInfoZ + " | Merah " + surrenderInfoX, 16, 35);
        }
    }

    private void drawBottomPlayerHudAndToasts(Graphics2D g2, Snapshot snap) {
        int w = getWidth();
        int h = getHeight();

        // Widget Status Pemain Lokal di Bawah Tengah (Nomor Kekuatan + Bar Stamina Halus)
        if (snap != null) {
            for (Snapshot.PlayerView pv : snap.players) {
                if ((pv.id & 0xFF) == myPlayerId) {
                    int pw = 360;
                    int ph = 50;
                    int px = (w - pw) / 2;
                    int py = h - ph - 8;

                    g2.setColor(new Color(16, 26, 20, 235));
                    g2.fillRoundRect(px, py, pw, ph, 16, 16);
                    g2.setColor(new Color(245, 158, 11, 150));
                    g2.drawRoundRect(px, py, pw, ph, 16, 16);

                    int num = pv.number & 0xFF;
                    Status st = pv.getStatus();
                    String statusHint = (num == 0) ? "NO. 0 — TERKUAT (Di Benteng)"
                            : (st == Status.TAHANAN ? "DITAHAN (No." + num + ") — Tunggu Teman!"
                                    : (st == Status.MANTAN ? "MANTAN TAHANAN — Sentuh Pohonmu!"
                                            : "NOMOR KEKUATAN: #" + num));

                    g2.setFont(new Font("SansSerif", Font.BOLD, 12));
                    g2.setColor(num == 0 ? new Color(253, 224, 71) : Color.WHITE);
                    g2.drawString(statusHint, px + 16, py + 20);

                    double e = pv.staminaTenths >= 0 ? (pv.staminaTenths / 10.0) : config.staminaMax;
                    int barW = pw - 32;
                    g2.setColor(new Color(10, 16, 22));
                    g2.fillRoundRect(px + 16, py + 28, barW, 11, 6, 6);
                    Color barCol = (e < config.sprintMinStart) ? new Color(239, 68, 68)
                            : (pv.sprinting ? new Color(250, 204, 21) : new Color(74, 222, 128));
                    g2.setColor(barCol);
                    g2.fillRoundRect(px + 16, py + 28, (int) Math.round((e / config.staminaMax) * barW), 11, 6, 6);

                    g2.setFont(new Font("SansSerif", Font.BOLD, 10));
                    g2.setColor(new Color(203, 213, 225));
                    String eTxt = String.format("Stamina %.0f%%", 100.0 * e / config.staminaMax);
                    g2.drawString(eTxt, px + pw - 16 - g2.getFontMetrics().stringWidth(eTxt), py + 20);
                    break;
                }
            }
        }

        // Toast Kejadian Pertandingan / Komentar di Kiri Bawah (terpisah dari petunjuk kontrol)
        if (!eventFeed.isEmpty()) {
            int fx = 14;
            int feedW = Math.min(330, (w - 360) / 2 - fx - 10);
            int feedH = eventFeed.size() * 17 + 12;
            int fy = h - feedH - 8;
            g2.setColor(new Color(14, 22, 26, 205));
            g2.fillRoundRect(fx, fy, feedW, feedH, 10, 10);
            g2.setColor(new Color(71, 85, 105, 150));
            g2.setStroke(new BasicStroke(1.2f));
            g2.drawRoundRect(fx, fy, feedW, feedH, 10, 10);
            g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
            for (int i = 0; i < eventFeed.size(); i++) {
                g2.setColor(i == eventFeed.size() - 1 ? new Color(254, 243, 199) : new Color(203, 213, 225));
                String text = eventFeed.get(i);
                FontMetrics fm = g2.getFontMetrics();
                if (fm.stringWidth(text) > feedW - 20) {
                    int end = text.length();
                    while (end > 0 && fm.stringWidth(text.substring(0, end) + "...") > feedW - 20) end--;
                    text = text.substring(0, end) + "...";
                }
                g2.drawString(text, fx + 10, fy + 17 + i * 17);
            }
        }

        // Kotak Petunjuk Kontrol permanen di Kanan Bawah (bisa ditutup lewat tombol ×)
        if (controlHintVisible) {
            int hintW = 248;
            int hintH = 56;
            int hx = w - hintW - 14;
            int hy = h - hintH - 8;
            g2.setColor(new Color(16, 26, 22, 228));
            g2.fillRoundRect(hx, hy, hintW, hintH, 10, 10);
            g2.setColor(new Color(245, 158, 11, 155));
            g2.setStroke(new BasicStroke(1.3f));
            g2.drawRoundRect(hx, hy, hintW, hintH, 10, 10);

            g2.setFont(new Font("SansSerif", Font.BOLD, 10));
            g2.setColor(new Color(251, 191, 36));
            g2.drawString("PETUNJUK KONTROL", hx + 10, hy + 15);

            g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
            g2.setColor(new Color(226, 232, 240));
            g2.drawString("WASD / Panah: Gerak   •   ENTER: Chat", hx + 10, hy + 32);
            g2.drawString("Tahan SHIFT / SPASI: Sprint", hx + 10, hy + 47);
        }
    }
}
