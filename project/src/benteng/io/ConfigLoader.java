package benteng.io;

import benteng.common.GameConfig;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Modul 1 (Stream I/O): Membaca konfigurasi dari config/game.properties memakai
 * java.util.Properties yang dibungkus BufferedReader UTF-8 + try-with-resources.
 */
public final class ConfigLoader {
    private ConfigLoader() {
    }

    // Nilai bawaan GameConfig dipakai ketika properti yang sesuai tidak tersedia.
    public static GameConfig load(String path) throws IOException {
        GameConfig cfg = new GameConfig();
        File file = MapLoader.resolvePath(path);
        if (!file.isFile()) {
            return cfg;
        }

        Properties props = new Properties();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            props.load(reader);
        }

        cfg.tickRate = getInt(props, "tick.rate", cfg.tickRate);
        cfg.snapshotRate = getInt(props, "snapshot.rate", cfg.snapshotRate);
        cfg.inputRate = getInt(props, "input.rate", cfg.inputRate);
        cfg.playerRadius = getFloat(props, "player.radius", cfg.playerRadius);
        cfg.playerSpeed = getFloat(props, "player.speed", cfg.playerSpeed);

        cfg.staminaMax = getDouble(props, "stamina.max", cfg.staminaMax);
        cfg.sprintMultiplier = getDouble(props, "stamina.sprint.multiplier", cfg.sprintMultiplier);
        cfg.sprintCostPerSec = getDouble(props, "stamina.sprint.cost", cfg.sprintCostPerSec);
        cfg.regenWalkPerSec = getDouble(props, "stamina.regen.walk", cfg.regenWalkPerSec);
        cfg.regenIdlePerSec = getDouble(props, "stamina.regen.idle", cfg.regenIdlePerSec);
        cfg.sprintMinStart = getDouble(props, "stamina.sprint.min", cfg.sprintMinStart);
        cfg.fortressRegenBonus = getDouble(props, "stamina.regen.fortress.bonus", cfg.fortressRegenBonus);

        cfg.revealSeconds = getDouble(props, "reveal.seconds", cfg.revealSeconds);
        cfg.serverHost = props.getProperty("server.host", cfg.serverHost).trim();
        cfg.tcpPort = getInt(props, "tcp.port", cfg.tcpPort);
        cfg.udpPort = getInt(props, "udp.port", cfg.udpPort);
        cfg.udpTimeoutMs = getLong(props, "udp.timeout.ms", cfg.udpTimeoutMs);
        cfg.udpPublicHost = props.getProperty("udp.public.host", cfg.udpPublicHost).trim();
        cfg.udpPublicPort = getInt(props, "udp.public.port", cfg.udpPublicPort);

        cfg.defaultMapPath = props.getProperty("map.default", cfg.defaultMapPath).trim();
        cfg.mapWidth = getInt(props, "map.width", cfg.mapWidth);
        cfg.mapHeight = getInt(props, "map.height", cfg.mapHeight);
        cfg.modeTimeSeconds = getInt(props, "mode.time", cfg.modeTimeSeconds);
        cfg.scoreWeightPrison = getInt(props, "score.weight.prison", cfg.scoreWeightPrison);
        cfg.scoreWeightCapture = getInt(props, "score.weight.capture", cfg.scoreWeightCapture);

        if (cfg.scoreWeightPrison <= cfg.scoreWeightCapture) {
            throw new IOException("score.weight.prison (" + cfg.scoreWeightPrison
                    + ") wajib lebih besar dari score.weight.capture (" + cfg.scoreWeightCapture + ")");
        }

        cfg.fortressRadiusBase = getFloat(props, "fortress.radius.base", cfg.fortressRadiusBase);
        cfg.fortressRadiusPerPlayer = getFloat(props, "fortress.radius.per_player", cfg.fortressRadiusPerPlayer);
        cfg.regenRadiusExtra = getFloat(props, "regen.radius.extra", cfg.regenRadiusExtra);
        cfg.prisonSizeBase = getFloat(props, "prison.size.base", cfg.prisonSizeBase);
        cfg.prisonSizePerPlayer = getFloat(props, "prison.size.per_player", cfg.prisonSizePerPlayer);
        cfg.mapIndexUrl = props.getProperty("map.index.url", "").trim();

        return cfg;
    }

    private static int getInt(Properties p, String key, int def) {
        String v = p.getProperty(key);
        return (v == null || v.trim().isEmpty()) ? def : Integer.parseInt(v.trim());
    }

    private static long getLong(Properties p, String key, long def) {
        String v = p.getProperty(key);
        return (v == null || v.trim().isEmpty()) ? def : Long.parseLong(v.trim());
    }

    private static float getFloat(Properties p, String key, float def) {
        String v = p.getProperty(key);
        return (v == null || v.trim().isEmpty()) ? def : Float.parseFloat(v.trim());
    }

    private static double getDouble(Properties p, String key, double def) {
        String v = p.getProperty(key);
        return (v == null || v.trim().isEmpty()) ? def : Double.parseDouble(v.trim());
    }
}
