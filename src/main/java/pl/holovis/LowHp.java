package pl.holovis;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;
import pl.holovis.gui.Ui;

/** Ostrzeżenie o niskim HP: czerwone, pulsujące krawędzie ekranu, gdy masz mało życia. Kilka prostokątów na klatkę. */
public final class LowHp {
    private LowHp() {}

    private static float shown;

    public static void render(DrawContext c) {
        HoloConfig cfg = HoloConfig.get();
        MinecraftClient mc = MinecraftClient.getInstance();
        float target = 0f;
        if (cfg.lowHp && mc.player != null && !mc.player.isCreative() && !mc.player.isSpectator() && mc.player.isAlive()) {
            float r = mc.player.getHealth() / Math.max(1f, mc.player.getMaxHealth());
            float thr = MathHelper.clamp(cfg.lowHpThreshold, 0.1f, 0.6f);
            if (r <= thr) target = 1f - r / thr * 0.6f;
        }
        shown += (target - shown) * 0.12f;
        if (shown < 0.01f) return;
        float pulse = 0.75f + 0.25f * MathHelper.sin(Util.getMeasuringTimeMs() / 1000f * (2f + 4f * shown));
        int a = (int) (MathHelper.clamp(shown * pulse * cfg.lowHpStrength, 0f, 1f) * 200);
        int col = (a << 24) | (cfg.lowHpColor.rgb() & 0xFFFFFF), none = cfg.lowHpColor.rgb() & 0xFFFFFF;
        int w = c.getScaledWindowWidth(), h = c.getScaledWindowHeight();
        int ev = Math.round(h * 0.22f), eh = Math.round(w * 0.16f);
        Ui.rrectV(c, 0, 0, w, ev, 0, col, none);
        Ui.rrectV(c, 0, h - ev, w, ev, 0, none, col);
        Ui.rrectH(c, 0, 0, eh, h, 0, col, none);
        Ui.rrectH(c, w - eh, 0, eh, h, 0, none, col);
    }
}
