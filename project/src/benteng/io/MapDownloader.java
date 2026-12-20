package benteng.io;

import benteng.common.GameConfig;
import benteng.common.MapData;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Modul 2 (URL & URLConnection): Mengunduh file map atau daftar index map dari server web.
 * - Memeriksa url.getProtocol() hanya "http" atau "https" dan mencatat url.getHost().
 * - Memakai URLConnection dengan connectTimeout & readTimeout 5000 ms.
 * - Mengunduh ke file sementara (.tmp), memvalidasi dengan MapLoader, lalu memindahkan ke nama akhir.
 * - Jika gagal atau offline, file .tmp dihapus bersih dan game tetap berjalan memakai map lokal.
 */
public final class MapDownloader {
    private static final int TIMEOUT_MS = 5000;
    private static final int BUFFER_SIZE = 8192;

    private MapDownloader() {
    }

    public static class DownloadReport {
        public final boolean success;
        public final String host;
        public final String message;
        public final List<File> downloadedFiles = new ArrayList<>();

        public DownloadReport(boolean success, String host, String message) {
            this.success = success;
            this.host = host;
            this.message = message;
        }
    }

    /**
     * Mengunduh satu file map .txt langsung dari URL dan menyimpannya ke targetDir.
     */
    public static DownloadReport downloadSingleMap(String urlString, File targetDir,
            String targetFileName, GameConfig cfg) {
        if (urlString == null || urlString.trim().isEmpty()) {
            return new DownloadReport(false, "-", "Alamat map tidak valid (kosong)");
        }

        final URL url;
        try {
            url = URI.create(urlString.trim()).toURL();
        } catch (IllegalArgumentException | MalformedURLException e) {
            return new DownloadReport(false, "-", "Alamat map tidak valid: " + e.getMessage());
        }

        String protocol = url.getProtocol();
        String host = url.getHost();
        if (!"http".equalsIgnoreCase(protocol) && !"https".equalsIgnoreCase(protocol)) {
            return new DownloadReport(false, host, "Alamat map tidak valid: protokol harus http atau https");
        }

        if (!targetDir.exists() && !targetDir.mkdirs()) {
            return new DownloadReport(false, host, "Gagal membuat folder maps tujuan");
        }

        String cleanName = (targetFileName == null || targetFileName.trim().isEmpty())
                ? extractFileName(url.getPath())
                : targetFileName.trim();
        if (!cleanName.endsWith(".txt")) {
            cleanName += ".txt";
        }

        File tmpFile = new File(targetDir, cleanName + ".tmp");
        File finalFile = new File(targetDir, cleanName);

        try {
            URLConnection conn = url.openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);

            try (InputStream in = conn.getInputStream();
                    FileOutputStream fos = new FileOutputStream(tmpFile)) {
                byte[] buf = new byte[BUFFER_SIZE];
                int read;
                long total = 0;
                while ((read = in.read(buf)) != -1) {
                    total += read;
                    if (total > 1024 * 1024) {
                        throw new IOException("Ukuran file map melebihi batas aman 1 MB");
                    }
                    fos.write(buf, 0, read);
                }
                fos.flush();
            }

            // Validasi isi map sebelum memindahkan .tmp ke nama akhir
            MapData validated = MapLoader.load(tmpFile.getAbsolutePath(), cfg);
            Files.move(tmpFile.toPath(), finalFile.toPath(), StandardCopyOption.REPLACE_EXISTING);

            DownloadReport ok = new DownloadReport(true, host,
                    "Berhasil mengunduh dari " + host + " -> " + MapLoader.summarize(validated));
            ok.downloadedFiles.add(finalFile);
            return ok;
        } catch (IOException e) {
            return new DownloadReport(false, host,
                    "Tidak bisa terhubung atau map tidak valid (" + e.getMessage() + "), memakai map lokal");
        } finally {
            if (tmpFile.exists()) {
                try {
                    Files.deleteIfExists(tmpFile.toPath());
                } catch (IOException ignored) {
                }
            }
        }
    }

    /**
     * Mengunduh daftar index map (format baris: <namaFile> <versi>) lalu mengunduh map yang belum ada.
     * Baca daftar map dari URL, lalu unduh dan validasi setiap entri.
     */
    public static DownloadReport syncFromIndexUrl(String indexUrlString, File mapsDir, GameConfig cfg) {
        if (indexUrlString == null || indexUrlString.trim().isEmpty()) {
            return new DownloadReport(false, "-", "map.index.url kosong, memakai map lokal");
        }

        final URL indexUrl;
        try {
            indexUrl = URI.create(indexUrlString.trim()).toURL();
        } catch (IllegalArgumentException | MalformedURLException e) {
            return new DownloadReport(false, "-", "Alamat map tidak valid: " + e.getMessage());
        }

        String protocol = indexUrl.getProtocol();
        String host = indexUrl.getHost();
        if (!"http".equalsIgnoreCase(protocol) && !"https".equalsIgnoreCase(protocol)) {
            return new DownloadReport(false, host, "Alamat map tidak valid: protokol harus http/https");
        }

        try {
            URLConnection conn = indexUrl.openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);

            List<String> filesToFetch = new ArrayList<>();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    String[] parts = line.split("\\s+");
                    String fileName = parts[0];
                    if (!new File(mapsDir, fileName).isFile()) {
                        filesToFetch.add(fileName);
                    }
                }
            }

            String baseUrl = indexUrlString.substring(0, indexUrlString.lastIndexOf('/') + 1);
            DownloadReport summary = new DownloadReport(true, host,
                    "Sinkronisasi selesai dari host " + host + " (" + filesToFetch.size() + " map baru)");
            for (String fname : filesToFetch) {
                DownloadReport single = downloadSingleMap(baseUrl + fname, mapsDir, fname, cfg);
                if (single.success) {
                    summary.downloadedFiles.addAll(single.downloadedFiles);
                }
            }
            return summary;
        } catch (IOException e) {
            return new DownloadReport(false, host,
                    "Tidak bisa terhubung ke " + host + ", memakai map lokal");
        }
    }

    private static String extractFileName(String path) {
        if (path == null || path.isEmpty()) return "downloaded_map.txt";
        int idx = path.lastIndexOf('/');
        String name = (idx >= 0 && idx + 1 < path.length()) ? path.substring(idx + 1) : "downloaded_map.txt";
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
