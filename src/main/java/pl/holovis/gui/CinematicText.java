package pl.holovis.gui;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import pl.holovis.Gfx;
import pl.holovis.HoloConfig;
import pl.holovis.Lyrics;
import pl.holovis.Spotify;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Cinematic Text: tekst aktualnej piosenki ze Spotify rozsypany po niebie.
 * Każda linia dzieli się na krótkie frazy (pojedyncze słowa albo 2-3 słowa), które pojawiają się
 * w różnych miejscach nieba dokładnie wtedy, gdy są śpiewane, i podświetlają się litera po literze.
 * Frazy są przypięte do nieba (nie podążają za kamerą): obracasz się, a one zostają na swoim miejscu.
 * Nowa linia pojawia się tam, gdzie wtedy patrzysz, i omija frazy, które jeszcze nie zgasły.
 * Tekst jest w świecie (teren go zasłania). Teksty: lrclib.net; czasy liter: Lyrics.charTimes.
 */
public final class CinematicText {
    private CinematicText() {}

    private static final Identifier GLOW = Identifier.of("holovis", "textures/misc/glow.png");
    private static final int LIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;

    /** Fraza na niebie: fragment linii [start, start+len) i jej miejsce (kąty w stopniach). */
    private static final class Chunk {
        final String text;
        final int start;
        final float scale;
        float yaw, elev, hw, hh;     // środek i połowa rozmiaru (stopnie)
        Chunk(String text, int start, float scale) { this.text = text; this.start = start; this.scale = scale; }
    }

    private static final class Layout {
        final List<Chunk> chunks = new ArrayList<>();
        boolean placed;
        float anchor;               // kierunek (yaw) w chwili pojawienia się linii
    }

    private static final Map<Integer, Layout> LAYOUTS = new HashMap<>();
    private static final int INTRO = -1;
    private static List<Lyrics.Line> layoutFor;
    private static float show;                  // 0..1 widoczność całości
    private static float introVis;              // 0..1 plansza z tytułem
    private static String trackKey = "";
    private static long trackSince;
    private static long lastNs = System.nanoTime();
    private static float sizeDeg;
    private static int textCol = 0xFFFFFF, dimCol = 0xCFCBE0;   // litery zaśpiewane / jeszcze nie

    // baza płaszczyzny bieżącej frazy (w świecie): prawo, dół, środek, przód
    private static final Vector3f RT = new Vector3f(), DN = new Vector3f(), CEN = new Vector3f(), FW = new Vector3f();
    private static float back;                  // przesunięcie w głąb (cień i poświata za literami)
    private static float maxLineW, emWorld0;
    private static float dist;

