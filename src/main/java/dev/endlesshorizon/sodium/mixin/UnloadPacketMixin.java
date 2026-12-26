package dev.endlesshorizon.sodium.mixin;

import dev.endlesshorizon.far.FarChunks;
import dev.endlesshorizon.sodium.SodiumChunks;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.network.packet.s2c.play.UnloadChunkS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sodium stops drawing a chunk at the end of this packet. If a far chunk took its place, it has to keep going. Runs after Sodium's own. */
@Mixin(value = ClientPlayNetworkHandler.class, priority = 1100)
public abstract class UnloadPacketMixin {
    @Shadow
    private ClientWorld world;

    @Inject(method = "onUnloadChunk", at = @At("RETURN"))
    private void endlesshorizon$keep(UnloadChunkS2CPacket packet, CallbackInfo ci) {
        FarChunks far = FarChunks.of(world);
        int x = packet.pos().x, z = packet.pos().z;
        if (far != null && far.chunk(x, z) != null) SodiumChunks.added(world, x, z);
    }
}
