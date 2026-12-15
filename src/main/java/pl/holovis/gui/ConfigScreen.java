package pl.holovis.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;
import pl.holovis.Gfx;
import pl.holovis.HoloConfig;
import pl.holovis.HoloSounds;
import pl.holovis.PostFx;
import pl.holovis.Profiles;
import pl.holovis.Profiles.Profile;
import pl.holovis.Spotify;

import java.util.List;

/**
 * Okno z profilami (configami): nazwa + Zapisz, zakładki Ostatnie / Najczęściej / Wszystkie,
 * lista z gwiazdką (ulubione), kopiowaniem kodu i usuwaniem, oraz Cofnij / Wklej kod / Domyślne.
 */
public class ConfigScreen extends Screen {
    private static final int W = 360, H = 334, ROWH = 36, VISIBLE = 4;
    private static final int GOOD = 0x4ADE80, BAD = 0xFF5D6E, GOLD = 0xFFC83D;
    private static final String[] TABS = {"Ostatnie", "Najczęściej", "Wszystkie"};
    private static final String[] FOOT = {"Cofnij", "Kopiuj kod", "Wklej kod", "Domyślne"};
    private static final String[] FOOT_IC = {"undo", "copy", "paste", "reset"};
    private static final int LIST_Y = 130, FOOT_Y = H - 38, IN_Y = 58, TAB_Y = 96;

    private final long openedAt = Util.getMeasuringTimeMs();
    private float fade = 1f, sc = 1f, tabX = -1;
    private long lastNs = System.nanoTime();
    private int vw, vh;
    private int accent, bg, txt;
    private int tab, scroll;
    private String name = "";
    private boolean focus = true;
    private String status = "";
    private int statusColor = GOOD;

    public ConfigScreen() {
        super(Text.literal("Configi"));
    }

    @Override public boolean shouldPause() { return false; }

    /** Po zamknięciu wracamy do menu - zbudowanego od nowa, bo ustawienia mogły się zmienić. */
    @Override
    public void close() {
        if (client != null) client.setScreen(new HoloScreen());
    }

    @Override
    public void removed() { HoloConfig.save(); }

    @Override
    protected void init() {
        sc = MathHelper.clamp(Math.min((width - 12f) / W, (height - 12f) / H), 0.5f, 1f);
        vw = (int) (width / sc);
        vh = (int) (height / sc);
    }

    // ------------------------------------------------------------------ rysowanie
    private int ox() { return (vw - W) / 2; }
    private int oy() { return (vh - H) / 2; }

    private void t(DrawContext c, String s, int x, int y, int rgb, float a) {
        Ui.text(c, s, x, y, Gfx.argb(rgb, a * fade), false);
    }

    private void box(DrawContext c, int x, int y, int w, int h, int r, int rgb, float a) {
        Gfx.rrect(c, x, y, w, h, r, Gfx.argb(rgb, a * fade));
    }

    private void setStatus(String s, boolean ok) {
        status = s;
        statusColor = ok ? GOOD : BAD;
    }

    private List<Profile> list() { return Profiles.sorted(tab); }

    private boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private int A(int rgb, float a) { return Gfx.argb(rgb, a * fade); }

    /** Przycisk-duch: delikatne tło, obrys, ikona + tekst. */
    private void ghost(DrawContext c, int x, int y, int w, int h, String icon, String label, int col, boolean hov, boolean dis) {
        float bgA = dis ? 0.03f : (hov ? 0.16f : 0.06f);
        Ui.rrect(c, x, y, w, h, 7, A(hov && !dis ? col : 0xFFFFFF, bgA));
        Ui.outline(c, x, y, w, h, 7, A(hov && !dis ? col : 0xFFFFFF, dis ? 0.05f : (hov ? 0.45f : 0.10f)));
        float tw = label == null ? 0 : Ui.widthF(label, false, Ui.SIZE);
        float iw = icon == null ? 0 : 9;
        float gap = icon != null && label != null ? 5 : 0;
        float sx = x + (w - (iw + gap + tw)) / 2f;
        int tc = dis ? A(txt, 0.3f) : A(hov ? mix(col, 0xFFFFFF, 0.55f) : txt, hov ? 1f : 0.85f);
        if (icon != null) Ui.icon(c, Ui.icon(icon), sx, y + (h - 9) / 2f, 9, tc);
        if (label != null) Ui.text(c, label, sx + iw + gap, y + (h - 9) / 2f + 0.5f, tc);
    }

