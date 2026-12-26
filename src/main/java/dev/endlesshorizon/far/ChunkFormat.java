package dev.endlesshorizon.far;

import com.mojang.serialization.Codec;
import dev.endlesshorizon.EndlessHorizon;
import net.minecraft.SharedConstants;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.packet.s2c.play.LightData;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PaletteProvider;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ReadableContainer;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.light.LightingProvider;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/** Turns saved chunk data into far chunks and live chunks into saved data. Reading runs on several threads at once. */
final class ChunkFormat {
    /** Our own tag: lowest ground level in the chunk, for servers, which never tell the client. */
    private static final String FLOOR = "endlesshorizon_floor";
    /** Blocks of ground kept under the lowest surface point before the solid filling starts. */
    private static final int CRUST = 12;
    private static final int UNKNOWN = Integer.MIN_VALUE;

    private static final Set<String> PLANTS = Set.of(
            "minecraft:short_grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern", "minecraft:dead_bush",
            "minecraft:bush", "minecraft:firefly_bush", "minecraft:short_dry_grass", "minecraft:tall_dry_grass", "minecraft:leaf_litter",
            "minecraft:dandelion", "minecraft:poppy", "minecraft:blue_orchid", "minecraft:allium", "minecraft:azure_bluet",
            "minecraft:red_tulip", "minecraft:orange_tulip", "minecraft:white_tulip", "minecraft:pink_tulip", "minecraft:oxeye_daisy",
            "minecraft:cornflower", "minecraft:lily_of_the_valley", "minecraft:sunflower", "minecraft:lilac", "minecraft:rose_bush",
            "minecraft:peony", "minecraft:brown_mushroom", "minecraft:red_mushroom", "minecraft:sweet_berry_bush");
    private static final Set<String> SEAWEED = Set.of(
            "minecraft:seagrass", "minecraft:tall_seagrass", "minecraft:kelp", "minecraft:kelp_plant");

    private static final PaletteProvider<BlockState> STATES = PaletteProvider.forBlockStates(Block.STATE_IDS);
    private static final Codec<PalettedContainer<BlockState>> BLOCKS =
            PalettedContainer.createPalettedContainerCodec(BlockState.CODEC, STATES, Blocks.AIR.getDefaultState());

    private final ClientWorld world;
    private final Codec<PalettedContainer<RegistryEntry<Biome>>> biomes;
    private final Codec<ReadableContainer<RegistryEntry<Biome>>> readableBiomes;
    /** Sections that are the same everywhere are one shared object. */
    private final ChunkSection air, stone, deepslate;
    private final boolean fillable;

    ChunkFormat(ClientWorld world) {
        this.world = world;
        Registry<Biome> registry = world.getRegistryManager().getOrThrow(RegistryKeys.BIOME);
        PaletteProvider<RegistryEntry<Biome>> provider = PaletteProvider.forBiomes(registry.getIndexedEntries());
        RegistryEntry<Biome> plains = registry.getEntry(BiomeKeys.PLAINS.getValue()).orElseThrow();
        this.biomes = PalettedContainer.createPalettedContainerCodec(registry.getEntryCodec(), provider, plains);
        this.readableBiomes = PalettedContainer.createReadableContainerCodec(registry.getEntryCodec(), provider, plains);
        this.air = uniform(Blocks.AIR.getDefaultState());
        this.stone = uniform(Blocks.STONE.getDefaultState());
        this.deepslate = uniform(Blocks.DEEPSLATE.getDefaultState());
        // the Nether has a roof and the End has nothing under it, so neither may be filled
        this.fillable = world.getRegistryKey() != World.NETHER && world.getRegistryKey() != World.END
                && world.getDimension().hasSkyLight() && !world.getDimension().hasCeiling();
    }

    private ChunkSection uniform(BlockState state) {
        ChunkSection s = new ChunkSection(new PalettedContainer<>(state, STATES), world.getPalettesFactory().getBiomeContainer());
        s.calculateCounts();
        return s;
    }

