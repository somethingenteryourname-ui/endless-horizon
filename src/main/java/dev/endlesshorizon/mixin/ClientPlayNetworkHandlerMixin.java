package dev.endlesshorizon.mixin;

import dev.endlesshorizon.far.FarChunks;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.LightData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game applies a new chunk's light a few frames after its blocks. This keeps track of the light in between. */
@Mixin(ClientPlayNetworkHandler.class)
public abstract class ClientPlayNetworkHandlerMixin {
    @Shadow
    private ClientWorld world;

    @Inject(method = "onChunkData", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayNetworkHandler;loadChunk(IILnet/minecraft/network/packet/s2c/play/ChunkData;)V", shift = At.Shift.AFTER))
    private void endlesshorizon$waiting(ChunkDataS2CPacket packet, CallbackInfo ci) {
        FarChunks far = FarChunks.of(world);
        if (far != null) far.lightReceived(packet.getChunkX(), packet.getChunkZ(), packet.getLightData());
    }

    @Inject(method = "readLightData", at = @At("HEAD"))
    private void endlesshorizon$applied(int x, int z, LightData data, boolean rebuild, CallbackInfo ci) {
        FarChunks far = FarChunks.of(world);
        if (far != null) far.lightApplied(x, z);
    }
}
