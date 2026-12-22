package pl.holovis.mixin.extra;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.DimensionEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import pl.holovis.HoloConfig;
import pl.holovis.SkyHelper;

/**
 * Custom Sky o każdej porze: bez pomarańczowej łuny wschodu/zachodu, którą gra rysuje na niebie
 * (zasłaniała własne kolory). Gdy włączone "Ciemniej w nocy", zostawiamy łunę jak w zwykłej grze.
 */
@Mixin(DimensionEffects.class)
public abstract class DimensionEffectsMixin {

    @Inject(method = "isSunRisingOrSetting", at = @At("HEAD"), cancellable = true)
    private void holovis$noSunsetGlow(float skyAngle, CallbackInfoReturnable<Boolean> cir) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (SkyHelper.active(mc.world) && !HoloConfig.get().skyDaylight) cir.setReturnValue(false);
    }
}
