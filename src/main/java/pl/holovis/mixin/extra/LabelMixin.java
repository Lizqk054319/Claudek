package pl.holovis.mixin.extra;

import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import pl.holovis.NickHider;

/** Nick Hider: bez nicków nad głowami innych graczy. */
@Mixin(EntityRenderer.class)
public abstract class LabelMixin {

    @Inject(method = "hasLabel", at = @At("HEAD"), cancellable = true)
    private void holovis$hideLabel(Entity entity, double squaredDistanceToCamera, CallbackInfoReturnable<Boolean> cir) {
        if (NickHider.hideLabel(entity)) cir.setReturnValue(false);
    }
}