    // ---- saved data -> far chunk

    /** Returns null when the saved chunk isn't finished. */
    FarChunk read(ChunkPos pos, NbtCompound nbt) {
        String status = nbt.getString("Status", "");
        if (!status.equals("minecraft:full") && !status.equals("full")) return null;

        boolean noPlants = EndlessHorizon.config().hideFarPlants;
        int count = world.countVerticalSections();
        ChunkSection[] sections = new ChunkSection[count];
        ChunkNibbleArray[] block = new ChunkNibbleArray[count + 2], sky = new ChunkNibbleArray[count + 2];
        NbtList list = nbt.getListOrEmpty("sections");
        int solid = EndlessHorizon.config().fillFarCaves && fillable && groundAtBottom(list) ? solidSections(savedFloor(nbt)) : 0;
        boolean lit = nbt.getBoolean("isLightOn", false);
        int bytes = 0;

        for (int i = 0; i < list.size(); i++) {
            NbtCompound s = list.getCompoundOrEmpty(i);
            int index = world.sectionCoordToIndex(s.getByte("Y", (byte) 0));
            if (index < -1 || index > count || index < solid) continue;
            if (index >= 0 && index < count) {
                NbtCompound states = s.getCompoundOrEmpty("block_states");
                NbtList palette = states.getListOrEmpty("palette");
                if (noPlants) palette = withoutPlants(palette);
                if (!onlyAir(palette)) {
                    if (noPlants) {
                        NbtCompound c = new NbtCompound();
                        c.put("palette", palette);
                        if (states.contains("data")) c.put("data", states.get("data"));
                        states = c;
                    }
                    PalettedContainer<BlockState> blocks = BLOCKS.parse(NbtOps.INSTANCE, states).promotePartial(e -> { }).getOrThrow();
                    PalettedContainer<RegistryEntry<Biome>> biome = s.getCompound("biomes")
                            .map(t -> biomes.parse(NbtOps.INSTANCE, t).promotePartial(e -> { }).getOrThrow())
                            .orElseGet(() -> world.getPalettesFactory().getBiomeContainer());
                    ChunkSection section = new ChunkSection(blocks, biome);
                    section.calculateCounts();
                    sections[index] = section;
                    bytes += 700 + states.getLongArray("data").map(d -> d.length * 8).orElse(0);
                }
            }
            if (lit) {
                block[index + 1] = s.getByteArray("BlockLight").filter(b -> b.length == 2048).map(ChunkNibbleArray::new).orElse(null);
                sky[index + 1] = s.getByteArray("SkyLight").filter(b -> b.length == 2048).map(ChunkNibbleArray::new).orElse(null);
            }
        }
        FarLight.complete(block, sky, sections, world.getDimension().hasSkyLight(), lit);
        Map<Heightmap.Type, long[]> heights = new HashMap<>();
        NbtCompound maps = nbt.getCompoundOrEmpty("Heightmaps");
        for (Heightmap.Type type : ChunkStatus.FULL.getHeightmapTypes()) {
            maps.getLongArray(type.getId()).ifPresent(a -> heights.put(type, a));
        }
        return build(pos, sections, new FarLight(world.getBottomSectionCoord() - 1, block, sky), solid, heights, bytes);
    }

    private FarChunk build(ChunkPos pos, ChunkSection[] sections, FarLight light, int solid, Map<Heightmap.Type, long[]> heights, int bytes) {
        for (int i = 0; i < sections.length; i++) {
            if (i < solid) sections[i] = world.sectionIndexToCoord(i) < 0 ? deepslate : stone;
            else if (sections[i] == null || sections[i].isEmpty()) sections[i] = air;
        }
        // light one section into the filling stays dark, nothing can see it
        light = light.darkBelow(solid > 0 ? solid + 1 : 0);
        FarChunk chunk = new FarChunk(world, pos, sections, light, 7000 + bytes + light.bytes());
        heights.forEach(chunk::setHeightmap);
        return chunk;
    }

