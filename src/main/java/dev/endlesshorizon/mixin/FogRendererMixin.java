package dev.endlesshorizon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.endlesshorizon.EndlessHorizon;
import dev.endlesshorizon.far.FarChunks;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.render.fog.AtmosphericFogModifier;
import net.minecraft.client.render.fog.FogData;
import net.minecraft.client.render.fog.FogModifier;
import net.minecraft.client.render.fog.FogRenderer;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Puts the fog where the loaded land ends, and thins the air haze that would otherwise hide everything past 64 chunks. */
@Mixin(FogRenderer.class)
public abstract class FogRendererMixin {
    private static final String APPLY = "applyFog(Lnet/minecraft/client/render/Camera;ILnet/minecraft/client/render/RenderTickCounter;FLnet/minecraft/client/world/ClientWorld;)Lorg/joml/Vector4f;";

    @ModifyVariable(method = APPLY, at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int endlesshorizon$distance(int viewDistance) {
        FarChunks far = FarChunks.active();
        if (!EndlessHorizon.config().enabled || far == null || far.fogDistance() < 2) return viewDistance;
        return Math.min(viewDistance, Math.round(far.fogDistance()));
    }

    /** The colour depends on the distance too and turns odd far past the normal 32. */
    @ModifyVariable(method = "getFogColor", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int endlesshorizon$colour(int viewDistance) {
        return Math.min(viewDistance, 32);
    }

    @WrapOperation(method = APPLY, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/fog/FogModifier;applyStartEndModifier(Lnet/minecraft/client/render/fog/FogData;Lnet/minecraft/client/render/Camera;Lnet/minecraft/client/world/ClientWorld;FLnet/minecraft/client/render/RenderTickCounter;)V"))
    private void endlesshorizon$haze(FogModifier modifier, FogData data, Camera camera, ClientWorld world, float blocks, RenderTickCounter counter, Operation<Void> original) {
        original.call(modifier, data, camera, world, blocks, counter);
        if (modifier instanceof AtmosphericFogModifier && EndlessHorizon.config().enabled) {
            data.environmentalEnd *= Math.max(1.0F, blocks * 1.5F / 1024.0F);
            data.skyEnd = Math.min(data.skyEnd, 512.0F);
        }
    }
}
