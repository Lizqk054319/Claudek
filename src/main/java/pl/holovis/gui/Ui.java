package pl.holovis.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/**
 * Rysowanie interfejsu KosaVisuals w jakości "aplikacji":
 *  - kształty (zaokrąglone prostokąty, koła, gradienty) liczone w prawdziwych pikselach ekranu
 *    z wygładzaniem krawędzi, a nie w dużych pikselach GUI Minecrafta,
 *  - tekst czcionką Poppins (TTF, licencja OFL) zamiast pikselowej czcionki gry,
 *  - ikony z gładkich tekstur.
 * Współrzędne podaje się jak zwykle w jednostkach GUI (float), dokładność jest jednak do piksela ekranu.
 */
public final class Ui {
    private Ui() {}

    public static final Style FONT = Style.EMPTY.withFont(Identifier.of("holovis", "ui"));
    public static final Style FONT_BOLD = Style.EMPTY.withFont(Identifier.of("holovis", "ui_bold"));

    private static float scale() {
        return (float) MinecraftClient.getInstance().getWindow().getScaleFactor();
    }

    private static int withAlpha(int argb, float mul) {
        int a = Math.round(((argb >>> 24) & 255) * Math.max(0f, Math.min(1f, mul)));
        return (a << 24) | (argb & 0xFFFFFF);
    }

    private static int lerp(int a, int b, float t) {
        int aa = (a >>> 24) & 255, ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int ba = (b >>> 24) & 255, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }

    // =====================================================================
    //  Kształty
    // =====================================================================

    /** Zaokrąglony prostokąt w jednolitym kolorze (ARGB). */
    public static void rrect(DrawContext c, float x, float y, float w, float h, float r, int argb) {
        shape(c, x, y, w, h, r, argb, argb, 0);
    }

    /** Zaokrąglony prostokąt z gradientem poziomym (lewo -> prawo). */
    public static void rrectH(DrawContext c, float x, float y, float w, float h, float r, int left, int right) {
        shape(c, x, y, w, h, r, left, right, 1);
    }

    /** Zaokrąglony prostokąt z gradientem pionowym (góra -> dół). */
    public static void rrectV(DrawContext c, float x, float y, float w, float h, float r, int top, int bottom) {
        shape(c, x, y, w, h, r, top, bottom, 2);
    }

    /** Obrys 1 px (ekranu, nie GUI) wokół zaokrąglonego prostokąta. */
    public static void outline(DrawContext c, float x, float y, float w, float h, float r, int argb) {
        float px = 1f / scale();
        // obrys = większy kształt minus mniejszy; rysujemy pierścień z dwóch kształtów w trybie "dziury"
        ring(c, x - px, y - px, w + 2 * px, h + 2 * px, r + px, px, argb);
    }

    /** Koło o środku (cx, cy) i promieniu r. */
    public static void circle(DrawContext c, float cx, float cy, float r, int argb) {
        shape(c, cx - r, cy - r, 2 * r, 2 * r, r, argb, argb, 0);
    }

