package dev.endlesshorizon.mixin;

import dev.endlesshorizon.EndlessHorizon;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Makes the render distance slider longer, with Infinite as its last step. */
@Mixin(GameOptions.class)
public abstract class GameOptionsMixin {
    @Shadow
    @Final
    private SimpleOption<Integer> viewDistance;

    /** Normally the server's distance is the most you can see. */
    @Inject(method = "getClampedViewDistance", at = @At("HEAD"), cancellable = true)
    private void endlesshorizon$distance(CallbackInfoReturnable<Integer> cir) {
        if (EndlessHorizon.config().enabled) cir.setReturnValue(EndlessHorizon.reach(viewDistance.getValue()));
    }

    @ModifyArg(
            method = "<init>",
            slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=options.renderDistance")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/option/SimpleOption$ValidatingIntSliderCallbacks;<init>(IIZ)V", ordinal = 0),
            index = 1
    )
    private int endlesshorizon$longer(int most) {
        return EndlessHorizon.INFINITE;
    }

    @ModifyArg(
            method = "<init>",
            slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=options.renderDistance")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/option/SimpleOption;<init>(Ljava/lang/String;Lnet/minecraft/client/option/SimpleOption$TooltipFactory;Lnet/minecraft/client/option/SimpleOption$ValueTextGetter;Lnet/minecraft/client/option/SimpleOption$Callbacks;Ljava/lang/Object;Ljava/util/function/Consumer;)V", ordinal = 0),
            index = 2
    )
    private SimpleOption.ValueTextGetter<Integer> endlesshorizon$label(SimpleOption.ValueTextGetter<Integer> normal) {
        return (name, value) -> EndlessHorizon.isInfinite(value) ? GameOptions.getGenericValueText(name, Text.literal("Infinite")) : normal.toString(name, value);
    }
}
