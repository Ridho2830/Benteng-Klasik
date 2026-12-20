package benteng.common;

/**
 * Empat status utama pemain (Bagian 06 Dokumen Aturan MVP 1.1).
 */
public enum Status {
    BENTENG,   // Nomor 0: sedang menyentuh benteng sendiri
    LUAR,      // Nomor 1..K: pemain bebas dalam urutan nomor global
    MANTAN,    // Nomor T: baru bebas dari penjara, belum menyentuh benteng sendiri
    TAHANAN;   // Nomor T: terkurung di penjara lawan

    // Pemain bebas mencakup seluruh status selain TAHANAN.
    public boolean isFree() {
        return this != TAHANAN;
    }
}
