package benteng.common;

/**
 * Konstanta protokol pesan baris teks TCP (Modul 5 & Lampiran 16.2 Rancangan Teknis).
 */
public final class Protocol {
    public static final int MAX_LINE_LENGTH = 200;

    // Klien -> Server
    public static final String HELLO = "HELLO";
    public static final String RENAME = "RENAME";               // RENAME <namaBaru> tanpa putus koneksi
    public static final String UDPPORT = "UDPPORT";
    public static final String TEAM = "TEAM";
    public static final String READY = "READY";
    public static final String START = "START";
    public static final String SURRENDER = "SURRENDER";
    public static final String UNSURRENDER = "UNSURRENDER"; // MVP 1.1 16.4: batal suara sebelum ambang
    public static final String CHAT = "CHAT";
    public static final String BYE = "BYE";

    // Klien -> Server (mode multi-room / --rooms)
    public static final String ROOMCREATE = "ROOMCREATE";       // buat room baru, jadi ketua
    public static final String ROOMJOIN = "ROOMJOIN";           // ROOMJOIN <kode>
    public static final String ROOMLEAVE = "ROOMLEAVE";         // kembali ke lobby utama
    public static final String INVITE = "INVITE";               // INVITE <idPemain>
    public static final String INVITEDECLINE = "INVITEDECLINE"; // INVITEDECLINE <idPengundang>
    public static final String ONLINE = "ONLINE";               // minta daftar pemain online

    // Klien -> Server (manajemen bot di dalam room, khusus ketua room)
    public static final String ADDBOT = "ADDBOT";               // ADDBOT <Z|X>
    public static final String REMOVEBOT = "REMOVEBOT";         // REMOVEBOT <idBot>
    public static final String AUTOBOT = "AUTOBOT";             // tambah bot otomatis agar tim seimbang

    // Server -> Klien
    public static final String WELCOME = "WELCOME";
    public static final String OK = "OK";
    public static final String ERR = "ERR";
    public static final String LOBBY = "LOBBY";
    public static final String CONFIG = "CONFIG";
    public static final String MAPSYNC = "MAPSYNC"; // Mengirim definisi geometri map aktif ke klien saat START
    public static final String TIME = "TIME";
    public static final String SCORE = "SCORE";
    public static final String EVENT = "EVENT";
    public static final String CHATFROM = "CHATFROM";
    public static final String END = "END";
    public static final String INFO = "INFO";             // pemberitahuan non-error
    public static final String ROOM = "ROOM";             // ROOM <kode|-> : masuk room / kembali ke lobby utama
    public static final String INVITEFROM = "INVITEFROM"; // INVITEFROM <idPengundang> <nama> <kode>
    // Balasan ONLINE: ONLINE id:nama:status;...  status L=lobby utama, R=di room, M=sedang main

    // Field ke-6 WELCOME: mode server
    public static final String MODE_ROOMS = "R";
    public static final String MODE_SINGLE = "S";

    // Sub-tipe EVENT & END
    public static final String EVT_CAPTURE = "CAPTURE";
    public static final String EVT_FREE = "FREE";
    public static final String EVT_SURRENDERVOTE = "SURRENDERVOTE";

    public static final String RES_WIN_Z = "WIN_Z";
    public static final String RES_WIN_X = "WIN_X";
    public static final String RES_DRAW = "DRAW";

    public static final String REASON_TOUCH = "TOUCH";
    public static final String REASON_SURRENDER = "SURRENDER";
    public static final String REASON_TIMEUP = "TIMEUP";

    // Kirim parameter tampilan dalam urutan yang sama dengan pembaca CONFIG.
    public static String displayConfig(GameConfig cfg) {
        return cfg.playerRadius + " " + cfg.fortressRadiusPerPlayer + " " + cfg.regenRadiusExtra
                + " " + cfg.prisonSizePerPlayer + " " + cfg.staminaMax + " " + cfg.sprintMinStart;
    }

    // Baca parameter yang diperlukan klien untuk menggambar arena sesuai server.
    public static void readDisplayConfig(String[] fields, GameConfig cfg) {
        if (fields.length != 13) throw new IllegalArgumentException("Versi CONFIG tidak sesuai");
        cfg.playerRadius = Float.parseFloat(fields[7]);
        cfg.fortressRadiusPerPlayer = Float.parseFloat(fields[8]);
        cfg.regenRadiusExtra = Float.parseFloat(fields[9]);
        cfg.prisonSizePerPlayer = Float.parseFloat(fields[10]);
        cfg.staminaMax = Double.parseDouble(fields[11]);
        cfg.sprintMinStart = Double.parseDouble(fields[12]);
    }

    private Protocol() {
    }
}