    public static void render(WorldRenderContext ctx) {
        HoloConfig cfg = HoloConfig.get();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (cfg.cinDemo != Spotify.demo) Spotify.setDemo(cfg.cinDemo && cfg.cinematic);
        long ns = System.nanoTime();
        float dt = Math.min(0.1f, (ns - lastNs) / 1e9f);
        lastNs = ns;

        boolean active = cfg.cinematic && mc.player != null && ctx.camera() != null && Spotify.running && Spotify.playing;
        show += ((active ? 1f : 0f) - show) * Math.min(1f, dt * 3f);
        if (show < 0.01f || ctx.camera() == null) return;

        UiFont.Face face = UiFont.worldFace(true);
        VertexConsumerProvider vcp = ctx.consumers();
        if (face == null || vcp == null || ctx.matrixStack() == null) return;

        int rd = mc.options.getClampedViewDistance() * 16;
        dist = MathHelper.clamp(rd * 0.55f, 40f, 110f);
        sizeDeg = 2.4f + 3.6f * MathHelper.clamp(cfg.cinSize, 0f, 1f);
        float emWorld = (float) (dist * Math.tan(Math.toRadians(sizeDeg)));
        float k = emWorld / face.px;                          // jednostek świata na piksel czcionki
        maxLineW = (float) (2 * dist * Math.tan(Math.toRadians(28)));
        emWorld0 = emWorld;

        Matrix4f m = ctx.matrixStack().peek().getPositionMatrix();
        int acc = cfg.cinColor.rgb();
        textCol = cfg.cinTextColor.rgb();
        dimCol = Gfx.mix(textCol, 0x8A8798, 0.45f);
        long pos = Spotify.lyricPos();
        List<Lyrics.Line> lines = Lyrics.lines;
        int st = Lyrics.state;
        float camYaw = ctx.camera().getYaw();

        String key = Spotify.artist + "|" + Spotify.title;
        if (!key.equals(trackKey)) {
            trackKey = key;
            trackSince = System.currentTimeMillis();
            LAYOUTS.clear();
            introVis = 0f;
        }
        if (layoutFor != lines) {           // nowy tekst (albo przewinięcie po pobraniu) - układ od nowa
            layoutFor = lines;
            Layout intro = LAYOUTS.get(INTRO);
            LAYOUTS.clear();
            if (intro != null) LAYOUTS.put(INTRO, intro);
        }
        long sinceStart = System.currentTimeMillis() - trackSince;
        int cur = st == 2 ? Lyrics.indexAt(pos) : -1;
        boolean introOn = st == 2 ? (cur < 0 || sinceStart < 4500) : sinceStart < 7000;
        introVis += ((introOn ? 1f : 0f) - introVis) * Math.min(1f, dt * (introOn ? 2f : 3f));

        face.uploadIfDirty();
        // Dwie fazy: najpierw cały tekst, potem cała poświata. Immediate kończy bufor poprzedniej warstwy,
        // gdy prosimy o inną, więc nie wolno przeplatać zapisu do dwóch warstw.
        for (int phase = 0; phase < 2; phase++) {
            RenderLayer layer = phase == 0 ? RenderLayer.getText(face.id) : RenderLayer.getEyes(GLOW);
            VertexConsumer buf = vcp.getBuffer(layer);
            VertexConsumer txt = phase == 0 ? buf : null, glow = phase == 1 ? buf : null;
            content(txt, glow, face, m, cfg, acc, pos, lines, st, cur, camYaw, k);
            if (vcp instanceof VertexConsumerProvider.Immediate imm) imm.draw(layer);
        }
    }

