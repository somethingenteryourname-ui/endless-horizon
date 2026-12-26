package dev.endlesshorizon.mixin;

import dev.endlesshorizon.EndlessHorizon;
import dev.endlesshorizon.gen.ChunkLoadTask;
import net.minecraft.server.integrated.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(IntegratedServer.class)
public abstract class IntegratedServerMixin {
    /** Your own world normally keeps the whole render distance fully live. That is what makes high distances so slow. */
    @ModifyArg(method = "tick", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I", ordinal = 0), index = 1)
    private int endlesshorizon$liveDistance(int viewDistance) {
        return EndlessHorizon.config().enabled ? Math.min(viewDistance, EndlessHorizon.config().liveDistance) : Math.min(viewDistance, 32);
    }

    /** Here and not in a tick event, because those stop while the game is paused and /loadchunks should not. */
    @Inject(method = "tick", at = @At("RETURN"))
    private void endlesshorizon$loadChunks(CallbackInfo ci) {
        ChunkLoadTask.tick((IntegratedServer) (Object) this);
    }
}
