package pl.holovis;

import pl.holovis.gui.Ui;

import net.minecraft.client.gui.DrawContext;

public final class Gfx {
    private Gfx() {}

    public static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    /** ARGB z RGB i alfą 0..1. */
    public static int argb(int rgb, float a) {
        return (((int) (Math.max(0f, Math.min(1f, a)) * 255)) << 24) | (rgb & 0xFFFFFF);
    }

    /** Zaokrąglony prostokąt (ARGB), wygładzony w pikselach ekranu. */
    public static void rrect(DrawContext c, int x, int y, int w, int h, int r, int color) {
        Ui.rrect(c, x, y, w, h, r, color);
    }

    /** Zaokrąglony prostokąt z gradientem poziomym c1 -> c2 (ARGB). */
    public static void rboxH(DrawContext c, int x, int y, int w, int h, int r, int c1, int c2) {
        Ui.rrectH(c, x, y, w, h, r, c1, c2);
    }

    /** Zaokrąglony prostokąt z gradientem pionowym c1 -> c2 (ARGB). */
    public static void rboxV(DrawContext c, int x, int y, int w, int h, int r, int c1, int c2) {
        Ui.rrectV(c, x, y, w, h, r, c1, c2);
    }

    /** Koło o środku (cx, cy) i promieniu r. */
    public static void circle(DrawContext c, int cx, int cy, int r, int color) {
        Ui.circle(c, cx + 0.5f, cy + 0.5f, r + 0.5f, color);
    }
}
