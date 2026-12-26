package dev.endlesshorizon.mixin;

import dev.endlesshorizon.far.FarChunks;
import dev.endlesshorizon.far.SavedChunkReader;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerChunkLoadingManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

@Mixin(ServerChunkLoadingManager.class)
public abstract class ServerChunkLoadingManagerMixin implements SavedChunkReader {
    @Shadow
    @Final
    ServerWorld world;

    @Shadow
    private CompletableFuture<Optional<NbtCompound>> getUpdatedChunkNbt(ChunkPos pos) {
        throw new AssertionError();
    }

    @Override
    public CompletableFuture<Optional<NbtCompound>> endlesshorizon$read(ChunkPos pos) {
        return getUpdatedChunkNbt(pos);
    }

    @Shadow
    private boolean save(Chunk chunk) {
        throw new AssertionError();
    }

    @Override
    public void endlesshorizon$save(Chunk chunk) {
        save(chunk);
    }

    @Inject(method = "save(Lnet/minecraft/world/chunk/Chunk;)Z", at = @At("RETURN"))
    private void endlesshorizon$saved(Chunk chunk, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && chunk instanceof WorldChunk) FarChunks.onWritten(world.getRegistryKey(), chunk.getPos());
    }
}
