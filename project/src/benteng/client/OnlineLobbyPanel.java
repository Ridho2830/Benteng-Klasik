package benteng.client;

import benteng.common.Team;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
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
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.plaf.basic.BasicButtonUI;

/**
 * Ruang Tunggu "PLAY ONLINE" yang bersih bagi pemain tanpa menampilkan konfigurasi IP/Port server.
 * Klien otomatis terhubung ke alamat server yang dikonfigurasi di config/game.properties.
 */
@SuppressWarnings("serial")
public final class OnlineLobbyPanel extends JPanel {
    private final GameClient client;

    private final JLabel connectionBadge = new JLabel("Menghubungkan ke server...", SwingConstants.LEFT);
    private final JButton retryConnectBtn;
    private final JTextField nicknameField = new JTextField("Siswa", 11);
    private final JButton applyNickBtn;

    private final JPanel blueSlotsContainer = new JPanel();
    private final JPanel redSlotsContainer = new JPanel();
    private final JButton joinBlueBtn;
    private final JButton joinRedBtn;

    private final JTextArea chatArea = new JTextArea();
    private final JTextField chatInput = new JTextField();
    private final JButton sendChatBtn;

    private final JButton readyBtn;
    private final JButton startBtn;

    private boolean myReadyState = false;

    public OnlineLobbyPanel(GameClient client) {
        this.client = client;
        setLayout(new BorderLayout(14, 14));
        setBackground(new Color(16, 28, 22));
        setBorder(BorderFactory.createEmptyBorder(20, 28, 20, 28));

        // 1. Header Ruang Tunggu Online
        JPanel topBar = new JPanel(new BorderLayout(12, 0));
        topBar.setBackground(new Color(22, 38, 30));
        topBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(55, 84, 68), 1),
                BorderFactory.createEmptyBorder(12, 18, 12, 18)
        ));

        JPanel titleLeft = new JPanel(new GridLayout(2, 1, 0, 2));
        titleLeft.setOpaque(false);
        JLabel title = new JLabel("RUANG TUNGGU ONLINE");
        title.setFont(new Font("SansSerif", Font.BOLD, 22));
        title.setForeground(new Color(254, 243, 199));
        connectionBadge.setFont(new Font("SansSerif", Font.BOLD, 12));
        connectionBadge.setForeground(new Color(253, 224, 71));
        titleLeft.add(title);
        titleLeft.add(connectionBadge);
        topBar.add(titleLeft, BorderLayout.WEST);

        JPanel profileRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        profileRight.setOpaque(false);
        JLabel nickLbl = new JLabel("Nama Kamu:");
        nickLbl.setForeground(new Color(203, 213, 225));
        nickLbl.setFont(new Font("SansSerif", Font.BOLD, 12));

        nicknameField.setFont(new Font("SansSerif", Font.BOLD, 13));
        nicknameField.setBackground(new Color(15, 23, 30));
        nicknameField.setForeground(Color.WHITE);
        nicknameField.setCaretColor(Color.WHITE);
        nicknameField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(71, 85, 105), 1),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)
        ));

        applyNickBtn = makeFlatButton("Ganti Nama", new Color(51, 65, 85), Color.WHITE);
        applyNickBtn.addActionListener(e -> {
            String nick = nicknameField.getText().trim();
            if (!nick.isEmpty()) {
                client.setSavedPlayerName(nick);
                client.reconnectOnlineLobby();
            }
        });

        retryConnectBtn = makeFlatButton("Coba Hubungkan Lagi", new Color(217, 119, 6), Color.WHITE);
        retryConnectBtn.addActionListener(e -> {
            String nick = nicknameField.getText().trim();
            if (!nick.isEmpty()) client.setSavedPlayerName(nick);
            client.reconnectOnlineLobby();
        });

        profileRight.add(nickLbl);
        profileRight.add(nicknameField);
        profileRight.add(applyNickBtn);
        profileRight.add(retryConnectBtn);
        topBar.add(profileRight, BorderLayout.EAST);
        add(topBar, BorderLayout.NORTH);

        // 2. Tengah: Papan Tim Biru vs Tim Merah + Obrolan Ruang Tunggu
        JPanel centerSplit = new JPanel(new BorderLayout(14, 0));
        centerSplit.setOpaque(false);

        JPanel teamsGrid = new JPanel(new GridLayout(1, 2, 14, 0));
        teamsGrid.setOpaque(false);

        // Kartu Tim Biru
        blueSlotsContainer.setLayout(new BoxLayout(blueSlotsContainer, BoxLayout.Y_AXIS));
        blueSlotsContainer.setOpaque(false);
        joinBlueBtn = makeFlatButton("Pindah ke Tim Biru", new Color(29, 78, 216), Color.WHITE);
        joinBlueBtn.addActionListener(e -> client.sendLobbyCommand("TEAM Z"));
        teamsGrid.add(buildTeamCard("TIM BIRU", new Color(30, 58, 138), new Color(147, 197, 253),
                blueSlotsContainer, joinBlueBtn));

        // Kartu Tim Merah
        redSlotsContainer.setLayout(new BoxLayout(redSlotsContainer, BoxLayout.Y_AXIS));
        redSlotsContainer.setOpaque(false);
        joinRedBtn = makeFlatButton("Pindah ke Tim Merah", new Color(185, 28, 28), Color.WHITE);
        joinRedBtn.addActionListener(e -> client.sendLobbyCommand("TEAM X"));
        teamsGrid.add(buildTeamCard("TIM MERAH", new Color(127, 29, 29), new Color(252, 165, 165),
                redSlotsContainer, joinRedBtn));

        centerSplit.add(teamsGrid, BorderLayout.CENTER);

        // Kolom Obrolan Ruang Tunggu (Bersih, tanpa dump teknis protokol)
        JPanel chatCard = new JPanel(new BorderLayout(0, 8));
        chatCard.setPreferredSize(new Dimension(320, 360));
        chatCard.setBackground(new Color(22, 38, 30));
        chatCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(55, 84, 68), 1),
                BorderFactory.createEmptyBorder(12, 12, 12, 12)
        ));
        JLabel chatTitle = new JLabel("OBROLAN RUANG TUNGGU");
        chatTitle.setFont(new Font("SansSerif", Font.BOLD, 12));
        chatTitle.setForeground(new Color(251, 191, 36));
        chatCard.add(chatTitle, BorderLayout.NORTH);

        chatArea.setEditable(false);
        chatArea.setLineWrap(true);
        chatArea.setWrapStyleWord(true);
        chatArea.setFont(new Font("SansSerif", Font.PLAIN, 13));
        chatArea.setBackground(new Color(14, 22, 26));
        chatArea.setForeground(new Color(226, 232, 240));
        chatArea.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        JScrollPane chatScroll = new JScrollPane(chatArea);
        chatScroll.setBorder(BorderFactory.createLineBorder(new Color(45, 65, 58), 1));
        chatCard.add(chatScroll, BorderLayout.CENTER);

        JPanel chatInputRow = new JPanel(new BorderLayout(6, 0));
        chatInputRow.setOpaque(false);
        chatInput.setFont(new Font("SansSerif", Font.PLAIN, 13));
        chatInput.setBackground(new Color(14, 22, 26));
        chatInput.setForeground(Color.WHITE);
        chatInput.setCaretColor(Color.WHITE);
        chatInput.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(71, 85, 105), 1),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)
        ));
        sendChatBtn = makeFlatButton("Kirim", new Color(37, 99, 235), Color.WHITE);
        Runnable sendAction = () -> {
            String msg = chatInput.getText().trim();
            if (!msg.isEmpty()) {
                client.sendChat(msg);
                chatInput.setText("");
            }
        };
        sendChatBtn.addActionListener(e -> sendAction.run());
        chatInput.addActionListener(e -> sendAction.run());
        chatInputRow.add(chatInput, BorderLayout.CENTER);
        chatInputRow.add(sendChatBtn, BorderLayout.EAST);
        chatCard.add(chatInputRow, BorderLayout.SOUTH);

        centerSplit.add(chatCard, BorderLayout.EAST);
        add(centerSplit, BorderLayout.CENTER);

        // 3. Bar Bawah: Kembali ke Menu, Tombol SIAP, & Mulai Pertandingan
        JPanel bottomBar = new JPanel(new BorderLayout(12, 0));
        bottomBar.setOpaque(false);

        JButton backBtn = MainMenuPanel.createMenuButton(
                "KEMBALI KE MENU",
                new Color(51, 65, 85),
                new Color(71, 85, 105),
                Color.WHITE
        );
        backBtn.setPreferredSize(new Dimension(205, 48));
        backBtn.addActionListener(e -> client.leaveOnlineToMainMenu());
        bottomBar.add(backBtn, BorderLayout.WEST);

        JPanel rightActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        rightActions.setOpaque(false);

        readyBtn = MainMenuPanel.createMenuButton(
                "SIAP BERMAIN",
                new Color(22, 163, 74),
                new Color(34, 197, 94),
                Color.WHITE
        );
        readyBtn.setPreferredSize(new Dimension(200, 48));
        readyBtn.addActionListener(e -> client.sendLobbyCommand("READY"));

        startBtn = MainMenuPanel.createMenuButton(
                "MULAI PERTANDINGAN",
                new Color(234, 138, 12),
                new Color(251, 171, 36),
                new Color(17, 24, 39)
        );
        startBtn.setPreferredSize(new Dimension(250, 48));
        startBtn.addActionListener(e -> client.sendLobbyCommand("START"));

        rightActions.add(readyBtn);
        rightActions.add(startBtn);
        bottomBar.add(rightActions, BorderLayout.EAST);
        add(bottomBar, BorderLayout.SOUTH);

        setOnlineState(false, false, "Menghubungkan ke server...");
    }

    private JPanel buildTeamCard(String title, Color headerBg, Color titleColor,
                                 JPanel listContainer, JButton joinBtn) {
        JPanel card = new JPanel(new BorderLayout(0, 10));
        card.setBackground(new Color(22, 38, 30));
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(headerBg.brighter(), 1),
                BorderFactory.createEmptyBorder(12, 14, 12, 14)
        ));

        JPanel hdr = new JPanel(new BorderLayout());
        hdr.setBackground(headerBg);
        hdr.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        JLabel lbl = new JLabel(title);
        lbl.setFont(new Font("SansSerif", Font.BOLD, 15));
        lbl.setForeground(titleColor);
        hdr.add(lbl, BorderLayout.WEST);
        card.add(hdr, BorderLayout.NORTH);

        JScrollPane sp = new JScrollPane(listContainer);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setBorder(BorderFactory.createEmptyBorder());
        card.add(sp, BorderLayout.CENTER);

        card.add(joinBtn, BorderLayout.SOUTH);
        return card;
    }

    public void syncPlayerName(String name) {
        if (name != null && !name.trim().isEmpty()) {
            nicknameField.setText(name.trim());
        }
    }

    public String getEnteredPlayerName() {
        String s = nicknameField.getText().trim();
        return s.isEmpty() ? "Siswa" : s;
    }

    public void clearChat() {
        chatArea.setText("");
    }

    public void appendChatMessage(String msg) {
        chatArea.append(msg + "\n");
        chatArea.setCaretPosition(chatArea.getDocument().getLength());
    }

    public void setOnlineState(boolean connected, boolean isRoomLeader, String statusMessage) {
        connectionBadge.setText(statusMessage);
        connectionBadge.setForeground(connected ? new Color(134, 239, 172) : new Color(252, 165, 165));
        retryConnectBtn.setVisible(!connected);

        joinBlueBtn.setEnabled(connected);
        joinRedBtn.setEnabled(connected);
        readyBtn.setEnabled(connected);
        sendChatBtn.setEnabled(connected);
        chatInput.setEnabled(connected);

        startBtn.setVisible(isRoomLeader);
        startBtn.setEnabled(connected && isRoomLeader);

        if (!connected) {
            blueSlotsContainer.removeAll();
            redSlotsContainer.removeAll();
            blueSlotsContainer.add(createEmptyHintLabel("Belum terhubung ke ruang tunggu"));
            redSlotsContainer.add(createEmptyHintLabel("Belum terhubung ke ruang tunggu"));
            revalidate();
            repaint();
        }
    }

    public void updateRoster(String rawPayload, int myId) {
        blueSlotsContainer.removeAll();
        redSlotsContainer.removeAll();
        myReadyState = false;

        List<JPanel> blueRows = new ArrayList<>();
        List<JPanel> redRows = new ArrayList<>();

        if (rawPayload != null && !rawPayload.trim().isEmpty()) {
            for (String item : rawPayload.split(";")) {
                String[] f = item.split(":");
                if (f.length < 4) continue;
                int id = Integer.parseInt(f[0]);
                String name = f[1];
                Team team = "X".equalsIgnoreCase(f[2]) ? Team.X : Team.Z;
                boolean ready = "1".equals(f[3]);
                boolean leader = (f.length >= 5 && "H".equals(f[4]));
                boolean isMe = (id == myId);
                if (isMe) {
                    myReadyState = ready;
                }

                JPanel slot = createPlayerRowCard(id, name, team, ready, leader, isMe);
                if (team == Team.Z) blueRows.add(slot);
                else redRows.add(slot);
            }
        }

        if (blueRows.isEmpty()) {
            blueSlotsContainer.add(createEmptyHintLabel("Belum ada pemain di Tim Biru"));
        } else {
            for (JPanel r : blueRows) {
                blueSlotsContainer.add(r);
                blueSlotsContainer.add(Box.createVerticalStrut(6));
            }
        }

        if (redRows.isEmpty()) {
            redSlotsContainer.add(createEmptyHintLabel("Belum ada pemain di Tim Merah"));
        } else {
            for (JPanel r : redRows) {
                redSlotsContainer.add(r);
                redSlotsContainer.add(Box.createVerticalStrut(6));
            }
        }

        readyBtn.setText(myReadyState ? "BATAL SIAP" : "SIAP BERMAIN");
        revalidate();
        repaint();
    }

    private JPanel createPlayerRowCard(int playerId, String name, Team team,
                                       boolean ready, boolean leader, boolean isMe) {
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setMaximumSize(new Dimension(520, 48));
        row.setPreferredSize(new Dimension(260, 48));
        row.setBackground(isMe ? new Color(34, 55, 44) : new Color(17, 27, 24));
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(
                        isMe ? new Color(251, 191, 36) : new Color(48, 70, 60), 1
                ),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)
        ));

        String display = name + (isMe ? " (Kamu)" : "") + (leader ? "  [Ketua]" : "");
        JLabel nameLbl = new JLabel(display);
        nameLbl.setFont(new Font("SansSerif", Font.BOLD, 13));
        nameLbl.setForeground(isMe ? new Color(254, 243, 199) : Color.WHITE);

        BufferedImage kid = AssetManager.getKidSprite(team, playerId, 0, 0);
        if (kid != null) {
            BufferedImage iconImg = new BufferedImage(30, 30, BufferedImage.TYPE_INT_ARGB);
            Graphics2D ig = iconImg.createGraphics();
            ig.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            ig.drawImage(kid, 0, 0, 30, 30, null);
            ig.dispose();
            nameLbl.setIcon(new ImageIcon(iconImg));
            nameLbl.setIconTextGap(10);
        }
        row.add(nameLbl, BorderLayout.CENTER);

        JLabel statusPill = new JLabel(ready ? "SIAP" : "MENUNGGU", SwingConstants.CENTER);
        statusPill.setOpaque(true);
        statusPill.setFont(new Font("SansSerif", Font.BOLD, 11));
        statusPill.setBackground(ready ? new Color(21, 128, 61) : new Color(51, 65, 85));
        statusPill.setForeground(Color.WHITE);
        statusPill.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
        row.add(statusPill, BorderLayout.EAST);
        return row;
    }

    private static JLabel createEmptyHintLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(new Font("SansSerif", Font.ITALIC, 12));
        l.setForeground(new Color(148, 163, 184));
        l.setBorder(BorderFactory.createEmptyBorder(10, 6, 10, 6));
        return l;
    }

    private static JButton makeFlatButton(String text, Color bg, Color fg) {
        JButton b = new JButton(text);
        b.setUI(new BasicButtonUI());
        b.setOpaque(true);
        b.setBackground(bg);
        b.setForeground(fg);
        b.setFocusPainted(false);
        b.setFont(new Font("SansSerif", Font.BOLD, 12));
        b.setCursor(new Cursor(Cursor.HAND_CURSOR));
        b.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(bg.brighter(), 1),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)
        ));
        return b;
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (AssetManager.usePixelArt() && AssetManager.grassTile != null) {
            Graphics2D g2 = (Graphics2D) g.create();
            for (int y = 0; y < getHeight(); y += AssetManager.grassTile.getHeight()) {
                for (int x = 0; x < getWidth(); x += AssetManager.grassTile.getWidth()) {
                    g2.drawImage(AssetManager.grassTile, x, y, null);
                }
            }
            g2.setColor(new Color(10, 18, 14, 185));
            g2.fillRect(0, 0, getWidth(), getHeight());
            g2.dispose();
        }
    }
}
