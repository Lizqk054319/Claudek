package pl.holovis;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;
import pl.holovis.HudRenderer.Element;
import pl.holovis.gui.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * Karta odtwarzacza: po otwarciu czatu (T) i najechaniu na element Spotify płynnie pojawia się okno
 * z tekstem piosenki w stylu karaoke (bieżąca linia podświetla się litera po literze), paskiem postępu,
 * przyciskami i głośnością. Rysowane jednym rendererem Ui (atlas kształtów + czcionka Poppins).
 */
public final class SpotifyOverlay {
    private SpotifyOverlay() {}

    private static final int W = 272, H = 240;
    public static final int CARD_W = W, CARD_H = H;
    /** true w edytorze HUD (L): karta jest tylko podglądem, bez klikania. */
    public static boolean editing;
    /** true podczas zmiany rozmiaru karty - karta nie znika, gdy kursor na chwilę ją opuści. */
    public static boolean pinned;
    private static int[] lastRect;

    private static final int BG = 0x0B0B11, TXT = 0xF4F2FA, MUTED = 0x8B88A3, DIM = 0x5E5B73;
    private static final Identifier IC_MUSIC = Ui.icon("music"), IC_PLAY = Ui.icon("play"), IC_PAUSE = Ui.icon("pause2"),
            IC_PREV = Ui.icon("prev"), IC_NEXT = Ui.icon("next"), IC_VOL = Ui.icon("volume"), IC_MUTE = Ui.icon("mute"),
            IC_MIC = Ui.icon("mic");   // zapas (tekst zsynchronizowany)

    private static boolean wasDown, dragging, volDrag;
    private static float dragRatio;
    private static long lastVolSend;
    private static float vis;              // 0..1 animacja pojawiania
    private static float scroll = -1f;     // płynnie animowany indeks linii
    private static float hPrevA, hPlayA, hNextA, barA, volA;   // płynne podświetlenia
    private static String lastTrack = "";
    private static long lastNs = System.nanoTime();

    // pole tekstu
    private static final int PAD = 16, LY1 = 58, LY2 = H - 90, LINE_H = 13, BLOCK_GAP = 8, WRAP_W = W - 2 * PAD;
    private static List<Lyrics.Line> wrapSrc;
    private static int wrapState = -1;
    private static List<List<String>> wrapped = new ArrayList<>();
    private static float[] centres = new float[0];

