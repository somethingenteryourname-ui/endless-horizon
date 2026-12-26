package dev.endlesshorizon.mixin;

import dev.endlesshorizon.far.FarChunks;
import dev.endlesshorizon.far.FarLight;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Answers light questions about far chunks. */
@Mixin(ChunkLightProvider.class)
public abstract class ChunkLightProviderMixin implements FarChunks.LightUser {
    @Unique
    private volatile FarChunks endlesshorizon$far;
    @Unique
    private LightType endlesshorizon$type;

    @Override
    public void endlesshorizon$use(FarChunks far, LightType type) {
        endlesshorizon$type = type;
        endlesshorizon$far = far;
    }

    @Inject(method = "getLightSection(Lnet/minecraft/util/math/ChunkSectionPos;)Lnet/minecraft/world/chunk/ChunkNibbleArray;", at = @At("HEAD"), cancellable = true)
    private void endlesshorizon$section(ChunkSectionPos pos, CallbackInfoReturnable<ChunkNibbleArray> cir) {
        FarChunks far = endlesshorizon$far;
        FarLight light = far == null ? null : far.light(pos.getSectionX(), pos.getSectionZ());
        if (light != null) cir.setReturnValue(light.section(endlesshorizon$type, pos.getSectionY()));
    }

    @Inject(method = "getLightLevel(Lnet/minecraft/util/math/BlockPos;)I", at = @At("HEAD"), cancellable = true)
    private void endlesshorizon$level(BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        FarChunks far = endlesshorizon$far;
        FarLight light = far == null ? null : far.light(pos.getX() >> 4, pos.getZ() >> 4);
        if (light != null) cir.setReturnValue(light.level(endlesshorizon$type, pos));
    }
}