    private static void content(VertexConsumer txt, VertexConsumer glow, UiFont.Face face, Matrix4f m, HoloConfig cfg,
                                int acc, long pos, List<Lyrics.Line> lines, int st, int cur, float camYaw, float k) {
        // ---- plansza z tytułem i wykonawcą (na starcie utworu) ----
        if (introVis > 0.01f) {
            Layout in = LAYOUTS.get(INTRO);
            if (in == null) {
                in = new Layout();
                String t = Spotify.title.isEmpty() ? Spotify.track : Spotify.title;
                in.chunks.add(new Chunk(t, 0, 1.3f));
                if (!Spotify.artist.isEmpty()) in.chunks.add(new Chunk(Spotify.artist, 0, 0.62f));
                if (st == 3 || st == 4) in.chunks.add(new Chunk(st == 3 ? "brak zsynchronizowanego tekstu" : "brak tekstu", 0, 0.45f));
                in.anchor = camYaw;
                float base = baseElev(cfg) + 4f;
                float y = base;
                for (Chunk c : in.chunks) {
                    measure(face, c);
                    c.yaw = in.anchor;
                    c.elev = y;
                    y -= c.hh * 2f + 0.6f;
                }
                in.placed = true;
                LAYOUTS.put(INTRO, in);
            }
            float a = show * introVis;
            for (int j = 0; j < in.chunks.size(); j++) {
                Chunk c = in.chunks.get(j);
                drawChunk(txt, glow, face, m, c, k, a * (j == 0 ? 1f : 0.75f), -1f, j == 0 ? textCol : dimCol, acc, j == 0 && cfg.cinGlow, (1f - introVis) * 0.4f);
            }
        } else {
            LAYOUTS.remove(INTRO);
        }

        if (st != 2 || lines.isEmpty()) return;
        long linger = 800 + (long) (2600 * MathHelper.clamp(cfg.cinLinger, 0f, 1f));
        int from = Math.max(0, (cur < 0 ? 0 : cur) - 4), to = Math.min(lines.size() - 1, cur + 1);
        for (int i = from; i <= to; i++) {
            Lyrics.Line ln = lines.get(i);
            long lineEnd = Lyrics.lineEnd(lines, i);
            if (ln.text().isEmpty()) {
                // przerwa instrumentalna: trzy pulsujące kropki tam, gdzie patrzysz
                if (i != cur) continue;
                float a = show * MathHelper.clamp((pos - ln.t()) / 500f, 0f, 1f) * MathHelper.clamp((lineEnd - pos) / 400f, 0f, 1f);
                if (a < 0.02f) continue;
                Layout lay = layout(i, lines, face, cfg, camYaw, pos);
                if (lay == null) continue;
                basis(lay.anchor, baseElev(cfg) + 2f);
                dots(glow, m, 0f, emWorld0, a, acc);
                continue;
            }
            long[] ct = Lyrics.charTimes(lines, i);
            int n = ln.text().length();
            float litLine = Lyrics.lit(lines, i, pos);
            Layout lay = LAYOUTS.get(i);
            List<Chunk> chunks = lay != null ? lay.chunks : split(ln.text(), i);   // podział liczymy raz, gdy linia już ma układ
            for (int j = 0; j < chunks.size(); j++) {
                Chunk proto = chunks.get(j);
                long tS = ct[Math.min(n, proto.start)];
                long tE = ct[Math.min(n, proto.start + proto.text.length())];
                long appear = tS - 350;
                long gone = Math.max(lineEnd, tE) + linger;
                float inA = MathHelper.clamp((pos - appear) / 450f, 0f, 1f);
                float outA = 1f - MathHelper.clamp((pos - gone) / 1100f, 0f, 1f);
                float a = show * inA * outA;
                if (a < 0.01f) continue;
                if (lay == null) lay = layout(i, lines, face, cfg, camYaw, pos);
                if (lay == null || j >= lay.chunks.size()) break;
                Chunk c = lay.chunks.get(j);
                float litC = litLine - c.start;
                // wejście: fraza wypływa lekko z dołu; wyjście: unosi się i gaśnie
                float drift = (1f - inA) * 0.35f - (1f - outA) * 0.45f;
                drawChunk(txt, glow, face, m, c, k * (0.94f + 0.06f * inA), a, litC, 0xFFFFFF, acc, cfg.cinGlow, drift);
            }
        }
        // sprzątanie starych układów
        if (txt != null && cur > 6) LAYOUTS.keySet().removeIf(idx -> idx != INTRO && idx < cur - 6);
    }

    private static float baseElev(HoloConfig cfg) { return 12f + 30f * MathHelper.clamp(cfg.cinHeight, 0f, 1f); }

    /** Podział linii na krótkie frazy: 1-3 słowa, do ~8-15 znaków, przerwa po przecinku; krótkie spójniki idą z następnym słowem. */
    private static List<Chunk> split(String text, int lineIdx) {
        List<Chunk> out = new ArrayList<>();
        java.util.Random r = new java.util.Random(text.hashCode() * 31L + lineIdx);
        List<int[]> words = new ArrayList<>();   // {start, end}
        int i = 0, n = text.length();
        while (i < n) {
            while (i < n && text.charAt(i) == ' ') i++;
            int s0 = i;
            while (i < n && text.charAt(i) != ' ') i++;
            if (i > s0) words.add(new int[]{s0, i});
        }
        int w = 0;
        while (w < words.size()) {
            int limit = 8 + r.nextInt(8);
            int first = w, last = w;
            while (last + 1 < words.size()) {
                int[] cw = words.get(last);
                char end = text.charAt(cw[1] - 1);
                if (",.;:!?…".indexOf(end) >= 0) break;                       // koniec frazy
                int len = words.get(last + 1)[1] - words.get(first)[0];
                if (len > limit || last - first >= 2) break;
                last++;
            }
            // nie zostawiaj wiszącego krótkiego słowa ("i", "w", "to") na końcu frazy
            if (last > first && last + 1 < words.size()) {
                int[] lw = words.get(last);
                if (lw[1] - lw[0] <= 2 && ",.;:!?…".indexOf(text.charAt(lw[1] - 1)) < 0) last--;
            }
            int s0 = words.get(first)[0], e0 = words.get(last)[1];
            out.add(new Chunk(text.substring(s0, e0), s0, 0.86f + r.nextFloat() * 0.3f));
            w = last + 1;
        }
        return out;
    }

