package dev.endlesshorizon.sodium.mixin;

import dev.endlesshorizon.far.FarChunks;
import dev.endlesshorizon.sodium.SodiumChunks;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The game only cleans up a chunk it left behind when a new one needs its slot, which can be long after a far chunk
 * took its place. Sodium stops drawing the place at that moment, so it has to be told to go on.
 */
@Mixin(value = ClientWorld.class, priority = 1100)
public abstract class ReusedSlotMixin {
    @Inject(method = "unloadBlockEntities", at = @At("RETURN"))
    private void endlesshorizon$keep(WorldChunk old, CallbackInfo ci) {
        ClientWorld world = (ClientWorld) (Object) this;
        FarChunks far = FarChunks.of(world);
        int x = old.getPos().x, z = old.getPos().z;
        if (far != null && far.chunk(x, z) != null) SodiumChunks.added(world, x, z);
    }
}
