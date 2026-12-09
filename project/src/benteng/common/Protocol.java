package benteng.common;

/**
 * Konstanta protokol pesan baris teks TCP (Modul 5 & Lampiran 16.2 Rancangan Teknis).
 */
public final class Protocol {
    public static final int MAX_LINE_LENGTH = 200;

    // Klien -> Server
    public static final String HELLO = "HELLO";
    public static final String UDPPORT = "UDPPORT";
    public static final String TEAM = "TEAM";
    public static final String READY = "READY";
    public static final String START = "START";
    public static final String SURRENDER = "SURRENDER";
    public static final String UNSURRENDER = "UNSURRENDER"; // MVP 1.1 16.4: batal suara sebelum ambang
    public static final String CHAT = "CHAT";
    public static final String BYE = "BYE";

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

    private Protocol() {
    }
}
