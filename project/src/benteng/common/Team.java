package benteng.common;

/**
 * Dua tim dalam Benteng Klasik (Bagian 02 & 03 Dokumen Aturan MVP 1.1).
 * Tim Z = Tim Biru, Tim X = Tim Merah.
 */
public enum Team {
    Z,
    X;

    // Pilih tim lawan dengan menukar Z dan X.
    public Team opposite() {
        return this == Z ? X : Z;
    }
}
