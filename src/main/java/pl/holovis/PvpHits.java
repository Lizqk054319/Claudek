package pl.holovis;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.MathHelper;
import pl.holovis.gui.Ui;

/**
 * Efekty trafień w PVP (wyłącznie wizualne, nic nie zmienia w walce ani nie wysyła do serwera):
 * <ul>
 *   <li>Hit Marker - krótki znacznik "X" wokół celownika przy trafieniu; przy zabójstwie większy i czerwony.</li>
 *   <li>Combo Counter - liczba trafień z rzędu, zanim sam oberwiesz (element HUD, przesuwany w edytorze L).</li>
 *   <li>Hit Particles - dodatkowe cząsteczki przy trafieniu (tylko u ciebie).</li>
 * </ul>
 * Trafienie liczymy dopiero, gdy cel naprawdę dostał obrażenia (jego licznik zranienia wzrósł po naszym ataku),
 * więc klikanie w czasie nieśmiertelności po ciosie nie nabija combo ani znaczników.
 */
public final class PvpHits {
    private PvpHits() {}

    // oczekujące potwierdzenie trafienia
    private static LivingEntity pending;
    private static long pendingAt;
    private static int pendingHurt;

    // combo
    private static int combo, shownCombo;
    private static long lastComboHit;
    private static int lastSelfHurt;
    private static float pop;            // 0..1 "podskok" liczby przy nowym trafieniu
    private static float comboVis;       // 0..1 widoczność elementu
    private static long lastNs = System.nanoTime();
    private static final long COMBO_TIMEOUT = 3000;

    // hit marker
    private static long hitAt, killAt;

    /** Wołane przy ataku (AttackEntityCallback). */
    public static void onAttack(LivingEntity e) {
        pending = e;
        pendingAt = System.currentTimeMillis();
        pendingHurt = e.hurtTime;
    }

    /** Wołane, gdy cel, którego biliśmy, zginął. */
    public static void onKill() {
        killAt = System.currentTimeMillis();
    }

    public static void tick(MinecraftClient mc) {
        if (mc.player == null) { pending = null; combo = 0; return; }
        long now = System.currentTimeMillis();
        // potwierdzenie: licznik zranienia celu wzrósł po ataku (obrażenia doszły z serwera)
        if (pending != null) {
            if (pending.isRemoved() || now - pendingAt > 600) {
                pending = null;
            } else if (pending.hurtTime > pendingHurt) {
                confirmed(mc, pending, now);
                pending = null;
            } else {
                pendingHurt = pending.hurtTime;
            }
        }
        // combo przerwane: oberwaliśmy albo długo bez trafienia
        int hurt = mc.player.hurtTime;
        if (hurt > lastSelfHurt && combo > 0) combo = 0;
        lastSelfHurt = hurt;
        if (combo > 0 && now - lastComboHit > COMBO_TIMEOUT) combo = 0;
    }

    private static void confirmed(MinecraftClient mc, LivingEntity e, long now) {
        HoloConfig cfg = HoloConfig.get();
        hitAt = now;
        combo++;
        lastComboHit = now;
        if (combo >= 2) { shownCombo = combo; pop = 1f; }
        HitBubbles.spawn(e);
        if (cfg.hitParticles && mc.particleManager != null) {
            int n = 1 + Math.round(MathHelper.clamp(cfg.hpAmount, 0f, 1f) * 3f);
            for (int i = 0; i < n; i++) {
                switch (cfg.hpType) {
                    case 1 -> mc.particleManager.addEmitter(e, ParticleTypes.ENCHANTED_HIT, 2);
                    case 2 -> {
                        mc.particleManager.addEmitter(e, ParticleTypes.CRIT, 2);
                        mc.particleManager.addEmitter(e, ParticleTypes.ENCHANTED_HIT, 2);
                    }
                    default -> mc.particleManager.addEmitter(e, ParticleTypes.CRIT, 2);
                }
            }
        }
    }

    /** Trafienie liczone lokalnie (duch TestBot - obrażenia liczy klient, serwer nic nie wie). */
    public static void localHit(LivingEntity e) {
        confirmed(MinecraftClient.getInstance(), e, System.currentTimeMillis());
    }

    /** Pokaz (test zrzutów): trafienie w podany cel tak, jakby serwer je potwierdził; kill = znacznik zabójstwa. */
    public static void demoHit(LivingEntity e, int comboTo, boolean kill) {
        MinecraftClient mc = MinecraftClient.getInstance();
        long now = System.currentTimeMillis();
        confirmed(mc, e, now);
        combo = shownCombo = comboTo;
        lastComboHit = now;
        if (kill) killAt = now;
    }

