package pl.holovis.mixin.extra;

import net.minecraft.text.TextVisitFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import pl.holovis.NickHider;

/** Nick Hider: każdy rysowany tekst przechodzi tędy - tu podmieniamy twój nick (tylko na twoim ekranie). */
@Mixin(TextVisitFactory.class)
public abstract class TextVisitFactoryMixin {

    @ModifyVariable(method = "visitFormatted(Ljava/lang/String;ILnet/minecraft/text/Style;Lnet/minecraft/text/Style;Lnet/minecraft/text/CharacterVisitor;)Z",
            at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static String holovis$nick(String text) {
        return NickHider.filter(text);
    }
}
