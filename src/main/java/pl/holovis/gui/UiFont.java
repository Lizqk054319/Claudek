package pl.holovis.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import org.lwjgl.stb.STBTTFontinfo;
import org.lwjgl.stb.STBTruetype;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * Własny renderer czcionki interfejsu (jak w klientach PvP): litery rasteryzowane przez stb_truetype
 * dokładnie w docelowym rozmiarze w pikselach ekranu (z uwzględnieniem skali GUI i skali elementu HUD),
 * z wygładzaniem, i rysowane 1:1 na pełnych pikselach. Dzięki temu nie ma rozmycia ani "schodków"
 * przy żadnej skali. Czcionka: Poppins (licencja OFL).
 */
public final class UiFont {
    private UiFont() {}

    private static final int ATLAS = 1024;

    /** Jeden krój (plik TTF). */
    static final class Typeface {
        final STBTTFontinfo info;
        final ByteBuffer data;          // musi żyć tak długo jak info
        final int unitsPerEm;
        final int ascent, descent;      // w jednostkach czcionki
        final Map<Integer, Face> faces = new HashMap<>();
        final Map<Integer, int[]> adv = new HashMap<>();   // znak -> {indeks glifu, przesunięcie}
        final String name;

        Typeface(String name, ByteBuffer data, STBTTFontinfo info) {
            this.name = name;
            this.data = data;
            this.info = info;
            try (MemoryStack st = MemoryStack.stackPush()) {
                IntBuffer a = st.mallocInt(1), d = st.mallocInt(1), g = st.mallocInt(1);
                STBTruetype.stbtt_GetFontVMetrics(info, a, d, g);
                ascent = a.get(0);
                descent = d.get(0);
            }
            float s1000 = STBTruetype.stbtt_ScaleForMappingEmToPixels(info, 1000f);
            unitsPerEm = Math.max(1, Math.round(1000f / s1000));
        }

        int[] glyph(int cp) {
            return adv.computeIfAbsent(cp, k -> {
                int gi = STBTruetype.stbtt_FindGlyphIndex(info, k);
                if (gi == 0 && k != ' ') gi = STBTruetype.stbtt_FindGlyphIndex(info, '?');
                try (MemoryStack st = MemoryStack.stackPush()) {
                    IntBuffer ad = st.mallocInt(1), lsb = st.mallocInt(1);
                    STBTruetype.stbtt_GetGlyphHMetrics(info, gi, ad, lsb);
                    return new int[]{gi, ad.get(0)};
                }
            });
        }

        /** Szerokość tekstu w "em" (1.0 = rozmiar czcionki). */
        float widthEm(String s) {
            long sum = 0;
            for (int i = 0; i < s.length(); ) {
                int cp = s.codePointAt(i);
                i += Character.charCount(cp);
                sum += glyph(cp)[1];
            }
            return sum / (float) unitsPerEm;
        }

        Face face(int px) {
            return faces.computeIfAbsent(px, p -> new Face(this, p));
        }
    }

    /** Krój w konkretnym rozmiarze (piksele em) z własnym atlasem liter. */
    public static final class Face {
        final Typeface tf;
        public final int px;
        public final float scale;
        public final int baseline;  // piksele od góry wiersza do linii bazowej
        final Map<Integer, int[]> glyphs = new HashMap<>();  // cp -> {u, v, w, h, xoff, yoff}
        final NativeImage img;
        final NativeImageBackedTexture tex;
        public final Identifier id;
        int penX = 1, penY = 1, rowH = 0;
        boolean dirty, linear;
        private final int pad;
        private NativeImage[] mips;
        private int[][] mipA;                    // krycie na poziomach mipmap (bez odczytu z obrazu)
        private int dirtyY0 = Integer.MAX_VALUE, dirtyY1 = 0;
        private static final int MIPS = 4;

        Face(Typeface tf, int px) { this(tf, px, ""); }

        Face(Typeface tf, int px, String tag) { this(tf, px, tag, false); }