    /** Zawija linię po słowach (szerokość liczona pogrubioną czcionką, bo bieżąca linia jest pogrubiona). */
    private static List<String> wrapLine(String text, int maxW) {
        List<String> out = new ArrayList<>();
        if (text.isEmpty()) { out.add(""); return out; }
        StringBuilder cur = new StringBuilder();
        for (String word : text.split(" ")) {
            String test = cur.length() == 0 ? word : cur + " " + word;
            if (cur.length() > 0 && Ui.widthF(test, true, Ui.SIZE) > maxW) {
                out.add(cur.toString());
                cur = new StringBuilder(word);
            } else {
                cur = new StringBuilder(test);
            }
            while (Ui.widthF(cur.toString(), true, Ui.SIZE) > maxW && cur.length() > 1) {   // bardzo długie "słowo"
                String head = Ui.trim(cur.toString(), maxW, true);
                if (head.endsWith("…")) head = head.substring(0, head.length() - 1);
                if (head.isEmpty()) break;
                out.add(head);
                cur = new StringBuilder(cur.substring(head.length()));
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private static void ensureWrapped(List<Lyrics.Line> lines, int st) {
        if (lines == wrapSrc && st == wrapState) return;
        wrapSrc = lines;
        wrapState = st;
        wrapped = new ArrayList<>();
        centres = new float[lines.size()];
        float y = 0f;
        for (int i = 0; i < lines.size(); i++) {
            List<String> bl = wrapLine(lines.get(i).text(), WRAP_W);
            wrapped.add(bl);
            float h = Math.max(1, bl.size()) * LINE_H;
            centres[i] = y + h / 2f;
            y += h + BLOCK_GAP;
        }
    }

    /** Aktualny prostokąt karty na ekranie {x, y, szerokość, wysokość} albo null, gdy karta jest ukryta. */
    public static int[] cardRect() { return vis > 0.3f ? lastRect : null; }

    private static boolean in(double mx, double my, float x, float y, float w, float h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static String time(long ms) {
        long s = Math.max(0, ms / 1000);
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }

    private static int col(int rgb, float a) { return Gfx.argb(rgb, MathHelper.clamp(a, 0f, 1f)); }

    private static float ease(float cur, boolean on, float dt) { return cur + ((on ? 1f : 0f) - cur) * Math.min(1f, dt * 16f); }

    public static void render(Screen screen, DrawContext c, int mx, int my, float delta) {
        HoloConfig cfg = HoloConfig.get();
        MinecraftClient mc = MinecraftClient.getInstance();
        boolean down = GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        long ns = System.nanoTime();
        float dt = Math.min(0.1f, (ns - lastNs) / 1_000_000_000f);
        lastNs = ns;
        if (!cfg.spotify) { wasDown = down; dragging = false; vis = 0f; lastRect = null; return; }

        float cs = MathHelper.clamp(cfg.spCardScale, 0.5f, 1.6f);
        int cw = Math.round(W * cs), chh = Math.round(H * cs);
        int sw = screen.width, sh = screen.height;
        int[] ep = HudRenderer.pixelPos(Element.SPOTIFY, sw, sh);
        int[] es = HudRenderer.size(Element.SPOTIFY);
        int px = MathHelper.clamp(ep[0], 6, Math.max(6, sw - cw - 6));
        int py = ep[1] + es[1] + 4;
        if (py + chh > sh - 6) py = Math.max(6, ep[1] - chh - 4);

        boolean over = in(mx, my, ep[0], ep[1], es[0], es[1]) || in(mx, my, px - 4, py - 4, cw + 8, chh + 8);
        float goal = (over || dragging || volDrag || pinned) ? 1f : 0f;
        vis += (goal - vis) * Math.min(1f, dt * 12f);
        if (Math.abs(goal - vis) < 0.01f) vis = goal;
        if (vis < 0.02f) { wasDown = down; lastRect = null; return; }
        boolean live = !editing && vis > 0.6f && (over || dragging || volDrag);

        float a = vis * vis * (3f - 2f * vis);
        float slide = (1f - a) * 10f;
        lastRect = new int[]{px, py, cw, chh};

        // rysujemy w układzie karty (skala cs, lewy górny róg = 0,0); mysz przeliczamy tak samo
        float lmx = (mx - px) / cs, lmy = (my - py - slide) / cs;
        c.getMatrices().push();
        c.getMatrices().translate(px, py + slide, 400f);   // nad czatem (czat rysuje się wyżej w osi Z)
        c.getMatrices().scale(cs, cs, 1f);
        try {
            draw(c, cfg, lmx, lmy, a, dt, live, down);
        } finally {
            c.getMatrices().pop();
        }
        wasDown = down;
    }

    private static void draw(DrawContext c, HoloConfig cfg, float mx, float my, float a, float dt, boolean live, boolean down) {
        int c1 = cfg.spColor.rgb();
        int c2 = cfg.spGradient ? cfg.spColor2.rgb() : Gfx.mix(c1, 0x000000, 0.35f);

        // ---- karta ----
        Ui.shadow(c, 0, 0, W, H, 14, 0.9f * a);
        Ui.rrect(c, 0, 0, W, H, 14, col(BG, 0.985f * a));
        Ui.rrectV(c, 0, 0, W, 70, 14, col(c1, 0.13f * a), col(c1, 0f));
        Ui.outline(c, 0, 0, W, H, 14, col(0xFFFFFF, 0.07f * a));

        // ---- nagłówek: kafelek z ikoną, tytuł, wykonawca ----
        Ui.rrectV(c, PAD, 14, 30, 30, 8, col(c1, a), col(c2, a));
        boolean playing = Spotify.running && Spotify.playing;
        Ui.icon(c, IC_MUSIC, PAD + 8, 22, 14, col(0xFFFFFF, 0.95f * a));
        float tx = PAD + 40, maxW = W - tx - PAD - 22;
        String title = Spotify.title.isEmpty() ? (Spotify.running ? "Spotify" : "Nie wykryto Spotify") : Spotify.title;
        String artist = Spotify.running ? (Spotify.artist.isEmpty() ? (playing ? "Odtwarzanie" : "Pauza") : Spotify.artist)
                : "Uruchom Spotify na komputerze";
        Ui.bold(c, Ui.trim(title, (int) maxW, true), tx, 17, col(TXT, a));
        Ui.text(c, Ui.trim(artist, (int) maxW, false), tx, 30, col(MUTED, a));
        // korektor (gra) obok tytułu
        if (playing) {
            double t = System.currentTimeMillis() / 1000.0;
            for (int i = 0; i < 3; i++) {
                float bh = 4f + 8f * (float) (0.5 + 0.5 * Math.sin(t * (6.0 + i * 1.7) + i * 1.3));
                Ui.rrect(c, W - PAD - 13 + i * 5f, 35 - bh, 3f, bh, 1.5f, col(Gfx.mix(c1, c2, i / 2f), 0.9f * a));
            }
        } else if (Spotify.running) {
            Ui.icon(c, IC_PAUSE, W - PAD - 13, 23, 12, col(MUTED, 0.7f * a));
        }

        // ---- tekst piosenki ----
        drawLyrics(c, a, dt, c1);

        // ---- pasek postępu ----
        float bx = PAD, bw = W - 2 * PAD, by = H - 78;
        boolean canSeek = Spotify.running && Spotify.hasTimeline && Spotify.durMs > 0 && !Spotify.demo;
        boolean barHit = in(mx, my, bx - 4, by - 7, bw + 8, 17);
        barA = ease(barA, canSeek && (barHit || dragging), dt);
        if (Spotify.running && Spotify.hasTimeline && Spotify.durMs > 0) {
            float ratio = dragging ? dragRatio : MathHelper.clamp(Spotify.position() / (float) Spotify.durMs, 0f, 1f);
            float bh = 3f + barA;
            float yb = by + 1.5f - bh / 2f;
            Ui.rrect(c, bx, yb, bw, bh, bh / 2f, col(0xFFFFFF, 0.12f * a));
            float fw = bw * ratio;
            if (fw > 0.5f) Ui.rrectH(c, bx, yb, Math.max(bh, fw), bh, bh / 2f, col(c1, a), col(c2, a));
            if (barA > 0.02f) {
                Ui.circle(c, bx + fw, by + 1.5f, 5.5f * barA, col(0xFFFFFF, a));
            }
            long shown = dragging ? (long) (dragRatio * Spotify.durMs) : Spotify.position();
            Ui.small(c, time(shown), bx, by + 8, col(MUTED, a));
            String end = time(Spotify.durMs);
            Ui.small(c, end, bx + bw - Ui.widthF(end, false, 7f), by + 8, col(MUTED, a));

            if (canSeek && live && down && !wasDown && barHit) dragging = true;
            if (dragging) {
                dragRatio = MathHelper.clamp((mx - bx) / bw, 0f, 1f);
                if (!down) { Spotify.seek((long) (dragRatio * Spotify.durMs)); dragging = false; }
            }
        } else {
            dragging = false;
            Ui.rrect(c, bx, by, bw, 3, 1.5f, col(0xFFFFFF, 0.06f * a));
            Ui.small(c, "Przewijanie i czas: Windows 10/11", bx, by + 8, col(DIM, a));
        }

        // ---- przyciski ----
        float cy = H - 44, cx = W / 2f;
        boolean hPrev = live && in(mx, my, cx - 58, cy - 14, 28, 28);
        boolean hPlay = live && in(mx, my, cx - 17, cy - 17, 34, 34);
        boolean hNext = live && in(mx, my, cx + 30, cy - 14, 28, 28);
        hPrevA = ease(hPrevA, hPrev, dt);
        hPlayA = ease(hPlayA, hPlay, dt);
        hNextA = ease(hNextA, hNext, dt);

        if (hPrevA > 0.02f) Ui.circle(c, cx - 44, cy, 13, col(0xFFFFFF, 0.08f * hPrevA * a));
        if (hNextA > 0.02f) Ui.circle(c, cx + 44, cy, 13, col(0xFFFFFF, 0.08f * hNextA * a));
        Ui.icon(c, IC_PREV, cx - 51, cy - 7, 14, col(Gfx.mix(MUTED, TXT, hPrevA), a));
        Ui.icon(c, IC_NEXT, cx + 37, cy - 7, 14, col(Gfx.mix(MUTED, TXT, hNextA), a));

        float r = 15f + 1.2f * hPlayA;
        if (hPlayA > 0.02f) Ui.circle(c, cx, cy, r + 4f, col(c1, 0.18f * hPlayA * a));
        Ui.circle(c, cx, cy, r, col(0xFFFFFF, a));
        Identifier pi = Spotify.playing ? IC_PAUSE : IC_PLAY;
        Ui.icon(c, pi, cx - 7 + (Spotify.playing ? 0f : 1f), cy - 7, 14, col(BG, a));

        // ---- głośność ----
        float vy = H - 15, vx = PAD + 20, vw = W - 2 * PAD - 20 - 30;
        boolean vHit = in(mx, my, vx - 4, vy - 7, vw + 8, 14);
        volA = ease(volA, live && (vHit || volDrag), dt);
        if (Spotify.volume >= 0f) {
            float vol = MathHelper.clamp(Spotify.volume, 0f, 1f);
            Ui.icon(c, vol < 0.01f ? IC_MUTE : IC_VOL, PAD, vy - 6, 12, col(Gfx.mix(MUTED, TXT, volA), a));
            float bh = 3f + volA;
            Ui.rrect(c, vx, vy - bh / 2f, vw, bh, bh / 2f, col(0xFFFFFF, 0.12f * a));
            float fw = vw * vol;
            if (fw > 0.5f) Ui.rrect(c, vx, vy - bh / 2f, Math.max(bh, fw), bh, bh / 2f, col(Gfx.mix(0xD8D6E2, c1, volA), a));
            if (volA > 0.02f) Ui.circle(c, vx + fw, vy, 5f * volA, col(0xFFFFFF, a));
            String pct = Math.round(vol * 100) + "%";
            Ui.small(c, pct, W - PAD - Ui.widthF(pct, false, 7f), vy - 4, col(MUTED, a));
            if (live && down && !wasDown && vHit) volDrag = true;
            if (volDrag) {
                Spotify.volDragging = true;
                float nv = MathHelper.clamp((mx - vx) / vw, 0f, 1f);
                Spotify.volume = nv;
                long now = System.currentTimeMillis();
                if (now - lastVolSend > 90 || !down) { Spotify.setVolume(nv); lastVolSend = now; }
                if (!down) { volDrag = false; Spotify.volDragging = false; }
            }
        } else {
            Ui.icon(c, IC_VOL, PAD, vy - 6, 12, col(DIM, a));
            Ui.rrect(c, vx, vy - 1.5f, vw, 3, 1.5f, col(0xFFFFFF, 0.06f * a));
            Ui.small(c, "Win 10/11", W - PAD - Ui.widthF("Win 10/11", false, 7f), vy - 4, col(DIM, a));
        }

        if (live && down && !wasDown && !volDrag && !dragging && !Spotify.demo) {
            if (hPrev) Spotify.previous();
            else if (hPlay) Spotify.toggle();
            else if (hNext) Spotify.next();
        }
    }

    /** Pole tekstu: przewijane płynnie, bieżąca linia pogrubiona i podświetlana litera po literze. */
    private static void drawLyrics(DrawContext c, float a, float dt, int acc) {
        float mid = (LY1 + LY2) / 2f;
        String key = Spotify.artist + "|" + Spotify.title;
        if (!key.equals(lastTrack)) { lastTrack = key; scroll = -1f; }
        List<Lyrics.Line> lines = Lyrics.lines;
        int st = Lyrics.state;

        if (!Spotify.running) { center(c, "Brak połączenia ze Spotify", mid - 5, col(DIM, a)); return; }
        if (st == 1) { center(c, "Wczytywanie tekstu…", mid - 5, col(DIM, a)); return; }
        if (st == 4 || st == 0 || lines.isEmpty()) { center(c, "Brak tekstu dla tego utworu", mid - 5, col(DIM, a)); return; }

        long pos = Spotify.position();
        int cur = st == 2 ? Lyrics.indexAt(pos) : -1;
        float target;
        if (st == 2) target = Math.max(0, cur);
        else {
            float ratio = Spotify.durMs > 0 ? MathHelper.clamp(pos / (float) Spotify.durMs, 0f, 1f) : 0f;
            target = ratio * Math.max(0, lines.size() - 1);
        }
        if (scroll < 0f) scroll = target;
        scroll += (target - scroll) * Math.min(1f, dt * 6f);

        ensureWrapped(lines, st);
        int n = wrapped.size();
        int i0 = MathHelper.clamp((int) Math.floor(scroll), 0, n - 1);
        int i1 = Math.min(n - 1, i0 + 1);
        float frac = MathHelper.clamp(scroll - i0, 0f, 1f);
        float centre = centres[i0] + (centres[i1] - centres[i0]) * frac;
        float half = (LY2 - LY1) / 2f;

        for (int i = Math.max(0, i0 - 6); i <= Math.min(n - 1, i0 + 7); i++) {
            List<String> bl = wrapped.get(i);
            float bh = bl.size() * LINE_H;
            float yc = mid + (centres[i] - centre);
            boolean isCur = st == 2 && i == cur;
            String full = lines.get(i).text();

            if (full.isEmpty()) {
                // przerwa instrumentalna: trzy kropki, przy bieżącej pulsują
                float ea = edge(yc, half, mid) * a;
                if (ea < 0.02f) continue;
                double t = System.currentTimeMillis() / 1000.0;
                for (int k = 0; k < 3; k++) {
                    float p = isCur ? (float) (0.5 + 0.5 * Math.sin(t * 3.4 - k * 0.9)) : 0f;
                    Ui.circle(c, PAD + 3 + k * 9, yc, 2.2f + 0.8f * p, col(isCur ? Gfx.mix(MUTED, TXT, p) : DIM, ea));
                }
                continue;
            }

            float lit = st != 2 ? -1f : (i < cur ? 9999f : (isCur ? Lyrics.lit(lines, i, pos) : 0f));
            int consumed = 0;
            for (int k = 0; k < bl.size(); k++) {
                String row = bl.get(k);
                float ry = yc - bh / 2f + k * LINE_H;
                float ra = edge(ry + LINE_H / 2f, half, mid) * a;
                if (ra < 0.02f) { consumed += row.length() + 1; continue; }
                if (st != 2) {
                    float w = MathHelper.clamp(1f - Math.abs(i - scroll), 0f, 1f);
                    Ui.text(c, row, PAD, ry, col(Gfx.mix(MUTED, TXT, w), (0.6f + 0.4f * w) * ra));
                } else if (isCur) {
                    float rl = MathHelper.clamp(lit - consumed, 0f, row.length());
                    karaoke(c, row, PAD, ry, rl, ra, acc);
                } else if (i < cur) {
                    Ui.text(c, row, PAD, ry, col(0xB9B6CA, 0.55f * ra));
                } else {
                    Ui.text(c, row, PAD, ry, col(MUTED, 0.6f * ra));
                }
                consumed += row.length() + 1;
            }
        }
    }

    /** Przezroczystość wiersza: pełna w środku pola, łagodnie gaśnie przy górnej i dolnej krawędzi. */
    private static float edge(float y, float half, float mid) {
        float d = Math.abs(y - mid);
        return 1f - MathHelper.clamp((d - (half - 22f)) / 20f, 0f, 1f);
    }

    /** Wiersz bieżący: zaśpiewane litery białe, bieżąca litera rozjaśnia się płynnie, reszta przygaszona. */
    private static void karaoke(DrawContext c, String row, float x, float y, float lit, float a, int acc) {
        // (acc zostawiony na przyszłość: kolor poświaty)
        int full = (int) Math.floor(lit);
        float part = lit - full;
        // tło: cała linia przygaszona
        Ui.bold(c, row, x, y, col(0x6F6C85, 0.85f * a));
        if (full > 0) {
            String done = row.substring(0, Math.min(full, row.length()));
            Ui.bold(c, done, x, y, col(0xFFFFFF, a));
        }
        if (full < row.length() && part > 0.01f) {
            int cp = row.codePointAt(full);
            String ch = new String(Character.toChars(cp));
            float cx = x + Ui.widthF(row.substring(0, full), true, Ui.SIZE);
            Ui.bold(c, ch, cx, y, col(Gfx.mix(0x6F6C85, 0xFFFFFF, part), a));
        }
    }

    private static void center(DrawContext c, String s, float y, int argb) {
        Ui.text(c, s, (W - Ui.widthF(s, false, Ui.SIZE)) / 2f, y, argb);
    }
}
