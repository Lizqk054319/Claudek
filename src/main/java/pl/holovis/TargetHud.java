package pl.holovis;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import pl.holovis.gui.Ui;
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

    public static final int W = 180;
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

    private static final int[] SIZE_ARMOR = {W, 82}, SIZE_PLAIN = {W, 56};
    public static int[] size() { return HoloConfig.get().targetArmor ? SIZE_ARMOR : SIZE_PLAIN; }

    /** Liczba z jednym miejscem po przecinku ("13,5") - bez String.format w każdej klatce. */
    private static String fmt(float v) {
        int t = Math.round(Math.abs(v) * 10f);
        return (v < 0 && t != 0 ? "-" : "") + (t / 10) + "," + (t % 10);
    }

    // podpisy liczone tylko przy zmianie wartości (mniej śmieci w pamięci co klatkę)
    private static int hpKey = Integer.MIN_VALUE, distKey = Integer.MIN_VALUE;
    private static String hpStr = "", distStr = "";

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
    private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final List<ItemStack> GEAR = new ArrayList<>(6);

    /** Broń, zbroja i druga ręka (lista używana ponownie - bez nowych obiektów w każdej klatce). */
    private static List<ItemStack> gear(LivingEntity e) {
        GEAR.clear();
        if (!e.getMainHandStack().isEmpty()) GEAR.add(e.getMainHandStack());
        for (EquipmentSlot s : ARMOR_SLOTS) {
            ItemStack st = e.getEquippedStack(s);
            if (!st.isEmpty()) GEAR.add(st);
        }
        if (!e.getOffHandStack().isEmpty()) GEAR.add(e.getOffHandStack());
        return GEAR;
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
        int c2 = cfg.tgGradient ? cfg.tgColor2.rgb() : Gfx.mix(c1, 0x000000, 0.3f);

        // karta: cień, ciemne szkło, delikatna poświata akcentu u góry, cienki obrys
        Ui.shadow(ctx, x, yy, W, H, 12, a);
        Ui.rrect(ctx, x, yy, W, H, 12, Gfx.argb(0x0B0B11, 0.92f * a));
        Ui.rrectV(ctx, x, yy, W, 26, 12, Gfx.argb(c1, 0.12f * a), Gfx.argb(c1, 0f));
        Ui.outline(ctx, x, yy, W, H, 12, Gfx.argb(0xFFFFFF, 0.07f * a));

        // awatar: kafelek z gradientem akcentu i głowa skina; przy obrażeniach czerwony błysk
        float ax = x + 8, ay = yy + 8, as = 40;
        Ui.rrectV(ctx, ax, ay, as, as, 10, Gfx.argb(c1, 0.55f * a), Gfx.argb(c2, 0.35f * a));
        Ui.outline(ctx, ax, ay, as, as, 10, Gfx.argb(0xFFFFFF, 0.10f * a));
        int hs = 32, hx = Math.round(ax + 4), hy = Math.round(ay + 4);
        if (drawn instanceof AbstractClientPlayerEntity pl && a > 0.4f) {
            PlayerSkinDrawer.draw(ctx, pl.getSkinTextures(), hx, hy, hs);
        } else {
            Ui.rrect(ctx, hx, hy, hs, hs, 6, Gfx.argb(0x2A2A38, a));
        }
        if (drawn != null && drawn.hurtTime > 0 && !preview) {
            Ui.rrect(ctx, ax, ay, as, as, 10, Gfx.argb(0xFF3B4D, 0.45f * drawn.hurtTime / 10f * a));
        }

        float rx = ax + as + 10, rr = x + W - 10;
        float ratio = MathHelper.clamp(shown / max, 0f, 1f);
        int hcol = hpColor(ratio);

        // życie po prawej stronie nicku: duża liczba w kolorze stanu zdrowia
        float hpVal = cfg.targetHearts ? shown / 2f : shown;
        int hk = Math.round(hpVal * 10f);
        if (hk != hpKey) { hpKey = hk; hpStr = fmt(hpVal); }
        float hpW = Ui.widthBold(hpStr);
        float unitW = cfg.targetHearts ? 10f : Ui.widthF(" HP", false, 7f);
        float hpX = rr - hpW - unitW;
        Ui.bold(ctx, hpStr, hpX, yy + 10, Gfx.argb(hcol, a));
        if (cfg.targetHearts) Ui.icon(ctx, Ui.icon("heart"), rr - 8, yy + 11.5f, 8, Gfx.argb(hcol, a));
        else Ui.small(ctx, " HP", rr - unitW, yy + 12, Gfx.argb(0x8B88A3, a));

        // nick i odległość
        Ui.bold(ctx, Ui.trim(name, Math.max(20, Math.round(hpX - rx - 6)), true), rx, yy + 10, Gfx.argb(0xF4F2FA, a));
        int dk = Math.round(dist * 10f);
        if (dk != distKey) { distKey = dk; distStr = fmt(dist) + " m"; }
        Ui.small(ctx, distStr, rx, yy + 24, Gfx.argb(0x8B88A3, a));
        float abs = drawn == null ? 0f : drawn.getAbsorptionAmount();
        if (abs > 0.05f) {
            String ab = "+" + fmt(cfg.targetHearts ? abs / 2f : abs);
            float abx = rx + Ui.widthF(distStr, false, 7f) + 8;
            Ui.circle(ctx, abx - 4, yy + 27.5f, 1f, Gfx.argb(0x6E6A85, a));
            Ui.small(ctx, ab, abx, yy + 24, Gfx.argb(0xFFC83D, a));
        }

        // pasek życia: tor, ślad ostatnich obrażeń, wypełnienie, pochłanianie (złote), podział co serce
        float bx = rx, by = yy + 37, bw = rr - rx, bh = 6f;
        Ui.rrect(ctx, bx, by, bw, bh, bh / 2, Gfx.argb(0xFFFFFF, 0.08f * a));
        float trr = MathHelper.clamp(trail / max, 0f, 1f);
        if (trr > ratio + 0.005f) Ui.rrect(ctx, bx, by, Math.max(bh, bw * trr), bh, bh / 2, Gfx.argb(Gfx.mix(hcol, 0xFFFFFF, 0.6f), 0.45f * a));
        float fw = bw * ratio;
        if (ratio > 0.001f) {
            fw = Math.max(bh, fw);
            Ui.rrectH(ctx, bx, by, fw, bh, bh / 2, Gfx.argb(Gfx.mix(hcol, 0xFFFFFF, 0.15f), a), Gfx.argb(hcol, a));
        }
        if (abs > 0.05f) {
            float aw = Math.min(bw - Math.min(fw, bw), bw * abs / max);
            if (aw > 1f) Ui.rrect(ctx, bx + fw - bh / 2, by, aw + bh / 2, bh, bh / 2, Gfx.argb(0xFFC83D, 0.9f * a));
        }
        int segs = Math.round(max / 2f);
        if (segs > 1 && segs <= 20) {
            float sw = bw / segs;
            for (int i = 1; i < segs; i++) Ui.rrect(ctx, bx + i * sw - 0.5f, by, 1f, bh, 0, Gfx.argb(0x0B0B11, 0.55f * a));
        }

        // broń i zbroja z paskiem wytrzymałości
        if (cfg.targetArmor) {
            float iy = yy + 56;
            Ui.rrect(ctx, x + 10, iy - 4, W - 20, 1, 0, Gfx.argb(0xFFFFFF, 0.05f * a));
            if (items.isEmpty()) {
                Ui.small(ctx, "Brak zbroi i broni", x + 12, iy + 6, Gfx.argb(0x6E6A85, a));
            } else {
                float ix = x + 8;
                for (ItemStack st : items) {
                    if (ix + 20 > x + W - 6) break;
                    Ui.rrect(ctx, ix, iy, 22, 22, 6, Gfx.argb(0xFFFFFF, 0.045f * a));
                    if (a > 0.6f) ctx.drawItem(st, Math.round(ix + 3), Math.round(iy + 2));
                    if (st.isDamageable() && st.getMaxDamage() > 0) {
                        float dr = 1f - st.getDamage() / (float) st.getMaxDamage();
                        Ui.rrect(ctx, ix + 4, iy + 19, 14, 1.5f, 0.75f, Gfx.argb(0x000000, 0.5f * a));
                        Ui.rrect(ctx, ix + 4, iy + 19, Math.max(1.5f, 14 * dr), 1.5f, 0.75f, Gfx.argb(hpColor(dr), a));
                    }
                    ix += 25;
                }
            }
        }
    }
}
