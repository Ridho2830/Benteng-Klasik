package benteng.client;

import benteng.common.Team;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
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
import javax.swing.JOptionPane;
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
    private final JLabel blueHeaderCount = new JLabel("0/5");
    private final JLabel redHeaderCount = new JLabel("0/5");
    private final JButton joinBlueBtn;
    private final JButton joinRedBtn;
    private final JButton addBlueBotBtn;
    private final JButton addRedBotBtn;
    private final JButton autoBotBtn;
    private final JButton serverSettingsBtn;

    private final JTextArea chatArea = new JTextArea();
    private final JTextField chatInput = new JTextField();
    private final JButton sendChatBtn;

    private final JButton readyBtn;
    private final JButton startBtn;

    private boolean myReadyState = false;

    // ---- Mode online multi-room ----
    private static final String VIEW_MAIN_LOBBY = "MAIN_LOBBY";
    private static final String VIEW_ROOM = "ROOM";
    private final CardLayout centerCardLayout = new CardLayout();
    private final JPanel centerCards = new JPanel(centerCardLayout);
    private final JPanel roomBar = new JPanel(new BorderLayout(10, 0));
    private final JLabel roomCodeLabel = new JLabel("ROOM -");
    private final JTextField joinCodeField = new JTextField(7);
    private final JButton createRoomBtn;
    private final JButton joinRoomBtn;
    private final JPanel onlineCard = new JPanel(new BorderLayout(0, 8));
    private final JPanel onlineListContainer = new JPanel();
    private final JLabel chatTitleLabel = new JLabel("OBROLAN RUANG TUNGGU");

    private boolean roomsMode = false;
    private boolean inRoom = false;
    private boolean connectedState = false;
    private boolean leaderState = false;
    private String currentRoomCode = null;
    private String lastOnlinePayload = "";
    private int myIdForOnline = -1;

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
        Runnable renameAction = () -> {
            String nick = nicknameField.getText().trim();
            if (!nick.isEmpty()) {
                client.renameInOnlineLobby(nick);
            }
        };
        applyNickBtn.addActionListener(e -> renameAction.run());
        nicknameField.addActionListener(e -> renameAction.run());

        retryConnectBtn = makeFlatButton("Coba Hubungkan Lagi", new Color(217, 119, 6), Color.WHITE);
        retryConnectBtn.addActionListener(e -> {
            String nick = nicknameField.getText().trim();
            if (!nick.isEmpty()) client.setSavedPlayerName(nick);
            client.reconnectOnlineLobby();
        });

        serverSettingsBtn = makeFlatButton("Atur Server", new Color(30, 64, 175), Color.WHITE);
        serverSettingsBtn.addActionListener(e -> openServerSettingsDialog());

        profileRight.add(nickLbl);
        profileRight.add(nicknameField);
        profileRight.add(applyNickBtn);
        profileRight.add(serverSettingsBtn);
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
        addBlueBotBtn = makeFlatButton("+ Bot Biru", new Color(30, 64, 175), new Color(191, 219, 254));
        addBlueBotBtn.addActionListener(e -> client.addBot(Team.Z));
        teamsGrid.add(buildTeamCard("TIM BIRU", blueHeaderCount, new Color(30, 58, 138), new Color(147, 197, 253),
                blueSlotsContainer, joinBlueBtn, addBlueBotBtn));

        // Kartu Tim Merah
        redSlotsContainer.setLayout(new BoxLayout(redSlotsContainer, BoxLayout.Y_AXIS));
        redSlotsContainer.setOpaque(false);
        joinRedBtn = makeFlatButton("Pindah ke Tim Merah", new Color(185, 28, 28), Color.WHITE);
        joinRedBtn.addActionListener(e -> client.sendLobbyCommand("TEAM X"));
        addRedBotBtn = makeFlatButton("+ Bot Merah", new Color(153, 27, 27), new Color(254, 202, 202));
        addRedBotBtn.addActionListener(e -> client.addBot(Team.X));
        teamsGrid.add(buildTeamCard("TIM MERAH", redHeaderCount, new Color(127, 29, 29), new Color(252, 165, 165),
                redSlotsContainer, joinRedBtn, addRedBotBtn));

        // Tampilan ROOM: bar kode room + papan dua tim
        JPanel roomView = new JPanel(new BorderLayout(0, 10));
        roomView.setOpaque(false);
        roomBar.setBackground(new Color(22, 38, 30));
        roomBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(251, 191, 36), 1),
                BorderFactory.createEmptyBorder(8, 14, 8, 14)
        ));
        roomCodeLabel.setFont(new Font("SansSerif", Font.BOLD, 16));
        roomCodeLabel.setForeground(new Color(254, 243, 199));
        roomBar.add(roomCodeLabel, BorderLayout.WEST);
        JPanel roomBarActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        roomBarActions.setOpaque(false);
        JButton copyCodeBtn = makeFlatButton("Salin Kode", new Color(51, 65, 85), Color.WHITE);
        copyCodeBtn.addActionListener(e -> {
            if (currentRoomCode != null) {
                Toolkit.getDefaultToolkit().getSystemClipboard()
                        .setContents(new StringSelection(currentRoomCode), null);
                appendChatMessage("Info: Kode room " + currentRoomCode + " disalin. Kirim ke temanmu!");
            }
        });
        JButton leaveRoomBtn = makeFlatButton("Keluar Room", new Color(153, 27, 27), Color.WHITE);
        leaveRoomBtn.addActionListener(e -> client.leaveRoom());
        roomBarActions.add(copyCodeBtn);
        roomBarActions.add(leaveRoomBtn);
        roomBar.add(roomBarActions, BorderLayout.EAST);
        roomView.add(roomBar, BorderLayout.NORTH);
        roomView.add(teamsGrid, BorderLayout.CENTER);

        // Tampilan LOBBY UTAMA: buat room / gabung pakai kode
        createRoomBtn = MainMenuPanel.createMenuButton(
                "BUAT ROOM BARU", new Color(22, 163, 74), new Color(34, 197, 94), Color.WHITE);
        createRoomBtn.setPreferredSize(new Dimension(260, 52));
        createRoomBtn.addActionListener(e -> client.createRoom());
        joinRoomBtn = makeFlatButton("Gabung Room", new Color(37, 99, 235), Color.WHITE);
        Runnable joinAction = () -> {
            String code = joinCodeField.getText().trim().toUpperCase();
            if (!code.isEmpty()) client.joinRoom(code);
        };
        joinRoomBtn.addActionListener(e -> joinAction.run());
        joinCodeField.addActionListener(e -> joinAction.run());
        styleInput(joinCodeField);
        joinCodeField.setFont(new Font("Monospaced", Font.BOLD, 18));

        centerCards.setOpaque(false);
        centerCards.add(buildMainLobbyView(), VIEW_MAIN_LOBBY);
        centerCards.add(roomView, VIEW_ROOM);
        centerSplit.add(centerCards, BorderLayout.CENTER);

        // Kolom Obrolan Ruang Tunggu (Bersih, tanpa dump teknis protokol)
        JPanel chatCard = new JPanel(new BorderLayout(0, 8));
        chatCard.setBackground(new Color(22, 38, 30));
        chatCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(55, 84, 68), 1),
                BorderFactory.createEmptyBorder(12, 12, 12, 12)
        ));
        chatTitleLabel.setFont(new Font("SansSerif", Font.BOLD, 12));
        chatTitleLabel.setForeground(new Color(251, 191, 36));
        chatCard.add(chatTitleLabel, BorderLayout.NORTH);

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

        // Kolom kanan: Pemain Online (mode room) di atas, obrolan di bawah
        onlineCard.setBackground(new Color(22, 38, 30));
        onlineCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(55, 84, 68), 1),
                BorderFactory.createEmptyBorder(12, 12, 12, 12)
        ));
        onlineCard.setPreferredSize(new Dimension(320, 230));
        JLabel onlineTitle = new JLabel("PEMAIN ONLINE");
        onlineTitle.setFont(new Font("SansSerif", Font.BOLD, 12));
        onlineTitle.setForeground(new Color(134, 239, 172));
        onlineCard.add(onlineTitle, BorderLayout.NORTH);
        onlineListContainer.setLayout(new BoxLayout(onlineListContainer, BoxLayout.Y_AXIS));
        onlineListContainer.setOpaque(false);
        JScrollPane onlineScroll = new JScrollPane(onlineListContainer);
        onlineScroll.setOpaque(false);
        onlineScroll.getViewport().setOpaque(false);
        onlineScroll.setBorder(BorderFactory.createEmptyBorder());
        onlineCard.add(onlineScroll, BorderLayout.CENTER);
        onlineCard.setVisible(false);

        JPanel eastColumn = new JPanel(new BorderLayout(0, 12));
        eastColumn.setOpaque(false);
        eastColumn.setPreferredSize(new Dimension(320, 360));
        eastColumn.add(onlineCard, BorderLayout.NORTH);
        eastColumn.add(chatCard, BorderLayout.CENTER);
        centerSplit.add(eastColumn, BorderLayout.EAST);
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

        autoBotBtn = MainMenuPanel.createMenuButton(
                "SEIMBANGKAN BOT",
                new Color(15, 118, 110),
                new Color(20, 148, 138),
                Color.WHITE
        );
        autoBotBtn.setPreferredSize(new Dimension(200, 48));
        autoBotBtn.addActionListener(e -> client.autoBalanceBots());
        rightActions.add(autoBotBtn);
        rightActions.add(readyBtn);
        rightActions.add(startBtn);
        bottomBar.add(rightActions, BorderLayout.EAST);
        add(bottomBar, BorderLayout.SOUTH);

        setOnlineState(false, false, "Menghubungkan ke server...");
    }

    private JPanel buildTeamCard(String title, JLabel countLabel, Color headerBg, Color titleColor,
                                 JPanel listContainer, JButton joinBtn, JButton addBotBtn) {
        JPanel card = new JPanel(new BorderLayout(0, 10));
        card.setBackground(new Color(18, 32, 25, 238));
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(headerBg.brighter(), 2),
                BorderFactory.createEmptyBorder(12, 14, 12, 14)
        ));

        JPanel hdr = new JPanel(new BorderLayout());
        hdr.setBackground(headerBg);
        hdr.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(255, 255, 255, 45), 1),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)
        ));
        JLabel lbl = new JLabel(title);
        lbl.setFont(new Font("SansSerif", Font.BOLD, 15));
        lbl.setForeground(titleColor);
        countLabel.setFont(new Font("Monospaced", Font.BOLD, 13));
        countLabel.setForeground(new Color(254, 243, 199));
        hdr.add(lbl, BorderLayout.WEST);
        hdr.add(countLabel, BorderLayout.EAST);
        card.add(hdr, BorderLayout.NORTH);

        JScrollPane sp = new JScrollPane(listContainer);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setBorder(BorderFactory.createEmptyBorder());
        card.add(sp, BorderLayout.CENTER);

        JPanel actions = new JPanel(new BorderLayout(8, 0));
        actions.setOpaque(false);
        actions.add(joinBtn, BorderLayout.CENTER);
        actions.add(addBotBtn, BorderLayout.EAST);
        card.add(actions, BorderLayout.SOUTH);
        return card;
    }

    private void openServerSettingsDialog() {
        JTextField hostField = new JTextField(client.getActiveServerHost(), 18);
        JTextField tcpPortField = new JTextField(String.valueOf(client.getActiveTcpPort()), 8);
        JTextField udpHostField = new JTextField(client.getUdpPublicHost(), 18);
        JTextField udpPortField = new JTextField(String.valueOf(client.getUdpPublicPort()), 8);

        JPanel panel = new JPanel(new GridLayout(0, 2, 8, 8));
        panel.add(new JLabel("IP / Host Server:"));
        panel.add(hostField);
        panel.add(new JLabel("Port TCP Server:"));
        panel.add(tcpPortField);
        panel.add(new JLabel("UDP Public Host (opsional):"));
        panel.add(udpHostField);
        panel.add(new JLabel("UDP Public Port (0 = LAN):"));
        panel.add(udpPortField);

        int res = JOptionPane.showConfirmDialog(
                this,
                panel,
                "Pengaturan Alamat Server (LAN / Online)",
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE
        );
        if (res != JOptionPane.OK_OPTION) return;

        try {
            int tcpP = Integer.parseInt(tcpPortField.getText().trim());
            int udpP = udpPortField.getText().trim().isEmpty() ? 0 : Integer.parseInt(udpPortField.getText().trim());
            String nick = nicknameField.getText().trim();
            if (!nick.isEmpty()) client.setSavedPlayerName(nick);
            client.applyServerOverrideAndReconnect(hostField.getText().trim(), tcpP, udpHostField.getText().trim(), udpP);
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Port harus berupa angka yang valid (1-65535).",
                    "Input Tidak Valid", JOptionPane.WARNING_MESSAGE);
        }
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
        this.connectedState = connected;
        this.leaderState = isRoomLeader;
        connectionBadge.setText(statusMessage);
        connectionBadge.setForeground(connected ? new Color(134, 239, 172) : new Color(252, 165, 165));
        retryConnectBtn.setVisible(!connected);

        joinBlueBtn.setEnabled(connected);
        joinRedBtn.setEnabled(connected);
        readyBtn.setEnabled(connected);
        sendChatBtn.setEnabled(connected);
        chatInput.setEnabled(connected);
        createRoomBtn.setEnabled(connected);
        joinRoomBtn.setEnabled(connected);
        joinCodeField.setEnabled(connected);

        boolean roomActive = !roomsMode || inRoom;
        readyBtn.setVisible(roomActive);
        startBtn.setVisible(roomActive && isRoomLeader);
        startBtn.setEnabled(connected && isRoomLeader);
        addBlueBotBtn.setVisible(roomActive && isRoomLeader);
        addBlueBotBtn.setEnabled(connected && isRoomLeader);
        addRedBotBtn.setVisible(roomActive && isRoomLeader);
        addRedBotBtn.setEnabled(connected && isRoomLeader);
        autoBotBtn.setVisible(roomActive && isRoomLeader);
        autoBotBtn.setEnabled(connected && isRoomLeader);
        onlineCard.setVisible(connected && roomsMode);

        if (!connected) {
            blueSlotsContainer.removeAll();
            redSlotsContainer.removeAll();
            blueSlotsContainer.add(createEmptyHintLabel("Belum terhubung ke ruang tunggu"));
            redSlotsContainer.add(createEmptyHintLabel("Belum terhubung ke ruang tunggu"));
            onlineListContainer.removeAll();
            revalidate();
            repaint();
        }
    }

    // =========================================================================
    // MODE ONLINE MULTI-ROOM
    // =========================================================================

    /** Dipanggil saat WELCOME: server mode room (online) atau single (LAN lama). */
    public void setRoomsMode(boolean rooms) {
        this.roomsMode = rooms;
        roomBar.setVisible(rooms);
        if (rooms) {
            showMainLobby();
        } else {
            inRoom = true;
            currentRoomCode = null;
            chatTitleLabel.setText("OBROLAN RUANG TUNGGU");
            centerCardLayout.show(centerCards, VIEW_ROOM);
        }
        setOnlineState(connectedState, leaderState, connectionBadge.getText());
    }

    public void showMainLobby() {
        inRoom = false;
        currentRoomCode = null;
        myReadyState = false;
        chatTitleLabel.setText("OBROLAN LOBBY UTAMA");
        centerCardLayout.show(centerCards, VIEW_MAIN_LOBBY);
        setOnlineState(connectedState, false,
                connectedState ? "Terhubung — Buat room atau gabung pakai kode dari temanmu" : connectionBadge.getText());
        rebuildOnlineList();
    }

    public void showRoom(String code, boolean leader) {
        inRoom = true;
        currentRoomCode = code;
        roomCodeLabel.setText("ROOM  " + code + "   — bagikan kode ini ke temanmu");
        chatTitleLabel.setText("OBROLAN ROOM " + code);
        joinCodeField.setText("");
        centerCardLayout.show(centerCards, VIEW_ROOM);
        setOnlineState(connectedState, leader, leader
                ? "Kamu Ketua Room — undang teman dari daftar Pemain Online"
                : "Masuk room " + code + " — pilih tim lalu tekan SIAP BERMAIN");
        rebuildOnlineList();
    }

    public boolean isInRoom() {
        return inRoom;
    }

    public void updateOnlineList(String payload, int myId) {
        this.lastOnlinePayload = payload == null ? "" : payload;
        this.myIdForOnline = myId;
        rebuildOnlineList();
    }

    private void rebuildOnlineList() {
        onlineListContainer.removeAll();
        int shown = 0;
        if (!lastOnlinePayload.trim().isEmpty()) {
            for (String item : lastOnlinePayload.split(";")) {
                String[] f = item.split(":");
                if (f.length < 3) continue;
                int id;
                try {
                    id = Integer.parseInt(f[0]);
                } catch (NumberFormatException ex) {
                    continue;
                }
                onlineListContainer.add(createOnlineRow(id, f[1], f[2].charAt(0), id == myIdForOnline));
                onlineListContainer.add(Box.createVerticalStrut(4));
                shown++;
            }
        }
        if (shown == 0) {
            onlineListContainer.add(createEmptyHintLabel("Belum ada pemain online"));
        }
        onlineListContainer.revalidate();
        onlineListContainer.repaint();
    }

    private JPanel createOnlineRow(int id, String name, char status, boolean isMe) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setMaximumSize(new Dimension(520, 34));
        row.setBackground(isMe ? new Color(34, 55, 44) : new Color(17, 27, 24));
        row.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));

        String statusText = status == 'L' ? "di lobby" : (status == 'M' ? "sedang main" : "di room");
        JLabel lbl = new JLabel(name + (isMe ? " (Kamu)" : "") + "  · " + statusText);
        lbl.setFont(new Font("SansSerif", Font.BOLD, 12));
        lbl.setForeground(status == 'L' ? new Color(226, 232, 240) : new Color(148, 163, 184));
        row.add(lbl, BorderLayout.CENTER);

        if (!isMe && inRoom && roomsMode && status == 'L') {
            JButton inviteBtn = makeFlatButton("Undang", new Color(217, 119, 6), Color.WHITE);
            inviteBtn.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
            inviteBtn.addActionListener(e -> {
                client.invitePlayer(id);
                inviteBtn.setEnabled(false);
                inviteBtn.setText("Terkirim");
            });
            row.add(inviteBtn, BorderLayout.EAST);
        }
        return row;
    }

    private JPanel buildMainLobbyView() {
        JPanel view = new JPanel(new java.awt.GridBagLayout());
        view.setBackground(new Color(18, 32, 25, 236));
        view.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(245, 158, 11, 140), 2),
                BorderFactory.createLineBorder(new Color(55, 84, 68), 1)
        ));

        JPanel box = new JPanel();
        box.setOpaque(false);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));

        // Dekorasi ikon pixel-art Tim Biru vs Tim Merah (memakai aset karakter yang sudah ada)
        JPanel crestRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 16, 0));
        crestRow.setOpaque(false);
        BufferedImage zKid = AssetManager.getKidSprite(Team.Z, 1, 0, 0);
        BufferedImage xKid = AssetManager.getKidSprite(Team.X, 2, 0, 0);
        if (zKid != null && xKid != null) {
            crestRow.add(new JLabel(scalePixelIcon(zKid, 44)));
            JLabel vsLbl = new JLabel("VS");
            vsLbl.setFont(new Font("Monospaced", Font.BOLD, 20));
            vsLbl.setForeground(new Color(251, 191, 36));
            crestRow.add(vsLbl);
            crestRow.add(new JLabel(scalePixelIcon(xKid, 44)));
            box.add(crestRow);
            box.add(Box.createVerticalStrut(10));
        }

        JLabel title = new JLabel("LOBBY UTAMA");
        title.setFont(new Font("SansSerif", Font.BOLD, 26));
        title.setForeground(new Color(254, 243, 199));
        title.setAlignmentX(CENTER_ALIGNMENT);

        JLabel hint = new JLabel("<html><div style='text-align:center;width:380px'>"
                + "Buat room lalu undang temanmu dari daftar <b>Pemain Online</b>,<br>"
                + "atau masukkan kode room yang dikirim temanmu.</div></html>");
        hint.setFont(new Font("SansSerif", Font.PLAIN, 13));
        hint.setForeground(new Color(203, 213, 225));
        hint.setAlignmentX(CENTER_ALIGNMENT);

        JPanel createRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        createRow.setOpaque(false);
        createRow.add(createRoomBtn);

        JLabel orLbl = new JLabel("— atau —");
        orLbl.setForeground(new Color(148, 163, 184));
        orLbl.setAlignmentX(CENTER_ALIGNMENT);

        JPanel joinRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
        joinRow.setOpaque(false);
        JLabel codeLbl = new JLabel("Kode Room:");
        codeLbl.setForeground(new Color(203, 213, 225));
        codeLbl.setFont(new Font("SansSerif", Font.BOLD, 13));
        joinRow.add(codeLbl);
        joinRow.add(joinCodeField);
        joinRow.add(joinRoomBtn);

        box.add(title);
        box.add(Box.createVerticalStrut(10));
        box.add(hint);
        box.add(Box.createVerticalStrut(24));
        box.add(createRow);
        box.add(Box.createVerticalStrut(18));
        box.add(orLbl);
        box.add(Box.createVerticalStrut(18));
        box.add(joinRow);
        view.add(box);
        return view;
    }

    private static void styleInput(JTextField f) {
        f.setBackground(new Color(15, 23, 30));
        f.setForeground(Color.WHITE);
        f.setCaretColor(Color.WHITE);
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(71, 85, 105), 1),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)
        ));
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
                boolean isBot = (f.length >= 5 && "B".equals(f[4]));
                boolean isMe = (id == myId);
                if (isMe) {
                    myReadyState = ready;
                }

                JPanel slot = createPlayerRowCard(id, name, team, ready, leader, isBot, isMe);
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

        blueHeaderCount.setText(blueRows.size() + "/5");
        redHeaderCount.setText(redRows.size() + "/5");

        readyBtn.setText(myReadyState ? "BATAL SIAP" : "SIAP BERMAIN");
        revalidate();
        repaint();
    }

    private static ImageIcon scalePixelIcon(BufferedImage src, int size) {
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D ig = out.createGraphics();
        ig.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        ig.drawImage(src, 0, 0, size, size, null);
        ig.dispose();
        return new ImageIcon(out);
    }

    private JPanel createPlayerRowCard(int playerId, String name, Team team,
                                       boolean ready, boolean leader, boolean isBot, boolean isMe) {
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setMaximumSize(new Dimension(520, 48));
        row.setPreferredSize(new Dimension(260, 48));
        row.setBackground(isMe ? new Color(34, 55, 44) : (isBot ? new Color(22, 34, 42) : new Color(17, 27, 24)));
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(
                        isMe ? new Color(251, 191, 36) : (isBot ? new Color(56, 189, 248) : new Color(48, 70, 60)), 1
                ),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)
        ));

        String display = name + (isMe ? " (Kamu)" : "") + (leader ? "  [Ketua]" : "") + (isBot ? "  [BOT]" : "");
        JLabel nameLbl = new JLabel(display);
        nameLbl.setFont(new Font("SansSerif", Font.BOLD, 13));
        nameLbl.setForeground(isMe ? new Color(254, 243, 199) : (isBot ? new Color(186, 230, 253) : Color.WHITE));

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

        JPanel rightGroup = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        rightGroup.setOpaque(false);

        JLabel statusPill = new JLabel(isBot ? "BOT SIAP" : (ready ? "SIAP" : "MENUNGGU"), SwingConstants.CENTER);
        statusPill.setOpaque(true);
        statusPill.setFont(new Font("SansSerif", Font.BOLD, 11));
        statusPill.setBackground(isBot ? new Color(14, 116, 144) : (ready ? new Color(21, 128, 61) : new Color(51, 65, 85)));
        statusPill.setForeground(Color.WHITE);
        statusPill.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
        rightGroup.add(statusPill);

        if (isBot && leaderState) {
            JButton removeBtn = makeFlatButton("×", new Color(153, 27, 27), Color.WHITE);
            removeBtn.setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
            removeBtn.setToolTipText("Hapus Bot ini");
            removeBtn.addActionListener(e -> client.removeBot(playerId));
            rightGroup.add(removeBtn);
        }

        row.add(rightGroup, BorderLayout.EAST);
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