    private int solidSections(int floor) {
        return floor == UNKNOWN ? 0 : MathHelper.clamp(world.getSectionIndex(floor - CRUST), 0, world.countVerticalSections());
    }

    private boolean groundAtBottom(NbtList sections) {
        for (int i = 0; i < sections.size(); i++) {
            NbtCompound s = sections.getCompoundOrEmpty(i);
            if (s.getByte("Y", (byte) 0) == world.getBottomSectionCoord()) {
                return !onlyAir(s.getCompoundOrEmpty("block_states").getListOrEmpty("palette"));
            }
        }
        return false;
    }

    private static boolean onlyAir(NbtList palette) {
        for (int i = 0; i < palette.size(); i++) {
            if (!palette.getCompoundOrEmpty(i).getString("Name", "").equals("minecraft:air")) return false;
        }
        return true;
    }

    private static NbtList withoutPlants(NbtList palette) {
        NbtList out = new NbtList();
        for (int i = 0; i < palette.size(); i++) {
            NbtCompound entry = palette.getCompoundOrEmpty(i);
            String name = entry.getString("Name", "");
            String instead = PLANTS.contains(name) ? "minecraft:air" : SEAWEED.contains(name) ? "minecraft:water" : null;
            if (instead != null) {
                entry = new NbtCompound();
                entry.putString("Name", instead);
            }
            out.add(entry);
        }
        return out;
    }

    private int savedFloor(NbtCompound nbt) {
        if (nbt.contains(FLOOR)) return nbt.getInt(FLOOR, UNKNOWN);
        NbtCompound maps = nbt.getCompoundOrEmpty("Heightmaps");
        // ocean floor finds the ground under water, "no leaves" finds the ground under trees
        int a = lowest(maps.getLongArray("OCEAN_FLOOR").orElse(null)), b = lowest(maps.getLongArray("MOTION_BLOCKING_NO_LEAVES").orElse(null));
        return a == UNKNOWN || b == UNKNOWN ? UNKNOWN : Math.min(a, b);
    }

    private int lowest(long[] packed) {
        if (packed == null) return UNKNOWN;
        int bits = MathHelper.ceilLog2(world.getHeight() + 1), perLong = 64 / bits;
        if (packed.length != (256 + perLong - 1) / perLong) return UNKNOWN;
        long mask = (1L << bits) - 1;
        int min = Integer.MAX_VALUE;
        for (int i = 0; i < 256; i++) min = Math.min(min, (int) (packed[i / perLong] >>> (i % perLong * bits) & mask));
        return min + world.getBottomY();
    }

    // ---- live chunk -> far chunk or saved data

    /** Everything about a live chunk, taken in the moment before the game drops it. */
    record Snapshot(ChunkPos pos, ChunkSection[] sections, FarLight light, Map<Heightmap.Type, long[]> heights, int floor) { }

    Snapshot snapshot(WorldChunk chunk, LightingProvider lights, LightData notYetApplied) {
        ChunkPos pos = chunk.getPos();
        int count = world.countVerticalSections();
        ChunkNibbleArray[] block = new ChunkNibbleArray[count + 2], sky = new ChunkNibbleArray[count + 2];
        int bottom = world.getBottomSectionCoord() - 1;
        if (notYetApplied != null) {
            // the light packet is still waiting in the game's queue
            Iterator<byte[]> b = notYetApplied.getBlockNibbles().iterator(), s = notYetApplied.getSkyNibbles().iterator();
            for (int i = 0; i < count + 2; i++) {
                if (notYetApplied.getInitedBlock().get(i)) block[i] = new ChunkNibbleArray(b.next().clone());
                else if (notYetApplied.getUninitedBlock().get(i)) block[i] = FarLight.DARK;
                if (notYetApplied.getInitedSky().get(i)) sky[i] = new ChunkNibbleArray(s.next().clone());
                else if (notYetApplied.getUninitedSky().get(i)) sky[i] = FarLight.DARK;
            }
        } else {
            for (int i = 0; i < count + 2; i++) {
                ChunkSectionPos p = ChunkSectionPos.from(pos, bottom + i);
                block[i] = lights.get(LightType.BLOCK).getLightSection(p);
                sky[i] = lights.get(LightType.SKY).getLightSection(p);
            }
        }
        FarLight.complete(block, sky, chunk.getSectionArray(), world.getDimension().hasSkyLight(), true);
        Map<Heightmap.Type, long[]> heights = new HashMap<>();
        for (Map.Entry<Heightmap.Type, Heightmap> e : chunk.getHeightmaps()) heights.put(e.getKey(), e.getValue().asLongArray().clone());
        ChunkSection[] sections = chunk.getSectionArray().clone();
        return new Snapshot(pos, sections, new FarLight(bottom, block, sky), heights, fillable && !sections[0].isEmpty() ? floor(chunk) : UNKNOWN);
    }

