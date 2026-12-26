package dev.endlesshorizon.mixin;

import dev.endlesshorizon.far.FarChunks;
import net.minecraft.client.world.ClientChunkManager;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Gives the client a second place to look for chunks, and tells it about live chunks coming and going. */
@Mixin(ClientChunkManager.class)
public abstract class ClientChunkManagerMixin implements FarChunks.Holder {
    @Shadow
    @Final
    private WorldChunk emptyChunk;

    @Shadow
    private static int getChunkMapRadius(int loadDistance) {
        throw new AssertionError();
    }

    @Unique
    private FarChunks endlesshorizon$far;
    @Unique
    private int endlesshorizon$x, endlesshorizon$z, endlesshorizon$radius;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void endlesshorizon$create(ClientWorld world, int loadDistance, CallbackInfo ci) {
        endlesshorizon$radius = getChunkMapRadius(loadDistance);
        endlesshorizon$far = new FarChunks(world, (ClientChunkManager) (Object) this, loadDistance);
    }

    @Override
    public FarChunks endlesshorizon$far() {
        return endlesshorizon$far;
    }

    @Inject(method = "getChunk(IILnet/minecraft/world/chunk/ChunkStatus;Z)Lnet/minecraft/world/chunk/WorldChunk;", at = @At("RETURN"), cancellable = true)
    private void endlesshorizon$get(int x, int z, ChunkStatus status, boolean orEmpty, CallbackInfoReturnable<WorldChunk> cir) {
        WorldChunk found = cir.getReturnValue();
        if (endlesshorizon$far == null || found != null && found != emptyChunk) return;
        WorldChunk chunk = endlesshorizon$far.chunk(x, z);
        if (chunk != null) cir.setReturnValue(chunk);
    }

    @Inject(method = "loadChunkFromPacket", at = @At("RETURN"))
    private void endlesshorizon$arrived(CallbackInfoReturnable<WorldChunk> cir) {
        if (cir.getReturnValue() != null) endlesshorizon$far.liveArrived(cir.getReturnValue());
    }

    @Inject(method = "unload", at = @At("HEAD"))
    private void endlesshorizon$beforeUnload(ChunkPos pos, CallbackInfo ci) {
        endlesshorizon$far.liveLeaving(pos.x, pos.z);
    }

    @Inject(method = "setChunkMapCenter", at = @At("HEAD"))
    private void endlesshorizon$beforeMove(int x, int z, CallbackInfo ci) {
        endlesshorizon$x = x;
        endlesshorizon$z = z;
        endlesshorizon$far.liveSquareChanges(x, z, endlesshorizon$radius);
    }

    @Inject(method = "updateLoadDistance", at = @At("HEAD"))
    private void endlesshorizon$beforeResize(int loadDistance, CallbackInfo ci) {
        endlesshorizon$radius = getChunkMapRadius(loadDistance);
        endlesshorizon$far.liveDistanceChanged(loadDistance);
        endlesshorizon$far.liveSquareChanges(endlesshorizon$x, endlesshorizon$z, endlesshorizon$radius);
    }

    @Inject(method = {"unload", "setChunkMapCenter", "updateLoadDistance"}, at = @At("RETURN"))
    private void endlesshorizon$replace(CallbackInfo ci) {
        endlesshorizon$far.liveLeft();
    }
}
