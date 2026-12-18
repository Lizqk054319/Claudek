package pl.holovis.gui;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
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
 * Cinematic Text: tekst aktualnej piosenki ze Spotify w świecie, kilka bloków przed graczem.
 * Każda linia dzieli się na krótkie frazy (1-3 słowa), rozsypane przed graczem. Fraza pojawia się dokładnie
 * wtedy, gdy jest śpiewana, i podświetla się litera po literze; po chwili gaśnie.
 * Napisy stoją w miejscu (nie chodzą za kamerą). Gdy gracz odejdzie albo odwróci się na dłużej niż ~5 s,
 * kolejne frazy pojawiają się przed nim w nowym miejscu, a stare gasną.
 * Nowa fraza nigdy nie wchodzi na starą: szuka wolnego miejsca, a gdy go brak - stara znika, zanim pojawi się nowa.
 * Teksty: lrclib.net; czasy liter: Lyrics.charTimes.
 */
public final class CinematicText {
    private CinematicText() {}

    private static final Identifier GLOW = Identifier.of("holovis", "textures/misc/glow.png");
    private static final int LIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;
    private static final long FADE_OUT = 900, KILL_FADE = 300, APPEAR_LEAD = 400, FADE_IN = 600;
    private static final float AWAY_DIST = 5f, AWAY_ANGLE = 110f;
    private static final long AWAY_MS = 5000;

    /** Miejsce, w którym stoją napisy: pozycja oczu gracza i kierunek patrzenia w chwili jego wybrania. */
    private static final class Anchor {
        final double x, y, z;
        final float yaw;
        Anchor(Vec3d p, float yaw) { x = p.x; y = p.y; z = p.z; this.yaw = yaw; }
    }

    /** Fraza: fragment linii [start, start+len), położenie na płaszczyźnie przed kotwicą (bloki) i czas życia. */
    private static final class Chunk {
        final String text;
        final int start;
        final float scale;
        float x, y, z, hw, hh;
        long appear, gone, killAt = Long.MAX_VALUE;
        boolean intro;
        Chunk(String text, int start, float scale) { this.text = text; this.start = start; this.scale = scale; }
    }

    private static final class Layout {
        final List<Chunk> chunks = new ArrayList<>();
        Anchor anchor;
    }

    private static final Map<Integer, Layout> LAYOUTS = new HashMap<>();
    private static final int INTRO = -1;
    private static List<Lyrics.Line> layoutFor;
    private static Anchor here;
    private static float awayMs;
    private static long lastPos = Long.MIN_VALUE;
    private static float show;                  // 0..1 widoczność całości
    private static float introVis;              // 0..1 plansza z tytułem
    private static boolean introKilled;         // tytuł ustąpił miejsca tekstowi
    private static String trackKey = "";
    private static long trackSince;
    private static long lastNs = System.nanoTime();
    private static float em;                    // wysokość litery w blokach
    private static float regionW, yBase, depth; // obszar przed graczem
    private static double camX, camY, camZ;
    private static int textCol = 0xFFFFFF, dimCol = 0xCFCBE0;   // litery zaśpiewane / jeszcze nie

    // baza płaszczyzny bieżącej frazy (względem kamery): prawo, dół, środek, w głąb
    private static final Vector3f RT = new Vector3f(), DN = new Vector3f(), CEN = new Vector3f(), FW = new Vector3f();
    private static float back;                  // przesunięcie w głąb (cień i poświata za literami)
    private static float maxLineW, emWorld0;

