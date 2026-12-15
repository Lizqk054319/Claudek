package pl.holovis;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import pl.holovis.gui.Ui;

import java.util.ArrayDeque;

/** Keystrokes: klawisze W A S D, przyciski myszy z CPS i spacja, podświetlane przy wciśnięciu. */
public final class Keystrokes {
    private Keystrokes() {}

    private static final int K = 22, G = 3, W = K * 3 + G * 2;
    private static final ArrayDeque<Long> left = new ArrayDeque<>(), right = new ArrayDeque<>();
    private static boolean wasL, wasR;
    private static final float[] anim = new float[7];
    private static long lastNs = System.nanoTime();

    public static int[] size() { return new int[]{W, K * 2 + G * 2 + 20 + G + 12}; }

    private static int cps(ArrayDeque<Long> q, long now) {
        while (!q.isEmpty() && now - q.peekFirst() > 1000) q.pollFirst();
        return q.size();
    }

    public static void draw(DrawContext c, int x, int y, boolean preview) {
        MinecraftClient mc = MinecraftClient.getInstance();
        HoloConfig cfg = HoloConfig.get();
        long now = System.currentTimeMillis();
        long ns = System.nanoTime();
        float dt = Math.min(0.1f, (ns - lastNs) / 1e9f);
        lastNs = ns;
        boolean l = mc.options.attackKey.isPressed(), r = mc.options.useKey.isPressed();
        if (l && !wasL) left.addLast(now);
        if (r && !wasR) right.addLast(now);
        wasL = l;
        wasR = r;
        KeyBinding[] keys = {mc.options.forwardKey, mc.options.leftKey, mc.options.backKey, mc.options.rightKey};
        boolean[] down = {keys[0].isPressed(), keys[1].isPressed(), keys[2].isPressed(), keys[3].isPressed(), l, r, mc.options.jumpKey.isPressed()};
        if (preview) down = new boolean[]{true, false, false, false, true, false, false};
        for (int i = 0; i < 7; i++) anim[i] += ((down[i] ? 1f : 0f) - anim[i]) * Math.min(1f, dt * 22f);
        int acc = cfg.ksColor.rgb();

        key(c, x + K + G, y, K, K, "W", null, anim[0], acc);
        key(c, x, y + K + G, K, K, "A", null, anim[1], acc);
        key(c, x + K + G, y + K + G, K, K, "S", null, anim[2], acc);
        key(c, x + 2 * (K + G), y + K + G, K, K, "D", null, anim[3], acc);
        int my = y + 2 * (K + G), mw = (W - G) / 2;
        key(c, x, my, mw, 20, "LPM", (preview ? 9 : cps(left, now)) + " CPS", anim[4], acc);
        key(c, x + mw + G, my, W - mw - G, 20, "PPM", (preview ? 0 : cps(right, now)) + " CPS", anim[5], acc);
        int sy = my + 20 + G;
        Ui.rrect(c, x, sy, W, 12, 5, 0xC80B0B11);
        if (anim[6] > 0.01f) Ui.rrect(c, x, sy, W, 12, 5, Gfx.argb(acc, 0.85f * anim[6]));
        Ui.rrect(c, x + W / 2f - 12, sy + 5.25f, 24, 1.5f, 0.75f, anim[6] > 0.5f ? 0xFFFFFFFF : 0x99FFFFFF);
    }

    private static void key(DrawContext c, float x, float y, float w, float h, String label, String sub, float a, int acc) {
        Ui.rrect(c, x, y, w, h, 6, 0xC80B0B11);
        if (a > 0.01f) Ui.rrect(c, x, y, w, h, 6, Gfx.argb(acc, 0.85f * a));
        Ui.outline(c, x, y, w, h, 6, Gfx.argb(a > 0.5f ? 0xFFFFFF : 0xFFFFFF, 0.06f + 0.2f * a));
        int tc = Gfx.mix(0xD8D6E4, 0xFFFFFF, a) | 0xFF000000;
        if (sub == null) {
            Ui.bold(c, label, x + (w - Ui.widthBold(label)) / 2f, y + (h - 9) / 2f + 0.5f, tc);
        } else {
            Ui.bold(c, label, x + (w - Ui.widthBold(label)) / 2f, y + 2.5f, tc);
            float sw = Ui.widthF(sub, false, 7f);
            pl.holovis.gui.Ui.small(c, sub, x + (w - sw) / 2f, y + 11.5f, Gfx.argb(0xFFFFFF, 0.65f + 0.35f * a));
        }
    }
}
