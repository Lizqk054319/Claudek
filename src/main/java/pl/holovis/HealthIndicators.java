package pl.holovis;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.item.ModelTransformationMode;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

/**
 * Health Indicators: życie graczy (i opcjonalnie mobów) nad ich głowami - bez TargetHUD.
 * Tryby: serca (sprite'y z gry: pełne, połówki, puste, złote za absorpcję), pasek z liczbą, sama liczba.
 * Opcja Armor: ikony zbroi nad sercami z paskiem wytrzymałości jak w ekwipunku.
 * Strzałki góra/dół zmieniają wysokość (0-25), komunikat pojawia się nad hotbarem.
 * Rysowane jak nicki nad głowami (zwrócone do kamery, zasłaniane przez bloki) - tylko u ciebie.
 */
public final class HealthIndicators {
    private HealthIndicators() {}

    public static final float MAX_OFFSET = 25f, STEP = 0.5f;
    private static final int LIGHT = 15728880;
    private static final Identifier ROUND = Identifier.of("holovis", "textures/misc/round.png");
    private static final Identifier H_CONTAINER = Identifier.ofVanilla("hud/heart/container"),
            H_FULL = Identifier.ofVanilla("hud/heart/full"), H_HALF = Identifier.ofVanilla("hud/heart/half"),
            H_ABS_FULL = Identifier.ofVanilla("hud/heart/absorbing_full"), H_ABS_HALF = Identifier.ofVanilla("hud/heart/absorbing_half");
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    /** Strzałka w górę / w dół (klawisze z ustawień sterowania). */
    public static void nudge(MinecraftClient mc, boolean up) {
        HoloConfig c = HoloConfig.get();
        float v = MathHelper.clamp(Math.round((c.hiOffset + (up ? STEP : -STEP)) / STEP) * STEP, 0f, MAX_OFFSET);
        c.hiOffset = v;
        HoloConfig.save();
        String val = String.format(java.util.Locale.ROOT, "%.1f", v);
        Text msg = Chat.part(up ? "Podniesiono wskaźnik życia do " : "Obniżono wskaźnik życia do ", Chat.TEXT)
                .append(Chat.part(val, Chat.ACCENT))
                .append(Chat.part(v >= MAX_OFFSET ? "  (maksimum)" : v <= 0f ? "  (minimum)" : "  (maks. 25.0)", Chat.MUTED));
        mc.inGameHud.setOverlayMessage(msg, false);
    }

    private static boolean shows(LivingEntity e, MinecraftClient mc, HoloConfig c) {
        if (e == mc.player || e.isRemoved() || !e.isAlive() || e.isInvisibleTo(mc.player)) return false;
        if (e instanceof ArmorStandEntity) return false;
        return e instanceof PlayerEntity || c.hiMobs;
    }

