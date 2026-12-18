package pl.holovis;

import pl.holovis.gui.Ui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Elementy HUD: Watermark (nazwa, FPS, ping), Koordynaty, Spotify (kompaktowy pasek), TargetHUD i Cooldowns.
 * Pozycje (ułamki ekranu) i rozmiary są w configu.
 */
public final class HudRenderer {
    private HudRenderer() {}

    public enum Element {
        WATERMARK("Watermark"), COORDS("Koordynaty"), SPOTIFY("Spotify"), TARGET("TargetHUD"), COOLDOWNS("Cooldowns"), POTIONS("Potions"), ARMOR("Armor Status"), KEYS("Keystrokes"), COMBO("Combo Counter");
        public final String label;
        Element(String l) { label = l; }
    }

    public static boolean enabled(Element e) {
        HoloConfig c = HoloConfig.get();
        return switch (e) {
            case WATERMARK -> c.watermark;
            case COORDS -> c.coords;
            case SPOTIFY -> c.spotify;
            case TARGET -> c.targetHud;
            case COOLDOWNS -> c.cooldowns;
            case POTIONS -> c.potions;
            case ARMOR -> c.armorStatus;
            case KEYS -> c.keystrokes;
            case COMBO -> c.combo;
        };
    }

    public static float[] pos(Element e) {
        HoloConfig c = HoloConfig.get();
        return switch (e) {
            case WATERMARK -> new float[]{c.wmX, c.wmY};
            case COORDS -> new float[]{c.coX, c.coY};
            case SPOTIFY -> new float[]{c.spX, c.spY};
            case TARGET -> new float[]{c.tgX, c.tgY};
            case COOLDOWNS -> new float[]{c.cdX, c.cdY};
            case POTIONS -> new float[]{c.poX, c.poY};
            case ARMOR -> new float[]{c.arX, c.arY};
            case KEYS -> new float[]{c.ksX, c.ksY};
            case COMBO -> new float[]{c.cbX, c.cbY};
        };
    }

    public static void setPos(Element e, float x, float y) {
        HoloConfig c = HoloConfig.get();
        switch (e) {
            case WATERMARK -> { c.wmX = x; c.wmY = y; }
            case COORDS -> { c.coX = x; c.coY = y; }
            case SPOTIFY -> { c.spX = x; c.spY = y; }
            case TARGET -> { c.tgX = x; c.tgY = y; }
            case COOLDOWNS -> { c.cdX = x; c.cdY = y; }
            case POTIONS -> { c.poX = x; c.poY = y; }
            case ARMOR -> { c.arX = x; c.arY = y; }
            case KEYS -> { c.ksX = x; c.ksY = y; }
            case COMBO -> { c.cbX = x; c.cbY = y; }
        }
    }

    public static void resetPositions() {
        HoloConfig c = HoloConfig.get();
        c.wmX = 0.01f; c.wmY = 0.02f;
        c.coX = 0.01f; c.coY = 0.055f;
        c.spX = 0.01f; c.spY = 0.09f;
        c.tgX = 0.55f; c.tgY = 0.55f;
        c.cdX = 0.01f; c.cdY = 0.30f;
        c.poX = 0.01f; c.poY = 0.45f;
        c.arX = 0.80f; c.arY = 0.88f;
        c.ksX = 0.01f; c.ksY = 0.62f;
        c.ksScale = 1f;
        c.cbX = 0.44f; c.cbY = 0.62f; c.cbScale = 1f;
        c.wmScale = c.coScale = c.spScale = c.spCardScale = c.tgScale = c.cdScale = c.poScale = c.arScale = 1f;
    }

    public static final float MIN_SCALE = 0.5f, MAX_SCALE = 3f;

    public static float scale(Element e) {
        HoloConfig c = HoloConfig.get();
        float s = switch (e) {
            case WATERMARK -> c.wmScale;
            case COORDS -> c.coScale;
            case SPOTIFY -> c.spScale;
            case TARGET -> c.tgScale;
            case COOLDOWNS -> c.cdScale;
            case POTIONS -> c.poScale;
            case ARMOR -> c.arScale;
            case KEYS -> c.ksScale;
            case COMBO -> c.cbScale;
        };
        return MathHelper.clamp(s, MIN_SCALE, MAX_SCALE);
    }

    public static void setScale(Element e, float s) {
        HoloConfig c = HoloConfig.get();
        s = MathHelper.clamp(s, MIN_SCALE, MAX_SCALE);
        switch (e) {
            case WATERMARK -> c.wmScale = s;
            case COORDS -> c.coScale = s;
            case SPOTIFY -> c.spScale = s;
            case TARGET -> c.tgScale = s;
            case COOLDOWNS -> c.cdScale = s;
            case POTIONS -> c.poScale = s;
            case ARMOR -> c.arScale = s;
            case KEYS -> c.ksScale = s;
            case COMBO -> c.cbScale = s;
        }
    }

