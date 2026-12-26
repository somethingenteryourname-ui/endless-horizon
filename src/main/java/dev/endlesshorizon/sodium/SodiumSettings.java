package dev.endlesshorizon.sodium;

import dev.endlesshorizon.Config;
import dev.endlesshorizon.EndlessHorizon;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.option.OptionImpact;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/** Lengthens Sodium's render distance slider and adds a page with this mod's settings to Sodium's video settings. */
public final class SodiumSettings implements ConfigEntryPoint {
    private static final Identifier RENDER_DISTANCE = Identifier.of("sodium", "general.render_distance");

    @Override
    public void registerConfigLate(ConfigBuilder builder) {
        Config config = EndlessHorizon.config();
        builder.registerOwnModOptions()
                .registerOptionOverlay(RENDER_DISTANCE, builder.createIntegerOption(RENDER_DISTANCE)
                        .setRange(2, EndlessHorizon.INFINITE, 1)
                        .setValueFormatter(v -> EndlessHorizon.isInfinite(v) ? Text.literal("Infinite") : Text.translatable("options.chunks", v)))
                .addPage(builder.createOptionPage().setName(Text.literal("Far chunks")).addOptionGroup(builder.createOptionGroup()
                        .addOption(builder.createBooleanOption(id("enabled"))
                                .setName(Text.literal("Far chunks"))
                                .setTooltip(Text.literal("Keep showing chunks past the distance the server sends."))
                                .setStorageHandler(config::save).setDefaultValue(true)
                                .setBinding(v -> config.enabled = v, () -> config.enabled))
                        .addOption(builder.createIntegerOption(id("live_distance"))
                                .setName(Text.literal("Live distance"))
                                .setTooltip(Text.literal("In your own worlds, chunks this close are fully live. Lower is faster."))
                                .setStorageHandler(config::save).setDefaultValue(12).setRange(2, 32, 1).setImpact(OptionImpact.HIGH)
                                .setValueFormatter(v -> Text.translatable("options.chunks", v))
                                .setBinding(v -> config.liveDistance = v, () -> config.liveDistance))
                        .addOption(builder.createBooleanOption(id("hide_far_plants"))
                                .setName(Text.literal("Hide far plants"))
                                .setTooltip(Text.literal("Leave grass, flowers and seaweed out of far chunks. Saves a lot of graphics memory. Applies to chunks loaded from now on."))
                                .setStorageHandler(config::save).setDefaultValue(true).setImpact(OptionImpact.MEDIUM)
                                .setBinding(v -> config.hideFarPlants = v, () -> config.hideFarPlants))
                        .addOption(builder.createBooleanOption(id("fill_far_caves"))
                                .setName(Text.literal("Skip far caves"))
                                .setTooltip(Text.literal("Treat the deep underground of far chunks as solid stone. Saves a lot of memory. Applies to chunks loaded from now on."))
                                .setStorageHandler(config::save).setDefaultValue(true).setImpact(OptionImpact.HIGH)
                                .setBinding(v -> config.fillFarCaves = v, () -> config.fillFarCaves))
                        .addOption(builder.createBooleanOption(id("remember_servers"))
                                .setName(Text.literal("Remember servers"))
                                .setTooltip(Text.literal("Save the chunks you see on servers, so they are still visible next time."))
                                .setStorageHandler(config::save).setDefaultValue(true)
                                .setBinding(v -> config.rememberServers = v, () -> config.rememberServers))));
    }

    private static Identifier id(String path) {
        return Identifier.of("endlesshorizon", path);
    }
}