        Face(Typeface tf, int px, String tag, boolean world) {
            this.tf = tf;
            this.linear = world;
            this.pad = world ? 10 : 1;          // tekst 3D: odstęp między literami, żeby mipmapy się nie zlewały
            this.penX = pad;
            this.penY = pad;
            this.px = px;
            this.scale = STBTruetype.stbtt_ScaleForMappingEmToPixels(tf.info, px);
            this.baseline = Math.round(px * 0.81f);
            this.img = new NativeImage(ATLAS, ATLAS, false);
            for (int y = 0; y < ATLAS; y++) for (int x = 0; x < ATLAS; x++) img.setColorArgb(x, y, 0x00FFFFFF);
            this.tex = new NativeImageBackedTexture(img);
            if (world) {
                // mipmapy: gładkie pomniejszanie liter z daleka (bez "rwania" krawędzi)
                com.mojang.blaze3d.platform.TextureUtil.prepareImage(tex.getGlId(), MIPS, ATLAS, ATLAS);
                mips = new NativeImage[MIPS];
                mipA = new int[MIPS + 1][];
                mipA[0] = new int[ATLAS * ATLAS];
                for (int l = 1; l <= MIPS; l++) {
                    mips[l - 1] = new NativeImage(ATLAS >> l, ATLAS >> l, false);
                    mipA[l] = new int[(ATLAS >> l) * (ATLAS >> l)];
                    for (int yy = 0; yy < (ATLAS >> l); yy++) for (int xx = 0; xx < (ATLAS >> l); xx++) mips[l - 1].setColorArgb(xx, yy, 0x00FFFFFF);
                }
            }
            this.id = Identifier.of("holovis", "dyn/font_" + tf.name + "_" + px + tag);
            MinecraftClient.getInstance().getTextureManager().registerTexture(id, tex);
            // od razu zwykłe znaki i polskie litery: mniej przesyłania tekstury w trakcie gry
            String pre = " !\"#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_`abcdefghijklmnopqrstuvwxyz{|}~"
                    + "ąćęłńóśźżĄĆĘŁŃÓŚŹŻ•…∞";
            for (int i = 0; i < pre.length(); i++) glyph(pre.charAt(i));
        }

        /** {u, v, szer, wys, przesunięcie x, przesunięcie y} glifu w atlasie (piksele). */
        public int[] glyph(int cp) {
            int[] g = glyphs.get(cp);
            if (g != null) return g;
            int gi = tf.glyph(cp)[0];
            int x0, y0, x1, y1;
            try (MemoryStack st = MemoryStack.stackPush()) {
                IntBuffer a = st.mallocInt(1), b = st.mallocInt(1), c = st.mallocInt(1), d = st.mallocInt(1);
                STBTruetype.stbtt_GetGlyphBitmapBox(tf.info, gi, scale, scale, a, b, c, d);
                x0 = a.get(0); y0 = b.get(0); x1 = c.get(0); y1 = d.get(0);
            }
            int w = Math.max(0, x1 - x0), h = Math.max(0, y1 - y0);
            if (w == 0 || h == 0) {
                g = new int[]{0, 0, 0, 0, 0, 0};
                glyphs.put(cp, g);
                return g;
            }
            if (penX + w + pad > ATLAS) { penX = pad; penY += rowH + pad; rowH = 0; }
            if (penY + h + pad > ATLAS) {          // atlas pełny (bardzo rzadkie): litera bez obrazka
                g = new int[]{0, 0, 0, 0, 0, 0};
                glyphs.put(cp, g);
                return g;
            }
            ByteBuffer bmp = MemoryUtil.memAlloc(w * h);
            try {
                STBTruetype.stbtt_MakeGlyphBitmap(tf.info, bmp, w, h, w, scale, scale, gi);
                for (int yy = 0; yy < h; yy++) {
                    for (int xx = 0; xx < w; xx++) {
                        float cov = (bmp.get(yy * w + xx) & 0xFF) / 255f;
                        // lekkie wzmocnienie pokrycia: litery pełniejsze i ostrzejsze (jak w przeglądarce)
                        int al = Math.round((float) Math.pow(cov, 0.8) * 255f);
                        img.setColorArgb(penX + xx, penY + yy, (al << 24) | 0xFFFFFF);
                        if (mipA != null) mipA[0][(penY + yy) * ATLAS + penX + xx] = al;
                    }
                }
            } finally {
                MemoryUtil.memFree(bmp);
            }
            g = new int[]{penX, penY, w, h, x0, y0};
            glyphs.put(cp, g);
            penX += w + pad;
            rowH = Math.max(rowH, h);
            dirty = true;
            dirtyY0 = Math.min(dirtyY0, penY);
            dirtyY1 = Math.max(dirtyY1, penY + h);
            return g;
        }

        /** Przesunięcie pióra po znaku (piksele). */
        public float advance(int cp) { return tf.glyph(cp)[1] * scale; }

        public static final int ATLAS_SIZE = ATLAS;