    @Override
    public void render(DrawContext c, int rawMx, int rawMy, float delta) {
        HoloConfig cfg = HoloConfig.get();
        accent = cfg.guiColor.rgb();
        bg = cfg.guiBg.rgb();
        txt = cfg.textColor.rgb();
        long ns = System.nanoTime();
        float dt = Math.min(0.1f, (ns - lastNs) / 1e9f);
        lastNs = ns;
        float p = MathHelper.clamp((Util.getMeasuringTimeMs() - openedAt) / 220f, 0f, 1f);
        fade = 1f - (1f - p) * (1f - p) * (1f - p);

        PostFx.blurBackground(c, cfg.clientBlur * fade);
        c.fill(0, 0, width, height, ((int) (0x70 * fade)) << 24);

        c.getMatrices().push();
        c.getMatrices().scale(sc, sc, 1f);
        int mx = (int) (rawMx / sc), my = (int) (rawMy / sc);
        int x = ox(), y = oy() + (int) ((1f - fade) * 10);
        int muted = 0x8B88A3;

        // okno
        Ui.shadow(c, x, y, W, H, 14, fade);
        Ui.rrect(c, x, y, W, H, 14, A(mix(bg, 0x000000, 0.1f), Math.max(0.94f, cfg.guiBgAlpha)));
        Ui.rrectV(c, x, y, W, 60, 14, A(accent, 0.12f), A(accent, 0f));
        Ui.outline(c, x, y, W, H, 14, A(0xFFFFFF, 0.08f));

        // nagłówek
        Ui.rrect(c, x + 18, y + 16, 30, 30, 9, A(accent, 0.20f));
        Ui.icon(c, Ui.icon("folder"), x + 25, y + 23, 16, A(mix(accent, 0xFFFFFF, 0.45f), 1f));
        Ui.big(c, "Configi", x + 58, y + 15, A(txt, 1f));
        int n = Profiles.count();
        String cnt = n + (n == 1 ? " profil" : (n % 10 >= 2 && n % 10 <= 4 && (n % 100 < 10 || n % 100 >= 20) ? " profile" : " profili"))
                + "  •  zapisuj i przełączaj ustawienia";
        Ui.text(c, cnt, x + 58, y + 34, A(muted, 1f));
        boolean hx = in(mx, my, x + W - 40, y + 16, 24, 24);
        Ui.circle(c, x + W - 28, y + 28, 12, A(hx ? BAD : 0xFFFFFF, hx ? 0.22f : 0.06f));
        Ui.icon(c, Ui.icon("close"), x + W - 32.5f, y + 23.5f, 9, A(hx ? 0xFFFFFF : txt, hx ? 1f : 0.7f));

        // pole nazwy + Zapisz
        int ix = x + 18, iy = y + IN_Y, iw = W - 36 - 96, ih = 28;
        Ui.rrect(c, ix, iy, iw, ih, 8, A(0x000000, 0.30f));
        Ui.outline(c, ix, iy, iw, ih, 8, A(focus ? accent : 0xFFFFFF, focus ? 0.8f : 0.10f));
        boolean blink = (Util.getMeasuringTimeMs() / 500) % 2 == 0;
        if (name.isEmpty()) Ui.text(c, "Nazwa nowego profilu...", ix + 11, iy + 10, A(muted, 0.8f));
        else Ui.text(c, Ui.trimEnd(name, iw - 24), ix + 11, iy + 10, A(txt, 1f));
        if (focus && blink) {
            float cx = ix + 11 + (name.isEmpty() ? 0 : Ui.widthF(Ui.trimEnd(name, iw - 24), false, Ui.SIZE)) + 1;
            Ui.rrect(c, cx, iy + 8, 1, 12, 0, A(accent, 1f));
        }
        int bx = x + W - 18 - 88;
        boolean hs = in(mx, my, bx, iy, 88, ih);
        Ui.rrectH(c, bx, iy, 88, ih, 8, A(accent, hs ? 1f : 0.88f), A(mix(accent, cfg.guiColor2.rgb(), 0.6f), hs ? 1f : 0.88f));
        float stw = 9 + 5 + Ui.widthBold("Zapisz");
        Ui.icon(c, Ui.icon("check"), bx + (88 - stw) / 2f, iy + 9.5f, 9, A(0xFFFFFF, 1f));
        Ui.bold(c, "Zapisz", bx + (88 - stw) / 2f + 14, iy + 10, A(0xFFFFFF, 1f));

        // zakładki (segmenty z przesuwanym wskaźnikiem)
        int ty = y + TAB_Y, tw = (W - 36) / 3;
        Ui.rrect(c, x + 18, ty, tw * 3, 24, 12, A(0xFFFFFF, 0.05f));
        float target = x + 18 + tab * tw;
        if (tabX < 0) tabX = target;
        tabX += (target - tabX) * Math.min(1f, dt * 16f);
        Ui.rrect(c, tabX + 2, ty + 2, tw - 4, 20, 10, A(accent, 0.28f));
        Ui.outline(c, tabX + 2, ty + 2, tw - 4, 20, 10, A(accent, 0.55f));
        for (int i = 0; i < 3; i++) {
            int tx = x + 18 + i * tw;
            boolean on = tab == i, hov = in(mx, my, tx, ty, tw, 24);
            float w0 = on ? Ui.widthBold(TABS[i]) : Ui.width(TABS[i]);
            int col = on ? A(0xFFFFFF, 1f) : A(txt, hov ? 0.9f : 0.6f);
            if (on) Ui.bold(c, TABS[i], tx + (tw - w0) / 2f, ty + 8, col);
            else Ui.text(c, TABS[i], tx + (tw - w0) / 2f, ty + 8, col);
        }

        // lista profili
        List<Profile> l = list();
        scroll = MathHelper.clamp(scroll, 0, Math.max(0, l.size() - VISIBLE));
        int ly = y + LIST_Y;
        if (l.isEmpty()) {
            Ui.icon(c, Ui.icon("folder"), x + W / 2f - 12, ly + 28, 24, A(muted, 0.6f));
            String e1 = "Nie masz jeszcze profili", e2 = "Wpisz nazwę u góry i kliknij Zapisz";
            Ui.bold(c, e1, x + (W - Ui.widthBold(e1)) / 2f, ly + 62, A(txt, 0.9f));
            Ui.text(c, e2, x + (W - Ui.width(e2)) / 2f, ly + 76, A(muted, 1f));
        }
        boolean bar = l.size() > VISIBLE;
        for (int r = 0; r < VISIBLE; r++) {
            int idx = scroll + r;
            if (idx >= l.size()) break;
            Profile pr = l.get(idx);
            int ry = ly + r * ROWH, rx = x + 18, rw = W - 36 - (bar ? 8 : 0), rh = ROWH - 4;
            boolean hov = in(mx, my, rx, ry, rw, rh);
            Ui.rrect(c, rx, ry, rw, rh, 9, A(0xFFFFFF, hov ? 0.08f : 0.04f));
            Ui.outline(c, rx, ry, rw, rh, 9, A(hov ? accent : 0xFFFFFF, hov ? 0.5f : 0.07f));
            boolean hstar = in(mx, my, rx + 2, ry + 2, 24, rh - 4);
            Ui.icon(c, Ui.icon("star"), rx + 10, ry + 9, 13, pr.fav ? A(GOLD, 1f) : A(0xFFFFFF, hstar ? 0.55f : 0.18f));
            int dxT = rx + rw - 30, dxC = dxT - 28;
            Ui.bold(c, Ui.trim(pr.name, dxC - rx - 40, true), rx + 32, ry + 6, A(txt, 1f));
            String sub = pr.loads + (pr.loads == 1 ? " wczytanie" : " wczytań") + "  •  " + Profiles.ago(Math.max(pr.lastUsed, pr.created));
            Ui.text(c, Ui.trim(sub, dxC - rx - 40, false), rx + 32, ry + 18, A(muted, 1f));
            boolean hc = in(mx, my, dxC, ry + 5, 22, 22), hd = in(mx, my, dxT, ry + 5, 22, 22);
            ghost(c, dxC, ry + 5, 22, 22, "copy", null, accent, hc, false);
            ghost(c, dxT, ry + 5, 22, 22, "trash", null, BAD, hd, false);
        }
        if (bar) {
            int th = VISIBLE * ROWH - 4, kh = Math.max(14, th * VISIBLE / l.size());
            int kyy = ly + (th - kh) * scroll / Math.max(1, l.size() - VISIBLE);
            Ui.rrect(c, x + W - 22, ly, 3, th, 1.5f, A(0xFFFFFF, 0.06f));
            Ui.rrect(c, x + W - 22, kyy, 3, kh, 1.5f, A(accent, 0.85f));
        }

        // status
        if (!status.isEmpty()) {
            int sy = y + FOOT_Y - 20;
            Ui.circle(c, x + 22, sy + 4.5f, 2.5f, A(statusColor, 1f));
            Ui.text(c, Ui.trim(status, W - 50, false), x + 30, sy, A(statusColor, 1f));
        }

        // stopka
        int fy = y + FOOT_Y;
        Ui.rrect(c, x + 18, fy - 8, W - 36, 0.5f, 0, A(0xFFFFFF, 0.07f));
        int fw = (W - 36 - 3 * 6) / 4;
        for (int i = 0; i < 4; i++) {
            int fx = x + 18 + i * (fw + 6);
            boolean dis = i == 0 && !Profiles.canUndo();
            ghost(c, fx, fy, fw, 24, FOOT_IC[i], FOOT[i], i == 3 ? BAD : accent, !dis && in(mx, my, fx, fy, fw, 24), dis);
        }

        c.getMatrices().pop();
    }