    private static void measure(UiFont.Face f, Chunk c) {
        float w = 0f;
        for (int i = 0; i < c.text.length(); ) { int cp = c.text.codePointAt(i); i += Character.charCount(cp); w += f.advance(cp); }
        float em = sizeDeg * c.scale;
        c.hw = Math.min(28f, w / f.px * em) / 2f;
        c.hh = em * 0.62f;
    }

    /** Rozmieszcza frazy linii (raz): od lewej do prawej w kolejności śpiewu, losowo w pionie, z dala od widocznych fraz. */
    private static Layout layout(int idx, List<Lyrics.Line> lines, UiFont.Face face, HoloConfig cfg, float camYaw, long pos) {
        Layout lay = LAYOUTS.get(idx);
        if (lay != null) return lay;
        lay = new Layout();
        lay.anchor = camYaw;
        String text = lines.get(idx).text();
        if (!text.isEmpty()) lay.chunks.addAll(split(text, idx));
        java.util.Random r = new java.util.Random(text.hashCode() * 131L + idx * 7L + trackKey.hashCode());
        float spread = 36f + 54f * MathHelper.clamp(cfg.cinSpread, 0f, 1f);
        float base = baseElev(cfg);
        int n = lay.chunks.size();
        List<Chunk> others = new ArrayList<>();
        for (Map.Entry<Integer, Layout> e : LAYOUTS.entrySet()) {
            int key = e.getKey();
            if (key == INTRO ? introVis > 0.05f : key >= idx - 3) others.addAll(e.getValue().chunks);   // tylko frazy jeszcze widoczne
        }
        for (int j = 0; j < n; j++) {
            Chunk c = lay.chunks.get(j);
            measure(face, c);
            float slot = n <= 1 ? 0f : -spread / 2f + spread * j / (n - 1f);
            if (n == 2) slot *= 0.6f;
            float bestScore = -1e9f, by = 0f, be = 0f;
            for (int t = 0; t < 18; t++) {
                float yaw = lay.anchor + slot + (r.nextFloat() - 0.5f) * Math.max(6f, spread / Math.max(1, n) * 0.6f);
                float elev = base - 7f + r.nextFloat() * 19f;
                float sep = 99f;
                for (Chunk o : others) {
                    // margines: frazy nigdy się nie stykają (żeby słowa się nie zlewały, np. "blokto")
                    float dy = Math.abs(MathHelper.wrapDegrees(yaw - o.yaw)) - (c.hw + o.hw) - sizeDeg * 0.9f;
                    float de = Math.abs(elev - o.elev) - (c.hh + o.hh) - sizeDeg * 0.25f;
                    sep = Math.min(sep, Math.max(dy, de));
                }
                float score = Math.min(sep, 4f) - 0.02f * Math.abs(elev - base);
                if (score > bestScore) { bestScore = score; by = yaw; be = elev; }
            }
            c.yaw = by;
            c.elev = be;
            others.add(c);
        }
        lay.placed = true;
        LAYOUTS.put(idx, lay);
        return lay;
    }

    /** Ustawia płaszczyznę tekstu zwróconą do gracza w danym kierunku (yaw, wysokość w stopniach). */
    private static void basis(float yawDeg, float elevDeg) {
        double yr = Math.toRadians(yawDeg), er = Math.toRadians(elevDeg);
        // kierunek patrzenia Minecrafta: yaw 0 = +Z (południe), rośnie w stronę -X
        float fx = (float) (-Math.sin(yr) * Math.cos(er)), fy = (float) Math.sin(er), fz = (float) (Math.cos(yr) * Math.cos(er));
        FW.set(fx, fy, fz);
        CEN.set(fx * dist, fy * dist, fz * dist);
        RT.set(FW).cross(0f, 1f, 0f).normalize();            // w prawo z punktu widzenia gracza
        DN.set(RT).cross(FW).normalize();                    // w dół płaszczyzny tekstu
        if (DN.y > 0) DN.negate();
    }