    public static void render(WorldRenderContext ctx) {
        HoloConfig cfg = HoloConfig.get();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (cfg.cinDemo != Spotify.demo) Spotify.setDemo(cfg.cinDemo && cfg.cinematic);
        long ns = System.nanoTime();
        float dt = Math.min(0.1f, (ns - lastNs) / 1e9f);
        lastNs = ns;

        if (cfg.cinematic) {
            // czcionkę przygotowujemy zawczasu (rasteryzacja + mipmapy), a nie w chwili pojawienia się pierwszej frazy
            UiFont.Face warm = UiFont.worldFace(true);
            if (warm != null) warm.uploadIfDirty();
        }
        boolean active = cfg.cinematic && mc.player != null && ctx.camera() != null && Spotify.running && Spotify.playing;
        show += ((active ? 1f : 0f) - show) * Math.min(1f, dt * 3f);
        if (show < 0.01f || ctx.camera() == null) { if (!active) { here = null; LAYOUTS.clear(); } return; }

        UiFont.Face face = UiFont.worldFace(true);
        VertexConsumerProvider vcp = ctx.consumers();
        if (face == null || vcp == null || ctx.matrixStack() == null) return;

        em = 0.22f + 0.5f * MathHelper.clamp(cfg.cinSize, 0f, 1f);
        regionW = 4f + 10f * MathHelper.clamp(cfg.cinSpread, 0f, 1f);
        yBase = -0.5f + 2.5f * MathHelper.clamp(cfg.cinHeight, 0f, 1f);
        depth = 3f + 9f * MathHelper.clamp(cfg.cinDistance, 0f, 1f);
        float k = em / face.px;                               // bloków na piksel czcionki
        maxLineW = regionW;
        emWorld0 = em;
        textCol = cfg.cinTextColor.rgb();
        dimCol = Gfx.mix(textCol, 0x8A8798, 0.45f);

        Vec3d cam = ctx.camera().getPos();
        camX = cam.x; camY = cam.y; camZ = cam.z;
        float camYaw = ctx.camera().getYaw();
        Matrix4f m = ctx.matrixStack().peek().getPositionMatrix();
        int acc = cfg.cinColor.rgb();
        long pos = Spotify.lyricPos();
        List<Lyrics.Line> lines = Lyrics.lines;
        int st = Lyrics.state;

        String key = Spotify.artist + "|" + Spotify.title;
        if (!key.equals(trackKey)) {
            trackKey = key;
            trackSince = System.currentTimeMillis();
            LAYOUTS.clear();
            introVis = 0f;
            introKilled = false;
        }
        if (layoutFor != lines || pos < lastPos - 1500 || pos > lastPos + 5000) {   // nowy tekst albo przewinięcie
            layoutFor = lines;
            Layout intro = LAYOUTS.get(INTRO);
            LAYOUTS.clear();
            if (intro != null) LAYOUTS.put(INTRO, intro);
        }
        lastPos = pos;

        // ---- gdzie stoją napisy: zostają w miejscu; po ~5 s nieobecności gracza przenoszą się przed niego ----
        if (here == null) here = new Anchor(cam, camYaw);
        double hd = Math.hypot(cam.x - here.x, cam.z - here.z);
        boolean away = hd > AWAY_DIST || Math.abs(cam.y - here.y) > 4 || Math.abs(MathHelper.wrapDegrees(camYaw - here.yaw)) > AWAY_ANGLE;
        awayMs = away ? awayMs + dt * 1000f : 0f;
        if (awayMs > AWAY_MS) {
            for (Layout l : LAYOUTS.values()) if (l.anchor == here) for (Chunk c : l.chunks) c.killAt = Math.min(c.killAt, pos);
            if (LAYOUTS.containsKey(INTRO)) introKilled = true;
            here = new Anchor(cam, camYaw);
            awayMs = 0f;
        }

        long sinceStart = System.currentTimeMillis() - trackSince;
        int cur = st == 2 ? Lyrics.indexAt(pos) : -1;
        boolean introOn = !introKilled && (st == 2 ? (cur < 0 || sinceStart < 4500) : sinceStart < 7000);
        introVis += ((introOn ? 1f : 0f) - introVis) * Math.min(1f, dt * (introOn ? 2f : 3f));

        face.uploadIfDirty();
        // Dwie fazy: najpierw cały tekst, potem cała poświata. Immediate kończy bufor poprzedniej warstwy,
        // gdy prosimy o inną, więc nie wolno przeplatać zapisu do dwóch warstw.
        for (int phase = 0; phase < 2; phase++) {
            // gui_textured: odrzuca tylko piksele w pełni przezroczyste (warstwa tekstu świata ucina < 10% krycia,
            // przez co litery przy pojawianiu się były "ucięte"); bez mgły i światła - napisy zawsze pełnej jasności
            RenderLayer layer = phase == 0 ? RenderLayer.getGuiTextured(face.id) : RenderLayer.getEyes(GLOW);
            VertexConsumer buf = vcp.getBuffer(layer);
            VertexConsumer txt = phase == 0 ? buf : null, glow = phase == 1 ? buf : null;
            content(txt, glow, face, m, cfg, acc, pos, lines, st, cur, k);
            if (vcp instanceof VertexConsumerProvider.Immediate imm) imm.draw(layer);
        }
    }

