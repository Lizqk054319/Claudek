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

import java.util.List;

/**
 * Cinematic Text: tekst aktualnej piosenki ze Spotify wisi na niebie przed graczem.
 * Bieżąca linia podświetla się litera po literze (jak w Spotify), z miękką poświatą zaśpiewanych liter;
 * poprzednia odpływa w górę i gaśnie, następna czeka niżej. Na starcie utworu: tytuł i wykonawca.
 * Tekst jest w świecie (teren, drzewa i chmury go zasłaniają), a za kamerą podąża powoli, "filmowo".
 * Teksty: lrclib.net (czasy linii, czasem słów). Czasy liter liczymy z czasu linii, gdy brak czasów słów.
 */
public final class CinematicText {
    private CinematicText() {}

    private static final Identifier GLOW = Identifier.of("holovis", "textures/misc/glow.png");
    private static final int LIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;

    private static float yaw = Float.NaN;       // kierunek kotwicy (płynnie goni kamerę)
    private static float scroll = -1f;          // płynny indeks linii
    private static float show;                  // 0..1 widoczność całości
    private static String trackKey = "";
    private static long trackSince;
    private static long lastNs = System.nanoTime();

    // baza płaszczyzny tekstu (w świecie): prawo, dół; środek
    private static final Vector3f RT = new Vector3f(), DN = new Vector3f(), CEN = new Vector3f(), FW = new Vector3f();
    private static float back;                  // przesunięcie w głąb (cień za literami, bez migotania głębi)
    private static float maxLineW, emWorld0;              // maks. szerokość linii w świecie (ok. 56° pola widzenia)

    public static void render(WorldRenderContext ctx) {
        HoloConfig cfg = HoloConfig.get();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (cfg.cinDemo != Spotify.demo) Spotify.setDemo(cfg.cinDemo && cfg.cinematic);
        long ns = System.nanoTime();
        float dt = Math.min(0.1f, (ns - lastNs) / 1e9f);
        lastNs = ns;

        boolean active = cfg.cinematic && mc.player != null && ctx.camera() != null && Spotify.running && Spotify.playing;
        show += ((active ? 1f : 0f) - show) * Math.min(1f, dt * 3f);
        if (show < 0.01f || ctx.camera() == null) { if (!active) yaw = Float.NaN; return; }

        UiFont.Face face = UiFont.worldFace(true);
        VertexConsumerProvider vcp = ctx.consumers();
        if (face == null || vcp == null || ctx.matrixStack() == null) return;

        // ---- kotwica na niebie ----
        float camYaw = ctx.camera().getYaw();
        if (Float.isNaN(yaw)) yaw = camYaw;
        if (cfg.cinFollow) {
            float d = MathHelper.wrapDegrees(camYaw - yaw);
            yaw += d * Math.min(1f, dt * 1.4f);          // leniwe podążanie: obraz "płynie" za graczem
        }
        float elev = 8f + 37f * MathHelper.clamp(cfg.cinHeight, 0f, 1f);
        int rd = mc.options.getClampedViewDistance() * 16;
        float dist = MathHelper.clamp(rd * 0.55f, 40f, 110f);
        double yr = Math.toRadians(yaw), er = Math.toRadians(elev);
        // kierunek patrzenia Minecrafta: yaw 0 = +Z (południe), rośnie w stronę -X
        float fx = (float) (-Math.sin(yr) * Math.cos(er)), fy = (float) Math.sin(er), fz = (float) (Math.cos(yr) * Math.cos(er));
        CEN.set(fx * dist, fy * dist, fz * dist);
        Vector3f f = new Vector3f(fx, fy, fz);
        FW.set(f);
        RT.set(f).cross(0f, 1f, 0f).normalize();            // w prawo z punktu widzenia gracza (patrząc na +Z, prawo = -X)
        DN.set(RT).cross(f).normalize();                     // w dół płaszczyzny tekstu
        if (DN.y > 0) DN.negate();

        // rozmiar: kątowa wysokość litery
        float sizeDeg = 2.0f + 3.6f * MathHelper.clamp(cfg.cinSize, 0f, 1f);
        float emWorld = (float) (dist * Math.tan(Math.toRadians(sizeDeg)));
        float k = emWorld / face.px;                          // jednostek świata na piksel czcionki
        maxLineW = (float) (2 * dist * Math.tan(Math.toRadians(28)));
        emWorld0 = emWorld;

        Matrix4f m = ctx.matrixStack().peek().getPositionMatrix();
        int acc = cfg.cinColor.rgb();
        long pos = Spotify.position();
        List<Lyrics.Line> lines = Lyrics.lines;
        int st = Lyrics.state;

        String key = Spotify.artist + "|" + Spotify.title;
        if (!key.equals(trackKey)) { trackKey = key; trackSince = System.currentTimeMillis(); scroll = -1f; }
        long sinceStart = System.currentTimeMillis() - trackSince;

        face.uploadIfDirty();
        // Dwie fazy: najpierw cały tekst, potem cała poświata. Immediate kończy bufor poprzedniej warstwy,
        // gdy prosimy o inną, więc nie wolno przeplatać zapisu do dwóch warstw.
        for (int phase = 0; phase < 2; phase++) {
            RenderLayer layer = phase == 0 ? RenderLayer.getText(face.id) : RenderLayer.getEyes(GLOW);
            VertexConsumer buf = vcp.getBuffer(layer);
            VertexConsumer txt = phase == 0 ? buf : null, glow = phase == 1 ? buf : null;
            content(txt, glow, face, m, cfg, acc, pos, lines, st, sinceStart, emWorld, k, dt);
            if (vcp instanceof VertexConsumerProvider.Immediate imm) imm.draw(layer);
        }
    }