    private static void drawChunk(VertexConsumer txt, VertexConsumer glow, UiFont.Face face, Matrix4f m, Chunk c, float k,
                                  float a, float lit, int base, int acc, boolean glowOn, float driftEm) {
        if (a < 0.01f) return;
        basis(c.yaw, c.elev);
        float kk = k * c.scale;
        float yOff = driftEm * face.px * kk;
        line(txt, glow, face, m, c.text, yOff, kk, a, base, acc, lit < 0 ? -1f : Math.max(0f, lit), glowOn);
    }

    /** Pomija planszę z tytułem (np. po przeskoku w środek utworu). */
    public static void skipIntro() {
        trackKey = Spotify.artist + "|" + Spotify.title;
        trackSince = System.currentTimeMillis() - 10_000L;
        introVis = 0f;
        LAYOUTS.clear();
    }

    /** Punkt na płaszczyźnie tekstu: (x w prawo, y w dół) w jednostkach świata, względem środka kotwicy. */
    private static float px(float x, float y) { return CEN.x + RT.x * x + DN.x * y + FW.x * back; }
    private static float py(float x, float y) { return CEN.y + RT.y * x + DN.y * y + FW.y * back; }
    private static float pz(float x, float y) { return CEN.z + RT.z * x + DN.z * y + FW.z * back; }

    private static void quadT(VertexConsumer v, Matrix4f m, float x0, float y0, float x1, float y1,
                              float u0, float v0, float u1, float v1, int col) {
        v.vertex(m, px(x0, y0), py(x0, y0), pz(x0, y0)).color(col).texture(u0, v0).light(LIGHT);
        v.vertex(m, px(x0, y1), py(x0, y1), pz(x0, y1)).color(col).texture(u0, v1).light(LIGHT);
        v.vertex(m, px(x1, y1), py(x1, y1), pz(x1, y1)).color(col).texture(u1, v1).light(LIGHT);
        v.vertex(m, px(x1, y0), py(x1, y0), pz(x1, y0)).color(col).texture(u1, v0).light(LIGHT);
        // druga strona (bez względu na odrzucanie tylnych ścian litery są widoczne)
        v.vertex(m, px(x1, y0), py(x1, y0), pz(x1, y0)).color(col).texture(u1, v0).light(LIGHT);
        v.vertex(m, px(x1, y1), py(x1, y1), pz(x1, y1)).color(col).texture(u1, v1).light(LIGHT);
        v.vertex(m, px(x0, y1), py(x0, y1), pz(x0, y1)).color(col).texture(u0, v1).light(LIGHT);
        v.vertex(m, px(x0, y0), py(x0, y0), pz(x0, y0)).color(col).texture(u0, v0).light(LIGHT);
    }