    /**
     * Wspólny rasteryzator: wnętrze pełnymi pasami, rogi piksel po pikselu z pokryciem liczonym z odległości
     * od środka łuku (wygładzanie). mode: 0 jednolity, 1 gradient poziomy, 2 gradient pionowy.
     */
    private static void shape(DrawContext c, float x, float y, float w, float h, float r, int c1, int c2, int mode) {
        if (w <= 0 || h <= 0 || ((c1 >>> 24) == 0 && (c2 >>> 24) == 0)) return;
        float s = scale();
        int X = Math.round(x * s), Y = Math.round(y * s);
        int Wp = Math.max(1, Math.round((x + w) * s) - X), Hp = Math.max(1, Math.round((y + h) * s) - Y);
        float R = Math.max(0f, Math.min(r * s, Math.min(Wp, Hp) / 2f));
        int rc = (int) Math.ceil(R);
        c.getMatrices().push();
        c.getMatrices().scale(1f / s, 1f / s, 1f);
        try {
            if (mode == 1) {
                // gradient poziomy: kolumnami (każda kolumna ma swój kolor i swoje wcięcie w rogach)
                for (int i = 0; i < Wp; i++) {
                    int col = lerp(c1, c2, Wp <= 1 ? 0f : i / (float) (Wp - 1));
                    float dx = i < rc ? R - (i + 0.5f) : (i >= Wp - rc ? (i + 0.5f) - (Wp - R) : -1f);
                    if (dx <= 0f) { c.fill(X + i, Y, X + i + 1, Y + Hp, col); continue; }
                    // pokrycie pionowe w tej kolumnie
                    float in = R - (float) Math.sqrt(Math.max(0f, R * R - dx * dx));
                    int full0 = (int) Math.ceil(in), full1 = Hp - full0;
                    if (full1 > full0) c.fill(X + i, Y + full0, X + i + 1, Y + full1, col);
                    float cov = full0 - in;
                    if (full0 > 0 && cov > 0.02f) {
                        int pc = withAlpha(col, cov);
                        c.fill(X + i, Y + full0 - 1, X + i + 1, Y + full0, pc);
                        c.fill(X + i, Y + full1, X + i + 1, Y + full1 + 1, pc);
                    }
                }
                return;
            }
            // środkowy pas (bez rogów)
            if (Hp - 2 * rc > 0) {
                if (mode == 2) c.fillGradient(X, Y + rc, X + Wp, Y + Hp - rc, lerp(c1, c2, rc / (float) Hp), lerp(c1, c2, (Hp - rc) / (float) Hp));
                else c.fill(X, Y + rc, X + Wp, Y + Hp - rc, c1);
            }
            for (int j = 0; j < rc && j < Hp; j++) {
                for (int side = 0; side < 2; side++) {
                    int row = side == 0 ? j : Hp - 1 - j;
                    if (side == 1 && row == j) continue;
                    int col = mode == 2 ? lerp(c1, c2, Hp <= 1 ? 0f : row / (float) (Hp - 1)) : c1;
                    float dy = R - (j + 0.5f);
                    int full = -1;
                    for (int i = 0; i < rc; i++) {
                        float dx = R - (i + 0.5f);
                        float a = R - (float) Math.sqrt(dx * dx + dy * dy) + 0.5f;
                        if (a >= 1f) { full = i; break; }
                        if (a > 0.02f) {
                            int pc = withAlpha(col, a);
                            c.fill(X + i, Y + row, X + i + 1, Y + row + 1, pc);
                            c.fill(X + Wp - 1 - i, Y + row, X + Wp - i, Y + row + 1, pc);
                        }
                    }
                    if (full < 0) full = rc;
                    if (Wp - 2 * full > 0) c.fill(X + full, Y + row, X + Wp - full, Y + row + 1, col);
                }
            }
        } finally {
            c.getMatrices().pop();
        }
    }

    /** Pierścień (obrys) o grubości t wokół zaokrąglonego prostokąta. */
    private static void ring(DrawContext c, float x, float y, float w, float h, float r, float t, int argb) {
        float s = scale();
        int X = Math.round(x * s), Y = Math.round(y * s);
        int Wp = Math.round((x + w) * s) - X, Hp = Math.round((y + h) * s) - Y;
        float R = Math.max(1f, Math.min(r * s, Math.min(Wp, Hp) / 2f));
        float T = Math.max(1f, t * s);
        int rc = (int) Math.ceil(R);
        c.getMatrices().push();
        c.getMatrices().scale(1f / s, 1f / s, 1f);
        try {
            int ti = Math.round(T);
            // proste odcinki
            c.fill(X + rc, Y, X + Wp - rc, Y + ti, argb);
            c.fill(X + rc, Y + Hp - ti, X + Wp - rc, Y + Hp, argb);
            c.fill(X, Y + rc, X + ti, Y + Hp - rc, argb);
            c.fill(X + Wp - ti, Y + rc, X + Wp, Y + Hp - rc, argb);
            // łuki
            for (int j = 0; j < rc; j++) {
                for (int i = 0; i < rc; i++) {
                    float dx = R - (i + 0.5f), dy = R - (j + 0.5f);
                    float d = (float) Math.sqrt(dx * dx + dy * dy);
                    float a = Math.min(R - d + 0.5f, d - (R - T) + 0.5f);
                    a = Math.max(0f, Math.min(1f, a));
                    if (a < 0.02f) continue;
                    int pc = withAlpha(argb, a);
                    c.fill(X + i, Y + j, X + i + 1, Y + j + 1, pc);
                    c.fill(X + Wp - 1 - i, Y + j, X + Wp - i, Y + j + 1, pc);
                    c.fill(X + i, Y + Hp - 1 - j, X + i + 1, Y + Hp - j, pc);
                    c.fill(X + Wp - 1 - i, Y + Hp - 1 - j, X + Wp - i, Y + Hp - j, pc);
                }
            }
        } finally {
            c.getMatrices().pop();
        }
    }

    /** Miękki cień pod kartą (kilka warstw o rosnącym promieniu). */
    public static void shadow(DrawContext c, float x, float y, float w, float h, float r, float strength) {
        for (int i = 3; i >= 1; i--) {
            float g = i * 2.2f;
            rrect(c, x - g, y - g + 2.5f, w + 2 * g, h + 2 * g, r + g, withAlpha(0xFF000000, strength * 0.12f));
        }
    }

