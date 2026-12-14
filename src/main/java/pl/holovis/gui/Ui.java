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

    // Czcionka rasteryzowana dokładnie w skali GUI (oversample = skala): litery trafiają 1:1 w piksele ekranu.
    private static final Style[] FONT = new Style[9], FONT_BOLD = new Style[9], FONT_BIG = new Style[9];
    static {
        for (int k = 1; k <= 8; k++) {
            FONT[k] = Style.EMPTY.withFont(Identifier.of("holovis", "ui_" + k));
            FONT_BOLD[k] = Style.EMPTY.withFont(Identifier.of("holovis", "ui_bold_" + k));
            FONT_BIG[k] = Style.EMPTY.withFont(Identifier.of("holovis", "ui_big_" + k));
        }
    }

    private static int fk() { return Math.max(1, Math.min(8, Math.round(scale()))); }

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

    // Wygładzone koła i pierścienie jako tekstury (liczone raz dla danego promienia w pikselach ekranu).
    // Zaokrąglony prostokąt = 4 ćwiartki koła + 3 prostokąty, czyli kilka operacji zamiast setek pikseli.
    private static final java.util.Map<Integer, Identifier> DISCS = new java.util.HashMap<>();
    private static final java.util.Map<Integer, Identifier> RINGS = new java.util.HashMap<>();

    private static float coverage(float R, float px, float py) {
        // 4x4 próbki na piksel: dokładne wygładzenie krawędzi
        int in = 0;
        for (int sy = 0; sy < 4; sy++) for (int sx = 0; sx < 4; sx++) {
            float dx = px + (sx + 0.5f) / 4f - R, dy = py + (sy + 0.5f) / 4f - R;
            if (dx * dx + dy * dy <= R * R) in++;
        }
        return in / 16f;
    }

    private static Identifier makeTex(String name, int n, java.util.function.IntBinaryOperator alphaAt) {
        net.minecraft.client.texture.NativeImage img = new net.minecraft.client.texture.NativeImage(n, n, false);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) img.setColorArgb(x, y, (alphaAt.applyAsInt(x, y) << 24) | 0xFFFFFF);
        Identifier id = Identifier.of("holovis", "dyn/" + name);
        MinecraftClient.getInstance().getTextureManager().registerTexture(id, new net.minecraft.client.texture.NativeImageBackedTexture(img));
        return id;
    }

    private static Identifier disc(int R) {
        return DISCS.computeIfAbsent(R, k -> makeTex("disc_" + k, 2 * k,
                (x, y) -> Math.round(coverage(k, x, y) * 255f)));
    }

    private static Identifier ring(int R) {
        return RINGS.computeIfAbsent(R, k -> makeTex("ring_" + k, 2 * k, (x, y) -> {
            float outer = coverage(k, x, y);
            float inner = k > 1 ? coverage(k - 1, x - 1, y - 1) : 0f;
            return Math.round(Math.max(0f, outer - inner) * 255f);
        }));
    }

    private static void quad(DrawContext c, Identifier tex, int x, int y, int u, int v, int w, int h, int texSize, int argb) {
        if (w <= 0 || h <= 0) return;
        c.drawTexture(RenderLayer::getGuiTextured, tex, x, y, (float) u, (float) v, w, h, texSize, texSize, argb);
    }

    /** Poziomy gradient prostokąta (obrócony pionowy fillGradient = jedna operacja). */
    private static void hgrad(DrawContext c, int x0, int y0, int x1, int y1, int left, int right) {
        if (x1 <= x0 || y1 <= y0) return;
        c.getMatrices().push();
        c.getMatrices().translate(x0, y1, 0f);
        c.getMatrices().multiply(net.minecraft.util.math.RotationAxis.POSITIVE_Z.rotation((float) (-Math.PI / 2)));
        c.fillGradient(0, 0, y1 - y0, x1 - x0, left, right);
        c.getMatrices().pop();
    }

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

    /** Obrys 1 px ekranu wokół zaokrąglonego prostokąta. */
    public static void outline(DrawContext c, float x, float y, float w, float h, float r, int argb) {
        if ((argb >>> 24) == 0 || w <= 0 || h <= 0) return;
        float s = scale();
        int X = Math.round(x * s) - 1, Y = Math.round(y * s) - 1;
        int W = Math.round((x + w) * s) + 1 - X, H = Math.round((y + h) * s) + 1 - Y;
        int R = Math.max(1, Math.min(Math.round(r * s) + 1, Math.min(W, H) / 2));
        c.getMatrices().push();
        c.getMatrices().scale(1f / s, 1f / s, 1f);
        try {
            Identifier t = ring(R);
            quad(c, t, X, Y, 0, 0, R, R, 2 * R, argb);
            quad(c, t, X + W - R, Y, R, 0, R, R, 2 * R, argb);
            quad(c, t, X, Y + H - R, 0, R, R, R, 2 * R, argb);
            quad(c, t, X + W - R, Y + H - R, R, R, R, R, 2 * R, argb);
            c.fill(X + R, Y, X + W - R, Y + 1, argb);
            c.fill(X + R, Y + H - 1, X + W - R, Y + H, argb);
            c.fill(X, Y + R, X + 1, Y + H - R, argb);
            c.fill(X + W - 1, Y + R, X + W, Y + H - R, argb);
        } finally {
            c.getMatrices().pop();
        }
    }

    /** Koło o środku (cx, cy) i promieniu r. */
    public static void circle(DrawContext c, float cx, float cy, float r, int argb) {
        if ((argb >>> 24) == 0 || r <= 0) return;
        float s = scale();
        int R = Math.max(1, Math.round(r * s));
        int X = Math.round(cx * s) - R, Y = Math.round(cy * s) - R;
        c.getMatrices().push();
        c.getMatrices().scale(1f / s, 1f / s, 1f);
        try {
            quad(c, disc(R), X, Y, 0, 0, 2 * R, 2 * R, 2 * R, argb);
        } finally {
            c.getMatrices().pop();
        }
    }

    /** mode: 0 jednolity, 1 gradient poziomy, 2 gradient pionowy. */
    private static void shape(DrawContext c, float x, float y, float w, float h, float r, int c1, int c2, int mode) {
        if (w <= 0 || h <= 0 || ((c1 >>> 24) == 0 && (c2 >>> 24) == 0)) return;
        float s = scale();
        int X = Math.round(x * s), Y = Math.round(y * s);
        int W = Math.max(1, Math.round((x + w) * s) - X), H = Math.max(1, Math.round((y + h) * s) - Y);
        int R = Math.max(0, Math.min(Math.round(r * s), Math.min(W, H) / 2));
        c.getMatrices().push();
        c.getMatrices().scale(1f / s, 1f / s, 1f);
        try {
            if (R == 0) {
                if (mode == 1) hgrad(c, X, Y, X + W, Y + H, c1, c2);
                else if (mode == 2) c.fillGradient(X, Y, X + W, Y + H, c1, c2);
                else c.fill(X, Y, X + W, Y + H, c1);
                return;
            }
            Identifier d = disc(R);
            int tl = c1, tr = mode == 1 ? c2 : c1, bl = mode == 2 ? c2 : c1, br = mode == 0 ? c1 : c2;
            quad(c, d, X, Y, 0, 0, R, R, 2 * R, tl);
            quad(c, d, X + W - R, Y, R, 0, R, R, 2 * R, tr);
            quad(c, d, X, Y + H - R, 0, R, R, R, 2 * R, bl);
            quad(c, d, X + W - R, Y + H - R, R, R, R, R, 2 * R, br);
            if (mode == 0) {
                c.fill(X + R, Y, X + W - R, Y + R, c1);
                c.fill(X, Y + R, X + W, Y + H - R, c1);
                c.fill(X + R, Y + H - R, X + W - R, Y + H, c1);
            } else if (mode == 1) {
                float t0 = R / (float) W, t1 = (W - R) / (float) W;
                int a = lerp(c1, c2, t0), b = lerp(c1, c2, t1);
                c.fill(X, Y + R, X + R, Y + H - R, c1);
                c.fill(X + W - R, Y + R, X + W, Y + H - R, c2);
                hgrad(c, X + R, Y, X + W - R, Y + H, a, b);
            } else {
                float t0 = R / (float) H, t1 = (H - R) / (float) H;
                int a = lerp(c1, c2, t0), b = lerp(c1, c2, t1);
                c.fillGradient(X + R, Y, X + W - R, Y + R, c1, a);
                c.fillGradient(X, Y + R, X + W, Y + H - R, a, b);
                c.fillGradient(X + R, Y + H - R, X + W - R, Y + H, b, c2);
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

    public static Text t(String s, boolean bold) { return Text.literal(s).setStyle(bold ? FONT_BOLD[fk()] : FONT[fk()]); }

    public static Text tBig(String s) { return Text.literal(s).setStyle(FONT_BIG[fk()]); }

    public static int widthBig(String s) { return tr().getWidth(tBig(s)); }

    /** Duży pogrubiony tekst (tytuły) - osobny rozmiar czcionki zamiast powiększania, więc bez rozmycia. */
    public static void big(DrawContext c, String s, float x, float y, int argb) {
        if ((argb >>> 24) < 6 || s == null) return;
        float k = scale();
        float px = Math.round(x * k) / k, py = Math.round(y * k) / k;
        int ix = (int) Math.floor(px), iy = (int) Math.floor(py);
        c.getMatrices().push();
        c.getMatrices().translate(px - ix, py - iy, 0f);
        c.drawText(tr(), tBig(s), ix, iy, argb, false);
        c.getMatrices().pop();
    }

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
        // pozycja zaokrąglona do piksela ekranu: bez przesunięć o ułamek piksela (ostre litery)
        float k = scale();
        x = Math.round(x * k) / k;
        y = Math.round(y * k) / k;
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
        return tr().wrapLines(Text.literal(s).setStyle(FONT[fk()]), Math.max(20, maxW));
    }
}
