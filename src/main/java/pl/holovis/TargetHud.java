package pl.holovis;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import pl.holovis.gui.Ui;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * TargetHud: karta celu (głowa, nick, odległość, serca, pasek życia, zbroja i broń).
 * Zostaje widoczna po uderzeniu, nawet gdy się odwrócisz. Opcja Track player: karta wisi nad graczem.
 */
public final class TargetHud {
    private TargetHud() {}

    public static final int W = 176;
    private static final long LOOK_MS = 2500, HIT_MS = 10000;

    private static LivingEntity target, lastDrawn;
    private static long lastSeen, lastHit;
    private static float appear = 0f, shown = 0f, trail = 0f;
    private static long lastNs = System.nanoTime();

    // Track player: pozycja głowy celu na ekranie (współrzędne GUI), liczona przy renderze świata
    private static float trackX, trackY;
    private static long trackFrame;

    public static void tick(MinecraftClient mc) {
        if (!HoloConfig.get().targetHud || mc.player == null) { target = null; return; }
        HitResult hr = mc.crosshairTarget;
        if (hr instanceof EntityHitResult ehr && ehr.getEntity() instanceof PlayerEntity p && p != mc.player) {
            if (p != target) lastHit = 0;
            target = p;
            lastSeen = System.currentTimeMillis();
        }
    }

    /** Po uderzeniu gracza HUD zostaje przez 10 s, także gdy już na niego nie patrzymy (np. odlot elytrą). */
    public static void notifyAttack(LivingEntity e) {
        if (e instanceof PlayerEntity) {
            target = e;
            long now = System.currentTimeMillis();
            lastSeen = now;
            lastHit = now;
        }
    }