    // =====================================================================
    //  Ikony
    // =====================================================================

    public static Identifier icon(String name) { return Identifier.of("holovis", "textures/gui/icons/" + name + ".png"); }

    /** Ikona size x size (jednostki GUI) zabarwiona kolorem argb; rysowana w pikselach ekranu. */
    public static void icon(DrawContext c, Identifier tex, float x, float y, float size, int argb) {
        if ((argb >>> 24) < 4) return;
        float s = scale();
        int X = Math.round(x * s), Y = Math.round(y * s), S = Math.max(1, Math.round(size * s));
        c.getMatrices().push();
        c.getMatrices().scale(1f / s, 1f / s, 1f);
        try {
            c.drawTexture(RenderLayer::getGuiTextured, tex, X, Y, 0f, 0f, S, S, S, S, argb);
        } finally {
            c.getMatrices().pop();
        }
    }

    // =====================================================================
    //  Tekst (Poppins)
    // =====================================================================

    private static TextRenderer tr() { return MinecraftClient.getInstance().textRenderer; }

    public static Text t(String s, boolean bold) { return Text.literal(s).setStyle(bold ? FONT_BOLD : FONT); }

    public static int width(String s) { return tr().getWidth(t(s, false)); }

    public static int widthBold(String s) { return tr().getWidth(t(s, true)); }

    public static void text(DrawContext c, String s, float x, float y, int argb) { draw(c, s, x, y, argb, false); }

    /** Tekst z cieniem (dla elementów HUD na jasnym tle świata). */
    public static void text(DrawContext c, String s, int x, int y, int argb, boolean shadow) {
        if ((argb >>> 24) < 6 || s == null || s.isEmpty()) return;
        c.drawText(tr(), t(s, false), x, y, argb, shadow);
    }

    /** Tekst z gradientem koloru (litera po literze). */
    public static void gradientText(DrawContext c, String s, int x, int y, int c1, int c2, int alpha, boolean shadow) {
        if (alpha < 6 || s == null) return;
        int cx = x, n = Math.max(1, s.length() - 1);
        for (int i = 0; i < s.length(); i++) {
            String ch = s.substring(i, i + 1);
            int col = (alpha << 24) | (lerp(0xFF000000 | c1, 0xFF000000 | c2, i / (float) n) & 0xFFFFFF);
            c.drawText(tr(), t(ch, false), cx, y, col, shadow);
            cx += width(ch);
        }
    }

    public static void bold(DrawContext c, String s, float x, float y, int argb) { draw(c, s, x, y, argb, true); }

    private static void draw(DrawContext c, String s, float x, float y, int argb, boolean b) {
        if ((argb >>> 24) < 6 || s == null || s.isEmpty()) return;
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        float fx = x - ix, fy = y - iy;
        if (fx != 0f || fy != 0f) {
            c.getMatrices().push();
            c.getMatrices().translate(fx, fy, 0f);
            c.drawText(tr(), t(s, b), ix, iy, argb, false);
            c.getMatrices().pop();
        } else {
            c.drawText(tr(), t(s, b), ix, iy, argb, false);
        }
    }

    /** Tekst w powiększeniu (np. tytuły). */
    public static void textScaled(DrawContext c, String s, float x, float y, float k, int argb, boolean b) {
        if ((argb >>> 24) < 6) return;
        c.getMatrices().push();
        c.getMatrices().translate(x, y, 0f);
        c.getMatrices().scale(k, k, 1f);
        c.drawText(tr(), t(s, b), 0, 0, argb, false);
        c.getMatrices().pop();
    }

    /** Obcina tekst do szerokości, dodając wielokropek. */
    public static String trim(String s, int maxW, boolean b) {
        if (s == null) return "";
        TextRenderer r = tr();
        if (r.getWidth(t(s, b)) <= maxW) return s;
        String dots = "…";
        int dw = r.getWidth(t(dots, b));
        int lo = 0, hi = s.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (r.getWidth(t(s.substring(0, mid), b)) + dw <= maxW) lo = mid; else hi = mid - 1;
        }
        return lo <= 0 ? dots : s.substring(0, lo).stripTrailing() + dots;
    }

    /** Obcina tekst od początku (zostaje koniec, np. wpisywany tekst w polu). */
    public static String trimEnd(String s, int maxW) {
        if (s == null) return "";
        TextRenderer r = tr();
        int i = 0;
        while (i < s.length() && r.getWidth(t(s.substring(i), false)) > maxW) i++;
        return s.substring(i);
    }

    /** Zawija akapit do szerokości (czcionką UI). */
    public static java.util.List<OrderedText> wrap(String s, int maxW) {
        return tr().wrapLines(Text.literal(s).setStyle(FONT), Math.max(20, maxW));
    }
}
