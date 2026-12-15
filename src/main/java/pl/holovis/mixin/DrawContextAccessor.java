package pl.holovis.mixin;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.VertexConsumerProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Dostęp do bufora wierzchołków DrawContext: interfejs KosaVisuals rysuje własne, zbiorcze czworokąty. */
@Mixin(DrawContext.class)
public interface DrawContextAccessor {
    @Accessor("vertexConsumers")
    VertexConsumerProvider.Immediate holovis$vertexConsumers();
}
