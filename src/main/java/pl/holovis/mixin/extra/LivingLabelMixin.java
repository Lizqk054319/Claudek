package pl.holovis.mixin.extra;

import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import pl.holovis.NickHider;

/** Nick Hider: LivingEntityRenderer ma własne hasLabel (gracze) - też je wyłączamy. */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingLabelMixin {

    @Inject(method = "hasLabel(Lnet/minecraft/entity/LivingEntity;D)Z", at = @At("HEAD"), cancellable = true)
    private void holovis$hideLabel(LivingEntity entity, double squaredDistanceToCamera, CallbackInfoReturnable<Boolean> cir) {
        if (NickHider.hideLabel(entity)) cir.setReturnValue(false);
    }
}