    /** Lowest point of the ground, looking down through leaves, plants, water and ice. */
    private int floor(WorldChunk chunk) {
        ChunkSection[] sections = chunk.getSectionArray();
        int bottom = world.getBottomY(), min = Integer.MAX_VALUE;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int y = Math.min(chunk.sampleHeightmap(Heightmap.Type.WORLD_SURFACE, x, z), world.getTopYInclusive()) - bottom;
                while (y > 0) {
                    ChunkSection s = sections[y >> 4];
                    if (s.isEmpty()) y = (y >> 4 << 4) - 1;
                    else if (s.getBlockState(x, y & 15, z).isOpaqueFullCube()) break;
                    else y--;
                }
                min = Math.min(min, y);
            }
        }
        return Math.max(min, 0) + bottom;
    }

    FarChunk fromSnapshot(Snapshot s) {
        int solid = EndlessHorizon.config().fillFarCaves ? solidSections(s.floor) : 0;
        int bytes = 0;
        for (int i = solid; i < s.sections.length; i++) if (!s.sections[i].isEmpty()) bytes += 3200;
        return build(s.pos, s.sections.clone(), s.light, solid, s.heights, bytes);
    }

    NbtCompound write(Snapshot s) {
        NbtCompound nbt = new NbtCompound();
        nbt.putInt("DataVersion", SharedConstants.getGameVersion().dataVersion().id());
        nbt.putInt("xPos", s.pos.x);
        nbt.putInt("yPos", world.getBottomSectionCoord());
        nbt.putInt("zPos", s.pos.z);
        nbt.putString("Status", "minecraft:full");
        nbt.putBoolean("isLightOn", true);
        if (s.floor != UNKNOWN) nbt.putInt(FLOOR, s.floor);
        NbtList list = new NbtList();
        for (int i = 0; i < s.light.sky.length; i++) {
            NbtCompound t = new NbtCompound();
            t.putByte("Y", (byte) (s.light.bottom + i));
            if (i > 0 && i <= s.sections.length) {
                ChunkSection section = s.sections[i - 1];
                t.put("block_states", BLOCKS.encodeStart(NbtOps.INSTANCE, section.getBlockStateContainer()).getOrThrow());
                t.put("biomes", readableBiomes.encodeStart(NbtOps.INSTANCE, section.getBiomeContainer()).getOrThrow());
            }
            t.putByteArray("BlockLight", bytes(s.light.block[i]));
            t.putByteArray("SkyLight", bytes(s.light.sky[i]));
            list.add(t);
        }
        nbt.put("sections", list);
        NbtCompound maps = new NbtCompound();
        s.heights.forEach((type, a) -> maps.putLongArray(type.getId(), a));
        nbt.put("Heightmaps", maps);
        return nbt;
    }

    private static byte[] bytes(ChunkNibbleArray a) {
        if (!a.isUninitialized()) return a.asByteArray();
        byte[] b = new byte[2048];
        java.util.Arrays.fill(b, (byte) (a.get(0, 0, 0) * 17));
        return b;
    }
}
