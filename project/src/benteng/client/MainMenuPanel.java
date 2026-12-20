package benteng.client;

import benteng.common.Team;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicButtonUI;

/**
 * Halaman Menu Utama Benteng Klasik yang bersih dan fokus pada pengalaman bermain.
 * Hanya memiliki tepat 3 tombol utama:
 *   1. PLAY VS BOT
 *   2. PLAY ONLINE
 *   3. EXIT
 * Dengan latar belakang animasi halaman sekolah 2D Pixel Art.
 */
@SuppressWarnings("serial")
public final class MainMenuPanel extends JPanel {
    private final Timer bgAnimTimer;
    private int animTick = 0;

    // Siapkan navigasi menu dan animasi latar.
    public MainMenuPanel(GameClient client) {
        setLayout(new GridBagLayout());
        setBackground(new Color(18, 34, 24));
        AssetManager.ensureLoaded();

        JPanel menuCard = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                // Bayangan lembut di belakang kartu menu
                g2.setColor(new Color(0, 0, 0, 110));
                g2.fill(new RoundRectangle2D.Float(6, 10, getWidth() - 12, getHeight() - 12, 28, 28));

                // Panel kayu/hijau tua halaman sekolah semi-transparan
                GradientPaint gp = new GradientPaint(
                        0, 0, new Color(17, 30, 24, 238),
                        0, getHeight(), new Color(12, 22, 18, 246)
                );
                g2.setPaint(gp);
                g2.fill(new RoundRectangle2D.Float(0, 0, getWidth() - 6, getHeight() - 8, 26, 26));

                // Bingkai emas hangat + aksen sudut gaya pixel
                g2.setColor(new Color(245, 158, 11, 205));
                g2.setStroke(new BasicStroke(2.2f));
                g2.draw(new RoundRectangle2D.Float(1, 1, getWidth() - 8, getHeight() - 10, 26, 26));
                g2.setColor(new Color(254, 240, 138, 70));
                g2.setStroke(new BasicStroke(1f));
                g2.draw(new RoundRectangle2D.Float(6, 6, getWidth() - 18, getHeight() - 20, 20, 20));
                g2.setColor(new Color(251, 191, 36, 210));
                int wCard = getWidth() - 6, hCard = getHeight() - 8;
                g2.fillRect(14, 14, 5, 5);
                g2.fillRect(wCard - 19, 14, 5, 5);
                g2.fillRect(14, hCard - 19, 5, 5);
                g2.fillRect(wCard - 19, hCard - 19, 5, 5);
                g2.dispose();
            }
        };
        menuCard.setOpaque(false);
        menuCard.setLayout(new BoxLayout(menuCard, BoxLayout.Y_AXIS));
        menuCard.setBorder(BorderFactory.createEmptyBorder(38, 48, 40, 52));
        menuCard.setPreferredSize(new Dimension(440, 420));

        // Judul Game bergaya emblem
        JPanel titleHeader = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                String badge = "PERMAINAN TRADISIONAL";
                g2.setFont(new Font("SansSerif", Font.BOLD, 11));
                FontMetrics bfm = g2.getFontMetrics();
                int bw = bfm.stringWidth(badge) + 22;
                int bx = (getWidth() - bw) / 2;
                g2.setColor(new Color(245, 158, 11, 38));
                g2.fillRoundRect(bx, 0, bw, 22, 12, 12);
                g2.setColor(new Color(252, 211, 77));
                g2.drawString(badge, bx + 11, 15);

                String mainTitle = "BENTENG KLASIK";
                g2.setFont(new Font("SansSerif", Font.BOLD, 34));
                FontMetrics tfm = g2.getFontMetrics();
                int tx = (getWidth() - tfm.stringWidth(mainTitle)) / 2;
                g2.setColor(new Color(0, 0, 0, 140));
                g2.drawString(mainTitle, tx + 2, 62);
                g2.setColor(new Color(254, 243, 199));
                g2.drawString(mainTitle, tx, 60);

                String sub = "Edisi Halaman Sekolah";
                g2.setFont(new Font("SansSerif", Font.PLAIN, 14));
                FontMetrics sfm = g2.getFontMetrics();
                g2.setColor(new Color(167, 243, 208));
                g2.drawString(sub, (getWidth() - sfm.stringWidth(sub)) / 2, 84);
                g2.dispose();
            }
        };
        titleHeader.setOpaque(false);
        titleHeader.setPreferredSize(new Dimension(340, 96));
        titleHeader.setMaximumSize(new Dimension(360, 96));
        titleHeader.setAlignmentX(Component.CENTER_ALIGNMENT);

        // Hanya 3 Tombol Utama sesuai permintaan: Play vs Bot, Play Online, Exit
        JButton playBotBtn = createMenuButton(
                "PLAY VS BOT",
                new Color(234, 138, 12),
                new Color(251, 171, 36),
                new Color(20, 24, 31)
        );
        playBotBtn.addActionListener(e -> client.openBotSetupScreen());

        JButton playOnlineBtn = createMenuButton(
                "PLAY ONLINE",
                new Color(29, 92, 214),
                new Color(59, 130, 246),
                Color.WHITE
        );
        playOnlineBtn.addActionListener(e -> client.openOnlineLobbyScreen());

        JButton exitBtn = createMenuButton(
                "EXIT",
                new Color(51, 65, 85),
                new Color(71, 85, 105),
                new Color(241, 245, 249)
        );
        exitBtn.addActionListener(e -> client.exitApplication());

        menuCard.add(titleHeader);
        menuCard.add(Box.createVerticalStrut(26));
        menuCard.add(playBotBtn);
        menuCard.add(Box.createVerticalStrut(14));
        menuCard.add(playOnlineBtn);
        menuCard.add(Box.createVerticalStrut(14));
        menuCard.add(exitBtn);

        add(menuCard);

        bgAnimTimer = new Timer(50, e -> {
            if (isShowing()) {
                animTick++;
                repaint();
            }
        });
        bgAnimTimer.start();
    }

    public static JButton createMenuButton(String label, Color baseBg, Color hoverBg, Color fg) {
        final boolean[] hovered = {false};
        final boolean[] pressed = {false};

        JButton btn = new JButton(label) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                int yOff = pressed[0] ? 2 : 0;
                // Bayangan bawah tombol (efek 3D tactile)
                if (!pressed[0]) {
                    g2.setColor(new Color(0, 0, 0, 95));
                    g2.fill(new RoundRectangle2D.Float(0, 4, getWidth(), getHeight() - 4, 16, 16));
                }

                Color fill = !isEnabled() ? new Color(55, 65, 75) : (hovered[0] ? hoverBg : baseBg);
                g2.setColor(fill);
                g2.fill(new RoundRectangle2D.Float(0, yOff, getWidth(), getHeight() - 4, 16, 16));

                g2.setColor(hovered[0] ? new Color(255, 255, 255, 130) : new Color(255, 255, 255, 55));
                g2.setStroke(new BasicStroke(1.5f));
                g2.draw(new RoundRectangle2D.Float(0.75f, yOff + 0.75f, getWidth() - 1.5f, getHeight() - 5.5f, 16, 16));

                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                int tx = (getWidth() - fm.stringWidth(getText())) / 2;
                int ty = yOff + (getHeight() - 4 - fm.getHeight()) / 2 + fm.getAscent();
                g2.setColor(!isEnabled() ? new Color(148, 163, 184) : getForeground());
                g2.drawString(getText(), tx, ty);
                g2.dispose();
            }
        };

        btn.setUI(new BasicButtonUI());
        btn.setOpaque(false);
        btn.setContentAreaFilled(false);
        btn.setBorderPainted(false);
        btn.setFocusPainted(false);
        btn.setForeground(fg);
        btn.setFont(new Font("SansSerif", Font.BOLD, 16));
        btn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btn.setAlignmentX(Component.CENTER_ALIGNMENT);
        btn.setPreferredSize(new Dimension(320, 54));
        btn.setMaximumSize(new Dimension(320, 54));

        btn.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hovered[0] = true;
                btn.repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hovered[0] = false;
                pressed[0] = false;
                btn.repaint();
            }

            @Override
            public void mousePressed(MouseEvent e) {
                if (btn.isEnabled()) {
                    pressed[0] = true;
                    btn.repaint();
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                pressed[0] = false;
                btn.repaint();
            }
        });
        return btn;
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        int w = getWidth();
        int h = getHeight();

        if (AssetManager.usePixelArt() && AssetManager.grassTile != null) {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);

            // 1. Rumput halaman sekolah
            BufferedImage gt = AssetManager.grassTile;
            for (int y = 0; y < h; y += gt.getHeight()) {
                for (int x = 0; x < w; x += gt.getWidth()) {
                    g2.drawImage(gt, x, y, null);
                }
            }

            // 2. Pohon Besar Benteng Biru di kiri & Benteng Merah di kanan
            int treeSize = 230;
            if (AssetManager.regenZoneZ != null) {
                g2.drawImage(AssetManager.regenZoneZ, 26, h / 2 - 145, 290, 290, null);
            }
            if (AssetManager.regenZoneX != null) {
                g2.drawImage(AssetManager.regenZoneX, w - 316, h / 2 - 145, 290, 290, null);
            }
            if (AssetManager.fortressTreeZ != null) {
                g2.drawImage(AssetManager.fortressTreeZ, 56, h / 2 - 125, treeSize, treeSize, null);
            }
            if (AssetManager.fortressTreeX != null) {
                g2.drawImage(AssetManager.fortressTreeX, w - 286, h / 2 - 125, treeSize, treeSize, null);
            }

            // 3. Semak-semak dekoratif di sudut halaman
            if (AssetManager.bushMedium != null) {
                g2.drawImage(AssetManager.bushMedium, 150, 75, 136, 102, null);
                g2.drawImage(AssetManager.bushMedium, w - 286, 75, 136, 102, null);
                g2.drawImage(AssetManager.bushMedium, 150, h - 175, 136, 102, null);
                g2.drawImage(AssetManager.bushMedium, w - 286, h - 175, 136, 102, null);
            }

            // 4. Anak-anak sekolah berlarian di halaman belakang kartu menu
            int frame = (animTick / 3) % 2 == 0 ? 3 : 1;
            double cycle = (animTick % 220) / 220.0;
            int runX1 = (int) (180 + cycle * Math.max(200, w - 420));
            int runY1 = h - 115;
            BufferedImage kidZ = AssetManager.getKidSprite(Team.Z, 2, 2, frame);
            BufferedImage kidX = AssetManager.getKidSprite(Team.X, 1, 2, frame);
            if (kidZ != null) g2.drawImage(kidZ, runX1, runY1, 64, 64, null);
            if (kidX != null) g2.drawImage(kidX, runX1 - 74, runY1 + 6, 64, 64, null);

            BufferedImage guardZ = AssetManager.getKidSprite(Team.Z, 1, 0, 0);
            BufferedImage guardX = AssetManager.getKidSprite(Team.X, 2, 0, 0);
            if (guardZ != null) g2.drawImage(guardZ, 238, h / 2 + 12, 64, 64, null);
            if (guardX != null) g2.drawImage(guardX, w - 302, h / 2 + 12, 64, 64, null);
        }

        // Vignette lembut agar kartu 3 tombol di tengah sangat kontras & fokus
        GradientPaint vignette = new GradientPaint(
                0, 0, new Color(10, 18, 14, 120),
                0, h, new Color(8, 14, 12, 175)
        );
        g2.setPaint(vignette);
        g2.fillRect(0, 0, w, h);
        g2.dispose();
    }
}