    // ------------------------------------------------------------------ Hit Marker
    public static void drawMarker(DrawContext c) {
        HoloConfig cfg = HoloConfig.get();
        if (!cfg.hitMarker || !Crosshair.shouldReplace()) return;
        long now = System.currentTimeMillis();
        long dur = 150 + (long) (450 * MathHelper.clamp(cfg.hmTime, 0f, 1f));
        boolean kill = cfg.hmKill && now - killAt < dur * 2;
        float t = kill ? (now - killAt) / (float) (dur * 2) : (now - hitAt) / (float) dur;
        if (t < 0f || t >= 1f) return;
        float a = 1f - t * t;                                   // szybko widoczny, łagodnie gaśnie
        float cx = c.getScaledWindowWidth() / 2f, cy = c.getScaledWindowHeight() / 2f;
        float size = 0.6f + MathHelper.clamp(cfg.hmSize, 0f, 1f) * 1.2f;
        if (kill) size *= 1.35f;
        float gap = (3.2f + 1.8f * t) * size;                   // ramiona lekko odjeżdżają od środka
        float len = 3.6f * size;
        float w = (kill ? 1.6f : 1.25f) * Math.max(0.8f, size * 0.85f);
        int rgb = kill ? cfg.hmKillColor.rgb() : cfg.hmColor.rgb();
        int col = Gfx.argb(rgb, a), sh = Gfx.argb(0x000000, 0.45f * a);
        float d = 0.70710677f;
        for (int i = 0; i < 4; i++) {
            float sx = (i == 0 || i == 3) ? 1f : -1f, sy = i < 2 ? 1f : -1f;
            float x0 = cx + sx * gap * d, y0 = cy + sy * gap * d, x1 = cx + sx * (gap + len) * d, y1 = cy + sy * (gap + len) * d;
            Ui.line(c, x0, y0 + 0.5f, x1, y1 + 0.5f, w + 0.6f, sh);   // delikatny cień: widoczny na jasnym tle
            Ui.line(c, x0, y0, x1, y1, w, col);
        }
    }

    // ------------------------------------------------------------------ Combo Counter (element HUD)
    public static final int CW = 74, CH = 36;
    private static final int[] SIZE = {CW, CH};

    public static int[] size() { return SIZE; }

    public static boolean visible() {
        return HoloConfig.get().combo && (combo >= 2 || comboVis > 0.02f);
    }

    public static void drawCombo(DrawContext ctx, int x, int y, boolean preview) {
        HoloConfig cfg = HoloConfig.get();
        long ns = System.nanoTime();
        float dt = Math.min(0.1f, (ns - lastNs) / 1e9f);
        lastNs = ns;
        boolean on = preview || combo >= 2;
        comboVis += ((on ? 1f : 0f) - comboVis) * Math.min(1f, dt * (on ? 14f : 5f));
        pop = Math.max(0f, pop - dt * 4f);
        float a = preview ? 1f : comboVis;
        if (a < 0.02f) return;
        int n = preview ? 7 : shownCombo;
        int c1 = cfg.comboColor.rgb();

        Ui.shadow(ctx, x, y, CW, CH, 10, a);
        Ui.rrect(ctx, x, y, CW, CH, 10, Gfx.argb(0x0B0B11, 0.9f * a));
        Ui.rrectV(ctx, x, y, CW, CH, 10, Gfx.argb(c1, 0.16f * a), Gfx.argb(c1, 0.02f * a));
        Ui.outline(ctx, x, y, CW, CH, 10, Gfx.argb(c1, (0.18f + 0.5f * pop) * a));

        // liczba: przy nowym trafieniu "podskakuje" i rozjaśnia się
        String num = Integer.toString(n);
        float s = 1f + 0.22f * pop * pop;
        float nw = Ui.widthF(num, true, Ui.SIZE_BIG);
        ctx.getMatrices().push();
        float ncx = x + 12 + nw / 2f, ncy = y + CH / 2f;
        ctx.getMatrices().translate(ncx, ncy, 0f);
        ctx.getMatrices().scale(s, s, 1f);
        Ui.big(ctx, num, -nw / 2f, -7f, Gfx.argb(Gfx.mix(c1, 0xFFFFFF, 0.35f + 0.5f * pop), a));
        ctx.getMatrices().pop();
        float lx = x + 18 + nw;
        Ui.bold(ctx, "COMBO", lx, y + 9, Gfx.argb(0xF4F2FA, a));
        // pasek czasu do wygaśnięcia combo
        float left = preview ? 0.65f : MathHelper.clamp(1f - (System.currentTimeMillis() - lastComboHit) / (float) COMBO_TIMEOUT, 0f, 1f);
        float bw = CW - (lx - x) - 10;
        Ui.rrect(ctx, lx, y + 23, bw, 3, 1.5f, Gfx.argb(0xFFFFFF, 0.08f * a));
        if (left > 0.01f) Ui.rrect(ctx, lx, y + 23, Math.max(3f, bw * left), 3, 1.5f, Gfx.argb(c1, a));
    }
}