    public static void render(WorldRenderContext ctx) {
        HoloConfig c = HoloConfig.get();
        if (!c.healthInd) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null || mc.options.hudHidden) return;
        MatrixStack ms = ctx.matrixStack();
        VertexConsumerProvider vcp = ctx.consumers();
        if (ms == null || vcp == null) return;
        Vec3d cam = ctx.camera().getPos();
        Frustum fr = ctx.frustum();
        float td = ctx.tickCounter().getTickDelta(false);
        boolean any = false;
        for (Entity en : mc.world.getEntities()) {
            if (!(en instanceof LivingEntity e) || !shows(e, mc, c)) continue;
            if (e.squaredDistanceTo(cam) > 40 * 40) continue;
            if (fr != null && !fr.isVisible(e.getBoundingBox().expand(0.5, 2.5 + c.hiOffset * 0.1, 0.5))) continue;
            Vec3d p = e.getLerpedPos(td);
            boolean label = e instanceof PlayerEntity || e.hasCustomName();
            float y = e.getHeight() + (label ? 0.78f : 0.35f) + c.hiOffset * 0.1f;
            ms.push();
            ms.translate(p.x - cam.x, p.y - cam.y + y, p.z - cam.z);
            ms.multiply(ctx.camera().getRotation());
            float s = 0.025f * MathHelper.clamp(c.hiSize, 0.4f, 3f);
            ms.scale(s, -s, s);
            draw(ms, vcp, mc, e, c);
            ms.pop();
            any = true;
        }
        if (any && vcp instanceof VertexConsumerProvider.Immediate imm) imm.draw();
    }

    /** Wskaźnik jednej postaci w układzie "pikseli" (x w prawo, y w dół, środek u dołu = 0,0). */
    private static void draw(MatrixStack ms, VertexConsumerProvider vcp, MinecraftClient mc, LivingEntity e, HoloConfig c) {
        float hp = Math.max(0f, e.getHealth()), max = Math.max(1f, e.getMaxHealth()), abs = Math.max(0f, e.getAbsorptionAmount());
        int mode = c.hiMode;
        int hearts = MathHelper.ceil(max / 2f), absHearts = MathHelper.ceil(abs / 2f);
        if (mode == 0 && hearts + absHearts > 40) mode = 1;   // boss z setkami życia: pasek zamiast 100 serc
        float top;   // górna krawędź wskaźnika (do zbroi)
        Matrix4f m = ms.peek().getPositionMatrix();
        if (mode == 0) {
            int total = hearts + absHearts;
            int rows = MathHelper.ceil(total / 10f);
            int rowStep = rows > 2 ? Math.max(3, 10 - (rows - 2)) : 10;
            int perRow = Math.min(10, total);
            float x0 = -(perRow * 8 + 1) / 2f;
            Sprite cont = sprite(mc, H_CONTAINER);
            VertexConsumer v = vcp.getBuffer(RenderLayer.getText(cont.getAtlasId()));
            for (int i = 0; i < total; i++) {
                int row = i / 10, col = i % 10;
                float hx = x0 + col * 8, hy = -9 - row * rowStep;
                blit(v, m, cont, hx, hy, 9, 9, 0xFFFFFFFF);
                Sprite fill = null;
                if (i < hearts) {
                    float h = hp - i * 2f;
                    if (h >= 2f) fill = sprite(mc, H_FULL);
                    else if (h >= 1f) fill = sprite(mc, H_HALF);
                    else if (h > 0.01f) fill = sprite(mc, H_HALF);
                } else {
                    float a = abs - (i - hearts) * 2f;
                    if (a >= 2f) fill = sprite(mc, H_ABS_FULL);
                    else if (a > 0.01f) fill = sprite(mc, H_ABS_HALF);
                }
                if (fill != null) blit(v, m, fill, hx, hy, 9, 9, 0xFFFFFFFF);
            }
            top = -9 - (rows - 1) * rowStep - 2;
        } else if (mode == 1) {
            // pasek z zaokrąglonymi końcami + liczba po prawej (jak na zrzucie)
            TextRenderer tr = mc.textRenderer;
            String num = fmt(hp + abs);
            float bw = 40, bh = 5, gap = 3, tw = tr.getWidth(num);
            float x0 = -(bw + gap + tw) / 2f, by = -8;
            float ratio = MathHelper.clamp(hp / max, 0f, 1f);
            int col = hpColor(ratio);
            VertexConsumer v = vcp.getBuffer(RenderLayer.getText(ROUND));
            pill(v, m, x0 - 1, by - 1, bw + 2, bh + 2, 0xB0000000);
            pill(v, m, x0, by, bw, bh, 0x40FFFFFF);
            if (ratio > 0.01f) pill(v, m, x0, by, Math.max(bh, bw * ratio), bh, 0xFF000000 | col);
            if (abs > 0.05f) {
                float aw = Math.min(bw, bw * abs / max);
                pill(v, m, x0, by + bh - 2, Math.max(2, aw), 2, 0xFFFFC83D);
            }
            tr.draw(num, x0 + bw + gap, by - 1.5f, 0xFFFFFFFF, true, m, vcp, TextRenderer.TextLayerType.NORMAL, 0, LIGHT);
            top = by - 3;
        } else {
            TextRenderer tr = mc.textRenderer;
            String txt = fmt(hp + abs) + " / " + fmt(max);
            float x0 = -tr.getWidth(txt) / 2f;
            tr.draw(txt, x0, -9, 0xFFFF5555, true, m, vcp, TextRenderer.TextLayerType.NORMAL, 0, LIGHT);
            top = -11;
        }
        if (c.hiArmor) armor(ms, vcp, mc, e, top);
    }

    /** Zbroja nad wskaźnikiem: ikony części i pasek wytrzymałości pod każdą (jak w ekwipunku). */
    private static void armor(MatrixStack ms, VertexConsumerProvider vcp, MinecraftClient mc, LivingEntity e, float bottom) {
        int n = 0;
        for (EquipmentSlot s : ARMOR) if (!e.getEquippedStack(s).isEmpty()) n++;
        if (n == 0) return;
        float x = -(n * 16 + (n - 1) * 2) / 2f, y = bottom - 21;
        for (EquipmentSlot s : ARMOR) {
            ItemStack st = e.getEquippedStack(s);
            if (st.isEmpty()) continue;
            ms.push();
            ms.translate(x + 8, y + 8, 0f);
            ms.scale(16f, -16f, 0.01f);   // płasko: ikona jak w ekwipunku, bez wychodzenia przed inne elementy
            mc.getItemRenderer().renderItem(st, ModelTransformationMode.GUI, LIGHT, OverlayTexture.DEFAULT_UV, ms, vcp, mc.world, 0);
            ms.pop();
            if (st.isItemBarVisible()) {
                Matrix4f m = ms.peek().getPositionMatrix();
                VertexConsumer v = vcp.getBuffer(RenderLayer.getTextBackground());
                // pod ikoną (bez nachodzenia na przedmiot); ta sama głębokość - kolejność rysowania decyduje
                rect(v, m, x + 1.5f, y + 17, 13, 2, 0xFF000000, 0f);
                rect(v, m, x + 1.5f, y + 17, Math.max(1, st.getItemBarStep()), 1, 0xFF000000 | st.getItemBarColor(), 0f);
            }
            x += 18;
        }
    }

    // ------------------------------------------------------------------ pomocnicze
    private static String fmt(float v) {
        int t = Math.round(v * 10f);
        return (t / 10) + "." + Math.abs(t % 10);
    }

    private static int hpColor(float r) {
        if (r > 0.5f) return Gfx.mix(0xFFD43B, 0x5CE07A, (r - 0.5f) * 2f);
        return Gfx.mix(0xFF4D5E, 0xFFD43B, r * 2f);
    }

    private static Sprite sprite(MinecraftClient mc, Identifier id) {
        return mc.getGuiAtlasManager().getSprite(id);
    }

    private static void blit(VertexConsumer v, Matrix4f m, Sprite sp, float x, float y, float w, float h, int argb) {
        quad(v, m, x, y, x + w, y + h, sp.getMinU(), sp.getMinV(), sp.getMaxU(), sp.getMaxV(), argb, 0f);
    }

    private static void quad(VertexConsumer v, Matrix4f m, float x0, float y0, float x1, float y1,
                             float u0, float v0, float u1, float v1, int argb, float z) {
        v.vertex(m, x0, y0, z).color(argb).texture(u0, v0).light(LIGHT);
        v.vertex(m, x0, y1, z).color(argb).texture(u0, v1).light(LIGHT);
        v.vertex(m, x1, y1, z).color(argb).texture(u1, v1).light(LIGHT);
        v.vertex(m, x1, y0, z).color(argb).texture(u1, v0).light(LIGHT);
    }

    /** Pasek z zaokrąglonymi końcami (3 części z okrągłej tekstury). */
    private static void pill(VertexConsumer v, Matrix4f m, float x, float y, float w, float h, int argb) {
        float r = h / 2f;
        if (w < h) w = h;
        quad(v, m, x, y, x + r, y + h, 0f, 0f, 0.5f, 1f, argb, 0f);
        quad(v, m, x + r, y, x + w - r, y + h, 0.5f, 0f, 0.5f, 1f, argb, 0f);
        quad(v, m, x + w - r, y, x + w, y + h, 0.5f, 0f, 1f, 1f, argb, 0f);
    }

    private static void rect(VertexConsumer v, Matrix4f m, float x, float y, float w, float h, int argb, float z) {
        v.vertex(m, x, y, z).color(argb).light(LIGHT);
        v.vertex(m, x, y + h, z).color(argb).light(LIGHT);
        v.vertex(m, x + w, y + h, z).color(argb).light(LIGHT);
        v.vertex(m, x + w, y, z).color(argb).light(LIGHT);
    }
}
