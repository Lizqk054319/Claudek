package pl.holovis;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.Perspective;
import pl.holovis.gui.Ui;

/** Własny celownik: krzyżyk, kropka, krzyżyk z kropką albo okrąg; kolor, rozmiar, grubość, przerwa, obrys. */
public final class Crosshair {
    private Crosshair() {}

    /** Celownik pokazujemy tam, gdzie gra pokazałaby swój (pierwsza osoba, bez ekranu debugowania). */
    public static boolean shouldReplace() {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc.options.getPerspective() == Perspective.FIRST_PERSON && !mc.getDebugHud().shouldShowDebugHud();
    }

    public static void draw(DrawContext c) {
        HoloConfig cfg = HoloConfig.get();
        float cx = c.getScaledWindowWidth() / 2f, cy = c.getScaledWindowHeight() / 2f;
        int col = 0xFF000000 | cfg.chColor.rgb();
        int ol = cfg.chOutline ? 0xB0000000 : 0;
        float len = 2f + 6f * cfg.chSize, th = 0.5f + 1.5f * cfg.chThick, gap = 4f * cfg.chGap;
        int style = cfg.chStyle;
        if (style == 0 || style == 2) {
            bar(c, cx - th / 2, cy - gap - len, th, len, col, ol);
            bar(c, cx - th / 2, cy + gap, th, len, col, ol);
            bar(c, cx - gap - len, cy - th / 2, len, th, col, ol);
            bar(c, cx + gap, cy - th / 2, len, th, col, ol);
        }
        if (style == 1 || style == 2) {
            float r = Math.max(0.8f, th * 0.75f);
            if (ol != 0) Ui.circle(c, cx, cy, r + 0.5f, ol);
            Ui.circle(c, cx, cy, r, col);
        }
        if (style == 3) {
            float r = 2f + 3.5f * cfg.chSize;
            if (ol != 0) Ui.outline(c, cx - r - 0.5f, cy - r - 0.5f, 2 * r + 1, 2 * r + 1, r + 0.5f, ol);
            Ui.outline(c, cx - r, cy - r, 2 * r, 2 * r, r, col);
            Ui.circle(c, cx, cy, Math.max(0.7f, th * 0.6f), col);
        }
    }

    private static void bar(DrawContext c, float x, float y, float w, float h, int col, int ol) {
        if (ol != 0) Ui.rrect(c, x - 0.5f, y - 0.5f, w + 1f, h + 1f, 0.5f, ol);
        Ui.rrect(c, x, y, w, h, 0f, col);
    }
}
