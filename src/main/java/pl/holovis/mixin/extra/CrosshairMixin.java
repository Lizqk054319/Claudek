package pl.holovis.mixin.extra;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pl.holovis.Crosshair;
import pl.holovis.HoloConfig;
import pl.holovis.Perf;

/** Własny celownik zamiast domyślnego (gdy moduł Celownik jest włączony). */
@Mixin(InGameHud.class)
public abstract class CrosshairMixin {

    @Inject(method = "renderCrosshair", at = @At("HEAD"), cancellable = true, require = 0)
    private void holovis$crosshair(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        pl.holovis.Hooks.crosshair = true;
        if (!HoloConfig.get().crosshair) return;
        if (Crosshair.shouldReplace()) {
            Perf.run(Perf.CROSSHAIR, () -> Crosshair.draw(context));
            ci.cancel();
        }
    }
}
