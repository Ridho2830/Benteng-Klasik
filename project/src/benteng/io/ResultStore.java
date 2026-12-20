package benteng.io;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Modul 1 (Stream I/O): Menyimpan ringkasan hasil akhir pertandingan ke results/results.csv
 * menggunakan try-with-resources, PrintWriter, BufferedWriter, dan encoding UTF-8 eksplisit.
 */
public final class ResultStore {
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String HEADER =
            "waktu,map,mode,jumlahPemain,pemenang,alasan,skorZ,skorX,durasiDetik";

    private ResultStore() {
    }

    public static File defaultCsvFile() {
        File inProject = new File("project");
        File dir = (inProject.isDirectory() && new File(inProject, "src").isDirectory())
                ? new File(inProject, "results")
                : new File("results");
        return new File(dir, "results.csv");
    }

    // Sinkronisasi mencegah dua room menulis hasil pertandingan ke CSV secara bersamaan.
    public static synchronized void appendResult(
            File csvFile,
            String mapName,
            int modeSeconds,
            int totalPlayers,
            String winner,
            String reason,
            int scoreZ,
            int scoreX,
            double durationSeconds
    ) throws IOException {
        File parent = csvFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Gagal membuat folder hasil: " + parent.getAbsolutePath());
        }

        boolean writeHeader = !csvFile.exists() || csvFile.length() == 0;
        try (PrintWriter pw = new PrintWriter(new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream(csvFile, true), StandardCharsets.UTF_8)))) {
            if (writeHeader) {
                pw.println(HEADER);
            }
            // Format durasi dengan titik desimal agar jumlah kolom CSV tetap sembilan.
            pw.printf(Locale.ROOT, "%s,%s,%d,%d,%s,%s,%d,%d,%.2f%n",
                    LocalDateTime.now().format(TS_FMT),
                    sanitizeCsv(mapName),
                    modeSeconds,
                    totalPlayers,
                    sanitizeCsv(winner),
                    sanitizeCsv(reason),
                    scoreZ,
                    scoreX,
                    durationSeconds);
            if (pw.checkError()) throw new IOException("Gagal menulis hasil ke " + csvFile);
        }
    }

    private static String sanitizeCsv(String s) {
        if (s == null) return "";
        return s.replace(',', ';').replace('\n', ' ').replace('\r', ' ');
    }
}