        public void uploadIfDirty() {
            if (!dirty) return;
            dirty = false;
            if (!linear || mips == null) { tex.upload(); return; }
            tex.bindTexture();
            img.upload(0, 0, 0, false);
            // poziomy mipmap: średnia z 2x2 (kolor zawsze biały, liczy się tylko krycie).
            // Liczymy tylko pas wierszy, w którym przybyły nowe litery - bez przycięcia klatki.
            int step = 1 << MIPS;
            int r0 = Math.max(0, (dirtyY0 / step) * step), r1 = Math.min(ATLAS, ((dirtyY1 + step - 1) / step) * step);
            dirtyY0 = Integer.MAX_VALUE;
            dirtyY1 = 0;
            int sw = ATLAS;
            for (int l = 1; l <= MIPS && r1 > r0; l++) {
                int dw = sw >> 1;
                int[] src = mipA[l - 1], dst = mipA[l];
                NativeImage mi = mips[l - 1];
                int y0 = r0 >> l, y1 = r1 >> l;
                for (int y = y0; y < y1; y++) {
                    for (int x = 0; x < dw; x++) {
                        int i0 = (y * 2) * sw + x * 2;
                        int av = (src[i0] + src[i0 + 1] + src[i0 + sw] + src[i0 + sw + 1] + 2) >> 2;
                        dst[y * dw + x] = av;
                        mi.setColorArgb(x, y, (av << 24) | 0xFFFFFF);
                    }
                }
                mi.upload(l, 0, 0, false);
                sw = dw;
            }
            tex.setFilter(true, true);           // trójliniowe filtrowanie
        }
    }

    private static Typeface regular, bold;
    private static boolean failed;

    private static Typeface load(String name, String file) {
        try (InputStream in = UiFont.class.getResourceAsStream("/assets/holovis/font/" + file)) {
            if (in == null) throw new IllegalStateException("brak pliku " + file);
            byte[] bytes = in.readAllBytes();
            ByteBuffer buf = MemoryUtil.memAlloc(bytes.length);
            buf.put(bytes).flip();
            STBTTFontinfo info = STBTTFontinfo.malloc();
            if (!STBTruetype.stbtt_InitFont(info, buf)) throw new IllegalStateException("stbtt_InitFont");
            return new Typeface(name, buf, info);
        } catch (Throwable t) {
            failed = true;
            System.err.println("[KosaVisuals] Czcionka UI niedostępna, używam czcionki gry: " + t);
            return null;
        }
    }

    static boolean ready() {
        if (failed) return false;
        if (regular == null) regular = load("medium", "poppins-medium.ttf");
        if (bold == null && !failed) bold = load("bold", "poppins-bold.ttf");
        return !failed && regular != null && bold != null;
    }

    static Typeface tf(boolean b) { return b ? bold : regular; }

    /**
     * Rysuje tekst. x, y: lewy górny róg wiersza w jednostkach bieżącej macierzy; size: rozmiar em w jednostkach.
     * Litery lądują na pełnych pikselach ekranu.
     */
    static void draw(DrawContext c, String s, float x, float y, float size, boolean b, int argb, boolean shadow) {
        Typeface t = tf(b);
        Ui.pxBegin(c);
        try {
            float S = Ui.pxSX;
            int px = Math.max(4, Math.round(size * S));
            Face f = t.face(px);
            for (int i = 0; i < s.length(); ) {           // najpierw wszystkie litery do atlasu, potem jedno przesłanie
                int cp = s.codePointAt(i);
                i += Character.charCount(cp);
                f.glyph(cp);
            }
            f.uploadIfDirty();
            float ox = Ui.pxOX + x * Ui.pxSX, oy = Ui.pxOY + y * Ui.pxSY;
            int top = Math.round(oy);
            float pen = ox;
            if (shadow) {
                int sh = ((argb >>> 24) * 3 / 4) << 24 | ((argb >> 16 & 255) / 5) << 16 | ((argb >> 8 & 255) / 5) << 8 | (argb & 255) / 5;
                int d = Math.max(1, Math.round(S * 0.5f));
                run(c, f, s, pen + d, top + d, sh);
            }
            run(c, f, s, pen, top, argb);
        } finally {
            Ui.pxEnd(c);
        }
    }

    private static void run(DrawContext c, Face f, String s, float pen, int top, int argb) {
        int base = top + f.baseline;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            int[] g = f.glyph(cp);
            if (g[2] > 0) {
                c.drawTexture(RenderLayer::getGuiTextured, f.id, Math.round(pen) + g[4], base + g[5],
                        (float) g[0], (float) g[1], g[2], g[3], ATLAS, ATLAS, argb);
            }
            pen += f.tf.glyph(cp)[1] * f.scale;
        }
    }

    private static Face world, worldBold;

    /**
     * Krój do tekstu w świecie 3D (Cinematic Text): duże litery i wygładzanie dwuliniowe tekstury,
     * żeby z daleka nie migotały. null, gdy czcionka niedostępna.
     */
    public static Face worldFace(boolean b) {
        if (!ready()) return null;
        Face f = b ? worldBold : world;
        if (f == null) {
            f = new Face(tf(b), 96, "_world", true);
            f.dirty = true;
            if (b) worldBold = f; else world = f;
        }
        return f;
    }

    static float width(String s, float size, boolean b) {
        return tf(b).widthEm(s) * size;
    }
}