    private static int mix(int a, int b, float t) { return Gfx.mix(a, b, t); }

    // ------------------------------------------------------------------ akcje
    private void doSave() {
        String saved = Profiles.saveCurrent(name);
        if (saved == null) { setStatus("Wpisz nazwę profilu", false); return; }
        setStatus("Zapisano " + saved, true);
        name = "";
    }

    private void doLoad(Profile p) {
        String err = Profiles.load(p);
        if (err != null) { setStatus(err, false); return; }
        afterConfigChange();
        setStatus("Wczytano " + p.name, true);
    }

    private void afterConfigChange() {
        Spotify.sync();
        HoloSounds.refresh();
    }

    private void doFooter(int i) {
        switch (i) {
            case 0 -> {
                String err = Profiles.undo();
                if (err != null) setStatus(err, false);
                else { afterConfigChange(); setStatus("Cofnięto wczytanie", true); }
            }
            case 1 -> {
                String code = HoloConfig.exportCode();
                if (code.isEmpty()) { setStatus("Nie udało się utworzyć kodu", false); return; }
                client.keyboard.setClipboard(code);
                setStatus("Skopiowano kod (" + code.length() + " znaków)", true);
            }
            case 2 -> {
                String err = Profiles.loadCode(client.keyboard.getClipboard());
                if (err != null) { setStatus(err, false); return; }
                afterConfigChange();
                if (!name.trim().isEmpty()) {
                    String saved = Profiles.saveCurrent(name);
                    setStatus("Wczytano i zapisano jako " + saved, true);
                    name = "";
                } else {
                    setStatus("Wczytano config ze schowka", true);
                }
            }
            default -> {
                Profiles.defaults();
                afterConfigChange();
                setStatus("Przywrócono ustawienia domyślne", true);
            }
        }
    }

