package dev.endlesshorizon;

import dev.endlesshorizon.far.FarChunks;
import dev.endlesshorizon.far.RememberedChunks;
import dev.endlesshorizon.gen.ChunkLoadTask;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class EndlessHorizon implements ClientModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("Endless Horizon");
    public static final boolean SODIUM = FabricLoader.getInstance().isModLoaded("sodium");
    /** The farthest that "Infinite" reaches. Minecraft's own renderer reserves memory for every possible chunk, Sodium doesn't. */
    public static final int REACH = SODIUM ? 256 : 64;
    /** Last step of the render distance slider, which means Infinite. */
    public static final int INFINITE = SODIUM ? 129 : 65;

    private static Config config;

    public static Config config() {
        if (config == null) config = Config.load();
        return config;
    }

    public static boolean isInfinite(int sliderValue) {
        return sliderValue >= INFINITE;
    }

    /** Slider value to real distance in chunks. */
    public static int reach(int sliderValue) {
        return isInfinite(sliderValue) ? REACH : sliderValue;
    }

    @Override
    public void onInitializeClient() {
        config();
        ClientTickEvents.END_CLIENT_TICK.register(client -> FarChunks.follow(client.world));
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            FarChunks.follow(null);
            RememberedChunks.finishSaving();
        });
        ServerLifecycleEvents.SERVER_STARTED.register(ChunkLoadTask::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(ChunkLoadTask::onServerStopping);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registries) -> Commands.register(dispatcher));
        LOG.info("Render distance goes up to Infinite ({} chunks, {})", REACH, SODIUM ? "Sodium" : "no Sodium");
    }

    public static void setRenderDistance(MinecraftClient client, int sliderValue) {
        client.options.getViewDistance().setValue(sliderValue);
        client.options.write();
    }
}
