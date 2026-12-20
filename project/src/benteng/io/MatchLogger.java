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
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Modul 1 (Stream I/O): Menulis log jalannya pertandingan ke logs/match-<waktu>.log
 * memakai PrintWriter + BufferedWriter + OutputStreamWriter UTF-8.
 * Memanggil flush() pada setiap kejadian penting (START, CAPTURE, FREE, WIN, END)
 * serta berkala tiap 1 detik untuk baris biasa.
 */
public class MatchLogger implements AutoCloseable {
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final AtomicInteger FILE_SEQ = new AtomicInteger(0);

    private final File logFile;
    private final PrintWriter out;
    private boolean failed;
    private long lastPeriodicFlushMs = System.currentTimeMillis();

    public MatchLogger() throws IOException {
        this(resolveLogsDir());
    }

    public MatchLogger(File logsDir) throws IOException {
        if (!logsDir.exists() && !logsDir.mkdirs()) {
            throw new IOException("Gagal membuat direktori log: " + logsDir.getAbsolutePath());
        }
        String fname = "match-" + LocalDateTime.now().format(FILE_TS) + "-" + FILE_SEQ.incrementAndGet() + ".log";
        this.logFile = new File(logsDir, fname);
        this.out = new PrintWriter(new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream(this.logFile, true), StandardCharsets.UTF_8)));
    }

    private static File resolveLogsDir() {
        File inProject = new File("project");
        if (inProject.isDirectory() && new File(inProject, "src").isDirectory()) {
            return new File(inProject, "logs");
        }
        return new File("logs");
    }

    public File getLogFile() {
        return logFile;
    }

    // Tulis kejadian pertandingan dengan nomor tick. Kejadian penting langsung di-flush.
    public synchronized void logEvent(long tick, String type, String detail, boolean important) {
        if (failed) return;
        out.printf("[tick=%d] %s %s%n", tick, type, detail);
        long now = System.currentTimeMillis();
        if (important || (now - lastPeriodicFlushMs >= 1000L)) {
            flush();
            lastPeriodicFlushMs = now;
        }
    }

    public synchronized void flush() {
        // checkError juga melakukan flush saat stream masih terbuka.
        if (!failed && out.checkError()) {
            failed = true;
            System.err.println("Gagal menulis log " + logFile);
        }
    }

    @Override
    public synchronized void close() {
        out.close();
        flush();
    }
}