    // ------------------------------------------------------------------ input
    @Override
    public boolean mouseClicked(double rawX, double rawY, int button) {
        double mx = rawX / sc, my = rawY / sc;
        if (button != 0) return true;
        int x = ox(), y = oy();

        if (in(mx, my, x + W - 40, y + 16, 24, 24)) { close(); return true; }
        if (!in(mx, my, x, y, W, H)) { close(); return true; }

        int ix = x + 18, iy = y + IN_Y, iw = W - 36 - 96, ih = 28;
        focus = in(mx, my, ix, iy, iw, ih);
        if (focus) return true;
        if (in(mx, my, x + W - 18 - 88, iy, 88, ih)) { doSave(); return true; }

        int ty = y + TAB_Y, tw = (W - 36) / 3;
        for (int i = 0; i < 3; i++) {
            if (in(mx, my, x + 18 + i * tw, ty, tw, 24)) { tab = i; scroll = 0; return true; }
        }

        List<Profile> l = list();
        int ly = y + LIST_Y;
        boolean bar = l.size() > VISIBLE;
        for (int r = 0; r < VISIBLE; r++) {
            int idx = scroll + r;
            if (idx >= l.size()) break;
            Profile pr = l.get(idx);
            int ry = ly + r * ROWH, rx = x + 18, rw = W - 36 - (bar ? 8 : 0), rh = ROWH - 4;
            if (!in(mx, my, rx, ry, rw, rh)) continue;
            int dxT = rx + rw - 30, dxC = dxT - 28;
            if (in(mx, my, dxT, ry + 5, 22, 22)) {
                Profiles.delete(pr);
                setStatus("Usunięto " + pr.name, true);
            } else if (in(mx, my, dxC, ry + 5, 22, 22)) {
                client.keyboard.setClipboard(pr.code);
                setStatus("Skopiowano kod: " + pr.name + " (" + pr.code.length() + " znaków)", true);
            } else if (in(mx, my, rx + 2, ry + 2, 24, rh - 4)) {
                pr.fav = !pr.fav;
                Profiles.save();
            } else {
                doLoad(pr);
            }
            return true;
        }

        int fy = y + FOOT_Y, fw = (W - 36 - 3 * 6) / 4;
        for (int i = 0; i < 4; i++) {
            if (in(mx, my, x + 18 + i * (fw + 6), fy, fw, 24)) {
                if (i == 0 && !Profiles.canUndo()) return true;
                doFooter(i);
                return true;
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double hAmt, double vAmt) {
        scroll -= (int) Math.signum(vAmt);
        return true;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (focus && name.length() < 24 && (Character.isLetterOrDigit(chr) || " _-.()".indexOf(chr) >= 0)) {
            name += chr;
            return true;
        }
        return super.charTyped(chr, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (focus) {
            if (key == GLFW.GLFW_KEY_BACKSPACE && !name.isEmpty()) { name = name.substring(0, name.length() - 1); return true; }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) { doSave(); return true; }
            if (key == GLFW.GLFW_KEY_V && (mods & GLFW.GLFW_MOD_CONTROL) != 0) {
                StringBuilder sb = new StringBuilder(name);
                for (char ch : client.keyboard.getClipboard().toCharArray()) {
                    if (sb.length() >= 24) break;
                    if (Character.isLetterOrDigit(ch) || " _-.()".indexOf(ch) >= 0) sb.append(ch);
                }
                name = sb.toString();
                return true;
            }
        }
        return super.keyPressed(key, scan, mods);
    }
}
