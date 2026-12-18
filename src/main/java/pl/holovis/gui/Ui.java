package pl.holovis.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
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

    // ---------------------------------------------------------------------
    //  Przestrzeń pikseli ekranu: po pxBegin() współrzędna całkowita = dokładnie jeden piksel ekranu,
    //  niezależnie od skali GUI i skali elementu HUD. pxOX/pxOY/pxSX/pxSY przeliczają jednostki na piksele.
    // ---------------------------------------------------------------------
    static float pxSX = 1f, pxSY = 1f, pxOX, pxOY;

    static void pxBegin(DrawContext c) {
        org.joml.Matrix4f m = c.getMatrices().peek().getPositionMatrix();
        float gs = scale();
        float sx = m.m00(), sy = m.m11();
        if (Math.abs(sx) < 1e-4f) sx = 1f;
        if (Math.abs(sy) < 1e-4f) sy = 1f;
        pxSX = gs * sx;
        pxSY = gs * sy;
        pxOX = m.m30() * gs;
        pxOY = m.m31() * gs;
        c.getMatrices().push();
        c.getMatrices().translate(-m.m30() / sx, -m.m31() / sy, 0f);
        c.getMatrices().scale(1f / pxSX, 1f / pxSY, 1f);
    }

    static void pxEnd(DrawContext c) { c.getMatrices().pop(); }

    private static int PX(float x) { return Math.round(pxOX + x * pxSX); }
    private static int PY(float y) { return Math.round(pxOY + y * pxSY); }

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

    // ---------------------------------------------------------------------
    //  Atlas UI: jedna tekstura z białym polem oraz wygładzonymi kołami i pierścieniami (liczonymi raz
    //  dla danego promienia w pikselach ekranu). Wszystkie kształty to czworokąty z tej jednej tekstury,
    //  więc cały element rysuje się jedną operacją i nic nie zmienia kolejności (tło nie przykrywa liter).
    // ---------------------------------------------------------------------
    private static final int AT = 1024;
    private static final Identifier ATLAS_ID = Identifier.of("holovis", "dyn/ui_atlas");
    private static net.minecraft.client.texture.NativeImage atlasImg;
    private static net.minecraft.client.texture.NativeImageBackedTexture atlasTex;
    private static boolean atlasDirty;
    private static int apX = 8, apY = 0, apRow = 0;
    private static final java.util.Map<Integer, int[]> REGIONS = new java.util.HashMap<>();   // klucz: R*2 + (pierścień?1:0)
    private static final float WU = 2f / AT, WV = 2f / AT;   // środek białego pola 4x4 w (0,0)

    private static float coverage(float R, float px, float py) {
        // 4x4 próbki na piksel: dokładne wygładzenie krawędzi
        int in = 0;
        for (int sy = 0; sy < 4; sy++) for (int sx = 0; sx < 4; sx++) {
            float dx = px + (sx + 0.5f) / 4f - R, dy = py + (sy + 0.5f) / 4f - R;
            if (dx * dx + dy * dy <= R * R) in++;
        }
        return in / 16f;
    }

    private static void ensureAtlas() {
        if (atlasImg != null) return;
        atlasImg = new net.minecraft.client.texture.NativeImage(AT, AT, false);
        for (int y = 0; y < AT; y++) for (int x = 0; x < AT; x++) atlasImg.setColorArgb(x, y, x < 4 && y < 4 ? 0xFFFFFFFF : 0x00FFFFFF);
        atlasTex = new net.minecraft.client.texture.NativeImageBackedTexture(atlasImg);
        MinecraftClient.getInstance().getTextureManager().registerTexture(ATLAS_ID, atlasTex);
        apX = 8; apY = 0; apRow = 4;
    }

    /** Obszar atlasu z kołem (ring=false) albo pierścieniem 1 px (ring=true) o promieniu R: {x, y, rozmiar}. */
    private static int[] region(int R, boolean ring) {
        ensureAtlas();
        R = Math.max(1, Math.min(R, 120));
        final int RR = R;
        return REGIONS.computeIfAbsent(R * 2 + (ring ? 1 : 0), k -> {
            int n = 2 * RR;
            if (apX + n + 1 > AT) { apX = 0; apY += apRow + 1; apRow = 0; }
            if (apY + n + 1 > AT) return null;     // atlas pełny (bardzo rzadkie): kształt bez zaokrągleń
            int ox = apX, oy = apY;
            for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
                float a = coverage(RR, x, y);
                if (ring) a = Math.max(0f, a - (RR > 1 ? coverage(RR - 1, x - 1, y - 1) : 0f));
                atlasImg.setColorArgb(ox + x, oy + y, (Math.round(a * 255f) << 24) | 0xFFFFFF);
            }
            apX += n + 1;
            apRow = Math.max(apRow, n);
            atlasDirty = true;
            return new int[]{ox, oy, n};
        });
    }

    private static net.minecraft.client.render.VertexConsumer vc(DrawContext c) {
        if (atlasDirty) { atlasTex.upload(); atlasDirty = false; }
        return ((pl.holovis.mixin.DrawContextAccessor) c).holovis$vertexConsumers().getBuffer(RenderLayer.getGuiTextured(ATLAS_ID));
    }

    /** Czworokąt z atlasu: kolory w rogach (lewy-górny, prawy-górny, prawy-dolny, lewy-dolny). */
    private static void q(net.minecraft.client.render.VertexConsumer v, org.joml.Matrix4f m, float x0, float y0, float x1, float y1,
                          float u0, float v0, float u1, float v1, int tl, int tr, int br, int bl) {
        if (x1 <= x0 || y1 <= y0) return;
        v.vertex(m, x0, y0, 0f).texture(u0, v0).color(tl);
        v.vertex(m, x0, y1, 0f).texture(u0, v1).color(bl);
        v.vertex(m, x1, y1, 0f).texture(u1, v1).color(br);
        v.vertex(m, x1, y0, 0f).texture(u1, v0).color(tr);
    }

    private static void solid(net.minecraft.client.render.VertexConsumer v, org.joml.Matrix4f m, float x0, float y0, float x1, float y1,
                              int tl, int tr, int br, int bl) {
        q(v, m, x0, y0, x1, y1, WU, WV, WU, WV, tl, tr, br, bl);
    }

    /** Ćwiartka koła/pierścienia z atlasu: qx,qy = 0/1 (lewa/prawa, górna/dolna połowa). */
    private static void corner(net.minecraft.client.render.VertexConsumer v, org.joml.Matrix4f m, int[] rg, int x, int y, int R,
                               int qx, int qy, int col) {
        corner(v, m, rg, x, y, R, qx, qy, col, col, col, col);
    }

    /** Ćwiartka z kolorami w rogach (gradient przechodzi przez zaokrąglenie bez pasków). */
    private static void corner(net.minecraft.client.render.VertexConsumer v, org.joml.Matrix4f m, int[] rg, int x, int y, int R,
                               int qx, int qy, int tl, int tr, int br, int bl) {
        float u0 = (rg[0] + qx * R) / (float) AT, v0 = (rg[1] + qy * R) / (float) AT;
        float u1 = u0 + R / (float) AT, v1 = v0 + R / (float) AT;
        q(v, m, x, y, x + R, y + R, u0, v0, u1, v1, tl, tr, br, bl);
    }

    /** Czworokąt o dowolnych rogach (białe pole atlasu); kolejność wierzchołków dopasowana do odrzucania tylnych ścian. */
    private static void quad4(net.minecraft.client.render.VertexConsumer v, org.joml.Matrix4f m,
                              float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy,
                              int ca, int cb, int cc, int cd) {
        float area = (ax * by - bx * ay) + (bx * cy - cx * by) + (cx * dy - dx * cy) + (dx * ay - ax * dy);
        if (area > 0) {   // odwrotna kolejność: zamieniamy, żeby czworokąt nie został odrzucony
            float tx = bx, ty = by; bx = dx; by = dy; dx = tx; dy = ty;
            int t = cb; cb = cd; cd = t;
        }
        v.vertex(m, ax, ay, 0f).texture(WU, WV).color(ca);
        v.vertex(m, bx, by, 0f).texture(WU, WV).color(cb);
        v.vertex(m, cx, cy, 0f).texture(WU, WV).color(cc);
        v.vertex(m, dx, dy, 0f).texture(WU, WV).color(cd);
    }

    /**
     * Wygładzona linia pod dowolnym kątem (współrzędne GUI): pełny rdzeń + krawędzie zanikające na szerokości
     * jednego fizycznego piksela, więc ukośne linie nie mają schodków.
     */
    public static void line(DrawContext c, float x0, float y0, float x1, float y1, float width, int argb) {
        float dx = x1 - x0, dy = y1 - y0, len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-4f || (argb >>> 24) == 0) return;
        var v = vc(c);
        org.joml.Matrix4f m = c.getMatrices().peek().getPositionMatrix();
        float gs = (float) MinecraftClient.getInstance().getWindow().getScaleFactor();
        float f = 1f / Math.max(1f, gs);                    // 1 fizyczny piksel w jednostkach GUI
        float nx = -dy / len, ny = dx / len;
        float hw = Math.max(0f, width / 2f - f / 2f), ho = hw + f;
        int clear = argb & 0x00FFFFFF;
        quad4(v, m, x0 + nx * hw, y0 + ny * hw, x1 + nx * hw, y1 + ny * hw, x1 - nx * hw, y1 - ny * hw, x0 - nx * hw, y0 - ny * hw,
                argb, argb, argb, argb);
        quad4(v, m, x0 + nx * ho, y0 + ny * ho, x1 + nx * ho, y1 + ny * ho, x1 + nx * hw, y1 + ny * hw, x0 + nx * hw, y0 + ny * hw,
                clear, clear, argb, argb);
        quad4(v, m, x0 - nx * hw, y0 - ny * hw, x1 - nx * hw, y1 - ny * hw, x1 - nx * ho, y1 - ny * ho, x0 - nx * ho, y0 - ny * ho,
                argb, argb, clear, clear);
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
        pxBegin(c);
        try {
            int X = PX(x) - 1, Y = PY(y) - 1;
            int W = PX(x + w) + 1 - X, H = PY(y + h) + 1 - Y;
            int R = Math.max(1, Math.min(Math.round(r * pxSX) + 1, Math.min(W, H) / 2));
            int[] rg = region(R, true);
            org.joml.Matrix4f m = c.getMatrices().peek().getPositionMatrix();
            net.minecraft.client.render.VertexConsumer v = vc(c);
            if (rg == null) R = 0;
            if (R > 0) {
                corner(v, m, rg, X, Y, R, 0, 0, argb);
                corner(v, m, rg, X + W - R, Y, R, 1, 0, argb);
                corner(v, m, rg, X, Y + H - R, R, 0, 1, argb);
                corner(v, m, rg, X + W - R, Y + H - R, R, 1, 1, argb);
            }
            solid(v, m, X + R, Y, X + W - R, Y + 1, argb, argb, argb, argb);
            solid(v, m, X + R, Y + H - 1, X + W - R, Y + H, argb, argb, argb, argb);
            solid(v, m, X, Y + R, X + 1, Y + H - R, argb, argb, argb, argb);
            solid(v, m, X + W - 1, Y + R, X + W, Y + H - R, argb, argb, argb, argb);
        } finally {
            pxEnd(c);
        }
    }

    /** Koło o środku (cx, cy) i promieniu r. */
    public static void circle(DrawContext c, float cx, float cy, float r, int argb) {
        if ((argb >>> 24) == 0 || r <= 0) return;
        pxBegin(c);
        try {
            int R = Math.max(1, Math.round(r * pxSX));
            int X = PX(cx) - R, Y = PY(cy) - R;
            int[] rg = region(R, false);
            org.joml.Matrix4f m = c.getMatrices().peek().getPositionMatrix();
            net.minecraft.client.render.VertexConsumer v = vc(c);
            if (rg == null) { solid(v, m, X, Y, X + 2 * R, Y + 2 * R, argb, argb, argb, argb); return; }
            float u0 = rg[0] / (float) AT, v0 = rg[1] / (float) AT, u1 = (rg[0] + 2 * R) / (float) AT, v1 = (rg[1] + 2 * R) / (float) AT;
            q(v, m, X, Y, X + 2 * R, Y + 2 * R, u0, v0, u1, v1, argb, argb, argb, argb);
        } finally {
            pxEnd(c);
        }
    }

    /** mode: 0 jednolity, 1 gradient poziomy, 2 gradient pionowy. */
    private static void shape(DrawContext c, float x, float y, float w, float h, float r, int c1, int c2, int mode) {
        if (w <= 0 || h <= 0 || ((c1 >>> 24) == 0 && (c2 >>> 24) == 0)) return;
        pxBegin(c);
        try {
            int X = PX(x), Y = PY(y);
            int W = Math.max(1, PX(x + w) - X), H = Math.max(1, PY(y + h) - Y);
            int R = Math.max(0, Math.min(Math.round(r * pxSX), Math.min(W, H) / 2));
            int[] rg = R > 0 ? region(R, false) : null;
            if (rg == null) R = 0;
            org.joml.Matrix4f m = c.getMatrices().peek().getPositionMatrix();
            net.minecraft.client.render.VertexConsumer v = vc(c);
            // kolor w punkcie (fx, fy) w ułamkach prostokąta
            int x0 = X, x1 = X + W, y0 = Y, y1 = Y + H;
            float fr = W <= 0 ? 0 : R / (float) W, fb = H <= 0 ? 0 : R / (float) H;
            int L = c1, Rr = mode == 1 ? c2 : c1, T = c1, B = mode == 2 ? c2 : c1;
            int cl = mode == 1 ? lerp(c1, c2, fr) : c1, cr = mode == 1 ? lerp(c1, c2, 1f - fr) : c1;
            int ct = mode == 2 ? lerp(c1, c2, fb) : c1, cb = mode == 2 ? lerp(c1, c2, 1f - fb) : c1;
            if (R > 0) {
                if (mode == 1) {          // gradient poziomy: rogi płynnie od koloru krawędzi do koloru pasa
                    corner(v, m, rg, x0, y0, R, 0, 0, L, cl, cl, L);
                    corner(v, m, rg, x1 - R, y0, R, 1, 0, cr, Rr, Rr, cr);
                    corner(v, m, rg, x0, y1 - R, R, 0, 1, L, cl, cl, L);
                    corner(v, m, rg, x1 - R, y1 - R, R, 1, 1, cr, Rr, Rr, cr);
                } else if (mode == 2) {   // gradient pionowy: rogi płynnie od góry do pasa środkowego
                    corner(v, m, rg, x0, y0, R, 0, 0, T, T, ct, ct);
                    corner(v, m, rg, x1 - R, y0, R, 1, 0, T, T, ct, ct);
                    corner(v, m, rg, x0, y1 - R, R, 0, 1, cb, cb, B, B);
                    corner(v, m, rg, x1 - R, y1 - R, R, 1, 1, cb, cb, B, B);
                } else {
                    corner(v, m, rg, x0, y0, R, 0, 0, c1);
                    corner(v, m, rg, x1 - R, y0, R, 1, 0, c1);
                    corner(v, m, rg, x0, y1 - R, R, 0, 1, c1);
                    corner(v, m, rg, x1 - R, y1 - R, R, 1, 1, c1);
                }
            }
            if (mode == 1) {
                // lewy i prawy pas (między rogami) + środek z gradientem poziomym
                solid(v, m, x0, y0 + R, x0 + R, y1 - R, L, cl, cl, L);
                solid(v, m, x1 - R, y0 + R, x1, y1 - R, cr, Rr, Rr, cr);
                solid(v, m, x0 + R, y0, x1 - R, y1, cl, cr, cr, cl);
            } else if (mode == 2) {
                solid(v, m, x0 + R, y0, x1 - R, y0 + R, T, T, ct, ct);
                solid(v, m, x0, y0 + R, x1, y1 - R, ct, ct, cb, cb);
                solid(v, m, x0 + R, y1 - R, x1 - R, y1, cb, cb, B, B);
            } else {
                solid(v, m, x0 + R, y0, x1 - R, y0 + R, c1, c1, c1, c1);
                solid(v, m, x0, y0 + R, x1, y1 - R, c1, c1, c1, c1);
                solid(v, m, x0 + R, y1 - R, x1 - R, y1, c1, c1, c1, c1);
            }
        } finally {
            pxEnd(c);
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
        pxBegin(c);
        int X = PX(x), Y = PY(y), S = Math.max(1, Math.round(size * pxSX));
        try {
            c.drawTexture(RenderLayer::getGuiTextured, tex, X, Y, 0f, 0f, S, S, S, S, argb);
        } finally {
            pxEnd(c);
        }
    }

    // =====================================================================
    //  Tekst (Poppins)
    // =====================================================================

    private static TextRenderer tr() { return MinecraftClient.getInstance().textRenderer; }

    public static final float SIZE = 9f, SIZE_BIG = 13.5f;

    /** Tekst z czcionki gry: zapas, gdyby własna czcionka się nie wczytała. */
    private static Text vanilla(String s) { return Text.literal(s); }

    public static int width(String s) { return Math.round(widthF(s, false, SIZE)); }

    public static int widthBold(String s) { return Math.round(widthF(s, true, SIZE)); }

    public static int widthBig(String s) { return Math.round(widthF(s, true, SIZE_BIG)); }

    public static float widthF(String s, boolean bold, float size) {
        if (s == null || s.isEmpty()) return 0f;
        if (!UiFont.ready()) return tr().getWidth(s) * size / SIZE;
        return UiFont.width(s, size, bold);
    }

    private static void draw(DrawContext c, String s, float x, float y, int argb, boolean bold, float size, boolean shadow) {
        if ((argb >>> 24) < 6 || s == null || s.isEmpty()) return;
        if (!UiFont.ready()) {
            c.drawText(tr(), vanilla(s), Math.round(x), Math.round(y), argb, shadow);
            return;
        }
        UiFont.draw(c, s, x, y, size, bold, argb, shadow);
    }

    public static void text(DrawContext c, String s, float x, float y, int argb) { draw(c, s, x, y, argb, false, SIZE, false); }

    /** Tekst z cieniem (dla elementów HUD na jasnym tle świata). */
    public static void text(DrawContext c, String s, int x, int y, int argb, boolean shadow) { draw(c, s, x, y, argb, false, SIZE, shadow); }

    public static void bold(DrawContext c, String s, float x, float y, int argb) { draw(c, s, x, y, argb, true, SIZE, false); }

    /** Mały tekst (np. podpisy, CPS). */
    public static void small(DrawContext c, String s, float x, float y, int argb) { draw(c, s, x, y, argb, false, 7f, false); }

    /** Duży pogrubiony tekst (tytuły): osobny rozmiar liter, bez powiększania. */
    public static void big(DrawContext c, String s, float x, float y, int argb) { draw(c, s, x, y, argb, true, SIZE_BIG, false); }

    /** Tekst z gradientem koloru (litera po literze). */
    public static void gradientText(DrawContext c, String s, int x, int y, int c1, int c2, int alpha, boolean shadow) {
        if (alpha < 6 || s == null) return;
        float cx = x;
        int n = Math.max(1, s.length() - 1);
        for (int i = 0; i < s.length(); i++) {
            String ch = s.substring(i, i + 1);
            int col = (alpha << 24) | (lerp(0xFF000000 | c1, 0xFF000000 | c2, i / (float) n) & 0xFFFFFF);
            draw(c, ch, cx, y, col, false, SIZE, shadow);
            cx += widthF(ch, false, SIZE);
        }
    }

    /** Obcina tekst do szerokości, dodając wielokropek. */
    public static String trim(String s, int maxW, boolean b) {
        if (s == null) return "";
        if (widthF(s, b, SIZE) <= maxW) return s;
        float dw = widthF("…", b, SIZE);
        int lo = 0, hi = s.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (widthF(s.substring(0, mid), b, SIZE) + dw <= maxW) lo = mid; else hi = mid - 1;
        }
        return lo <= 0 ? "…" : s.substring(0, lo).stripTrailing() + "…";
    }

    /** Obcina tekst od początku (zostaje koniec, np. wpisywany tekst w polu). */
    public static String trimEnd(String s, int maxW) {
        if (s == null) return "";
        int i = 0;
        while (i < s.length() && widthF(s.substring(i), false, SIZE) > maxW) i++;
        return s.substring(i);
    }

    /** Zawija akapit do szerokości (po słowach). */
    public static java.util.List<String> wrap(String s, int maxW) {
        java.util.List<String> out = new java.util.ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String w : s.split(" ")) {
            String cand = line.length() == 0 ? w : line + " " + w;
            if (widthF(cand, false, SIZE) <= Math.max(20, maxW) || line.length() == 0) {
                line.setLength(0);
                line.append(cand);
            } else {
                out.add(line.toString());
                line.setLength(0);
                line.append(w);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }
}
