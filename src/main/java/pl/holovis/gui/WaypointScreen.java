package pl.holovis.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;
import pl.holovis.Gfx;
import pl.holovis.HoloConfig;
import pl.holovis.Waypoints;
import pl.holovis.Waypoints.Waypoint;

import java.util.List;

/**
 * Okno waypointów (klawisz z ustawień sterowania, domyślnie B): lista po lewej, edycja po prawej.
 * Nazwa, X/Y/Z (albo "Tu jestem"), kolor, ikona, widoczność, usuwanie. Wszystko zapisuje się od razu.
 */
public class WaypointScreen extends Screen {
    private static final int BG = 0x0B0B11, CARD = 0x13131B, CARD_HI = 0x1A1A25, LINE = 0x23232F, FIELD = 0x101018,
            TXT = 0xECEAF5, MUTED = 0x8B88A3;
    private int wx, wy, ww, wh, listW;
    private Waypoint sel;
    private float scroll, scrollTarget, open;
    private long lastNs = System.nanoTime();

    /** Pole tekstowe (nazwa, współrzędne). */
    private final class Field {
        final int max; final java.util.function.IntPredicate allowed;
        final java.util.function.Supplier<String> get; final java.util.function.Consumer<String> set;
        int x, y, w, h = 18;
        Field(int max, java.util.function.IntPredicate allowed, java.util.function.Supplier<String> get, java.util.function.Consumer<String> set) {
            this.max = max; this.allowed = allowed; this.get = get; this.set = set;
        }
        boolean hit(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private Field focus;
    private final Field fName = new Field(24, ch -> ch >= 32, () -> sel == null ? "" : sel.name, v -> { if (sel != null) sel.name = v; });
    private final Field fX = coord(() -> sel.x, v -> sel.x = v), fY = coord(() -> sel.y, v -> sel.y = v), fZ = coord(() -> sel.z, v -> sel.z = v);
    private final String[] coordBuf = new String[3];

    private Field coord(java.util.function.IntSupplier g, java.util.function.IntConsumer s) {
        return new Field(9, ch -> Character.isDigit(ch) || ch == '-', () -> sel == null ? "" : Integer.toString(g.getAsInt()), v -> {
            if (sel == null) return;
            if (v.isEmpty() || v.equals("-")) { s.accept(0); return; }
            try { s.accept(Integer.parseInt(v)); } catch (NumberFormatException ignored) { }
        });
    }

    public WaypointScreen() {
        super(Text.literal("Waypointy"));
    }

    private int accent() { return HoloConfig.get().guiColor.rgb(); }

    @Override
    protected void init() {
        ww = Math.min(width - 16, 440);
        wh = Math.min(height - 16, 260);
        wx = (width - ww) / 2;
        wy = (height - wh) / 2;
        listW = Math.round(ww * 0.48f);
        List<Waypoint> l = Waypoints.list();
        if (sel == null && !l.isEmpty()) sel = l.get(0);
    }

    @Override
    public void renderBackground(DrawContext c, int mx, int my, float d) {
        c.fill(0, 0, width, height, Gfx.argb(0x000000, 0.45f * open));
    }

    @Override
    public void render(DrawContext c, int mx, int my, float delta) {
        long ns = System.nanoTime();
        float dt = Math.min(0.1f, (ns - lastNs) / 1e9f);
        lastNs = ns;
        open += (1f - open) * Math.min(1f, dt * 14f);
        scroll += (scrollTarget - scroll) * Math.min(1f, dt * 16f);
        renderBackground(c, mx, my, delta);
        int acc = accent();
        float a = open;
        int oy = Math.round((1f - open) * 8f);
        int x = wx, y = wy + oy;

        Ui.shadow(c, x, y, ww, wh, 14, a);
        Ui.rrect(c, x, y, ww, wh, 14, Gfx.argb(BG, 0.97f * a));
        Ui.rrectV(c, x, y, ww, 46, 14, Gfx.argb(acc, 0.10f * a), Gfx.argb(acc, 0f));
        Ui.outline(c, x, y, ww, wh, 14, Gfx.argb(0xFFFFFF, 0.07f * a));

        // nagłówek
        Ui.icon(c, Ui.icon("wp_pin"), x + 16, y + 15, 14, Gfx.argb(acc, a));
        Ui.big(c, "Waypointy", x + 36, y + 12, Gfx.argb(TXT, a));
        List<Waypoint> l = Waypoints.list();
        String sub = l.size() + (l.size() == 1 ? " punkt" : " punktów") + "  •  " + Waypoints.context().replaceFirst("^(mp|sp):", "");
        Ui.small(c, Ui.trim(sub, ww - 200, false), x + 36 + Ui.widthBig("Waypointy") + 8, y + 17, Gfx.argb(MUTED, a));
        int bw = 104, bx = x + ww - bw - 14, by = y + 11;
        boolean hAdd = in(mx, my, bx, by, bw, 22);
        Ui.rrect(c, bx, by, bw, 22, 7, Gfx.argb(Gfx.mix(acc, 0xFFFFFF, hAdd ? 0.15f : 0f), a));
        int onAcc = luma(acc) > 0.62f ? 0x101018 : 0xFFFFFF;
        Ui.bold(c, "+ Dodaj tutaj", bx + (bw - Ui.widthBold("+ Dodaj tutaj")) / 2f, by + 7, Gfx.argb(onAcc, a));

        // lista
        int lx = x + 12, ly = y + 46, lh = wh - 58;
        Ui.rrect(c, lx, ly, listW, lh, 10, Gfx.argb(CARD, 0.9f * a));
        if (l.isEmpty()) {
            String e1 = "Brak waypointów", e2 = "Kliknij \"+ Dodaj tutaj\"";
            Ui.bold(c, e1, lx + (listW - Ui.widthBold(e1)) / 2f, ly + lh / 2f - 10, Gfx.argb(TXT, 0.8f * a));
            Ui.small(c, e2, lx + (listW - Ui.widthF(e2, false, 7f)) / 2f, ly + lh / 2f + 4, Gfx.argb(MUTED, a));
        }
        int rowH = 34;
        float maxScroll = Math.max(0, l.size() * rowH + 8 - lh);
        scrollTarget = MathHelper.clamp(scrollTarget, 0, maxScroll);
        c.enableScissor(lx, ly + 2, lx + listW, ly + lh - 2);
        String d = Waypoints.dim();
        for (int i = 0; i < l.size(); i++) {
            Waypoint w = l.get(i);
            float ry = ly + 4 + i * rowH - scroll;
            if (ry + rowH < ly || ry > ly + lh) continue;
            boolean hov = in(mx, my, lx + 4, ry, listW - 8, rowH - 4) && my >= ly && my < ly + lh;
            boolean s = w == sel;
            if (s || hov) Ui.rrect(c, lx + 4, ry, listW - 8, rowH - 4, 8, Gfx.argb(s ? CARD_HI : 0x17171F, a));
            if (s) Ui.rrect(c, lx + 4, ry + 8, 2, rowH - 20, 1, Gfx.argb(acc, a));
            Ui.circle(c, lx + 22, ry + 15, 10, Gfx.argb(w.color, w.visible ? a : 0.35f * a));
            Ui.icon(c, iconTex(w.icon), lx + 16, ry + 9, 12, Gfx.argb(luma(w.color) > 0.7f ? 0x15151D : 0xFFFFFF, a));
            Ui.bold(c, Ui.trim(w.name, listW - 110, true), lx + 38, ry + 6, Gfx.argb(w.visible ? TXT : MUTED, a));
            Ui.small(c, w.x + ", " + w.y + ", " + w.z + (w.dim.equals(d) ? "" : "  (inny wymiar)"), lx + 38, ry + 18, Gfx.argb(MUTED, a));
            if (w.dim.equals(d)) {
                String dist = fmtDist(Waypoints.distance(w));
                Ui.small(c, dist, lx + listW - 12 - Ui.widthF(dist, false, 7f), ry + 7, Gfx.argb(w.color, a));
            }
        }
        c.disableScissor();

        // edycja
        int ex = lx + listW + 10, ey = ly, ew = x + ww - 12 - ex;
        Ui.rrect(c, ex, ey, ew, lh, 10, Gfx.argb(CARD, 0.9f * a));
        if (sel == null) {
            String t = "Wybierz waypoint z listy";
            Ui.text(c, t, ex + (ew - Ui.width(t)) / 2f, ey + lh / 2f - 4, Gfx.argb(MUTED, a));
        } else {
            int px = ex + 12, pw = ew - 24, py = ey + 10;
            label(c, "Nazwa", px, py, a);
            layoutField(fName, px, py + 11, pw);
            drawField(c, fName, mx, my, a);
            py += 36;
            label(c, "Współrzędne", px, py, a);
            int hereW = 68, cw = (pw - hereW - 12) / 3;
            layoutField(fX, px, py + 11, cw); layoutField(fY, px + cw + 4, py + 11, cw); layoutField(fZ, px + 2 * (cw + 4), py + 11, cw);
            drawField(c, fX, mx, my, a); drawField(c, fY, mx, my, a); drawField(c, fZ, mx, my, a);
            int hx = px + pw - hereW;
            boolean hHere = in(mx, my, hx, py + 11, hereW, 18);
            Ui.rrect(c, hx, py + 11, hereW, 18, 6, Gfx.argb(hHere ? 0x24243A : 0x1C1C2A, a));
            Ui.small(c, "Tu jestem", hx + (hereW - Ui.widthF("Tu jestem", false, 7f)) / 2f, py + 16, Gfx.argb(TXT, a));
            py += 36;
            label(c, "Kolor", px, py, a);
            int n = Waypoints.COLORS.length;
            float st = Math.min(20f, (pw + 4f) / n);
            for (int i = 0; i < n; i++) {
                float sx = px + i * st, sy = py + 11;
                int col = Waypoints.COLORS[i];
                Ui.rrect(c, sx, sy, st - 4, st - 4, 4, Gfx.argb(col, a));
                if ((sel.color & 0xFFFFFF) == col) Ui.outline(c, sx - 2, sy - 2, st, st, 5, Gfx.argb(Gfx.mix(acc, 0xFFFFFF, 0.4f), a));
                else Ui.outline(c, sx, sy, st - 4, st - 4, 4, Gfx.argb(0xFFFFFF, 0.1f * a));
            }
            py += 36;
            label(c, "Ikona", px, py, a);
            int ni = Waypoints.ICONS.length;
            float is = Math.min(24f, (pw + 4f) / ni);
            for (int i = 0; i < ni; i++) {
                float sx = px + i * is, sy = py + 11;
                boolean s = sel.icon == i, hov = in(mx, my, sx, sy, is - 4, is - 4);
                Ui.rrect(c, sx, sy, is - 4, is - 4, 6, Gfx.argb(s ? sel.color : (hov ? 0x24243A : 0x1C1C2A), a));
                int fg = s && luma(sel.color) > 0.7f ? 0x15151D : 0xFFFFFF;
                Ui.icon(c, iconTex(i), sx + (is - 4) / 2f - 6, sy + (is - 4) / 2f - 6, 12, Gfx.argb(fg, s ? a : 0.75f * a));
            }
            py += 40;
            // widoczność i usuwanie
            boolean hVis = in(mx, my, px, py, 110, 20);
            Ui.rrect(c, px, py, 110, 20, 6, Gfx.argb(hVis ? 0x24243A : 0x1C1C2A, a));
            Ui.rrect(c, px + 8, py + 5, 18, 10, 5, Gfx.argb(sel.visible ? acc : 0x2E2E3E, a));
            Ui.circle(c, px + (sel.visible ? 21 : 13), py + 10, 3.5f, Gfx.argb(sel.visible && luma(acc) > 0.62f ? 0x15151D : 0xFFFFFF, a));
            Ui.small(c, sel.visible ? "Widoczny" : "Ukryty", px + 32, py + 6, Gfx.argb(TXT, a));
            int dx = px + pw - 86;
            boolean hDel = in(mx, my, dx, py, 86, 20);
            Ui.rrect(c, dx, py, 86, 20, 6, Gfx.argb(hDel ? 0x3A1A22 : 0x22151A, a));
            Ui.icon(c, Ui.icon("trash"), dx + 9, py + 5, 10, Gfx.argb(0xFF7A8A, a));
            Ui.small(c, "Usuń", dx + 25, py + 6, Gfx.argb(0xFF9AA6, a));
            if (sel.death) Ui.small(c, "Death Waypoint: zniknie, gdy tu dojdziesz", px, py + 28, Gfx.argb(MUTED, a));
        }
        String foot = "Esc: zamknij  •  kółko: przewijanie listy";
        Ui.small(c, foot, x + 14, y + wh - 10, Gfx.argb(MUTED, 0.7f * a));
    }

    private void label(DrawContext c, String s, int x, int y, float a) {
        Ui.small(c, s, x, y, Gfx.argb(MUTED, a));
    }

    private void layoutField(Field f, int x, int y, int w) { f.x = x; f.y = y; f.w = w; }

    private void drawField(DrawContext c, Field f, int mx, int my, float a) {
        boolean fo = focus == f;
        Ui.rrect(c, f.x, f.y, f.w, f.h, 6, Gfx.argb(FIELD, a));
        Ui.outline(c, f.x, f.y, f.w, f.h, 6, Gfx.argb(fo ? accent() : (f.hit(mx, my) ? 0x34344A : LINE), a));
        String v = fo && bufFor(f) != null ? bufFor(f) : f.get.get();
        String fit = Ui.trimEnd(v, f.w - 12);
        Ui.text(c, fit, f.x + 6, f.y + 5, Gfx.argb(TXT, a));
        if (fo && (System.currentTimeMillis() / 500) % 2 == 0)
            Ui.rrect(c, f.x + 7 + Ui.widthF(fit, false, Ui.SIZE), f.y + 4, 1, 10, 0, Gfx.argb(accent(), a));
    }

    /** Współrzędne edytujemy w buforze tekstowym (żeby dało się wpisać "-" przed liczbą). */
    private String bufFor(Field f) {
        int i = f == fX ? 0 : f == fY ? 1 : f == fZ ? 2 : -1;
        return i < 0 ? null : coordBuf[i];
    }

    private void setBuf(Field f, String v) {
        int i = f == fX ? 0 : f == fY ? 1 : f == fZ ? 2 : -1;
        if (i >= 0) coordBuf[i] = v;
        f.set.accept(v);
    }

    private static Identifier iconTex(int i) {
        String n = Waypoints.ICONS[Math.max(0, Math.min(Waypoints.ICONS.length - 1, i))];
        return Ui.icon(n.equals("wp_star") ? "star" : n);
    }

    private static String fmtDist(double d) {
        return d >= 1000 ? String.format(java.util.Locale.ROOT, "%.1f km", d / 1000.0) : Math.round(d) + " m";
    }

    private static float luma(int rgb) {
        return (0.299f * ((rgb >> 16) & 255) + 0.587f * ((rgb >> 8) & 255) + 0.114f * (rgb & 255)) / 255f;
    }

    private static boolean in(double mx, double my, float x, float y, float w, float h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private void unfocus() {
        if (focus != null) { focus = null; java.util.Arrays.fill(coordBuf, null); Waypoints.save(); }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int x = wx, y = wy;
        // pola tekstowe
        if (sel != null) for (Field f : new Field[]{fName, fX, fY, fZ}) {
            if (f.hit(mx, my)) {
                unfocus();
                focus = f;
                if (bufFor(f) == null && f != fName) setBuf(f, f.get.get());
                return true;
            }
        }
        unfocus();
        int bw = 104, bx = x + ww - bw - 14, by = y + 11;
        if (in(mx, my, bx, by, bw, 22)) { sel = Waypoints.addHere(); return true; }
        int lx = x + 12, ly = y + 46, lh = wh - 58, rowH = 34;
        List<Waypoint> l = Waypoints.list();
        if (in(mx, my, lx, ly, listW, lh)) {
            int i = (int) Math.floor((my - ly - 4 + scroll) / rowH);
            if (i >= 0 && i < l.size()) sel = l.get(i);
            return true;
        }
        if (sel != null) {
            int ex = lx + listW + 10, ew = x + ww - 12 - ex, px = ex + 12, pw = ew - 24, py = ly + 10 + 36;
            int hereW = 68;
            if (in(mx, my, px + pw - hereW, py + 11, hereW, 18) && client != null && client.player != null) {
                sel.x = client.player.getBlockX(); sel.y = client.player.getBlockY(); sel.z = client.player.getBlockZ();
                sel.dim = Waypoints.dim();
                Waypoints.save();
                return true;
            }
            py += 36;
            int n = Waypoints.COLORS.length;
            float st = Math.min(20f, (pw + 4f) / n);
            for (int i = 0; i < n; i++) if (in(mx, my, px + i * st, py + 11, st - 4, st - 4)) { sel.color = Waypoints.COLORS[i]; Waypoints.save(); return true; }
            py += 36;
            int ni = Waypoints.ICONS.length;
            float is = Math.min(24f, (pw + 4f) / ni);
            for (int i = 0; i < ni; i++) if (in(mx, my, px + i * is, py + 11, is - 4, is - 4)) { sel.icon = i; Waypoints.save(); return true; }
            py += 40;
            if (in(mx, my, px, py, 110, 20)) { sel.visible = !sel.visible; Waypoints.save(); return true; }
            if (in(mx, my, px + pw - 86, py, 86, 20)) {
                int idx = l.indexOf(sel);
                l.remove(sel);
                Waypoints.save();
                sel = l.isEmpty() ? null : l.get(Math.max(0, Math.min(idx, l.size() - 1)));
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        scrollTarget -= (float) v * 24f;
        return true;
    }

    @Override
    public boolean charTyped(char chr, int mods) {
        if (focus != null) {
            String cur = bufFor(focus) != null ? bufFor(focus) : focus.get.get();
            if (cur.length() < focus.max && focus.allowed.test(chr)) {
                if (focus == fName) focus.set.accept(cur + chr); else setBuf(focus, cur + chr);
            }
            return true;
        }
        return super.charTyped(chr, mods);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (focus != null) {
            String cur = bufFor(focus) != null ? bufFor(focus) : focus.get.get();
            if (key == GLFW.GLFW_KEY_BACKSPACE && !cur.isEmpty()) {
                String nv = (mods & GLFW.GLFW_MOD_CONTROL) != 0 ? "" : cur.substring(0, cur.length() - 1);
                if (focus == fName) focus.set.accept(nv); else setBuf(focus, nv);
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_TAB) {
                unfocus();
            }
            return true;
        }
        if (pl.holovis.HoloVisClient.WAYPOINTS != null && pl.holovis.HoloVisClient.WAYPOINTS.matchesKey(key, scan)) { close(); return true; }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void removed() {
        Waypoints.save();
    }

    @Override
    public boolean shouldPause() { return false; }
}
