package benteng.client;

import benteng.common.Team;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.plaf.basic.BasicButtonUI;

/**
 * Layar pengaturan cepat untuk mode "PLAY VS BOT" (tanpa parameter teknis server).
 * Pemain cukup memilih nama, tim (Biru / Merah), ukuran tim (1v1..5v5), dan durasi waktu.
 */
@SuppressWarnings("serial")
public final class BotSetupPanel extends JPanel {
    private Team chosenTeam = Team.Z;
    private int chosenTeamSize = 3;
    private int chosenDurationSec = 180;

    private final JTextField playerNameField = new JTextField("Siswa", 14);
    private final JButton blueTeamBtn;
    private final JButton redTeamBtn;
    private final JButton backBtn;
    private final JButton startBtn;
    private final JLabel loadingLabel = new JLabel(" ", SwingConstants.CENTER);
    private final List<ChoicePill> sizePills = new ArrayList<>();
    private final List<ChoicePill> durationPills = new ArrayList<>();

    private static class ChoicePill {
        final JButton btn;
        final int value;

        ChoicePill(JButton btn, int value) {
            this.btn = btn;
            this.value = value;
        }
    }

    public BotSetupPanel(GameClient client) {
        setLayout(new GridBagLayout());
        setBackground(new Color(18, 34, 24));
        AssetManager.ensureLoaded();

        JPanel card = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(new Color(0, 0, 0, 115));
                g2.fill(new RoundRectangle2D.Float(6, 8, getWidth() - 12, getHeight() - 10, 26, 26));

                GradientPaint gp = new GradientPaint(
                        0, 0, new Color(18, 32, 26, 242),
                        0, getHeight(), new Color(13, 23, 19, 248)
                );
                g2.setPaint(gp);
                g2.fill(new RoundRectangle2D.Float(0, 0, getWidth() - 6, getHeight() - 8, 24, 24));

                g2.setColor(new Color(245, 158, 11, 195));
                g2.setStroke(new BasicStroke(2f));
                g2.draw(new RoundRectangle2D.Float(1, 1, getWidth() - 8, getHeight() - 10, 24, 24));
                g2.setColor(new Color(254, 240, 138, 65));
                g2.setStroke(new BasicStroke(1f));
                g2.draw(new RoundRectangle2D.Float(6, 6, getWidth() - 18, getHeight() - 20, 18, 18));
                g2.setColor(new Color(251, 191, 36, 210));
                int wCard = getWidth() - 6, hCard = getHeight() - 8;
                g2.fillRect(14, 14, 5, 5);
                g2.fillRect(wCard - 19, 14, 5, 5);
                g2.fillRect(14, hCard - 19, 5, 5);
                g2.fillRect(wCard - 19, hCard - 19, 5, 5);
                g2.dispose();
            }
        };
        card.setOpaque(false);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(BorderFactory.createEmptyBorder(26, 36, 24, 40));
        card.setPreferredSize(new Dimension(560, 520));

        // Judul
        JLabel title = new JLabel("PLAY VS BOT", SwingConstants.CENTER);
        title.setFont(new Font("SansSerif", Font.BOLD, 28));
        title.setForeground(new Color(254, 243, 199));
        title.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel sub = new JLabel("Pilih tim dan format pertandingan halaman sekolah", SwingConstants.CENTER);
        sub.setFont(new Font("SansSerif", Font.PLAIN, 13));
        sub.setForeground(new Color(167, 243, 208));
        sub.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
        sub.setAlignmentX(Component.CENTER_ALIGNMENT);

        card.add(title);
        card.add(Box.createVerticalStrut(4));
        card.add(sub);
        card.add(Box.createVerticalStrut(22));

        // Baris Nama Pemain
        JPanel nameRow = createFieldSection("NAMA PEMAIN");
        playerNameField.setFont(new Font("SansSerif", Font.BOLD, 14));
        playerNameField.setBackground(new Color(15, 23, 30));
        playerNameField.setForeground(Color.WHITE);
        playerNameField.setCaretColor(Color.WHITE);
        playerNameField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(71, 85, 105), 1),
                BorderFactory.createEmptyBorder(7, 10, 7, 10)
        ));
        nameRow.add(playerNameField, BorderLayout.CENTER);
        card.add(nameRow);
        card.add(Box.createVerticalStrut(14));

        // Pilihan Tim (Biru vs Merah lengkap dengan ikon karakter pixel art)
        JPanel teamSection = createFieldSection("PILIH TIM KAMU");
        JPanel teamGrid = new JPanel(new GridLayout(1, 2, 12, 0));
        teamGrid.setOpaque(false);

        blueTeamBtn = createTeamOptionButton("TIM BIRU", Team.Z);
        blueTeamBtn.addActionListener(e -> {
            chosenTeam = Team.Z;
            refreshSelections();
        });

        redTeamBtn = createTeamOptionButton("TIM MERAH", Team.X);
        redTeamBtn.addActionListener(e -> {
            chosenTeam = Team.X;
            refreshSelections();
        });

        teamGrid.add(blueTeamBtn);
        teamGrid.add(redTeamBtn);
        teamSection.add(teamGrid, BorderLayout.CENTER);
        card.add(teamSection);
        card.add(Box.createVerticalStrut(14));

        // Format Jumlah Pemain (1v1 sampai 5v5 lengkap)
        JPanel sizeSection = createFieldSection("JUMLAH ANGGOTA TIM");
        JPanel sizeGrid = new JPanel(new GridLayout(1, 5, 8, 0));
        sizeGrid.setOpaque(false);
        addChoicePill(sizeGrid, sizePills, "1 vs 1", 1, true);
        addChoicePill(sizeGrid, sizePills, "2 vs 2", 2, true);
        addChoicePill(sizeGrid, sizePills, "3 vs 3", 3, true);
        addChoicePill(sizeGrid, sizePills, "4 vs 4", 4, true);
        addChoicePill(sizeGrid, sizePills, "5 vs 5", 5, true);
        sizeSection.add(sizeGrid, BorderLayout.CENTER);
        card.add(sizeSection);
        card.add(Box.createVerticalStrut(14));

        // Durasi Waktu
        JPanel durSection = createFieldSection("DURASI PERTANDINGAN");
        JPanel durGrid = new JPanel(new GridLayout(1, 4, 8, 0));
        durGrid.setOpaque(false);
        addChoicePill(durGrid, durationPills, "2 Menit", 120, false);
        addChoicePill(durGrid, durationPills, "3 Menit", 180, false);
        addChoicePill(durGrid, durationPills, "5 Menit", 300, false);
        addChoicePill(durGrid, durationPills, "Tanpa Batas", 0, false);
        durSection.add(durGrid, BorderLayout.CENTER);
        card.add(durSection);
        card.add(Box.createVerticalStrut(24));

        // Tombol Kembali & Mulai
        JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 14, 0));
        actionRow.setOpaque(false);

        backBtn = MainMenuPanel.createMenuButton(
                "KEMBALI",
                new Color(51, 65, 85),
                new Color(71, 85, 105),
                Color.WHITE
        );
        backBtn.setPreferredSize(new Dimension(165, 48));
        backBtn.addActionListener(e -> client.showMainMenu());

        startBtn = MainMenuPanel.createMenuButton(
                "MULAI BERMAIN",
                new Color(234, 138, 12),
                new Color(251, 171, 36),
                new Color(17, 24, 39)
        );
        startBtn.setPreferredSize(new Dimension(265, 48));
        startBtn.addActionListener(e -> {
            String nick = playerNameField.getText().trim();
            if (nick.isEmpty()) nick = "Siswa";
            client.setSavedPlayerName(nick);
            client.launchBotMatch(nick, chosenTeam, chosenTeamSize, chosenDurationSec);
        });

        actionRow.add(backBtn);
        actionRow.add(startBtn);
        card.add(actionRow);
        card.add(Box.createVerticalStrut(10));

        loadingLabel.setFont(new Font("SansSerif", Font.BOLD, 12));
        loadingLabel.setForeground(new Color(253, 224, 71));
        loadingLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        card.add(loadingLabel);

        add(card);
        refreshSelections();
    }

    // Nonaktifkan tombol mulai dan kembali selama sesi bot disiapkan.
    public void setLoading(boolean loading, String message) {
        startBtn.setEnabled(!loading);
        backBtn.setEnabled(!loading);
        startBtn.setText(loading ? "MENYIAPKAN..." : "MULAI BERMAIN");
        loadingLabel.setText(loading && message != null ? message : " ");
        revalidate();
        repaint();
    }

    public void syncPlayerName(String name) {
        if (name != null && !name.trim().isEmpty()) {
            playerNameField.setText(name.trim());
        }
    }

    private JPanel createFieldSection(String labelText) {
        JPanel box = new JPanel(new BorderLayout(0, 6));
        box.setOpaque(false);
        box.setMaximumSize(new Dimension(500, 76));
        JLabel lbl = new JLabel(labelText);
        lbl.setFont(new Font("SansSerif", Font.BOLD, 11));
        lbl.setForeground(new Color(251, 191, 36));
        box.add(lbl, BorderLayout.NORTH);
        return box;
    }

    private JButton createTeamOptionButton(String text, Team team) {
        JButton btn = new JButton(text);
        btn.setUI(new BasicButtonUI());
        btn.setOpaque(true);
        btn.setFocusPainted(false);
        btn.setFont(new Font("SansSerif", Font.BOLD, 14));
        btn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btn.setPreferredSize(new Dimension(210, 52));

        BufferedImage kid = AssetManager.getKidSprite(team, 1, 0, 0);
        if (kid != null) {
            BufferedImage iconImg = new BufferedImage(34, 34, BufferedImage.TYPE_INT_ARGB);
            Graphics2D ig = iconImg.createGraphics();
            ig.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            ig.drawImage(kid, 0, 0, 34, 34, null);
            ig.dispose();
            btn.setIcon(new ImageIcon(iconImg));
            btn.setIconTextGap(10);
        }
        return btn;
    }

    private void addChoicePill(JPanel container, List<ChoicePill> list,
            String label, int val, boolean isSize) {
        JButton b = new JButton(label);
        b.setUI(new BasicButtonUI());
        b.setOpaque(true);
        b.setFocusPainted(false);
        b.setFont(new Font("SansSerif", Font.BOLD, 12));
        b.setCursor(new Cursor(Cursor.HAND_CURSOR));
        b.setPreferredSize(new Dimension(105, 38));
        b.addActionListener(e -> {
            if (isSize) chosenTeamSize = val;
            else chosenDurationSec = val;
            refreshSelections();
        });
        list.add(new ChoicePill(b, val));
        container.add(b);
    }

    private void refreshSelections() {
        styleTeamBtn(blueTeamBtn, chosenTeam == Team.Z, new Color(29, 78, 216), new Color(147, 197, 253));
        styleTeamBtn(redTeamBtn, chosenTeam == Team.X, new Color(185, 28, 28), new Color(252, 165, 165));

        for (ChoicePill p : sizePills) {
            stylePill(p.btn, p.value == chosenTeamSize);
        }
        for (ChoicePill p : durationPills) {
            stylePill(p.btn, p.value == chosenDurationSec);
        }
    }

    private static void styleTeamBtn(JButton b, boolean selected, Color activeBg, Color activeBorder) {
        b.setBackground(selected ? activeBg : new Color(24, 38, 32));
        b.setForeground(Color.WHITE);
        b.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(selected ? activeBorder : new Color(62, 84, 72), selected ? 2 : 1),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)
        ));
    }

    private static void stylePill(JButton b, boolean selected) {
        b.setBackground(selected ? new Color(245, 158, 11) : new Color(28, 44, 36));
        b.setForeground(selected ? new Color(17, 24, 39) : new Color(226, 232, 240));
        b.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(
                        selected ? new Color(254, 240, 138) : new Color(62, 84, 72),
                        selected ? 2 : 1
                ),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)
        ));
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        int w = getWidth(), h = getHeight();
        if (AssetManager.usePixelArt() && AssetManager.grassTile != null) {
            BufferedImage gt = AssetManager.grassTile;
            for (int y = 0; y < h; y += gt.getHeight()) {
                for (int x = 0; x < w; x += gt.getWidth()) {
                    g2.drawImage(gt, x, y, null);
                }
            }
        }
        g2.setColor(new Color(10, 18, 14, 165));
        g2.fillRect(0, 0, w, h);
        g2.dispose();
    }
}
