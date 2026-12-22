package pl.holovis.mixin.extra;

import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.EntityAnimationS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pl.holovis.DamageNumbers;

/** Animacja CRIT od serwera = potwierdzony krytyk (Damage Numbers: "Tylko krytyki", kolor krytyka). Tylko odczyt. */
@Mixin(ClientPlayNetworkHandler.class)
public abstract class EntityAnimationMixin {

    @Inject(method = "onEntityAnimation", at = @At("HEAD"))
    private void holovis$crit(EntityAnimationS2CPacket packet, CallbackInfo ci) {
        if (packet.getAnimationId() == EntityAnimationS2CPacket.CRIT) {
            int id = packet.getEntityId();
            net.minecraft.client.MinecraftClient.getInstance().execute(() -> DamageNumbers.markCrit(id));
        }
    }
}