    private static void content(VertexConsumer txt, VertexConsumer glow, UiFont.Face face, Matrix4f m, HoloConfig cfg,
                                int acc, long pos, List<Lyrics.Line> lines, int st, long sinceStart, float emWorld, float k, float dt) {
        int cur = st == 2 ? Lyrics.indexAt(pos) : -1;
        boolean intro = st != 2 || cur < 0 || sinceStart < 3500;
        float lyrIn = MathHelper.clamp((sinceStart - 3300) / 700f, 0f, 1f);
        if (intro) {
            // tytuł i wykonawca na starcie utworu (albo gdy brak zsynchronizowanego tekstu)
            float fade = st == 2 ? (cur < 0 ? 1f : MathHelper.clamp((3500 - sinceStart) / 600f, 0f, 1f))
                    : MathHelper.clamp(1f - (sinceStart - 6000) / 1500f, 0f, 1f);
            if (fade > 0.01f) {
                float ia = show * fade * MathHelper.clamp(sinceStart / 900f, 0f, 1f);
                String t = Spotify.title.isEmpty() ? Spotify.track : Spotify.title;
                line(txt, glow, face, m, t, 0f, k * 1.15f, ia, 0xFFFFFF, acc, -1f, cfg.cinGlow);
                if (!Spotify.artist.isEmpty())
                    line(txt, glow, face, m, Spotify.artist, emWorld * 1.35f, k * 0.62f, ia * 0.75f, 0xD8D4E8, acc, -1f, false);
                if (st == 3 || st == 4)
                    line(txt, glow, face, m, st == 3 ? "brak zsynchronizowanego tekstu" : "brak tekstu", emWorld * 2.3f, k * 0.45f, ia * 0.5f, 0xB8B4C8, acc, -1f, false);
            }
        }
        if (st == 2 && !lines.isEmpty() && cur >= 0 && lyrIn > 0f) {
            if (txt != null) {                      // przewijanie liczymy raz na klatkę
                if (scroll < 0f) scroll = cur;
                scroll += (cur - scroll) * Math.min(1f, dt * 5f);
            }
            float spacing = emWorld * 1.55f;
            for (int i = Math.max(0, cur - 1); i <= Math.min(lines.size() - 1, cur + 1); i++) {
                float d = i - scroll;
                float ad = Math.abs(d);
                float a = show * lyrIn * MathHelper.clamp(1f - ad * 0.62f, 0f, 1f);
                if (!cfg.cinContext && i != cur) a *= MathHelper.clamp(1f - ad * 2.2f, 0f, 1f);
                if (a < 0.02f) continue;
                float sc = 1f - 0.36f * Math.min(1f, ad);
                String text = lines.get(i).text();
                float off = d * spacing;
                if (text.isEmpty()) {
                    // przerwa instrumentalna: trzy pulsujące kropki
                    if (i == cur) dots(glow, m, off, emWorld, a, acc);
                    continue;
                }
                float lit = i < cur ? text.length() : (i == cur ? Lyrics.lit(lines, i, pos) : 0f);
                line(txt, glow, face, m, text, off, k * sc, a, 0xFFFFFF, acc, i == cur ? lit : (i < cur ? 9999f : 0f), cfg.cinGlow && i == cur);
            }
        }
    }

    /** Pomija planszę z tytułem (np. po przeskoku w środek utworu). */
    public static void skipIntro() {
        trackKey = Spotify.artist + "|" + Spotify.title;
        trackSince = System.currentTimeMillis() - 10_000L;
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
        float so = f.px * 0.045f * k;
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
                    float aa = a * (lit < 0 ? 1f : 0.38f + 0.62f * amt);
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
                        int sh = ((int) (MathHelper.clamp(aa * 0.35f, 0f, 1f) * 255) << 24);
                        back = emWorld0 * 0.08f;    // cień leży wyraźnie za literami: brak walki o bufor głębi
                        quadT(txt, m, gx0 + so, gy0 + so - rise, gx1 + so, gy1 + so - rise, u0, v0, u1, v1, sh);
                        back = 0f;
                    } else {
                        int col = lit < 0 ? base : Gfx.mix(0xCFCBE0, 0xFFFFFF, amt);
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
