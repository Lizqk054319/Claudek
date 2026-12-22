package pl.holovis;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.joml.Matrix4f;

import java.util.Optional;

/**
 * Item Info: patrzysz na leżący przedmiot - nad nim pojawia się jego nazwa (w kolorze rzadkości) i liczba sztuk.
 * Tylko przedmiot, na który patrzysz (do 12 bloków, nie przez ściany). Rozmiar w ustawieniach.
 */
public final class ItemInfo {
    private ItemInfo() {}

    private static ItemEntity shown;
    private static float alpha;
    private static long lastNs = System.nanoTime();
    private static final int LIGHT = 15728880;

    public static void render(WorldRenderContext ctx) {
        HoloConfig c = HoloConfig.get();
        long ns = System.nanoTime();
        float dt = Math.min(0.1f, (ns - lastNs) / 1e9f);
        lastNs = ns;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!c.itemInfo || mc.world == null || mc.player == null || mc.options.hudHidden) { shown = null; alpha = 0f; return; }

        float td = ctx.tickCounter().getTickDelta(false);
        Vec3d start = ctx.camera().getPos();
        Vec3d dir = Vec3d.fromPolar(ctx.camera().getPitch(), ctx.camera().getYaw());
        double range = 12.0;
        Vec3d end = start.add(dir.multiply(range));
        // ściana przed przedmiotem zasłania
        HitResult block = mc.world.raycast(new RaycastContext(start, end, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, mc.player));
        double maxD = block.getType() == HitResult.Type.MISS ? range : block.getPos().distanceTo(start) + 0.3;
        ItemEntity best = null;
        double bestD = maxD;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof ItemEntity it) || e.squaredDistanceTo(start) > range * range) continue;
            Optional<Vec3d> hit = it.getBoundingBox().expand(0.25).raycast(start, end);
            if (hit.isEmpty()) continue;
            double d = hit.get().distanceTo(start);
            if (d < bestD) { bestD = d; best = it; }
        }
        if (best != null) shown = best;
        alpha += ((best != null ? 1f : 0f) - alpha) * Math.min(1f, dt * (best != null ? 14f : 8f));
        if (shown == null || shown.isRemoved() || alpha < 0.02f) { if (alpha < 0.02f) shown = null; return; }

        MatrixStack ms = ctx.matrixStack();
        VertexConsumerProvider vcp = ctx.consumers();
        if (ms == null || vcp == null) return;
        ItemStack st = shown.getStack();
        MutableText name = st.getName().copy().formatted(st.getRarity().getFormatting());
        if (st.getCount() > 1) name.append(Text.literal("  ×" + st.getCount()).formatted(Formatting.GRAY));
        TextRenderer tr = mc.textRenderer;
        Vec3d p = shown.getLerpedPos(td);
        float bob = MathHelper.sin((shown.getItemAge() + td) / 10f + shown.uniqueOffset) * 0.1f + 0.1f;
        ms.push();
        ms.translate(p.x - start.x, p.y - start.y + 0.55 + bob, p.z - start.z);
        ms.multiply(ctx.camera().getRotation());
        float s = 0.02f * MathHelper.clamp(c.itemInfoSize, 0.5f, 3f) * (0.85f + 0.15f * alpha);
        ms.scale(s, -s, s);
        Matrix4f m = ms.peek().getPositionMatrix();
        float w = tr.getWidth(name);
        int a = (int) (255 * alpha);
        tr.draw(name, -w / 2f, 0, (a << 24) | 0xFFFFFF, false, m, vcp, TextRenderer.TextLayerType.NORMAL, ((int) (0x66 * alpha) << 24), LIGHT);
        ms.pop();
        if (vcp instanceof VertexConsumerProvider.Immediate imm) imm.draw();
    }
}
