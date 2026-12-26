package dev.endlesshorizon;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Saved in config/endless-horizon.json. */
public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("endless-horizon.json");

    /** Master switch for far chunks. */
    public boolean enabled = true;
    /** How far (in chunks) your own worlds keep chunks fully live. Everything past this is a far chunk. */
    public int liveDistance = 12;
    /** Leave out grass, flowers and seaweed in far chunks. You can't see them from there and they cost a lot. */
    public boolean hideFarPlants = true;
    /** Treat the deep underground of far chunks as solid, so caves nobody can see cost nothing. */
    public boolean fillFarCaves = true;
    /** Remember the chunks of multiplayer servers on disk. */
    public boolean rememberServers = true;
    /** Memory far chunks may use, in MB. 0 picks a value from the memory Minecraft was given. */
    public int memoryMb = 0;

    static Config load() {
        try {
            if (Files.exists(FILE)) {
                Config c = GSON.fromJson(Files.readString(FILE), Config.class);
                if (c != null) {
                    c.liveDistance = Math.clamp(c.liveDistance, 2, 32);
                    c.memoryMb = Math.max(0, c.memoryMb);
                    return c;
                }
            }
        } catch (IOException | RuntimeException e) {
            EndlessHorizon.LOG.warn("Could not read {}, using the defaults", FILE, e);
        }
        Config c = new Config();
        c.save();
        return c;
    }

    public void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(this));
        } catch (IOException e) {
            EndlessHorizon.LOG.warn("Could not write {}", FILE, e);
        }
    }

    public long memoryBudget() {
        if (memoryMb > 0) return memoryMb * 1048576L;
        long max = Runtime.getRuntime().maxMemory();
        return Math.max(200L << 20, (long) ((max - (1200L << 20)) * 0.55));
    }
}
