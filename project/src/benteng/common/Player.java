package benteng.common;

import java.net.InetSocketAddress;

/**
 * Data lengkap satu pemain di sisi server/engine (Bagian 4.1 Rancangan Teknis + Stamina MVP 1.1).
 */
public class Player {
    public final int id;
    public String name;
    public Team team;
    public Status status = Status.BENTENG;
    public MoveState moveState = MoveState.IDLE;

    // Nomor kekuatan global: 0 (Benteng), 1..K (Pemain Luar unik), atau T = N+1 (Tahanan/Mantan)
    public int number = 0;

    // Posisi titik tengah hitbox lingkaran pemain
    public float x;
    public float y;

    // Stamina disimpan dalam double presisi penuh (0.0 .. 100.0) sesuai Acuan 08.4 MVP 1.1
    public double stamina = 100.0;
    public boolean sprintHeld = false;
    public boolean sprintActive = false;

    // Input arah terakhir (-1, 0, 1)
    public byte dirX = 0;
    public byte dirY = 0;

    // Arah hadap terakhir untuk animasi sprite di klien (0=down, 1=left, 2=right, 3=up)
    public byte facingDir = 0;

    // Metadata jaringan & lobby
    public boolean ready = false;
    // Status ini juga dibaca oleh game loop setelah thread TCP menangani pemain yang putus.
    public volatile boolean connected = true;
    public boolean isBot = false;
    public int udpToken;
    public int lastInputSeq = -1;
    public long lastUdpTimeMs = 0L;
    public volatile InetSocketAddress udpAddr;

    public Player(int id, String name, Team team) {
        this.id = id;
        this.name = name;
        this.team = team;
    }

    public Circle hitbox(float radius) {
        return new Circle(x, y, radius);
    }
}
