package dev.endlesshorizon.mixin;

import dev.endlesshorizon.far.FarChunks;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.light.LightingProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The renderer waits for a chunk's light before drawing it. Far chunks always have theirs. */
@Mixin(LightingProvider.class)
public abstract class LightingProviderMixin implements FarChunks.LightUser {
    @Unique
    private volatile FarChunks endlesshorizon$far;

    @Override
    public void endlesshorizon$use(FarChunks far, LightType type) {
        endlesshorizon$far = far;
    }

    @Inject(method = "isLightingEnabled", at = @At("HEAD"), cancellable = true)
    private void endlesshorizon$lit(long sectionPos, CallbackInfoReturnable<Boolean> cir) {
        FarChunks far = endlesshorizon$far;
        if (far != null && far.light(ChunkSectionPos.unpackX(sectionPos), ChunkSectionPos.unpackZ(sectionPos)) != null) cir.setReturnValue(true);
    }
}