    private static LivingEntity current() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!HoloConfig.get().targetHud || target == null || target.isRemoved() || mc.player == null) return null;
        if (target.getWorld() != mc.player.getWorld()) return null;
        long now = System.currentTimeMillis();
        boolean looked = now - lastSeen <= LOOK_MS;
        boolean fighting = now - lastHit <= HIT_MS && target.squaredDistanceTo(mc.player) < 64 * 64;
        if (!looked && !fighting) return null;
        return target;
    }

    /** Aktualny cel (do Target ESP) albo null. */
    public static LivingEntity currentTarget() { return current(); }

    public static boolean visible() { return current() != null || appear > 0.02f; }

    public static int[] size() { return new int[]{W, HoloConfig.get().targetArmor ? 74 : 46}; }

    private static String fmt(float v) { return String.format(Locale.ROOT, "%.1f", v).replace('.', ','); }

    // ------------------------------------------------------------------ Track player
    /** Wywoływane po renderze encji: rzutuje punkt nad głową celu na ekran. */
    public static void project(WorldRenderContext ctx) {
        HoloConfig cfg = HoloConfig.get();
        if (!cfg.targetHud || !cfg.tgTrack) return;
        LivingEntity t = current();
        if (t == null) t = appear > 0.04f ? lastDrawn : null;
        if (t == null) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        Vec3d cam = ctx.camera().getPos();
        Vec3d lp = t.getLerpedPos(ctx.tickCounter().getTickDelta(false));
        Vector4f v = new Vector4f((float) (lp.x - cam.x), (float) (lp.y - cam.y + t.getHeight() + 0.45f), (float) (lp.z - cam.z), 1f);
        Matrix4f view = ctx.positionMatrix(), proj = ctx.projectionMatrix();
        if (view != null) view.transform(v);
        if (proj != null) proj.transform(v);
        if (v.w <= 0.05f) return;   // za kamerą
        float nx = v.x / v.w, ny = v.y / v.w;
        if (Math.abs(nx) > 1.4f || Math.abs(ny) > 1.4f) return;
        trackX = (nx * 0.5f + 0.5f) * mc.getWindow().getScaledWidth();
        trackY = (0.5f - ny * 0.5f) * mc.getWindow().getScaledHeight();
        trackFrame = System.nanoTime();
    }

    /** Pozycja karty przy śledzeniu gracza (lewy górny róg) albo null, gdy cel jest poza ekranem. */
    public static int[] trackedPos(int w, int h, int sw, int sh) {
        if (!HoloConfig.get().tgTrack || System.nanoTime() - trackFrame > 150_000_000L) return null;
        int x = MathHelper.clamp(Math.round(trackX - w / 2f), 0, Math.max(0, sw - w));
        int y = MathHelper.clamp(Math.round(trackY - h), 0, Math.max(0, sh - h));
        return new int[]{x, y};
    }

    // ------------------------------------------------------------------ rysowanie
    private static List<ItemStack> gear(LivingEntity e) {
        List<ItemStack> l = new ArrayList<>();
        if (!e.getMainHandStack().isEmpty()) l.add(e.getMainHandStack());
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (EquipmentSlot s : slots) {
            ItemStack st = e.getEquippedStack(s);
            if (!st.isEmpty()) l.add(st);
        }
        if (!e.getOffHandStack().isEmpty()) l.add(e.getOffHandStack());
        return l;
    }

    private static int hpColor(float r) {
        // czerwony -> bursztynowy -> zielony
        if (r < 0.5f) return Gfx.mix(0xFF4D5E, 0xFFB547, r * 2f);
        return Gfx.mix(0xFFB547, 0x4ADE80, (r - 0.5f) * 2f);
    }

    /** preview = true w edytorze HUD (atrapa gracza). */
    public static void draw(DrawContext ctx, int x, int y, boolean preview) {
        MinecraftClient mc = MinecraftClient.getInstance();
        HoloConfig cfg = HoloConfig.get();
        TextRenderer tr = mc.textRenderer;

        long ns = System.nanoTime();
        float dt = Math.min(0.1f, (ns - lastNs) / 1_000_000_000f);
        lastNs = ns;

        LivingEntity t = preview ? null : current();
        float goal = (preview || t != null) ? 1f : 0f;
        appear += (goal - appear) * Math.min(1f, dt * 12f);
        if (preview) appear = 1f;
        if (appear < 0.03f) return;

        float hp, max, dist;
        String name;
        List<ItemStack> items;
        LivingEntity drawn;
        if (t != null || (!preview && lastDrawn != null)) {
            drawn = t != null ? t : lastDrawn;
            hp = Math.max(0f, drawn.getHealth());
            max = Math.max(1f, drawn.getMaxHealth());
            name = drawn.getName().getString();
            items = gear(drawn);
            dist = mc.player == null ? 0f : mc.player.distanceTo(drawn);
        } else if (preview) {
            drawn = mc.player;
            hp = 13f; max = 20f; name = "Przeciwnik"; dist = 3.4f;
            items = List.of(new ItemStack(Items.DIAMOND_SWORD), new ItemStack(Items.DIAMOND_HELMET),
                    new ItemStack(Items.DIAMOND_CHESTPLATE), new ItemStack(Items.IRON_LEGGINGS), new ItemStack(Items.DIAMOND_BOOTS));
        } else {
            return;
        }
        if (preview || (t != null && t != lastDrawn)) { shown = hp; trail = hp; }
        if (t != null) lastDrawn = t;
        shown += (hp - shown) * Math.min(1f, dt * 10f);
        if (hp >= trail) trail = hp; else trail = Math.max(hp, trail - dt * max * 0.35f);

        float a = appear;
        float e = 1f - (1f - a) * (1f - a);
        int H = size()[1];
        float yy = y + (1f - e) * 6f;
        int c1 = cfg.tgColor.rgb();
        int c2 = cfg.tgGradient ? cfg.tgColor2.rgb() : c1;

        // karta: cień, ciemne szkło, delikatny obrys, poświata koloru akcentu u góry
        Ui.shadow(ctx, x, yy, W, H, 10, a);
        Ui.rrect(ctx, x, yy, W, H, 10, Gfx.argb(0x0B0B11, 0.90f * a));
        Ui.rrectV(ctx, x, yy, W, 18, 10, Gfx.argb(c1, 0.10f * a), Gfx.argb(c1, 0f));
        Ui.outline(ctx, x, yy, W, H, 10, Gfx.argb(0xFFFFFF, 0.08f * a));

        // awatar: kafelek w kolorze akcentu, głowa skina, czerwone mignięcie przy obrażeniach
        float ax = x + 8, ay = yy + 8, as = 34;
        Ui.rrectV(ctx, ax, ay, as, as, 8, Gfx.argb(c1, 0.35f * a), Gfx.argb(c2, 0.20f * a));
        int hs = 28, hx = Math.round(ax + 3), hy = Math.round(ay + 3);
        if (drawn instanceof AbstractClientPlayerEntity pl && a > 0.4f) {
            PlayerSkinDrawer.draw(ctx, pl.getSkinTextures(), hx, hy, hs);
        } else {
            Ui.rrect(ctx, hx, hy, hs, hs, 5, Gfx.argb(0x2A2A38, a));
        }
        if (drawn != null && drawn.hurtTime > 0 && !preview) {
            ctx.fill(hx, hy, hx + hs, hy + hs, Gfx.argb(0xFF3B4D, 0.5f * drawn.hurtTime / 10f * a));
        }

        float rx = ax + as + 9, rr = x + W - 9;

        // przewaga życia: pigułka po prawej
        float pillW = 0;
        if (!preview && mc.player != null && drawn != mc.player || preview) {
            float diff = preview ? 2.5f : (mc.player.getHealth() - hp) / 2f;
            int col = diff > 0.05f ? 0x4ADE80 : (diff < -0.05f ? 0xFF4D5E : 0xA9A6BD);
            String d = (diff > 0.05f ? "+" : "") + fmt(diff);
            pillW = Ui.width(d) + 20;
            float px = rr - pillW, py = yy + 8;
            Ui.rrect(ctx, px, py, pillW, 13, 6.5f, Gfx.argb(col, 0.16f * a));
            Ui.icon(ctx, Ui.icon("heart"), px + 5, py + 3, 7, Gfx.argb(col, a));
            Ui.text(ctx, d, px + 14, py + 2.5f, Gfx.argb(col, a));
        }

        // nick
        Ui.bold(ctx, Ui.trim(name, Math.max(20, Math.round(rr - rx - pillW - 6)), true), rx, yy + 9, Gfx.argb(0xF4F2FA, a));

        // życie i odległość
        float ratio = MathHelper.clamp(shown / max, 0f, 1f);
        int hcol = hpColor(ratio);
        String hpS = cfg.targetHearts ? fmt(shown / 2f) : fmt(shown) + " HP";
        float ly = yy + 23;
        if (cfg.targetHearts) Ui.icon(ctx, Ui.icon("heart"), rx, ly + 1, 7, Gfx.argb(hcol, a));
        float tx = rx + (cfg.targetHearts ? 10 : 0);
        Ui.text(ctx, hpS, tx, ly, Gfx.argb(0xF4F2FA, a));
        float dx = tx + Ui.width(hpS) + 6;
        Ui.circle(ctx, dx, ly + 4.5f, 1.1f, Gfx.argb(0x6E6A85, a));
        Ui.text(ctx, String.format(Locale.ROOT, "%.1f m", dist).replace('.', ','), dx + 5, ly, Gfx.argb(0x8B88A3, a));

        // pasek życia: tor, ślad ostatnich obrażeń, wypełnienie w kolorze stanu zdrowia
        float bx = rx, by = yy + 35, bw = rr - rx, bh = 4.5f;
        Ui.rrect(ctx, bx, by, bw, bh, bh / 2, Gfx.argb(0xFFFFFF, 0.08f * a));
        float trr = MathHelper.clamp(trail / max, 0f, 1f);
        if (trr > ratio + 0.005f) Ui.rrect(ctx, bx, by, Math.max(bh, bw * trr), bh, bh / 2, Gfx.argb(0xFFFFFF, 0.45f * a));
        if (ratio > 0.001f) {
            float fw = Math.max(bh, bw * ratio);
            Ui.rrectH(ctx, bx, by, fw, bh, bh / 2, Gfx.argb(Gfx.mix(hcol, 0xFFFFFF, 0.1f), a), Gfx.argb(hcol, a));
            Ui.circle(ctx, bx + fw - bh / 2, by + bh / 2, bh * 0.9f, Gfx.argb(hcol, 0.25f * a));
        }

        // broń i zbroja z paskiem wytrzymałości
        if (cfg.targetArmor) {
            float iy = yy + 49;
            Ui.rrect(ctx, x + 8, iy - 3, W - 16, 0.5f, 0, Gfx.argb(0xFFFFFF, 0.06f * a));
            if (items.isEmpty()) {
                Ui.text(ctx, "Brak zbroi", x + 10, iy + 4, Gfx.argb(0x6E6A85, a));
            } else {
                float ix = x + 8;
                for (ItemStack st : items) {
                    if (ix + 18 > x + W - 6) break;
                    Ui.rrect(ctx, ix, iy, 20, 20, 5, Gfx.argb(0xFFFFFF, 0.05f * a));
                    if (a > 0.6f) ctx.drawItem(st, Math.round(ix + 2), Math.round(iy + 2));
                    if (st.isDamageable() && st.getMaxDamage() > 0) {
                        float dr = 1f - st.getDamage() / (float) st.getMaxDamage();
                        Ui.rrect(ctx, ix + 3, iy + 17.5f, 14, 1.5f, 0.75f, Gfx.argb(0x000000, 0.5f * a));
                        Ui.rrect(ctx, ix + 3, iy + 17.5f, 14 * dr, 1.5f, 0.75f, Gfx.argb(hpColor(dr), a));
                    }
                    ix += 23;
                }
            }
        }
    }
}