    private static void content(VertexConsumer txt, VertexConsumer glow, UiFont.Face face, Matrix4f m, HoloConfig cfg,
                                int acc, long pos, List<Lyrics.Line> lines, int st, int cur, float k) {
        // ---- plansza z tytułem i wykonawcą (na starcie utworu) ----
        if (introVis > 0.01f) {
            Layout in = LAYOUTS.get(INTRO);
            if (in == null) {
                in = new Layout();
                in.anchor = here;
                String t = Spotify.title.isEmpty() ? Spotify.track : Spotify.title;
                in.chunks.add(new Chunk(t, 0, 1.3f));
                if (!Spotify.artist.isEmpty()) in.chunks.add(new Chunk(Spotify.artist, 0, 0.62f));
                if (st == 3 || st == 4) in.chunks.add(new Chunk(st == 3 ? "brak zsynchronizowanego tekstu" : "brak tekstu", 0, 0.45f));
                float y = yBase + 1.4f;
                for (Chunk c : in.chunks) {
                    measure(face, c);
                    c.intro = true;
                    c.x = 0f;
                    c.y = y;
                    c.appear = Long.MIN_VALUE;
                    c.gone = Long.MAX_VALUE;
                    y -= c.hh * 2f + em * 0.25f;
                }
                LAYOUTS.put(INTRO, in);
            }
            float a = show * introVis;
            for (int j = 0; j < in.chunks.size(); j++) {
                Chunk c = in.chunks.get(j);
                drawChunk(txt, glow, face, m, in.anchor, c, k, a * (j == 0 ? 1f : 0.75f), -1f, j == 0 ? textCol : dimCol, acc,
                        j == 0 && cfg.cinGlow, -(1f - introVis) * 0.4f);
            }
        } else if (txt != null) {
            LAYOUTS.remove(INTRO);
        }

        if (st != 2 || lines.isEmpty()) return;
        long linger = 800 + (long) (2600 * MathHelper.clamp(cfg.cinLinger, 0f, 1f));
        int from = Math.max(0, (cur < 0 ? 0 : cur) - 4), to = Math.min(lines.size() - 1, cur + 1);
        for (int i = from; i <= to; i++) {
            Lyrics.Line ln = lines.get(i);
            long lineEnd = Lyrics.lineEnd(lines, i);
            if (ln.text().isEmpty()) {
                // przerwa instrumentalna: trzy pulsujące kropki przed graczem
                if (i != cur || glow == null) continue;
                float a = show * MathHelper.clamp((pos - ln.t()) / 500f, 0f, 1f) * MathHelper.clamp((lineEnd - pos) / 400f, 0f, 1f);
                if (a < 0.02f || here == null) continue;
                basis(here, 0f, yBase + 0.6f, 0f);
                dots(glow, m, 0f, em, a, acc);
                continue;
            }
            Layout lay = LAYOUTS.get(i);
            if (lay == null) {
                // układ powstaje, gdy pierwsza fraza linii ma się pojawić
                long[] ct = Lyrics.charTimes(lines, i);
                if (pos < ct[0] - APPEAR_LEAD) continue;
                lay = layout(i, lines, face, cfg, linger, lineEnd);
            }
            float litLine = Lyrics.lit(lines, i, pos);
            for (Chunk c : lay.chunks) {
                float inA = smooth(MathHelper.clamp((pos - c.appear) / (float) FADE_IN, 0f, 1f));
                float outA = 1f - smooth(MathHelper.clamp((pos - c.gone) / (float) FADE_OUT, 0f, 1f));
                float killA = 1f - smooth(MathHelper.clamp((pos - c.killAt) / (float) KILL_FADE, 0f, 1f));
                float a = show * inA * outA * killA;
                if (a < 0.01f) continue;
                // wejście: fraza wypływa lekko z dołu; wyjście: unosi się i gaśnie
                float drift = (1f - inA) * 0.35f - (1f - Math.min(outA, killA)) * 0.45f;
                drawChunk(txt, glow, face, m, lay.anchor, c, k * (0.94f + 0.06f * inA), a, litLine - c.start,
                        textCol, acc, cfg.cinGlow, drift);
            }
        }
        // sprzątanie starych układów
        if (txt != null && cur > 6) LAYOUTS.keySet().removeIf(idx -> idx != INTRO && idx < cur - 6);
    }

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
        float e = em * c.scale;
        c.hw = Math.min(regionW, w / f.px * e) / 2f;
        c.hh = e * 0.62f;
    }

    /** Czy dwie frazy byłyby na ekranie w tym samym czasie. */
    private static boolean overlapsInTime(Chunk a, Chunk b) {
        if (a.intro || b.intro) return introVis > 0.05f;
        long aEnd = end(a), bEnd = end(b);
        return a.appear < bEnd && b.appear < aEnd;
    }

    /** Płynny początek i koniec przejścia (bez szarpnięcia na starcie animacji). */
    private static float smooth(float t) { return t * t * (3f - 2f * t); }

    /** Koniec widoczności frazy (bez przepełnienia, gdy fraza nie ma wymuszonego zniknięcia). */
    private static long end(Chunk c) {
        long e = c.gone == Long.MAX_VALUE ? Long.MAX_VALUE : c.gone + FADE_OUT;
        if (c.killAt != Long.MAX_VALUE) e = Math.min(e, c.killAt + KILL_FADE);
        return e;
    }

    /** Odstęp między prostokątami fraz (ujemny = nachodzą), z marginesem, żeby słowa się nie zlewały. */
    private static float gap(float x, float y, Chunk c, Chunk o) {
        float dx = Math.abs(x - o.x) - (c.hw + o.hw) - em * 0.7f;
        float dy = Math.abs(y - o.y) - (c.hh + o.hh) - em * 0.2f;
        return Math.max(dx, dy);
    }

    /**
     * Rozmieszcza frazy linii (raz): od lewej do prawej w kolejności śpiewu, losowo w pionie,
     * w wolnych miejscach. Gdy wolnego miejsca brak, stara fraza znika, zanim pojawi się nowa.
     */
    private static Layout layout(int idx, List<Lyrics.Line> lines, UiFont.Face face, HoloConfig cfg, long linger, long lineEnd) {
        Layout lay = new Layout();
        lay.anchor = here;
        String text = lines.get(idx).text();
        lay.chunks.addAll(split(text, idx));
        long[] ct = Lyrics.charTimes(lines, idx);
        int len = text.length();
        java.util.Random r = new java.util.Random(text.hashCode() * 131L + idx * 7L + trackKey.hashCode());
        int n = lay.chunks.size();
        float y0 = yBase - 0.6f, y1 = yBase + 1.8f;
        List<Chunk> others = new ArrayList<>();
        for (Layout l : LAYOUTS.values()) if (l.anchor == here) others.addAll(l.chunks);
        for (int j = 0; j < n; j++) {
            Chunk c = lay.chunks.get(j);
            measure(face, c);
            c.appear = ct[Math.min(len, c.start)] - APPEAR_LEAD;
            long tE = ct[Math.min(len, c.start + c.text.length())];
            c.gone = Math.max(lineEnd, tE) + linger;
            c.z = (r.nextFloat() - 0.5f) * 0.6f;
            float slot = -regionW / 2f + regionW * (j + 0.5f) / n;
            float bestFree = 1e9f, bfx = slot, bfy = yBase + 0.6f;      // najlepsze wolne miejsce (najbliżej slotu)
            float bestSep = -1e9f, bsx = slot, bsy = yBase + 0.6f;      // najmniej kolidujące, gdy wolnego brak
            for (int t = 0; t < 48; t++) {
                float cx = t < 24 ? slot + (r.nextFloat() - 0.5f) * Math.max(1.5f, regionW / n)
                        : -regionW / 2f + r.nextFloat() * regionW;
                cx = MathHelper.clamp(cx, -regionW / 2f + c.hw, regionW / 2f - c.hw);
                float cy = y0 + c.hh + r.nextFloat() * Math.max(0.01f, (y1 - y0) - 2 * c.hh);
                float sep = 99f;
                for (Chunk o : others) if (overlapsInTime(c, o)) sep = Math.min(sep, gap(cx, cy, c, o));
                if (sep >= 0f) {
                    float cost = Math.abs(cx - slot) * 0.6f + Math.abs(cy - (yBase + 0.6f)) * 0.4f;
                    if (cost < bestFree) { bestFree = cost; bfx = cx; bfy = cy; }
                } else if (sep > bestSep) { bestSep = sep; bsx = cx; bsy = cy; }
            }
            if (bestFree < 1e9f) { c.x = bfx; c.y = bfy; }
            else {
                c.x = bsx; c.y = bsy;
                // brak miejsca: frazy, na które weszłaby nowa, gasną wcześniej, zanim ona się pojawi
                for (Chunk o : others) {
                    if (!overlapsInTime(c, o) || gap(c.x, c.y, c, o) >= 0f) continue;
                    if (o.intro) introKilled = true;
                    else o.killAt = Math.min(o.killAt, c.appear - KILL_FADE);
                }
            }
            others.add(c);
        }
        LAYOUTS.put(idx, lay);
        return lay;
    }

    /** Płaszczyzna frazy: stoi pionowo przed kotwicą i jest zwrócona do miejsca, w którym stał gracz. */
    private static void basis(Anchor an, float x, float y, float z) {
        double yr = Math.toRadians(an.yaw);
        // kierunek patrzenia Minecrafta: yaw 0 = +Z (południe), rośnie w stronę -X
        float fx = (float) -Math.sin(yr), fz = (float) Math.cos(yr);
        float rx = -fz, rz = fx;                              // w prawo z punktu widzenia gracza
        double wx = an.x + fx * (depth + z) + rx * x, wy = an.y + y, wz = an.z + fz * (depth + z) + rz * x;
        float nx = (float) (wx - an.x), nz = (float) (wz - an.z);
        float nl = (float) Math.sqrt(nx * nx + nz * nz);
        if (nl < 1e-3f) { nx = fx; nz = fz; } else { nx /= nl; nz /= nl; }
        FW.set(nx, 0f, nz);
        RT.set(-nz, 0f, nx);
        DN.set(0f, -1f, 0f);
        CEN.set((float) (wx - camX), (float) (wy - camY), (float) (wz - camZ));
        // kamera z drugiej strony napisu: odwracamy, żeby tekst zawsze czytał się poprawnie
        if (-CEN.x * FW.x - CEN.z * FW.z > 0f) { RT.negate(); FW.negate(); }
    }

    private static void drawChunk(VertexConsumer txt, VertexConsumer glow, UiFont.Face face, Matrix4f m, Anchor an, Chunk c, float k,
                                  float a, float lit, int base, int acc, boolean glowOn, float driftEm) {
        if (a < 0.01f || an == null) return;
        basis(an, c.x, c.y, c.z);
        float kk = k * c.scale;
        float yOff = driftEm * face.px * kk;
        line(txt, glow, face, m, c.text, yOff, kk, a, base, acc, lit < 0 ? -1f : Math.max(0f, lit), glowOn);
    }

    /** Pomija planszę z tytułem (np. po przeskoku w środek utworu). */
    public static void skipIntro() {
        trackKey = Spotify.artist + "|" + Spotify.title;
        trackSince = System.currentTimeMillis() - 10_000L;
        introVis = 0f;
        introKilled = true;
        LAYOUTS.clear();
    }

    /** Zapomina miejsce napisów (następne pojawią się przed graczem) - np. po teleporcie w teście. */
    public static void resetPlace() {
        here = null;
        awayMs = 0f;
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
        // tylko przód: basis() zawsze obraca napis czytelnie do kamery, więc ta kolejność jest przednią ścianą
        // (podwójne ściany przy warstwie bez odrzucania tyłów dawałyby podwójne krycie)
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