    private static final int GAP = 7;

    /** Segment tekstu: kolorowy (akcent) albo zwykły. */
    private record Seg(String text, boolean accent) {}

    private static int ping() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.getNetworkHandler() == null) return 0;
        PlayerListEntry en = mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
        return en == null ? 0 : en.getLatency();
    }

    private static List<Seg> parts(Element e) {
        MinecraftClient mc = MinecraftClient.getInstance();
        HoloConfig cfg = HoloConfig.get();
        List<Seg> l = new ArrayList<>();
        if (e == Element.COORDS) {
            l.add(new Seg("XYZ", true));
            l.add(new Seg("|", false));
            l.add(new Seg(mc.player == null ? "0, 0, 0"
                    : mc.player.getBlockX() + ", " + mc.player.getBlockY() + ", " + mc.player.getBlockZ(), false));
            return l;
        }
        l.add(new Seg("Kosa", true));
        if (cfg.showPing) {
            l.add(new Seg("|", false));
            l.add(new Seg(ping() + " ms", false));
        }
        if (cfg.showFps) {
            l.add(new Seg("|", false));
            l.add(new Seg(mc.getCurrentFps() + " FPS", false));
        }
        return l;
    }

    private static int totalWidth(TextRenderer tr, List<Seg> p) {
        int w = 6;
        for (int i = 0; i < p.size(); i++) w += Ui.width(p.get(i).text()) + (i > 0 ? GAP : 0);
        return w;
    }

    // ---- Spotify: karta [okładka-ikona] tytuł / wykonawca [equalizer], pasek postępu na dole ----
    private static final int SP_W = 196, SP_H = 36;

    private static String spotifyText() {
        if (!Spotify.running) return "Spotify";
        if (!Spotify.title.isEmpty()) return Spotify.title;
        return Spotify.track.isEmpty() ? "Pauza" : Spotify.track;
    }

    private static int spotifyWidth(TextRenderer tr) { return SP_W; }

    private static void drawSpotify(DrawContext ctx, int x, int y) {
        HoloConfig cfg = HoloConfig.get();
        int c1 = cfg.spColor.rgb();
        int c2 = cfg.spGradient ? cfg.spColor2.rgb() : c1;
        int w = SP_W, h = SP_H;

        Ui.rrect(ctx, x, y, w, h, 10, 0xE60B0B11);
        Ui.rrectH(ctx, x, y, w, h, 10, Gfx.argb(c1, 0.10f), Gfx.argb(c1, 0f));
        Ui.outline(ctx, x, y, w, h, 10, 0x14FFFFFF);

        // kafelek z nutą
        Ui.rrectV(ctx, x + 6, y + 6, 24, 24, 7, Gfx.argb(c1, 0.95f), Gfx.argb(c2 == c1 ? Gfx.mix(c1, 0x000000, 0.35f) : c2, 0.95f));
        Ui.icon(ctx, Ui.icon("music"), x + 12, y + 12, 12, 0xF0FFFFFF);

        // tytuł i wykonawca
        int tx = x + 38, maxW = w - 38 - 34;
        String title = spotifyText();
        String sub = !Spotify.running ? "Nie wykryto aplikacji" : (Spotify.playing ? Spotify.artist : "Pauza");
        if (sub == null || sub.isEmpty()) sub = Spotify.playing ? "Odtwarzanie" : "Pauza";
        Ui.bold(ctx, Ui.trim(title, maxW, true), tx, y + 7, 0xFFF4F2FA);
        Ui.text(ctx, Ui.trim(sub, maxW, false), tx, y + 18, 0xFF8B88A3);

        // equalizer albo pauza
        int bx = x + w - 26;
        if (Spotify.playing) {
            double tm = Util.getMeasuringTimeMs() / 1000.0;
            for (int i = 0; i < 4; i++) {
                float bh = 3f + (float) Math.abs(Math.sin(tm * (3.1 + i * 0.7) + i * 1.9)) * 10f;
                Ui.rrect(ctx, bx + i * 4.5f, y + 24 - bh, 2.5f, bh, 1.25f, 0xFF000000 | Gfx.mix(c1, c2, i / 3f));
            }
        } else {
            Ui.icon(ctx, Ui.icon("pause"), bx + 2, y + 12, 11, 0x998B88A3);
        }

        // postęp utworu
        if (Spotify.running && Spotify.durMs > 0) {
            float r = MathHelper.clamp(Spotify.position() / (float) Spotify.durMs, 0f, 1f);
            float px = x + 38, pw = w - 38 - 10, py = y + h - 5;
            Ui.rrect(ctx, px, py, pw, 2f, 1f, 0x1FFFFFFF);
            if (r > 0.005f) Ui.rrectH(ctx, px, py, Math.max(2f, pw * r), 2f, 1f, 0xFF000000 | c1, 0xFF000000 | c2);
        }
    }

    /** Rozmiar elementu w skali 1x. */
    public static int[] baseSize(Element e) {
        if (e == Element.TARGET) return TargetHud.size();
        if (e == Element.COOLDOWNS) return Cooldowns.size();
        if (e == Element.POTIONS) return PotionsHud.size();
        if (e == Element.ARMOR) return ArmorHud.size();
        if (e == Element.KEYS) return Keystrokes.size();
        if (e == Element.COMBO) return PvpHits.size();
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        if (e == Element.SPOTIFY) return new int[]{spotifyWidth(tr), SP_H};
        return new int[]{totalWidth(tr, parts(e)), 12};
    }

    /** Rozmiar elementu na ekranie (z uwzględnieniem skali). */
    public static int[] size(Element e) {
        int[] b = baseSize(e);
        float s = scale(e);
        return new int[]{Math.max(1, Math.round(b[0] * s)), Math.max(1, Math.round(b[1] * s))};
    }

    public static int[] pixelPos(Element e, int sw, int sh) {
        int[] s = size(e);
        float[] f = pos(e);
        return new int[]{
                MathHelper.clamp((int) (f[0] * sw), 0, Math.max(0, sw - s[0])),
                MathHelper.clamp((int) (f[1] * sh), 0, Math.max(0, sh - s[1]))};
    }

    /** preview = true w edytorze HUD. Rysuje w skali ustawionej dla elementu (x, y = lewy górny róg na ekranie). */
    public static void draw(DrawContext ctx, Element e, int x, int y, boolean preview) {
        float s = scale(e);
        if (Math.abs(s - 1f) < 0.005f) { drawBase(ctx, e, x, y, preview); return; }
        ctx.getMatrices().push();
        ctx.getMatrices().translate(x, y, 0f);
        ctx.getMatrices().scale(s, s, 1f);
        drawBase(ctx, e, 0, 0, preview);
        ctx.getMatrices().pop();
    }

    private static void drawBase(DrawContext ctx, Element e, int x, int y, boolean preview) {
        if (e == Element.TARGET) { TargetHud.draw(ctx, x, y, preview); return; }
        if (e == Element.COOLDOWNS) { Cooldowns.draw(ctx, x, y, preview); return; }
        if (e == Element.POTIONS) { PotionsHud.draw(ctx, x, y, preview); return; }
        if (e == Element.ARMOR) { ArmorHud.draw(ctx, x, y, preview); return; }
        if (e == Element.KEYS) { Keystrokes.draw(ctx, x, y, preview); return; }
        if (e == Element.COMBO) { PvpHits.drawCombo(ctx, x, y, preview); return; }
        if (e == Element.SPOTIFY) { drawSpotify(ctx, x, y); return; }
        MinecraftClient mc = MinecraftClient.getInstance();
        HoloConfig cfg = HoloConfig.get();
        TextRenderer tr = mc.textRenderer;
        int c1, c2;
        if (e == Element.COORDS) {
            c1 = cfg.coColor.rgb();
            c2 = c1;
        } else {
            c1 = cfg.hudColor.rgb();
            c2 = cfg.hudGradient ? cfg.hudColor2.rgb() : c1;
        }

        List<Seg> p = parts(e);
        int w = totalWidth(tr, p);
        if (cfg.hudBg) ctx.fill(x, y, x + w, y + 12, 0x80000000);
        int cx = x + 3;
        for (int i = 0; i < p.size(); i++) {
            Seg s = p.get(i);
            if (i > 0) cx += GAP;
            if (s.accent()) {
                Ui.gradientText(ctx, s.text(), cx, y + 2, c1, c2, 255, true);
            } else {
                int col = s.text().equals("|") ? 0xFF8B94A8 : 0xFFF2F5FA;
                Ui.text(ctx, s.text(), cx, y + 2, col, true);
            }
            cx += Ui.width(s.text());
        }
    }

    public static void render(DrawContext ctx, RenderTickCounter tick) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options.hudHidden) return;
        int sw = ctx.getScaledWindowWidth(), sh = ctx.getScaledWindowHeight();
        for (Element e : Element.values()) {
            if (!enabled(e)) continue;
            if (e == Element.TARGET && !TargetHud.visible()) continue;
            if (e == Element.COOLDOWNS && !Cooldowns.visible()) continue;
            if (e == Element.POTIONS && !PotionsHud.visible()) continue;
            if (e == Element.ARMOR && !ArmorHud.visible()) continue;
            if (e == Element.COMBO && !PvpHits.visible()) continue;
            int[] p = pixelPos(e, sw, sh);
            if (e == Element.TARGET) {
                int[] s = size(e);
                int[] tp = TargetHud.trackedPos(s[0], s[1], sw, sh);
                if (tp != null) p = tp;
            }
            draw(ctx, e, p[0], p[1], false);
        }
    }
}