    private static void sprite(VertexConsumer v, Matrix4f m, float cx, float cy, float r, int col) {
        // czworokąt poświaty w płaszczyźnie tekstu, w obu kierunkach nawinięcia (zawsze widoczny)
        float x0 = cx - r, x1 = cx + r, y0 = cy - r, y1 = cy + r;
        float[][] p = {{x0, y0, 0, 0}, {x0, y1, 0, 1}, {x1, y1, 1, 1}, {x1, y0, 1, 0}};
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 4; i++) {
                float[] q = p[pass == 0 ? i : 3 - i];
                pl.holovis.WorldFx.vtx(v, m, px(q[0], q[1]), py(q[0], q[1]), pz(q[0], q[1]), col, q[2], q[3]);
            }
        }
    }

    private static int addCol(int rgb, float a) {
        a = MathHelper.clamp(a, 0f, 1f);
        return 0xFF000000 | ((int) (((rgb >> 16) & 255) * a) << 16) | ((int) (((rgb >> 8) & 255) * a) << 8) | (int) ((rgb & 255) * a);
    }

    /**
     * Jedna linia wyśrodkowana w poziomie. lit: liczba zaśpiewanych znaków (ułamek = litera w trakcie),
     * -1 = cała linia jednolita (tytuł). Litery niezaśpiewane są półprzezroczyste, zaśpiewane białe z poświatą.
     */
    private static void line(VertexConsumer txt, VertexConsumer glow, UiFont.Face f, Matrix4f m, String s, float yOff,
                             float k, float a, int base, int acc, float lit, boolean glowOn) {
        if (s.isEmpty() || a < 0.02f) return;
        for (int i = 0; i < s.length(); ) {          // litery do atlasu przed rysowaniem
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            f.glyph(cp);
        }
        f.uploadIfDirty();
        float w = 0f;
        for (int i = 0; i < s.length(); ) { int cp = s.codePointAt(i); i += Character.charCount(cp); w += f.advance(cp); }
        if (w * k > maxLineW && w > 0) k = maxLineW / w;   // długie linie: mniejsze litery zamiast wychodzenia poza ekran
        float pen = -w / 2f;                          // w pikselach czcionki
        float top = -f.px * 0.5f;
        float atlas = UiFont.Face.ATLAS_SIZE;
        float so = f.px * 0.03f * k;
        for (int pass = 0; pass < 2; pass++) {       // najpierw wszystkie cienie, potem litery
            float pen2 = pen;
            int idx = 0;
            for (int i = 0; i < s.length(); idx++) {
                int cp = s.codePointAt(i);
                i += Character.charCount(cp);
                int[] g = f.glyph(cp);
                float amt = lit < 0 ? 1f : MathHelper.clamp(lit - idx, 0f, 1f);
                if (g[2] > 0) {
                    float gx0 = (pen2 + g[4]) * k, gy0 = (top + f.baseline + g[5]) * k + yOff;
                    float gx1 = gx0 + g[2] * k, gy1 = gy0 + g[3] * k;
                    // litera "unosi się" lekko w chwili podświetlenia
                    float rise = lit < 0 ? 0f : -(1f - amt) * f.px * 0.06f * k;
                    float aa = a * (lit < 0 ? 1f : 0.5f + 0.5f * amt);
                    float u0 = g[0] / atlas, v0 = g[1] / atlas, u1 = (g[0] + g[2]) / atlas, v1 = (g[1] + g[3]) / atlas;
                    if (txt == null) {
                        if (pass == 1 && glowOn && amt > 0.01f && cp != ' ' && glow != null) {
                            float cx = (gx0 + gx1) / 2f, cy = (gy0 + gy1) / 2f - rise;
                            back = emWorld0 * 0.04f;   // poświata za literami: świeci wokół nich, nie miga na nich
                            sprite(glow, m, cx, cy, f.px * k * 0.75f, addCol(acc, 0.22f * amt * a));
                            back = 0f;
                        }
                    } else if (pass == 0) {
                        // delikatny cień pod literą (czytelność na jasnym niebie)
                        int sh = ((int) (MathHelper.clamp(aa * 0.28f, 0f, 1f) * 255) << 24);
                        back = emWorld0 * 0.08f;    // cień leży wyraźnie za literami: brak walki o bufor głębi
                        quadT(txt, m, gx0 + so, gy0 + so - rise, gx1 + so, gy1 + so - rise, u0, v0, u1, v1, sh);
                        back = 0f;
                    } else {
                        int col = lit < 0 ? base : Gfx.mix(dimCol, textCol, amt);
                        int c = ((int) (MathHelper.clamp(aa, 0f, 1f) * 255) << 24) | (col & 0xFFFFFF);
                        quadT(txt, m, gx0, gy0 - rise, gx1, gy1 - rise, u0, v0, u1, v1, c);
                    }
                }
                pen2 += f.advance(cp);
            }
        }
    }

    private static void dots(VertexConsumer glow, Matrix4f m, float yOff, float em, float a, int acc) {
        if (glow == null) return;
        double t = System.currentTimeMillis() / 1000.0;
        for (int i = 0; i < 3; i++) {
            float p = (float) (0.5 + 0.5 * Math.sin(t * 3.2 - i * 0.9));
            float x = (i - 1) * em * 0.7f;
            sprite(glow, m, x, yOff, em * (0.18f + 0.08f * p), addCol(0xFFFFFF, (0.5f + 0.5f * p) * a));
            sprite(glow, m, x, yOff, em * 0.55f, addCol(acc, 0.25f * p * a));
        }
    }
}
