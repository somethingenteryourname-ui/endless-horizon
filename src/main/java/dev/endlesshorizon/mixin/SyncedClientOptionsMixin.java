package dev.endlesshorizon.mixin;

import net.minecraft.network.packet.c2s.common.SyncedClientOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Servers get the distance as one signed byte and would read a big one as negative. */
@Mixin(SyncedClientOptions.class)
public abstract class SyncedClientOptionsMixin {
    @ModifyArg(method = "write", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/PacketByteBuf;writeByte(I)Lnet/minecraft/network/PacketByteBuf;", ordinal = 0))
    private int endlesshorizon$fits(int viewDistance) {
        return Math.min(viewDistance, 32);
    }
}
