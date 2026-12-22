package pl.holovis.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;
import pl.holovis.Accounts;
import pl.holovis.AspectRatio;
import pl.holovis.Gfx;
import pl.holovis.HoloConfig;
import pl.holovis.HoloSounds;
import pl.holovis.HoloVisClient;
import pl.holovis.HurtCamTest;
import pl.holovis.KillEffects;
import pl.holovis.Knives;
import pl.holovis.PostFx;
import pl.holovis.Profiles;
import pl.holovis.SkyHelper;
import pl.holovis.Spotify;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleToIntFunction;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Menu KosaVisuals: jedno okno z paskiem kategorii (ikony), listą modułów z opisami i rozwijanymi
 * ustawieniami w kolumnach. Ciemny motyw z akcentem (domyślnie fiolet), płynne animacje.
 */
public class HoloScreen extends Screen {
    private static final int[] PRESETS = {0x8B5CF6, 0xC084FC, 0xFF4FD8, 0x3D7BFF, 0x00F0FF, 0x3BFF7A, 0xFFE81F, 0xFF9A1F, 0xFF3B3B, 0xFFFFFF};
    private static final int[] NEUTRALS = {0x000000, 0x0B0B11, 0x13131B, 0x1E1E2A, 0x2E2E3E, 0x808080, 0xC8C8C8, 0xECEAF5, 0xFFFFFF};

    private final List<Panel> panels = new ArrayList<>();
    private final long openedAt = Util.getMeasuringTimeMs();
    private float fade = 1f;
    private int accent = 0x8B5CF6, accent2 = 0xC084FC, bgc = 0x0B0B11, txtC = 0xECEAF5;
    private float bgA = 0.94f;
    private boolean grad;
    private String filter = "";
    private boolean searchFocus;
    private ColorPopup popup;
    private HoloConfig.ColorSetting justClosed;
    private Setting dragging;
    private long closeStart = -1, lastFrame;
    private static String pendingStatus;
    private String status = "";
    private long statusUntil;

    public HoloScreen() {
        super(Text.literal("KosaVisuals"));
        HoloSounds.refresh();
        build();
        if (pendingStatus != null) { setStatus(pendingStatus); pendingStatus = null; }
    }

    @Override public boolean shouldPause() { return false; }
    @Override public void removed() { HoloConfig.save(); }

    // =====================================================================
    //  Budowa modułów
    // =====================================================================
    private void build() {
        HoloConfig c = HoloConfig.get();

        // ---------------- PVP ----------------
        Panel vis = new Panel("PVP");
        Module hb = new Module("Hitbox Customizer", () -> c.hitboxEnabled, v -> c.hitboxEnabled = v);
        List<String> styles = Arrays.stream(HoloConfig.HitboxStyle.values()).map(e -> e.label).toList();
        List<String> targets = Arrays.stream(HoloConfig.Target.values()).map(e -> e.label).toList();
        hb.s.add(new DropdownSet("Styl", () -> styles, () -> c.hitboxStyle.ordinal(),
                i -> c.hitboxStyle = HoloConfig.HitboxStyle.values()[i]));
        hb.s.add(new DropdownSet("Cele", () -> targets, () -> c.target.ordinal(),
                i -> c.target = HoloConfig.Target.values()[i]));
        hb.s.add(new SliderSet("Wypełnienie", () -> c.fillAlpha, v -> c.fillAlpha = v, null, v -> (int) (v * 100) + "%"));
        colorRow(hb, "Kolor", c.hitboxColor, PRESETS, null, true);

        List<String> espStyles = List.of("Pierścień", "Okrąg pod nogami", "Duszki", "Aura");
        Module esp = new Module("Target Effect", () -> c.targetEsp, v -> c.targetEsp = v);
        esp.s.add(new DropdownSet("Styl", () -> espStyles, () -> c.espStyle, i -> c.espStyle = i));
        esp.s.add(new SliderSet("Szybkość", () -> (c.espSpeed - 0.1f) / 2.9f, v -> c.espSpeed = 0.1f + v * 2.9f, null,
                v -> String.format(java.util.Locale.ROOT, "%.1fx", 0.1f + v * 2.9f)));
        esp.s.add(new SliderSet("Rozmiar", () -> (c.espSize - 0.4f) / 1.8f, v -> c.espSize = 0.4f + v * 1.8f, null,
                v -> String.format(java.util.Locale.ROOT, "%.1fx", 0.4f + v * 1.8f)));
        esp.s.add(new SliderSet("Jasność", () -> (c.espGlow - 0.1f) / 1.4f, v -> c.espGlow = 0.1f + v * 1.4f, null,
                v -> Math.round((0.1f + v * 1.4f) * 100) + "%"));
        esp.s.add(new SliderSet("Liczba duszków", () -> (c.espCount - 1) / 3f, v -> c.espCount = 1 + Math.round(v * 3f), null,
                v -> String.valueOf(1 + Math.round(v * 3f))));
        esp.s.add(new SliderSet("Długość smugi", () -> (c.espTrailLen - 0.2f) / 2.3f, v -> c.espTrailLen = 0.2f + v * 2.3f, null,
                v -> String.format(java.util.Locale.ROOT, "%.1fx", 0.2f + v * 2.3f)));
        colorRow(esp, "Kolor", c.espColor, PRESETS, null, true);
        esp.s.add(new ToggleSet("Gradient", () -> c.espGradient, v -> c.espGradient = v));
        colorRow(esp, "Kolor 2", c.espColor2, PRESETS, null, true);
        esp.s.add(new ToggleSet("Podgląd na sobie (F5)", () -> c.espPreview, v -> c.espPreview = v));
        esp.s.add(new InfoSet("Świetlny efekt wokół gracza, którego bijesz. Liczba duszków i smuga dotyczą stylu Duszki."));

        List<String> killModes = List.of("Duch", "Piorun", "Duch + piorun", "Kosiarz");
        Module ke = new Module("Kill Effect", () -> c.killFx, v -> c.killFx = v);
        ke.s.add(new DropdownSet("Tryb", () -> killModes, () -> c.killMode, i -> c.killMode = i));
        ke.s.add(new SliderSet("Czas ducha", () -> (c.killGhostSecs - 1f) / 7f, v -> c.killGhostSecs = 1f + v * 7f, null,
                v -> String.format("%.1f s", 1f + v * 7f)));
        ke.s.add(new SliderSet("Wysokość wyrzutu", () -> (c.killBoltHeight - 3f) / 37f, v -> c.killBoltHeight = 3f + v * 37f, null,
                v -> (int) (3f + v * 37f) + " bl."));
        ke.s.add(new SliderSet("Prędkość wyrzutu", () -> (c.killLaunchSpeed - 0.15f) / 1.85f, v -> c.killLaunchSpeed = 0.15f + v * 1.85f, null,
                v -> String.format("%.1fx", 0.15f + v * 1.85f)));
        ke.s.add(new ButtonRow(new String[]{"Test efektu"}, new Runnable[]{KillEffects::spawnTest}));
        colorRow(ke, "Kolor ducha", c.killGhostColor, PRESETS, null, false);
        colorRow(ke, "Kolor pioruna", c.killBoltColor, PRESETS, null, false);

        Module dn = new Module("Damage Numbers", () -> c.dmgNumbers, v -> c.dmgNumbers = v);
        dn.s.add(new SliderSet("Rozmiar", () -> (c.dmgSize - 0.6f) / 1.9f, v -> c.dmgSize = 0.6f + v * 1.9f, null,
                v -> String.format("%.1fx", 0.6f + v * 1.9f)));
        colorRow(dn, "Kolor", c.dmgColor, PRESETS, null, false);
        dn.s.add(new ToggleSet("Tylko krytyki", () -> c.dmgOnlyCrit, v -> c.dmgOnlyCrit = v));
        dn.s.add(new ToggleSet("Osobny kolor krytyków", () -> c.dmgCritColorOn, v -> c.dmgCritColorOn = v));
        colorRow(dn, "Kolor krytyka", c.dmgCritColor, PRESETS, null, false);
        dn.s.add(new InfoSet("Liczba obrażeń nad trafionym celem.", "Krytyk: większa liczba w swoim kolorze."));

        vis.mods.add(hb);
        vis.mods.add(esp);

        Module hc = new Module("Hit Color", () -> c.hitColor, v -> c.hitColor = v);
        colorRow(hc, "Kolor", c.hitColorColor, PRESETS, null, false);
        hc.s.add(new SliderSet("Moc", () -> (c.hitColorAlpha - 0.15f) / 0.85f, v -> c.hitColorAlpha = 0.15f + v * 0.85f, null,
                v -> Math.round((0.15f + v * 0.85f) * 100f) + "%"));
        hc.s.add(new InfoSet("Zmienia kolor mignięcia", "trafionego gracza / moba", "(cały model, też slime)."));
        vis.mods.add(hc);
        vis.mods.add(ke);
        vis.mods.add(dn);

        Module hm = new Module("Hit Marker", () -> c.hitMarker, v -> c.hitMarker = v);
        hm.s.add(new SliderSet("Rozmiar", () -> c.hmSize, v -> c.hmSize = v, null, v -> Math.round(60 + v * 120) + "%"));
        hm.s.add(new SliderSet("Czas", () -> c.hmTime, v -> c.hmTime = v, null, v -> Math.round(150 + 450 * v) + " ms"));
        colorRow(hm, "Kolor", c.hmColor, PRESETS, null, true);
        hm.s.add(new ToggleSet("Znacznik zabójstwa", () -> c.hmKill, v -> c.hmKill = v));
        colorRow(hm, "Kolor zabójstwa", c.hmKillColor, PRESETS, null, false);
        hm.s.add(new InfoSet("Znacznik przy celowniku tylko", "przy trafieniu, które zadało", "obrażenia (nie przy klikaniu)."));
        vis.mods.add(hm);

        Module cb = new Module("Combo Counter", () -> c.combo, v -> c.combo = v);
        colorRow(cb, "Kolor", c.comboColor, PRESETS, null, true);
        cb.s.add(new InfoSet("Trafienia z rzędu, zanim sam", "oberwiesz; zeruje się po 3 s bez", "trafienia. Przesuń: edytor HUD (L)."));
        vis.mods.add(cb);

        List<String> hpTypes = List.of("Krytyczne", "Magiczne", "Oba");
        Module hp = new Module("Hit Particles", () -> c.hitParticles, v -> c.hitParticles = v);
        hp.s.add(new DropdownSet("Rodzaj", () -> hpTypes, () -> c.hpType, i -> c.hpType = i));
        hp.s.add(new SliderSet("Ilość", () -> c.hpAmount, v -> c.hpAmount = v, null, v -> (1 + Math.round(v * 3f)) + "x"));
        hp.s.add(new InfoSet("Dodatkowe cząsteczki przy", "trafieniu - widoczne tylko u ciebie.", ""));
        vis.mods.add(hp);

        List<String> hiModes = List.of("Hearts", "Bar", "Number");
        Module hi = new Module("Health Indicators", () -> c.healthInd, v -> c.healthInd = v);
        hi.s.add(new DropdownSet("Display", () -> hiModes, () -> c.hiMode, i -> c.hiMode = i));
        hi.s.add(new ToggleSet("Armor", () -> c.hiArmor, v -> c.hiArmor = v));
        hi.s.add(new SliderSet("Size", () -> (c.hiSize - 0.5f) / 1.5f, v -> c.hiSize = 0.5f + v * 1.5f, null,
                v -> String.format(java.util.Locale.ROOT, "%.1fx", 0.5f + v * 1.5f)));
        hi.s.add(new ToggleSet("Mobs", () -> c.hiMobs, v -> c.hiMobs = v));
        hi.s.add(new SliderSet("Wysokość", () -> c.hiOffset / 25f, v -> c.hiOffset = Math.round(v * 50f) / 2f, null,
                v -> String.format(java.util.Locale.ROOT, "%.1f", Math.round(v * 50f) / 2f)));
        hi.s.add(new InfoSet("Życie nad głowami graczy.", "Strzałki góra/dół w grze zmieniają", "wysokość (0 - 25.0)."));
        vis.mods.add(hi);

        List<String> hbTypes = java.util.Arrays.asList(pl.holovis.HitBubbles.TYPES);
        Module hbm = new Module("Hit Bubbles", () -> c.hitBubbles, v -> c.hitBubbles = v);
        hbm.s.add(new DropdownSet("Rodzaj", () -> hbTypes, () -> c.hbType, i -> c.hbType = i));
        hbm.s.add(new SliderSet("Ilość", () -> c.hbAmount, v -> c.hbAmount = v, null, v -> Integer.toString(4 + Math.round(v * 20f))));
        hbm.s.add(new SliderSet("Rozmiar", () -> (c.hbSize - 0.5f) / 1.5f, v -> c.hbSize = 0.5f + v * 1.5f, null,
                v -> String.format(java.util.Locale.ROOT, "%.1fx", 0.5f + v * 1.5f)));
        hbm.s.add(new ToggleSet("Losowe kolory", () -> c.hbRandom, v -> c.hbRandom = v));
        colorRow(hbm, "Kolor", c.hbColor, PRESETS, null, true);
        hbm.s.add(new InfoSet("Przy trafieniu z celu wylatują", "gwiazdki, serduszka, bąbelki albo iskry.", ""));
        vis.mods.add(hbm);
        panels.add(vis);

        // ---------------- Animations ----------------
        Panel an = new Panel("Animations");
        Module sw = new Module("Swing Animations", () -> c.swingOn, v -> c.swingOn = v);
        sw.s.add(new ToggleSet("Only swords", () -> c.swingOnlySwords, v -> c.swingOnlySwords = v));
        sw.s.add(new SliderSet("Pozycja X", () -> (c.swingX + 1f) / 2f, v -> c.swingX = v * 2f - 1f, null,
                v -> signed2(v * 2f - 1f)));
        sw.s.add(new SliderSet("Pozycja Y", () -> (c.swingY + 1f) / 2f, v -> c.swingY = v * 2f - 1f, null,
                v -> signed2(v * 2f - 1f)));
        sw.s.add(new SliderSet("Pozycja Z", () -> (c.swingZ + 1f) / 2f, v -> c.swingZ = v * 2f - 1f, null,
                v -> signed2(v * 2f - 1f)));
        sw.s.add(new SliderSet("Scale", () -> (c.swingScale - 0.3f) / 1.7f, v -> c.swingScale = 0.3f + v * 1.7f, null,
                v -> Math.round((0.3f + v * 1.7f) * 100f) + "%"));
        sw.s.add(new ButtonRow(new String[]{"Reset pozycji"}, new Runnable[]{() -> {
            c.swingX = 0f; c.swingY = 0f; c.swingZ = 0f; c.swingScale = 1f;
        }}));
        sw.s.add(new InfoSet("Ustawia, gdzie jest ręka", "albo miecz na ekranie.", "Only swords: tylko miecze."));
        an.mods.add(sw);

        List<String> hurtModes = List.of("Bez trzęsienia", "Trzęsienie");
        Module hcam = new Module("Hurt Cam", () -> c.hurtCamOn, v -> c.hurtCamOn = v);
        hcam.s.add(new DropdownSet("Tryb", () -> hurtModes, () -> c.hurtCamMode, i -> c.hurtCamMode = i));
        hcam.s.add(new ButtonRow(new String[]{"Testuj"}, new Runnable[]{HurtCamTest::start}));
        hcam.s.add(new InfoSet("Kamera nie lata, gdy", "dostajesz obrażenia", "(tryb: Bez trzęsienia)."));
        an.mods.add(hcam);

        List<String> knifeTypes = List.of(Knives.TYPES);
        List<String> knifeFin = List.of(Knives.FINISHES);
        List<String> knifeItems = List.of(Knives.ITEMS);
        Module kn = new Module("Knife", () -> c.knifeOn, v -> c.knifeOn = v);
        kn.s.add(new DropdownSet("Nóż", () -> knifeTypes, () -> c.knifeType, i -> c.knifeType = i));
        kn.s.add(new DropdownSet("Wykończenie", () -> knifeFin, () -> c.knifeFinish, i -> c.knifeFinish = i));
        kn.s.add(new DropdownSet("Zastępuje", () -> knifeItems, () -> c.knifeItem, i -> c.knifeItem = i));
        kn.s.add(new SliderSet("Rozmiar", () -> (c.knifeSize - 0.4f) / 1.6f, v -> c.knifeSize = 0.4f + v * 1.6f, null,
                v -> Math.round((0.4f + v * 1.6f) * 100f) + "%"));
        kn.s.add(new InfoSet("Nóż z CS2 zamiast miecza", "w ręce (pierwsza osoba).", "Pozycję ustawisz w Swing."));
        an.mods.add(kn);
        panels.add(an);

        // ---------------- Sounds ----------------
        Panel snd = new Panel("Sounds");
        Module hit = new Module("Hit Sound", () -> c.hitSound.enabled, v -> c.hitSound.enabled = v);
        hit.ss = c.hitSound;
        soundRows(hit, c.hitSound);
        Module totem = new Module("Totem POP", () -> c.totemSound.enabled, v -> c.totemSound.enabled = v);
        totem.ss = c.totemSound;
        soundRows(totem, c.totemSound);
        totem.s.add(new InfoSet("Własny dźwięk zbicia", "totemu (Twojego i innych)."));
        vis.mods.add(totem);   // Totem POP jest w kategorii PVP
        Module kill = new Module("Kill Sound", () -> c.killSound.enabled, v -> c.killSound.enabled = v);
        kill.ss = c.killSound;
        soundRows(kill, c.killSound);
        kill.s.add(0, new ToggleSet("Moby", () -> c.killSoundMobs, v -> c.killSoundMobs = v));
        Module click = new Module("Click Sound", () -> c.clickSound.enabled, v -> c.clickSound.enabled = v);
        click.ss = c.clickSound;
        soundRows(click, c.clickSound);
        snd.mods.add(hit);
        snd.mods.add(kill);
        snd.mods.add(click);
        panels.add(snd);

        // ---------------- World ----------------
        Panel world = new Panel("World");
        Module sky = new Module("Custom Sky", () -> c.skyEnabled, v -> c.skyEnabled = v);
        List<String> skyNames = List.of(SkyHelper.PRESET_NAMES);
        sky.s.add(new DropdownSet("Niebo", () -> skyNames, () -> c.skyPreset, i -> {
            if (i == 0) { c.skyPreset = 0; c.skyEnabled = true; } else SkyHelper.applyPreset(i);
        }));
        Runnable custom = () -> { c.skyPreset = 0; c.skyEnabled = true; };
        colorRow(sky, "Kolor nieba", c.skyColor, PRESETS, custom, false);
        colorRow(sky, "Kolor horyzontu", c.skyColor2, PRESETS, custom, false);
        sky.s.add(new ToggleSet("Ciemniej w nocy", () -> c.skyDaylight, v -> c.skyDaylight = v));
        sky.s.add(new ToggleSet("Chmury", () -> c.skyClouds, v -> c.skyClouds = v));
        world.mods.add(sky);

        Module mb = new Module("Motion Blur", () -> c.motionBlur, v -> c.motionBlur = v);
        mb.s.add(new SliderSet("Moc", () -> c.motionBlurAmount / 2f, v -> c.motionBlurAmount = v * 2f, null,
                v -> String.valueOf(Math.round(v * 200f))));
        mb.s.add(new InfoSet("Rozmazuje obraz przy", "ruchu kamery (0 - 200)."));

        List<String> cgNames = List.of("Własne", "Żywe", "Filmowe", "Ciepłe", "Chłodne", "Pastelowe", "Soczyste");
        Module cg = new Module("Color Saturation", () -> c.colorGrade, v -> c.colorGrade = v);
        cg.s.add(new DropdownSet("Styl", () -> cgNames, () -> c.cgPreset, i -> { applyGrade(c, i); c.colorGrade = true; }));
        cg.s.add(new SliderSet("Nasycenie", () -> c.cgSat / 2f, v -> { c.cgSat = v * 2f; c.cgPreset = 0; }, null,
                v -> Math.round(v * 200f) + "%"));
        cg.s.add(new SliderSet("Kontrast", () -> c.cgContrast - 0.5f, v -> { c.cgContrast = 0.5f + v; c.cgPreset = 0; }, null,
                v -> Math.round((0.5f + v) * 100f) + "%"));
        cg.s.add(new SliderSet("Jasność", () -> (c.cgBright + 0.2f) / 0.4f, v -> { c.cgBright = v * 0.4f - 0.2f; c.cgPreset = 0; }, null,
                v -> signed(Math.round((v * 0.4f - 0.2f) * 100f))));
        cg.s.add(new SliderSet("Ciepło", () -> (c.cgWarm + 1f) / 2f, v -> { c.cgWarm = v * 2f - 1f; c.cgPreset = 0; }, null,
                v -> signed(Math.round((v * 2f - 1f) * 100f))));
        cg.s.add(new ToggleSet("Na mobach", () -> c.cgEntities, v -> c.cgEntities = v));
        cg.s.add(new InfoSet("Lepsze kolory gry:", "nasycenie, kontrast,", "jasność i ciepło."));

        Module halo = new Module("Halo", () -> c.halo, v -> c.halo = v);
        colorRow(halo, "Kolor", c.haloColor, PRESETS, null, true);
        halo.s.add(new SliderSet("Rozmiar", () -> (c.haloSize - 0.5f) / 1.5f, v -> c.haloSize = 0.5f + v * 1.5f, null,
                v -> Math.round((0.5f + v * 1.5f) * 100f) + "%"));
        halo.s.add(new SliderSet("Wysokość", () -> c.haloHeight / 0.6f, v -> c.haloHeight = v * 0.6f, null,
                v -> String.format(java.util.Locale.ROOT, "%.2f bl.", v * 0.6f)));
        halo.s.add(new ToggleSet("Inni gracze", () -> c.haloOthers, v -> c.haloOthers = v));
        halo.s.add(new InfoSet("Aureola nad głową.", "Siebie widzisz w F5."));
        world.mods.add(halo);

        List<String> aspectNames = List.of(AspectRatio.NAMES);
        Module ar = new Module("Aspect Ratio", () -> c.aspectOn, v -> c.aspectOn = v);
        ar.s.add(new DropdownSet("Proporcje", () -> aspectNames, () -> c.aspectPreset, i -> { c.aspectPreset = i; c.aspectOn = true; }));
        ar.s.add(new SliderSet("Własne", () -> (c.aspectCustom - 0.5f) / 2.5f, v -> { c.aspectCustom = 0.5f + v * 2.5f; c.aspectPreset = AspectRatio.NAMES.length - 1; },
                null, v -> String.format("%.2f", 0.5f + v * 2.5f)));
        ar.s.add(new InfoSet("Rozciąga obraz gry", "(np. 4:3 jak w CS2)."));
        world.mods.add(ar);

        List<String> jumpStyles = List.of(pl.holovis.JumpCircles.STYLES);
        Module jc = new Module("Jump Circles", () -> c.jumpCircles, v -> c.jumpCircles = v);
        jc.s.add(new DropdownSet("Wzór", () -> jumpStyles, () -> c.jumpStyle, i -> c.jumpStyle = i));
        colorRow(jc, "Kolor", c.jumpColor, PRESETS, null, true);
        jc.s.add(new ToggleSet("Gradient", () -> c.jumpGradient, v -> c.jumpGradient = v));
        colorRow(jc, "Kolor 2", c.jumpColor2, PRESETS, null, true);
        jc.s.add(new SliderSet("Rozmiar", () -> (c.jumpSize - 0.4f) / 1.6f, v -> c.jumpSize = 0.4f + v * 1.6f, null,
                v -> Math.round((0.4f + v * 1.6f) * 100f) + "%"));
        jc.s.add(new SliderSet("Czas", () -> (c.jumpSecs - 0.4f) / 1.6f, v -> c.jumpSecs = 0.4f + v * 1.6f, null,
                v -> String.format(java.util.Locale.ROOT, "%.1f s", 0.4f + v * 1.6f)));
        jc.s.add(new ToggleSet("Inni gracze", () -> c.jumpOthers, v -> c.jumpOthers = v));
        world.mods.add(jc);

        List<String> wpTypes = List.of(pl.holovis.WorldParticles.TYPES);
        Module wp = new Module("World Particles", () -> c.worldParticles, v -> c.worldParticles = v);
        wp.s.add(new DropdownSet("Rodzaj", () -> wpTypes, () -> c.wpType, i -> c.wpType = i));
        colorRow(wp, "Kolor", c.wpColor, PRESETS, null, true);
        wp.s.add(new SliderSet("Ilość", () -> c.wpAmount, v -> c.wpAmount = v, null, v -> (int) (40 + 360 * v) + ""));
        wp.s.add(new SliderSet("Rozmiar", () -> (c.wpSize - 0.4f) / 1.6f, v -> c.wpSize = 0.4f + v * 1.6f, null,
                v -> Math.round((0.4f + v * 1.6f) * 100f) + "%"));
        wp.s.add(new InfoSet("Spadające drobinki wokół", "Ciebie; na ziemi topnieją."));
        world.mods.add(wp);

        Module fb = new Module("FullBright", () -> c.fullbright, v -> c.fullbright = v);
        fb.s.add(new SliderSet("Jasność", () -> c.fullbrightAmount, v -> c.fullbrightAmount = v, null,
                v -> Math.round(v * 100f) + "%"));
        fb.s.add(new InfoSet("Widać w jaskiniach i", "nocą (0 - 100%)."));
        world.mods.add(fb);

        Module wpm = new Module("Waypoints", () -> c.waypoints, v -> c.waypoints = v);
        wpm.s.add(new ButtonRow(new String[]{"Otwórz listę", "Dodaj tutaj"}, new Runnable[]{
                () -> client.setScreen(new WaypointScreen()),
                () -> { pl.holovis.Waypoints.addHere(); client.setScreen(new WaypointScreen()); }}));
        wpm.s.add(new ToggleSet("Death Waypoint", () -> c.wpDeath, v -> c.wpDeath = v));
        wpm.s.add(new SliderSet("Size", () -> (c.wayptSize - 0.5f) / 2f, v -> c.wayptSize = 0.5f + v * 2f, null,
                v -> String.format(java.util.Locale.ROOT, "%.1fx", 0.5f + v * 2f)));
        wpm.s.add(new InfoSet("Klawisz B (zmiana w Sterowaniu):", "lista, nazwa, kordy, kolor, ikona.", "Death Waypoint: punkt w miejscu śmierci."));
        world.mods.add(wpm);

        Module ii = new Module("Item Info", () -> c.itemInfo, v -> c.itemInfo = v);
        ii.s.add(new SliderSet("Size", () -> (c.itemInfoSize - 0.5f) / 2f, v -> c.itemInfoSize = 0.5f + v * 2f, null,
                v -> String.format(java.util.Locale.ROOT, "%.1fx", 0.5f + v * 2f)));
        ii.s.add(new InfoSet("Patrzysz na leżący przedmiot -", "nad nim widać jego nazwę", "i liczbę sztuk."));
        world.mods.add(ii);
        panels.add(world);

        // ---------------- Graphics (efekty obrazu, wersja testowa) ----------------
        Panel gfx = new Panel("Graphics");
        List<String> qNames = List.of("Low", "Medium", "High", "Ultra");
        Module q = new Module("Jakość", null, null);
        q.s.add(new DropdownSet("Poziom", () -> qNames, () -> c.gfxQuality, i -> applyQuality(c, i)));
        q.s.add(new LiveInfoSet(() -> {
            if (PostFx.shaderPackActive()) return "wył. (shaderpack Iris)";
            float ms = PostFx.gpuMs();
            return ms < 0f ? "brak pomiaru" : String.format(java.util.Locale.ROOT, "%.2f ms GPU", ms);
        }, "Koszt"));
        q.s.add(new InfoSet("Wybór poziomu ustawia", "efekty poniżej. Koszt =", "czas karty graficznej", "na efekty KosaVisuals."));
        gfx.mods.add(q);

        Module bl = new Module("Bloom", () -> c.bloom, v -> c.bloom = v);
        bl.s.add(new SliderSet("Moc", () -> c.bloomIntensity, v -> c.bloomIntensity = v, null, v -> Math.round(v * 100f) + "%"));
        bl.s.add(new SliderSet("Próg jasności", () -> (c.bloomThreshold - 0.5f) / 0.45f, v -> c.bloomThreshold = 0.5f + v * 0.45f, null,
                v -> Math.round((0.5f + v * 0.45f) * 100f) + "%"));
        bl.s.add(new InfoSet("Jasne światła (słońce,", "lawa, pochodnie) lekko", "świecą. Wyższy próg =", "świeci mniej rzeczy."));
        gfx.mods.add(bl);

        Module at = new Module("Atmosfera", () -> c.atmosphere, v -> c.atmosphere = v);
        at.s.add(new SliderSet("Mgła w oddali", () -> c.hazeStrength, v -> c.hazeStrength = v, null, v -> Math.round(v * 100f) + "%"));
        at.s.add(new SliderSet("Mgła w dolinach", () -> c.heightFog, v -> c.heightFog = v, null, v -> Math.round(v * 100f) + "%"));
        at.s.add(new SliderSet("Słońce w mgle", () -> c.sunScatter, v -> c.sunScatter = v, null, v -> Math.round(v * 100f) + "%"));
        at.s.add(new ToggleSet("Kolory pory dnia", () -> c.todColors, v -> c.todColors = v));
        at.s.add(new SliderSet("Siła kolorów", () -> c.todStrength, v -> c.todStrength = v, null, v -> Math.round(v * 100f) + "%"));
        at.s.add(new InfoSet("Daleki teren zlewa się", "z niebem, o świcie mgła", "w dolinach, złota godzina,", "chłodna noc. Znika w", "jaskiniach i pod wodą."));
        gfx.mods.add(at);

        Module gr = new Module("Promienie słońca", () -> c.godRays, v -> c.godRays = v);
        gr.s.add(new SliderSet("Moc", () -> c.godRaysIntensity, v -> c.godRaysIntensity = v, null, v -> Math.round(v * 100f) + "%"));
        gr.s.add(new InfoSet("Smugi światła przez", "chmury i zza gór, gdy", "patrzysz w stronę słońca.", "Wymaga Atmosfery."));
        gfx.mods.add(gr);

        Module im = new Module("Obraz", () -> c.imageFx, v -> c.imageFx = v);
        im.s.add(new SliderSet("Winieta", () -> c.vignette, v -> c.vignette = v, null, v -> Math.round(v * 100f) + "%"));
        im.s.add(new SliderSet("Wyostrzenie", () -> c.sharpen, v -> c.sharpen = v, null, v -> Math.round(v * 100f) + "%"));
        im.s.add(new InfoSet("Przyciemnione rogi i", "ostrzejsze tekstury."));
        gfx.mods.add(im);

        gfx.mods.add(cg);
        gfx.mods.add(mb);
        panels.add(gfx);

        // ---------------- HUD ----------------
        Panel hud = new Panel("HUD");
        Module wm = new Module("Watermark", () -> c.watermark, v -> c.watermark = v);
        wm.s.add(new ToggleSet("Pokaż FPS", () -> c.showFps, v -> c.showFps = v));
        wm.s.add(new ToggleSet("Pokaż ping", () -> c.showPing, v -> c.showPing = v));
        wm.s.add(new ToggleSet("Tło", () -> c.hudBg, v -> c.hudBg = v));
        colorRow(wm, "Kolor", c.hudColor, PRESETS, null, true);
        wm.s.add(new ToggleSet("Gradient", () -> c.hudGradient, v -> c.hudGradient = v));
        colorRow(wm, "Kolor gradientu", c.hudColor2, PRESETS, null, false);

        Module sp = new Module("Spotify", () -> c.spotify, v -> { c.spotify = v; Spotify.sync(); });
        sp.s.add(new LiveInfoSet(() -> !Spotify.running ? "Nie wykryto Spotify" : (Spotify.playing ? Spotify.track : "Pauza")));
        sp.s.add(new ButtonRow(new String[]{"Poprz.", "Pauza", "Dalej"},
                new Runnable[]{Spotify::previous, Spotify::toggle, Spotify::next}));
        colorRow(sp, "Kolor", c.spColor, PRESETS, null, false);
        sp.s.add(new ToggleSet("Gradient", () -> c.spGradient, v -> c.spGradient = v));
        colorRow(sp, "Kolor gradientu", c.spColor2, PRESETS, null, false);
        sp.s.add(new SliderSet("Przesunięcie tekstu", () -> (c.lyricOffset + 1500) / 3000f,
                v -> c.lyricOffset = Math.round((v * 3000 - 1500) / 50f) * 50, null,
                v -> { int ms = Math.round((v * 3000 - 1500) / 50f) * 50; return ms == 0 ? "0 ms" : (ms > 0 ? "+" : "") + ms + " ms"; }));
        sp.s.add(new InfoSet("Czat: najedź na Spotify", "= tekst i przewijanie", "[ ] \\ = skok / pauza"));

        Module cin = new Module("Cinematic Text", () -> c.cinematic, v -> { c.cinematic = v; if (!v) { c.cinDemo = false; Spotify.setDemo(false); } Spotify.sync(); });
        cin.s.add(new LiveInfoSet(() -> Spotify.demo ? "Podgląd: tekst demo"
                : !Spotify.running ? "Nie wykryto Spotify"
                : switch (pl.holovis.Lyrics.state) {
                    case 1 -> "Wczytywanie tekstu…";
                    case 2 -> "Tekst zsynchronizowany";
                    case 3 -> "Tekst bez czasów linii";
                    default -> "Brak tekstu dla utworu";
                }));
        cin.s.add(new ToggleSet("Podgląd (bez Spotify)", () -> c.cinDemo, v -> { c.cinDemo = v; Spotify.setDemo(v && c.cinematic); }));
        cin.s.add(new SliderSet("Rozmiar liter", () -> c.cinSize, v -> c.cinSize = v, null, v -> (int) (55 + v * 100) + "%"));
        cin.s.add(new SliderSet("Odległość od gracza", () -> c.cinDistance, v -> c.cinDistance = v, null, v -> String.format("%.1f bl.", 3 + 9 * v)));
        cin.s.add(new SliderSet("Wysokość", () -> c.cinHeight, v -> c.cinHeight = v, null, v -> String.format("%+.1f bl.", -0.5f + 2.5f * v)));
        cin.s.add(new SliderSet("Szerokość rozrzutu", () -> c.cinSpread, v -> c.cinSpread = v, null, v -> String.format("%.0f bl.", 4 + 10 * v)));
        cin.s.add(new SliderSet("Czas na niebie", () -> c.cinLinger, v -> c.cinLinger = v, null, v -> String.format("%.1f s", (800 + 2600 * v) / 1000f)));
        cin.s.add(new ToggleSet("Poświata liter", () -> c.cinGlow, v -> c.cinGlow = v));
        cin.s.add(new SliderSet("Przesunięcie tekstu", () -> (c.lyricOffset + 1500) / 3000f,
                v -> c.lyricOffset = Math.round((v * 3000 - 1500) / 50f) * 50, null,
                v -> { int ms = Math.round((v * 3000 - 1500) / 50f) * 50; return ms == 0 ? "0 ms" : (ms > 0 ? "+" : "") + ms + " ms"; }));
        colorRow(cin, "Kolor napisów", c.cinTextColor, PRESETS, null, false);
        colorRow(cin, "Kolor poświaty", c.cinColor, PRESETS, null, false);
        cin.s.add(new InfoSet("Frazy piosenki stoją przed tobą;", "gdy odejdziesz na ~5 s, pojawią się", "w nowym miejscu. + = tekst później."));

        Module th = new Module("TargetHUD", () -> c.targetHud, v -> c.targetHud = v);
        th.s.add(new ToggleSet("Track player", () -> c.tgTrack, v -> c.tgTrack = v));
        th.s.add(new ToggleSet("Serca", () -> c.targetHearts, v -> c.targetHearts = v));
        th.s.add(new ToggleSet("Zbroja i broń", () -> c.targetArmor, v -> c.targetArmor = v));
        colorRow(th, "Kolor", c.tgColor, PRESETS, null, false);
        th.s.add(new ToggleSet("Gradient", () -> c.tgGradient, v -> c.tgGradient = v));
        colorRow(th, "Kolor gradientu", c.tgColor2, PRESETS, null, false);
        th.s.add(new InfoSet("Po najechaniu na gracza", "i 10 s po uderzeniu.", "Track player: nad graczem."));

        Module cd = new Module("Cooldowns", () -> c.cooldowns, v -> c.cooldowns = v);
        colorRow(cd, "Kolor", c.cdColor, PRESETS, null, false);
        cd.s.add(new InfoSet("Pokazuje cooldowny", "przedmiotów (perła itp.).", "Pozycja: klawisz L."));
        Module co = new Module("Koordynaty", () -> c.coords, v -> c.coords = v);
        colorRow(co, "Kolor", c.coColor, PRESETS, null, false);
        co.s.add(new InfoSet("Osobny element:", "pozycja i rozmiar w", "edytorze (klawisz L)."));

        Module po = new Module("Potions", () -> c.potions, v -> c.potions = v);
        colorRow(po, "Kolor tekstu", c.poColor, NEUTRALS, null, true);
        po.s.add(new InfoSet("Lista aktywnych efektów", "z poziomem i czasem.", "Pozycja: klawisz L."));

        hud.mods.add(wm);
        hud.mods.add(co);
        hud.mods.add(th);
        hud.mods.add(cd);
        hud.mods.add(po);

        Module nt = new Module("NameTag", () -> c.ntOn, v -> c.ntOn = v);
        nt.s.add(new ButtonRow(new String[]{"Ustawienia NameTag"}, new Runnable[]{() -> client.setScreen(new NametagScreen(this))}));
        nt.s.add(new InfoSet("Własny napis z ikonką", "nad Twoją głową (F5).", "Z kontami online widzą go", "też inni z KosaVisuals."));
        hud.mods.add(nt);

        Module arm = new Module("Armor Status", () -> c.armorStatus, v -> c.armorStatus = v);
        arm.s.add(new ToggleSet("Broń w ręce", () -> c.armorHands, v -> c.armorHands = v));
        arm.s.add(new InfoSet("Zużycie zbroi w % i paskiem.", "Pozycja: klawisz L."));
        hud.mods.add(arm);

        Module ks = new Module("Keystrokes", () -> c.keystrokes, v -> c.keystrokes = v);
        colorRow(ks, "Kolor wciśnięcia", c.ksColor, PRESETS, null, true);
        ks.s.add(new InfoSet("Klawisze W A S D, przyciski myszy z CPS (kliknięcia na sekundę) i spacja. Pozycja i rozmiar w edytorze HUD (L)."));
        hud.mods.add(ks);

        List<String> chStyles = List.of("Krzyżyk", "Kropka", "Krzyżyk z kropką", "Okrąg");
        Module ch = new Module("Celownik", () -> c.crosshair, v -> c.crosshair = v);
        ch.s.add(new DropdownSet("Styl", () -> chStyles, () -> c.chStyle, i -> c.chStyle = i));
        ch.s.add(new SliderSet("Rozmiar", () -> c.chSize, v -> c.chSize = v, null, v -> Math.round(v * 100) + "%"));
        ch.s.add(new SliderSet("Grubość", () -> c.chThick, v -> c.chThick = v, null, v -> Math.round(v * 100) + "%"));
        ch.s.add(new SliderSet("Przerwa", () -> c.chGap, v -> c.chGap = v, null, v -> Math.round(v * 100) + "%"));
        ch.s.add(new ToggleSet("Obrys", () -> c.chOutline, v -> c.chOutline = v));
        colorRow(ch, "Kolor", c.chColor, PRESETS, null, true);
        ch.s.add(new InfoSet("Własny, ostry celownik zamiast domyślnego. Widoczny w pierwszej osobie."));
        hud.mods.add(ch);

        Module lh = new Module("Niskie HP", () -> c.lowHp, v -> c.lowHp = v);
        lh.s.add(new SliderSet("Próg", () -> (c.lowHpThreshold - 0.1f) / 0.5f, v -> c.lowHpThreshold = 0.1f + v * 0.5f, null,
                v -> String.format(java.util.Locale.ROOT, "%.0f%% życia", (0.1f + v * 0.5f) * 100)));
        lh.s.add(new SliderSet("Siła", () -> c.lowHpStrength, v -> c.lowHpStrength = v, null, v -> Math.round(v * 100) + "%"));
        colorRow(lh, "Kolor", c.lowHpColor, PRESETS, null, false);
        lh.s.add(new InfoSet("Krawędzie ekranu delikatnie pulsują na czerwono, gdy masz mało życia."));
        hud.mods.add(lh);
        panels.add(hud);

        // ---------------- Client ----------------
        Panel cl = new Panel("Client");
        Module look = new Module("Akcent GUI", null, null);
        colorRow(look, "Kolor akcentu", c.guiColor, PRESETS, null, false);
        look.s.add(new ToggleSet("Gradient", () -> c.guiGradient, v -> c.guiGradient = v));
        colorRow(look, "Kolor gradientu", c.guiColor2, PRESETS, null, false);
        look.s.add(new ToggleSet("Gradient napisu", () -> c.guiGradientText, v -> c.guiGradientText = v));
        colorRow(look, "Tło GUI", c.guiBg, NEUTRALS, null, false);
        look.s.add(new SliderSet("Przezroczystość tła", () -> (c.guiBgAlpha - 0.2f) / 0.8f, v -> c.guiBgAlpha = 0.2f + v * 0.8f,
                null, v -> (int) ((0.2f + v * 0.8f) * 100) + "%"));
        colorRow(look, "Kolor napisu", c.textColor, NEUTRALS, null, true);
        cl.mods.add(look);

        Module blur = new Module("Rozmycie klienta", null, null);
        blur.s.add(new SliderSet("Moc rozmycia", () -> c.clientBlur, v -> c.clientBlur = v, null,
                v -> v < 0.005f ? "wył." : Math.round(v * 100f) + ""));
        blur.s.add(new InfoSet("Rozmywa grę za menu,", "widać tylko samo GUI", "(0 - 100)."));
        cl.mods.add(blur);

        Module kt = new Module("Kosa Nametag", () -> c.kosaTag, v -> c.kosaTag = v);
        colorRow(kt, "Kolor K", c.kosaTagColor, PRESETS, null, true);
        kt.s.add(new InfoSet("Neonowe K przy nicku", "(nad głową i w TAB).", "Widać je u siebie i u bota", "UwU_Lizaczek."));
        cl.mods.add(kt);
        cl.mods.add(sp);   // Spotify w kategorii Client

        Module nh = new Module("Nick Hider", () -> c.nickHider, v -> c.nickHider = v);
        nh.s.add(new ToggleSet("Hide Your Nick", () -> c.nhHideOwn, v -> c.nhHideOwn = v));
        nh.s.add(new TextSet("Your Fake Nick", "puste = \"Ty\"", 16,
                k -> Character.isLetterOrDigit(k) || k == '_' || k == ' ' || k == '.' || k == '-',
                () -> c.nhFakeNick, v -> c.nhFakeNick = v));
        nh.s.add(new InfoSet("Ukrywa nicki innych graczy nad głowami.", "Hide Your Nick: twój nick (czat, tab,",
                "F5) zmienia się na Fake Nick. Widzisz to tylko ty."));
        cl.mods.add(nh);

        Module rc = new Module("Reconnect", () -> c.reconnect, v -> c.reconnect = v);
        rc.s.add(new SliderSet("Pierwsza próba po", () -> (c.rcDelay - 3) / 27f, v -> c.rcDelay = 3 + Math.round(v * 27f), null,
                v -> (3 + Math.round(v * 27f)) + " s"));
        rc.s.add(new SliderSet("Maks. prób", () -> c.rcMax / 20f, v -> c.rcMax = Math.round(v * 20f), null,
                v -> Math.round(v * 20f) == 0 ? "bez limitu" : Integer.toString(Math.round(v * 20f))));
        rc.s.add(new InfoSet("Po wyrzuceniu z serwera łączy ponownie;", "każda próba czeka dłużej (do 60 s).",
                "Hasła /login nie wpisuje (nie zna go)."));
        cl.mods.add(rc);
        cl.mods.add(cin);

        Module perf = new Module("Wydajność", null, null);
        perf.s.add(new LiveInfoSet(() -> pl.holovis.Perf.fmt(pl.holovis.Perf.totalMs()) + " ms na klatkę", "CPU"));
        perf.s.add(new LiveInfoSet(() -> {
            float g = PostFx.gpuMs();
            return g < 0 ? "brak pomiaru" : pl.holovis.Perf.fmt(g) + " ms (efekty grafiki)";
        }, "GPU"));
        for (int i = 0; i < 5; i++) {
            final int k = i;
            perf.s.add(new LiveInfoSet(() -> {
                List<String> t = pl.holovis.Perf.top(5);
                return k < t.size() ? t.get(k) : "-";
            }, String.valueOf(i + 1)));
        }
        perf.s.add(new InfoSet("Ile czasu na klatkę zajmuje każda część KosaVisuals (średnia z ostatnich 0,5 s). Przy 1000 FPS klatka trwa 1 ms, więc 0,10 ms to około 10% klatki."));
        cl.mods.add(perf);
        panels.add(cl);
    }

    private static String signed2(float v) { return (v > 0.004f ? "+" : "") + String.format(java.util.Locale.ROOT, "%.2f", v); }

    private static String signed(int v) { return (v > 0 ? "+" : "") + v; }

    /** Gotowe zestawy do modułu Color Saturation: {nasycenie, kontrast, jasność, ciepło}. */
    private static final float[][] GRADES = {
            null,
            {1.40f, 1.10f, 0.00f, 0.06f},    // Żywe
            {1.08f, 1.22f, -0.02f, 0.25f},   // Filmowe
            {1.18f, 1.05f, 0.02f, 0.70f},    // Ciepłe
            {1.15f, 1.08f, 0.00f, -0.60f},   // Chłodne
            {0.85f, 0.95f, 0.06f, 0.10f},    // Pastelowe
            {1.80f, 1.15f, 0.00f, 0.00f}};   // Soczyste

    /** Poziom jakości: ustawia zestaw efektów (Low najlżejszy, Ultra najładniejszy). */
    private static void applyQuality(HoloConfig c, int i) {
        c.gfxQuality = MathHelper.clamp(i, 0, 3);
        c.atmosphere = true;
        c.heightFog = i == 0 ? 0f : 0.5f;
        c.sunScatter = i == 0 ? 0.4f : 0.6f;
        c.godRays = i >= 2;
        c.bloom = i >= 1;
        c.imageFx = i >= 1;
        c.vignette = i >= 1 ? 0.28f : 0f;
        c.sharpen = i >= 2 ? (i == 3 ? 0.35f : 0.2f) : 0f;
        c.todColors = true;
        c.hazeStrength = i == 0 ? 0.35f : 0.45f;
    }

    private static void applyGrade(HoloConfig c, int i) {
        c.cgPreset = i;
        if (i > 0 && i < GRADES.length) {
            c.cgSat = GRADES[i][0];
            c.cgContrast = GRADES[i][1];
            c.cgBright = GRADES[i][2];
            c.cgWarm = GRADES[i][3];
        }
    }

    /** Wiersz z podglądem koloru; kliknięcie otwiera okienko z kółkiem kolorów. */
    private void colorRow(Module m, String title, HoloConfig.ColorSetting cs, int[] pal, Runnable onChange, boolean rainbow) {
        m.s.add(new ColorRow(m, title, cs, pal, onChange == null ? () -> {} : onChange, rainbow));
    }

    private void soundRows(Module m, HoloConfig.SoundSetting ss) {
        m.s.add(new DropdownSet("Dźwięk",
                () -> HoloSounds.options().stream().map(HoloSounds::label).toList(),
                () -> HoloSounds.options().indexOf(ss.sound),
                i -> { ss.sound = HoloSounds.options().get(i); HoloSounds.play(ss); }));
        m.s.add(new SliderSet("Głośność", () -> ss.volume / 3f, v -> ss.volume = v * 3f, null, v -> Math.round(v * 300f) + "%"));
        m.s.add(new SliderSet("Pitch", () -> (ss.pitch - 0.5f) / 1.5f, v -> ss.pitch = 0.5f + v * 1.5f, null,
                v -> String.format("%.2f", 0.5f + v * 1.5f)));
        m.s.add(new ButtonRow(new String[]{"Test", "Folder", "Odśw."},
                new Runnable[]{() -> HoloSounds.play(ss), HoloSounds::openFolder, HoloSounds::refresh}));
        m.s.add(new InfoSet("Przeciągnij plik", ".wav na okno gry,", "aby dodać dźwięk"));
    }

    // =====================================================================
    //  Opisy modułów (jedna linijka pod nazwą)
    // =====================================================================
    private static final java.util.Map<String, String> DESC = java.util.Map.ofEntries(
            java.util.Map.entry("Hitbox Customizer", "Styl i kolor hitboxów (F3+B)"),
            java.util.Map.entry("Target Effect", "Efekt wokół gracza, którego bijesz"),
            java.util.Map.entry("Hit Color", "Kolor mignięcia trafionego celu"),
            java.util.Map.entry("Health Indicators", "Serca, pasek albo liczba nad głowami"),
            java.util.Map.entry("Hit Marker", "Znacznik X przy celowniku po trafieniu"),
            java.util.Map.entry("Combo Counter", "Licznik trafień z rzędu"),
            java.util.Map.entry("Hit Particles", "Więcej cząsteczek przy trafieniu"),
            java.util.Map.entry("Kill Effect", "Duch, piorun albo Kosiarz po zabójstwie"),
            java.util.Map.entry("Damage Numbers", "Liczby obrażeń nad trafionym"),
            java.util.Map.entry("Totem POP", "Własny dźwięk zbicia totemu"),
            java.util.Map.entry("Swing Animations", "Pozycja i rozmiar ręki oraz broni"),
            java.util.Map.entry("Hurt Cam", "Kamera bez trzęsienia przy obrażeniach"),
            java.util.Map.entry("Knife", "Nóż z CS2 zamiast miecza w ręce"),
            java.util.Map.entry("Hit Sound", "Dźwięk przy trafieniu"),
            java.util.Map.entry("Kill Sound", "Dźwięk przy zabójstwie"),
            java.util.Map.entry("Click Sound", "Dźwięk kliknięcia myszy"),
            java.util.Map.entry("Custom Sky", "Własne kolory nieba i horyzontu"),
            java.util.Map.entry("Halo", "Aureola nad głową"),
            java.util.Map.entry("Aspect Ratio", "Rozciągnięty obraz, np. 4:3"),
            java.util.Map.entry("Jump Circles", "Kręgi pod nogami przy skoku"),
            java.util.Map.entry("World Particles", "Spadające drobinki wokół Ciebie"),
            java.util.Map.entry("FullBright", "Jasność w jaskiniach i nocą"),
            java.util.Map.entry("Jakość", "Low, Medium, High, Ultra i koszt efektów"),
            java.util.Map.entry("Bloom", "Poświata jasnych świateł"),
            java.util.Map.entry("Atmosfera", "Mgła, złota godzina, chłodna noc"),
            java.util.Map.entry("Promienie słońca", "Smugi światła przez chmury"),
            java.util.Map.entry("Obraz", "Winieta i wyostrzenie"),
            java.util.Map.entry("Color Saturation", "Nasycenie, kontrast, jasność, ciepło"),
            java.util.Map.entry("Motion Blur", "Rozmycie przy ruchu kamery"),
            java.util.Map.entry("Watermark", "Logo z FPS i pingiem"),
            java.util.Map.entry("Koordynaty", "Twoja pozycja w świecie"),
            java.util.Map.entry("TargetHUD", "Informacje o przeciwniku"),
            java.util.Map.entry("Cooldowns", "Odliczanie perły i innych przedmiotów"),
            java.util.Map.entry("Potions", "Aktywne efekty mikstur"),
            java.util.Map.entry("NameTag", "Własny napis z ikonką nad głową"),
            java.util.Map.entry("Armor Status", "Wytrzymałość zbroi i broni"),
            java.util.Map.entry("Akcent GUI", "Kolory i przezroczystość menu"),
            java.util.Map.entry("Rozmycie klienta", "Rozmycie gry za menu"),
            java.util.Map.entry("Kosa Nametag", "Neonowe K przy nicku"),
            java.util.Map.entry("Spotify", "Aktualny utwór i sterowanie"),
            java.util.Map.entry("Reconnect", "Samo łączy ponownie po wyrzuceniu"),
            java.util.Map.entry("Item Info", "Nazwa przedmiotu, na który patrzysz"),
            java.util.Map.entry("Hit Bubbles", "Gwiazdki i bąbelki przy trafieniu"),
            java.util.Map.entry("Waypoints", "Punkty z ikoną i odległością, Death Waypoint"),
            java.util.Map.entry("Nick Hider", "Ukryj nicki graczy i swój (tylko u ciebie)"),
            java.util.Map.entry("Cinematic Text", "Tekst piosenki przed tobą, litera po literze"),
            java.util.Map.entry("Keystrokes", "Klawisze WASD, mysz i CPS"),
            java.util.Map.entry("Celownik", "Własny, ostry celownik"),
            java.util.Map.entry("Niskie HP", "Czerwone krawędzie przy małym życiu"),
            java.util.Map.entry("Wydajność", "Ile ms zajmuje każda funkcja"));

    // =====================================================================
    //  Ikony (piksele 9x9, rysowane kolorem akcentu)
    // =====================================================================
    private static String iconFor(String title) {
        return switch (title) {
            case "PVP" -> "pvp";
            case "Animations" -> "animations";
            case "Sounds" -> "sounds";
            case "World" -> "world";
            case "Graphics" -> "graphics";
            case "HUD" -> "hud";
            default -> "client";
        };
    }


    // =====================================================================
    //  Paleta i proste kształty
    // =====================================================================
    private static final int C_WIN = 0x0B0B11, C_SIDE = 0x08080D, C_CARD = 0x13131B, C_CARD_HI = 0x191924,
            C_INNER = 0x0E0E15, C_LINE = 0x23232F, C_TRACK = 0x2E2E3E, C_MUTED = 0x8B88A3, C_FIELD = 0x101018;

    private int argb(int rgb, float a) {
        return (((int) (MathHelper.clamp(a * fade, 0f, 1f) * 255)) << 24) | (rgb & 0xFFFFFF);
    }

    private static int mix(int a, int b, float t) { return Gfx.mix(a, b, t); }

    /** Jasność koloru 0..1 (do wyboru czarnej albo białej ikonki na próbce). */
    private static float luma(int rgb) {
        return (0.299f * ((rgb >> 16) & 255) + 0.587f * ((rgb >> 8) & 255) + 0.114f * (rgb & 255)) / 255f;
    }

    private void rrect(DrawContext c, float x, float y, float w, float h, float r, int argbCol) {
        Ui.rrect(c, x, y, w, h, r, argbCol);
    }

    /** Ramka 1 px o zaokrąglonych rogach (obrys pod spodem + wypełnienie). */
    private void panel(DrawContext c, int x, int y, int w, int h, int r, int fill, int border) {
        Ui.rrect(c, x, y, w, h, r, fill);
        Ui.outline(c, x, y, w, h, r, border);
    }

    private void txt(DrawContext c, String s, int x, int y, int rgb, float a) {
        Ui.text(c, s, x, y, argb(rgb, a));
    }

    private int accentLight() { return mix(accent, 0xFFFFFF, 0.45f); }

    /** Wypełnienie akcentem: jednolite albo (gdy włączony gradient) poziome przejście. */
    private void accentFill(DrawContext c, int x, int y, int w, int h, int r, float a) {
        if (grad) Gfx.rboxH(c, x, y, w, h, r, argb(accent, a), argb(accent2, a));
        else rrect(c, x, y, w, h, r, argb(accent, a));
    }

    // animacje: wartości 0..1 przypięte do obiektów (przełączniki, podświetlenia)
    private final java.util.IdentityHashMap<Object, float[]> anims = new java.util.IdentityHashMap<>();
    private float frameDt = 0.016f;

    private float anim(Object key, float target, float speed) {
        float[] v = anims.computeIfAbsent(key, k -> new float[]{target});
        v[0] += (target - v[0]) * Math.min(1f, frameDt * speed);
        if (Math.abs(target - v[0]) < 0.002f) v[0] = target;
        return v[0];
    }

    private static float ease(float t) { t = MathHelper.clamp(t, 0f, 1f); return 1f - (1f - t) * (1f - t) * (1f - t); }

    /** Przełącznik 20x10 z płynnie przesuwaną gałką. */
    private void toggle(DrawContext c, Object key, int x, int y, boolean on) {
        float t = anim(key, on ? 1f : 0f, 16f);
        int w = 20, h = 10;
        rrect(c, x, y, w, h, 5, argb(C_TRACK, 1f));
        if (t > 0.01f) {
            if (grad) Gfx.rboxH(c, x, y, w, h, 5, argb(accent, t), argb(accent2, t));
            else rrect(c, x, y, w, h, 5, argb(accent, t));
        }
        float kx = x + 1 + t * (w - h);
        // jasny akcent (np. biały): gałka ciemna, żeby nie zlewała się z torem
        int knobOn = luma(accent) > 0.62f ? 0x15151D : 0xFFFFFF;
        Ui.circle(c, kx + 4.5f, y + 5f, 3.6f, argb(mix(0xB8B5C8, knobOn, t), 1f));
    }

    /** Kolor tekstu/ikon na tle w kolorze akcentu: ciemny przy jasnym akcencie, biały przy ciemnym. */
    private int onAccent() { return luma(accent) > 0.62f ? 0x101018 : 0xFFFFFF; }

    // =====================================================================
    //  Układ okna
    // =====================================================================
    private static final int ROWH = 30, PAD = 10;
    private int wx, wy, ww, wh, sbw, lx, ly, lw, lh;      // okno, pasek boczny, obszar listy
    private static int lastCat = 4;                        // zapamiętana kategoria (domyślnie Graphics)
    private int cat = lastCat;
    private float scroll, scrollTarget, contentH, catSwitchAt = -1, selY = -1;
    private long catChangedAt;
    private boolean twoCols;

    private void computeLayout(float slide) {
        ww = Math.min(width - 8, MathHelper.clamp(width - 24, 360, 640));
        wh = Math.min(height - 8, MathHelper.clamp(height - 24, 230, 380));
        wx = (width - ww) / 2;
        wy = (height - wh) / 2 + Math.round(slide);
        sbw = ww >= 520 ? 128 : 104;
        lx = wx + sbw + PAD;
        lw = ww - sbw - PAD * 2;
        ly = wy + 44;
        lh = wh - 44 - 22;
        twoCols = lw >= 330;
    }

    /** Wysokość pozycji kategorii: mniejsza w niskim oknie, żeby zmieściły się przyciski na dole. */
    private int catH() { return MathHelper.clamp((wh - 42 - 84) / Math.max(1, panels.size()) - 2, 14, 22); }

    private List<Module> visibleModules() {
        List<Module> out = new ArrayList<>();
        if (!filter.isEmpty()) {
            String f = filter.toLowerCase();
            for (Panel p : panels) for (Module m : p.mods) {
                m.panel = p;
                if (m.name.toLowerCase().contains(f) || DESC.getOrDefault(m.name, "").toLowerCase().contains(f)) out.add(m);
            }
        } else {
            Panel p = panels.get(MathHelper.clamp(cat, 0, panels.size() - 1));
            for (Module m : p.mods) { m.panel = p; out.add(m); }
        }
        return out;
    }

    /** Ustawia pozycje kart i ustawień (w kolumnach) dla bieżącej klatki. */
    private void layoutList(List<Module> mods, float dt, int offX) {
        for (Panel p : panels) for (Module m : p.mods) { m.visible = false; for (Setting st : m.s) st.visible = false; }
        int y = ly + 4 - Math.round(scroll);
        int cardX = lx + offX, cardW = lw - 6;
        int innerW = cardW - 20;
        int colGap = 12;
        int colW = twoCols ? (innerW - colGap) / 2 : innerW;
        for (Module m : mods) {
            m.visible = true;
            m.rowY = y;
            m.cardX = cardX;
            m.cardW = cardW;
            // ustawienia: opisy na całą szerokość u góry, reszta w jednej albo dwóch kolumnach
            List<Setting> full = new ArrayList<>(), cols = new ArrayList<>();
            for (Setting st : m.s) (st instanceof InfoSet || st instanceof LiveInfoSet ? full : cols).add(st);
            int fy = 8;
            for (Setting st : full) { st.lx = 10; st.ly = fy; st.w = innerW; fy += st.h() + 3; }
            if (!full.isEmpty()) fy += 4;
            int total = 0;
            for (Setting st : cols) total += st.h() + 5;
            int half = total / 2, acc = 0, cy0 = fy, cy1 = fy;
            boolean right = false;
            for (Setting st : cols) {
                int sh = st.h() + 5;
                if (twoCols && !right && acc > 0 && acc + sh / 2 > half) right = true;
                if (right) { st.lx = 10 + colW + colGap; st.ly = cy1; cy1 += sh; }
                else { st.lx = 10; st.ly = cy0; cy0 += sh; }
                st.w = colW;
                acc += sh;
            }
            int full_h = Math.max(cy0, cy1) + 4;
            float target = m.open && !m.s.isEmpty() ? full_h : 0f;
            m.animH += (target - m.animH) * Math.min(1f, dt * 14f);
            if (Math.abs(target - m.animH) < 0.6f) m.animH = target;
            int ah = Math.round(m.animH);
            int top = y + ROWH;
            for (Setting st : m.s) {
                st.x = cardX + st.lx;
                st.y = top + st.ly;
                st.visible = ah > 0 && st.ly + st.h() <= ah - 2
                        && st.y + st.h() > ly && st.y < ly + lh;
            }
            m.endY = top + ah;
            y = m.endY + 6;
        }
        contentH = y + Math.round(scroll) - ly;
    }

    @Override
    protected void init() {
        computeLayout(0);
    }

    @Override
    public void close() {
        if (closeStart < 0) closeStart = Util.getMeasuringTimeMs();
    }

    // =====================================================================
    //  Rysowanie
    // =====================================================================
    @Override
    public void render(DrawContext c, int mx, int my, float delta) {
        long now = Util.getMeasuringTimeMs();
        HoloConfig cfg = HoloConfig.get();
        accent = cfg.guiColor.rgb();
        accent2 = cfg.guiColor2.rgb();
        bgc = cfg.guiBg.rgb();
        txtC = cfg.textColor.rgb();
        bgA = cfg.guiBgAlpha;
        grad = cfg.guiGradient;

        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        frameDt = dt;

        float closeF = 1f;
        if (closeStart >= 0) {
            float ct = (now - closeStart) / 150f;
            if (ct >= 1f) { if (client != null) client.setScreen(null); return; }
            closeF = 1f - ct;
        }
        float intro = ease((now - openedAt) / 240f);
        fade = intro * closeF;

        PostFx.blurBackground(c, cfg.clientBlur * intro * closeF);
        c.fill(0, 0, width, height, ((int) (0x70 * intro * closeF)) << 24);

        computeLayout((1f - intro) * 10f + (1f - closeF) * 6f);

        // okno
        int winBg = mix(C_WIN, bgc, 0.25f);
        Ui.shadow(c, wx, wy, ww, wh, 12, fade);
        Ui.rrect(c, wx, wy, ww, wh, 12, argb(winBg, bgA));
        // pasek boczny
        Ui.rrect(c, wx, wy, sbw, wh, 12, argb(mix(C_SIDE, bgc, 0.2f), Math.min(1f, bgA + 0.04f)));
        Ui.rrect(c, wx + sbw - 12, wy, 12, wh, 0, argb(mix(C_SIDE, bgc, 0.2f), Math.min(1f, bgA + 0.04f)));
        Ui.rrect(c, wx + sbw - 0.5f, wy + 12, 0.5f, wh - 24, 0, argb(C_LINE, 1f));
        Ui.outline(c, wx, wy, ww, wh, 12, argb(0xFFFFFF, 0.08f));

        drawSidebar(c, mx, my, now, dt);
        drawHeader(c, mx, my, now);

        // lista modułów (przycięta do obszaru)
        List<Module> mods = visibleModules();
        float ct = ease((now - catChangedAt) / 200f);
        int offX = Math.round((1f - ct) * 10f);
        float maxScroll = Math.max(0f, contentH - lh + 6);
        scrollTarget = MathHelper.clamp(scrollTarget, 0f, maxScroll);
        scroll += (scrollTarget - scroll) * Math.min(1f, dt * 16f);
        layoutList(mods, dt, offX);
        maxScroll = Math.max(0f, contentH - lh + 6);
        if (scrollTarget > maxScroll) scrollTarget = maxScroll;

        float listFade = fade;
        fade = listFade * ct;
        c.enableScissor(lx - 2, ly, lx + lw + 2, ly + lh);
        if (mods.isEmpty()) {
            String e = "Brak modułów pasujących do \"" + filter + "\"";
            txt(c, e, lx + (lw - Ui.width(e)) / 2, ly + 30, C_MUTED, 1f);
        }
        boolean inList = mx >= lx && mx < lx + lw && my >= ly && my < ly + lh && popup == null;
        for (Module m : mods) {
            if (m.endY < ly - 4 || m.rowY > ly + lh + 4) continue;
            drawCard(c, m, inList ? mx : -999, inList ? my : -999);
        }
        c.disableScissor();
        fade = listFade;

        // pasek przewijania
        if (contentH > lh + 2) {
            int trackX = lx + lw - 2;
            float vis = lh / contentH;
            int kh = Math.max(16, Math.round(lh * vis));
            int ky = ly + Math.round((lh - kh) * (scroll / Math.max(1f, contentH - lh + 6)));
            rrect(c, trackX, ly, 2, lh, 1, argb(0xFFFFFF, 0.05f));
            rrect(c, trackX, ky, 2, kh, 1, argb(accent, 0.7f));
        }
        // delikatne wygaszenie krawędzi listy przy przewijaniu
        if (scroll > 1f) c.fillGradient(lx, ly, lx + lw - 4, ly + 8, argb(winBg, bgA), argb(winBg, 0f));
        if (scroll < maxScroll - 1f) c.fillGradient(lx, ly + lh - 8, lx + lw - 4, ly + lh, argb(winBg, 0f), argb(winBg, bgA));

        // stopka
        String openKey = HoloVisClient.OPEN_MENU.getBoundKeyLocalizedText().getString();
        String hint = "PPM: ustawienia   •   L: edytor HUD   •   " + openKey + " / ESC: zamknij";
        hint = Ui.trim(hint, lw, false);
        txt(c, hint, lx, wy + wh - 15, C_MUTED, 0.75f);

        if (popup != null) popup.draw(c, mx, my);
        if (now < statusUntil) {
            int w = Ui.width(status) + 24;
            int x = lx + (lw - w) / 2, y = wy + wh - 40;
            panel(c, x, y, w, 20, 6, argb(C_CARD_HI, 0.98f), argb(accent, 0.5f));
            txt(c, status, x + 12, y + 6, txtC, 1f);
        }
    }

    private void drawSidebar(DrawContext c, int mx, int my, long now, float dt) {
        HoloConfig cfg = HoloConfig.get();
        // logo
        int lx0 = wx + 16, ly0 = wy + 15;
        int ta = (int) (MathHelper.clamp(fade, 0f, 1f) * 255);
        Ui.big(c, "Kosa", lx0, ly0, (ta << 24) | (cfg.guiGradientText && grad ? accentLight() : txtC));
        Ui.bold(c, "VISUALS", lx0 + Ui.widthBig("Kosa") + 5, ly0 + 3, argb(accentLight(), 0.95f));

        // kategorie
        int iy = wy + 42, ih = catH();
        boolean searching = !filter.isEmpty();
        int target = iy + cat * (ih + 2);
        if (selY < 0) selY = target;
        selY += (target - selY) * Math.min(1f, dt * 18f);
        if (!searching) {
            int sy = Math.round(selY);
            rrect(c, wx + 8, sy, sbw - 16, ih, 6, argb(accent, 0.16f));
            accentFill(c, wx + 8, sy + 5, 2, ih - 10, 1, 1f);
        }
        for (int i = 0; i < panels.size(); i++) {
            Panel p = panels.get(i);
            int y = iy + i * (ih + 2);
            boolean hov = mx >= wx + 8 && mx < wx + sbw - 8 && my >= y && my < y + ih && popup == null;
            boolean sel = !searching && i == cat;
            float h = anim(p, hov && !sel ? 1f : 0f, 14f);
            if (h > 0.01f) rrect(c, wx + 8, y, sbw - 16, ih, 6, argb(0xFFFFFF, 0.04f * h));
            int col = sel ? accentLight() : mix(C_MUTED, txtC, h * 0.7f);
            Ui.icon(c, Ui.icon(iconFor(p.title)), wx + 17, y + (ih - 10) / 2f, 10, argb(sel ? accent : col, 1f));
            txt(c, p.title, wx + 34, y + (ih - 8) / 2, col, 1f);
        }

        // dół paska: konto, configi, edytor HUD
        int by = wy + wh - 76;
        c.fill(wx + 12, by - 6, wx + sbw - 12, by - 5, argb(C_LINE, 1f));
        sideButton(c, mx, my, "cfg", "folder", "Configi (" + Profiles.count() + ")", by);
        sideButton(c, mx, my, "hud", "grid", "Edytor HUD", by + 20);
        int ay = by + 42;
        boolean hovAcc = mx >= wx + 8 && mx < wx + sbw - 8 && my >= ay && my < ay + 26 && popup == null;
        float ha = anim("acc", hovAcc ? 1f : 0f, 14f);
        rrect(c, wx + 8, ay, sbw - 16, 26, 6, argb(0xFFFFFF, 0.03f + 0.04f * ha));
        if (client != null && client.player != null && fade > 0.3f) {
            net.minecraft.client.gui.PlayerSkinDrawer.draw(c, client.player.getSkinTextures(), wx + 14, ay + 5, 16);
        } else {
            rrect(c, wx + 14, ay + 5, 16, 16, 3, argb(accent, 0.4f));
        }
        boolean owner = Accounts.isOwner();
        String name = Accounts.has() ? Accounts.name() : "Konto";
        name = Ui.trim(name, sbw - 50, false);
        String sub = owner ? "Właściciel" : (Accounts.has() ? "Online" : "Zaloguj");
        txt(c, name, wx + 36, ay + 4, owner ? 0xFFC83D : txtC, 1f);
        txt(c, Ui.trim(sub, sbw - 50, false), wx + 36, ay + 14, C_MUTED, 0.9f);
    }

    private void sideButton(DrawContext c, int mx, int my, String key, String ic, String label, int y) {
        boolean hov = mx >= wx + 8 && mx < wx + sbw - 8 && my >= y && my < y + 18 && popup == null;
        float h = anim(key, hov ? 1f : 0f, 14f);
        if (h > 0.01f) rrect(c, wx + 8, y, sbw - 16, 18, 5, argb(0xFFFFFF, 0.05f * h));
        int col = mix(C_MUTED, txtC, h);
        Ui.icon(c, Ui.icon(ic), wx + 17, y + 4, 10, argb(col, 1f));
        txt(c, Ui.trim(label, sbw - 44, false), wx + 34, y + 5, col, 1f);
    }

    private void drawHeader(DrawContext c, int mx, int my, long now) {
        int hx = lx, hy = wy + 14;
        String title = filter.isEmpty() ? panels.get(cat).title : "Wyniki wyszukiwania";
        Ui.big(c, title, hx, hy, argb(txtC, 1f));
        int n = visibleModules().size();
        String sub = n + (n == 1 ? " moduł" : (n % 10 >= 2 && n % 10 <= 4 && (n % 100 < 10 || n % 100 >= 20) ? " moduły" : " modułów"));
        txt(c, sub, hx + Ui.widthBig(title) + 8, hy + 4, C_MUTED, 1f);

        // wyszukiwarka
        int sw = Math.min(150, lw / 2 - 10), sx = lx + lw - sw, sy = wy + 12;
        boolean hov = mx >= sx && mx < sx + sw && my >= sy && my < sy + 18;
        float f = anim("search", searchFocus ? 1f : (hov ? 0.5f : 0f), 14f);
        panel(c, sx, sy, sw, 18, 6, argb(C_FIELD, 1f), argb(mix(C_LINE, accent, f), 1f));
        Ui.icon(c, Ui.icon("search"), sx + 7, sy + 5, 8, argb(searchFocus ? accent : C_MUTED, 1f));
        String shown = filter.isEmpty() && !searchFocus ? "Szukaj modułu..." : filter;
        shown = Ui.trim(shown, sw - 30, false);
        txt(c, shown, sx + 21, sy + 5, filter.isEmpty() && !searchFocus ? C_MUTED : txtC, 1f);
        if (searchFocus && (now / 500) % 2 == 0) {
            int cx = sx + 21 + (filter.isEmpty() ? 0 : Ui.width(shown)) + 1;
            c.fill(cx, sy + 4, cx + 1, sy + 14, argb(accent, 1f));
        }
    }

    private void drawCard(DrawContext c, Module m, int mx, int my) {
        int x = m.cardX, y = m.rowY, w = m.cardW, h = m.endY - m.rowY;
        boolean hasToggle = m.on != null, hasSet = !m.s.isEmpty();
        boolean on = !hasToggle || m.on.getAsBoolean();
        boolean hovRow = mx >= x && mx < x + w && my >= y && my < y + ROWH;
        float hv = anim(m, hovRow ? 1f : 0f, 14f);
        float op = MathHelper.clamp(m.animH / 12f, 0f, 1f);
        int fill = mix(mix(C_CARD, bgc, 0.15f), C_CARD_HI, Math.max(hv, op * 0.6f));
        int border = mix(C_LINE, accent, Math.max(hv * 0.35f, op * 0.45f));
        panel(c, x, y, w, h, 7, argb(fill, 1f), argb(border, 1f));
        if (hasToggle && on) accentFill(c, x, y + 8, 2, ROWH - 16, 1, 1f);

        Ui.bold(c, m.name, x + 12, y + 5, argb(txtC, hasToggle && !on ? 0.7f : 1f));
        String d = DESC.get(m.name);
        if (d != null) {
            int maxW = w - 12 - (hasToggle ? 34 : 0) - (hasSet ? 18 : 0) - 8;
            txt(c, Ui.trim(d, maxW, false), x + 12, y + 17, C_MUTED, 0.95f);
        }
        int rx = x + w - 10;
        if (hasToggle) { rx -= 20; toggle(c, m.on, rx, y + 10, on); rx -= 10; }
        if (hasSet) {
            boolean hovChev = mx >= rx - 12 && mx < rx + 4 && my >= y && my < y + ROWH;
            int col = argb(m.open ? accent : (hovChev ? txtC : C_MUTED), 1f);
            Ui.icon(c, Ui.icon(m.open ? "chev_down" : "chev_right"), rx - 9, y + 11, 8, col);
        }

        if (m.animH >= 1f) {
            int top = y + ROWH;
            c.fill(x + 10, top, x + w - 10, top + 1, argb(C_LINE, 1f));
            for (Setting st : m.s) if (st.visible) st.draw(c, mx, my);
        }
    }

    // =====================================================================
    //  Wejście
    // =====================================================================
    private void toggleOpen(Module m) {
        boolean to = !m.open;
        for (Panel p : panels) for (Module o : p.mods) if (o != m) o.open = false;
        m.open = to;
    }

    private void selectCategory(int i) {
        if (i == cat && filter.isEmpty()) return;
        cat = i;
        lastCat = i;
        filter = "";
        searchFocus = false;
        scroll = scrollTarget = 0f;
        catChangedAt = Util.getMeasuringTimeMs();
        popup = null;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        justClosed = null;
        if (focusedText != null && !focusedText.hit(mx, my)) { focusedText = null; HoloConfig.save(); }   // klik obok kończy wpisywanie
        if (popup != null) {
            if (popup.contains(mx, my)) {
                popup.hex.focus = false;                 // klik poza polem HEX kończy wpisywanie
                for (Setting st : popup.items) {
                    if (st.hit(mx, my)) {
                        st.click(mx, my, button);
                        if (st.draggable()) dragging = st;
                        return true;
                    }
                }
                return true;
            }
            justClosed = popup.cs;     // kliknięcie poza okienkiem zamyka je
            popup = null;
        }
        // wyszukiwarka
        int sw = Math.min(150, lw / 2 - 10), sx = lx + lw - sw, sy = wy + 12;
        boolean wasFocus = searchFocus;
        searchFocus = mx >= sx && mx < sx + sw && my >= sy && my < sy + 18;
        if (searchFocus) return true;
        if (wasFocus && filter.isEmpty()) selectCategory(cat);

        // pasek boczny
        if (mx >= wx && mx < wx + sbw && my >= wy && my < wy + wh) {
            int iy = wy + 42, ih = catH();
            for (int i = 0; i < panels.size(); i++) {
                int y = iy + i * (ih + 2);
                if (my >= y && my < y + ih) { selectCategory(i); return true; }
            }
            int by = wy + wh - 76;
            if (my >= by && my < by + 18) { client.setScreen(new ConfigScreen()); return true; }
            if (my >= by + 20 && my < by + 38) { client.setScreen(new HudEditScreen(this)); return true; }
            if (my >= by + 42 && my < by + 68) { client.setScreen(new AccountScreen()); return true; }
            return true;
        }

        // lista
        if (mx >= lx && mx < lx + lw && my >= ly && my < ly + lh) {
            for (Module m : visibleModules()) {
                if (!m.visible) continue;
                if (mx < m.cardX || mx >= m.cardX + m.cardW) continue;
                if (my >= m.rowY && my < m.rowY + ROWH) { rowClick(m, mx, button); return true; }
                if (m.open && my >= m.rowY + ROWH && my < m.endY) {
                    for (Setting s : m.s) {
                        if (s.visible && s.hit(mx, my)) {
                            s.click(mx, my, button);
                            if (s.draggable()) dragging = s;
                            return true;
                        }
                    }
                    return true;
                }
            }
        }
        return true;
    }

    private void rowClick(Module m, double mx, int button) {
        boolean hasToggle = m.on != null, hasSet = !m.s.isEmpty();
        if (button == 1) { if (hasSet) toggleOpen(m); return; }
        if (button != 0) return;
        int rx = (int) mx - m.cardX;
        if (hasToggle && rx >= m.cardW - 38) m.setOn.accept(!m.on.getAsBoolean());
        else if (hasSet) toggleOpen(m);
        else if (hasToggle) m.setOn.accept(!m.on.getAsBoolean());
        HoloConfig.save();
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragging != null) { dragging.drag(mx, my); return true; }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double hAmt, double vAmt) {
        for (Module m : visibleModules()) {
            if (!m.visible || !m.open) continue;
            for (Setting st : m.s) if (st.visible && st.onScroll(mx, my, vAmt)) return true;
        }
        if (mx >= lx && mx < lx + lw && my >= ly && my < ly + lh) {
            scrollTarget -= (float) vAmt * 28f;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (dragging != null) HoloConfig.save();
        dragging = null;
        return true;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (popup != null && popup.hex.type(chr)) return true;
        if (focusedText != null) { focusedText.type(chr); return true; }
        if (searchFocus && chr >= 32 && filter.length() < 24) {
            filter += chr;
            scroll = scrollTarget = 0f;
            return true;
        }
        return super.charTyped(chr, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (popup != null && popup.hex.key(key)) return true;
        if (focusedText != null) { focusedText.key(key, mods); return true; }
        if (popup != null && key == GLFW.GLFW_KEY_ESCAPE) { popup = null; return true; }
        if (searchFocus) {
            if (key == GLFW.GLFW_KEY_BACKSPACE && !filter.isEmpty()) { filter = filter.substring(0, filter.length() - 1); return true; }
            if (key == GLFW.GLFW_KEY_ESCAPE) { searchFocus = false; filter = ""; return true; }
            if (key == GLFW.GLFW_KEY_ENTER) { searchFocus = false; return true; }
            return true;
        }
        if (key == GLFW.GLFW_KEY_F && (mods & GLFW.GLFW_MOD_CONTROL) != 0) { searchFocus = true; return true; }
        if (HoloVisClient.OPEN_MENU.matchesKey(key, scan)) { close(); return true; }
        if (key == GLFW.GLFW_KEY_L) { client.setScreen(new HudEditScreen(this)); return true; }
        return super.keyPressed(key, scan, mods);
    }

    /** Przeciągnięcie plików .wav na okno gry = dodanie własnego dźwięku. */
    public void onFilesDropped(List<Path> paths) {
        String last = null;
        int ok = 0;
        for (Path p : paths) {
            String k = HoloSounds.importFile(p);
            if (k != null) { last = k; ok++; }
        }
        if (ok == 0) { setStatus("Obsługiwane są tylko pliki .wav"); return; }
        Module target = null, fallback = null;
        for (Panel p : panels) for (Module m : p.mods) {
            if (m.ss == null) continue;
            if (fallback == null) fallback = m;
            if (m.open) target = m;
        }
        if (target == null) target = fallback;
        if (target != null) { target.ss.sound = last; HoloConfig.save(); }
        setStatus("Dodano dźwięk: " + HoloSounds.label(last));
    }

    private void setStatus(String s) {
        status = s;
        statusUntil = Util.getMeasuringTimeMs() + 3500;
    }

    /** Wybór kategorii z zewnątrz (np. test zrzutów ekranu). */
    public void showCategory(String title) {
        for (int i = 0; i < panels.size(); i++) if (panels.get(i).title.equalsIgnoreCase(title)) { selectCategory(i); return; }
    }

    /** Otwiera okienko koloru dla wiersza o danej nazwie w rozwiniętym module (np. test zrzutów ekranu). */
    public void openColor(String label) {
        for (Panel p : panels) for (Module m : p.mods) {
            if (!m.open) continue;
            for (Setting st : m.s) if (st instanceof ColorRow cr && cr.label.equals(label)) { cr.click(cr.x + cr.w - 5, cr.y + 5, 0); return; }
        }
    }

    /** Rozwija moduł o danej nazwie (np. test zrzutów ekranu). */
    public void openModule(String name) {
        for (Panel p : panels) for (Module m : p.mods) if (m.name.equalsIgnoreCase(name)) { m.open = true; m.animH = 0; }
    }

    // =====================================================================
    //  Struktury
    // =====================================================================
    private class Panel {
        final String title;
        final List<Module> mods = new ArrayList<>();
        Panel(String t) { title = t; }
    }

    private class Module {
        final String name;
        final BooleanSupplier on;
        final Consumer<Boolean> setOn;
        final List<Setting> s = new ArrayList<>();
        HoloConfig.SoundSetting ss;
        boolean open, visible = true;
        float animH;
        int rowY, endY, cardX, cardW;
        Panel panel;
        Module(String n, BooleanSupplier on, Consumer<Boolean> setOn) { name = n; this.on = on; this.setOn = setOn; }
    }

    private abstract class Setting {
        int x, y, w, lx, ly;
        boolean visible = true;
        boolean onScroll(double mx, double my, double amount) { return false; }
        abstract int h();
        abstract void draw(DrawContext c, int mx, int my);
        boolean click(double mx, double my, int button) { return false; }
        void drag(double mx, double my) {}
        boolean draggable() { return false; }
        boolean hit(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h(); }
        boolean hover(int mx, int my) { return hit(mx, my); }
    }

    /** Aktualnie edytowane pole tekstowe (klawiatura trafia do niego). */
    private TextSet focusedText;

    /**
     * Pole tekstowe w ustawieniach: kliknij, wpisz, Enter/Esc lub klik obok kończy. Zapis na bieżąco.
     * Ctrl+V wkleja, Ctrl+Backspace czyści.
     */
    private class TextSet extends Setting {
        final String label, placeholder;
        final java.util.function.Supplier<String> get;
        final java.util.function.Consumer<String> set;
        final int max;
        final java.util.function.IntPredicate allowed;
        TextSet(String label, String placeholder, int max, java.util.function.IntPredicate allowed,
                java.util.function.Supplier<String> get, java.util.function.Consumer<String> set) {
            this.label = label; this.placeholder = placeholder; this.max = max; this.allowed = allowed; this.get = get; this.set = set;
        }
        int h() { return 34; }
        void draw(DrawContext c, int mx, int my) {
            boolean focus = focusedText == this;
            float f = anim(this, focus ? 1f : (hover(mx, my) ? 0.5f : 0f), 14f);
            txt(c, label, x, y + 2, txtC, 0.9f);
            int fy = y + 14, fh = 18;
            Ui.rrect(c, x, fy, w, fh, 5, argb(C_FIELD, 1f));
            Ui.outline(c, x, fy, w, fh, 5, argb(mix(C_LINE, accent, f), 1f));
            String v = get.get();
            boolean empty = v == null || v.isEmpty();
            String shown = empty ? (focus ? "" : placeholder) : v;
            String fit = Ui.trimEnd(shown, w - 16);
            txt(c, fit, x + 7, fy + 5, empty ? C_MUTED : txtC, empty ? 0.7f : 1f);
            if (focus && (net.minecraft.util.Util.getMeasuringTimeMs() / 500) % 2 == 0) {
                float cx = x + 7 + Ui.widthF(empty ? "" : fit, false, Ui.SIZE) + 1;
                Ui.rrect(c, cx, fy + 4, 1, 10, 0, argb(accent, 1f));
            }
        }
        boolean click(double mx, double my, int b) {
            focusedText = this;
            return true;
        }
        void type(char chr) {
            String v = get.get() == null ? "" : get.get();
            if (chr < 32 || v.length() >= max || (allowed != null && !allowed.test(chr))) return;
            set.accept(v + chr);
        }
        void key(int key, int mods) {
            String v = get.get() == null ? "" : get.get();
            boolean ctrl = (mods & GLFW.GLFW_MOD_CONTROL) != 0;
            if (key == GLFW.GLFW_KEY_BACKSPACE && !v.isEmpty()) set.accept(ctrl ? "" : v.substring(0, v.length() - 1));
            else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_ESCAPE) { focusedText = null; HoloConfig.save(); }
            else if (ctrl && key == GLFW.GLFW_KEY_V) {
                String clip = client == null ? "" : client.keyboard.getClipboard();
                StringBuilder sb = new StringBuilder(v);
                for (char ch : clip.toCharArray()) {
                    if (sb.length() >= max) break;
                    if (ch >= 32 && (allowed == null || allowed.test(ch))) sb.append(ch);
                }
                set.accept(sb.toString());
            }
        }
    }

    private class ColorRow extends Setting {
        final Module mod; final String label; final HoloConfig.ColorSetting cs; final int[] pal;
        final Runnable ch; final boolean rainbow;
        ColorRow(Module m, String l, HoloConfig.ColorSetting cs, int[] pal, Runnable ch, boolean rainbow) {
            mod = m; label = l; this.cs = cs; this.pal = pal; this.ch = ch; this.rainbow = rainbow;
        }
        int h() { return 18; }
        void draw(DrawContext c, int mx, int my) {
            boolean active = popup != null && popup.cs == cs;
            float hv = anim(this, hover(mx, my) || active ? 1f : 0f, 14f);
            if (hv > 0.01f) rrect(c, x - 3, y, w + 6, 18, 5, argb(0xFFFFFF, 0.04f * hv));
            txt(c, label, x, y + 5, txtC, 0.9f);
            // próbka: zaokrąglony prostokąt z obwódką (tęcza = pasek odcieni)
            int sw = 22, sh = 12, sx = x + w - sw, sy = y + 3;
            if (cs.rainbow) {
                float seg = sw / 3f;
                Ui.rrectH(c, sx, sy, seg + 3, sh, 3, argb(0xFF3B3B, 1f), argb(0xFFE81F, 1f));
                Ui.rrectH(c, sx + seg - 3, sy, seg + 6, sh, 3, argb(0xFFE81F, 1f), argb(0x3BB4FF, 1f));
                Ui.rrectH(c, sx + 2 * seg - 3, sy, seg + 3, sh, 3, argb(0x3BB4FF, 1f), argb(0xC84BFF, 1f));
            } else {
                Ui.rrect(c, sx, sy, sw, sh, 3, argb(cs.rgb(), 1f));
            }
            Ui.outline(c, sx, sy, sw, sh, 3, argb(active ? accent : 0xFFFFFF, active ? 1f : 0.14f + 0.1f * hv));
            String hex = cs.rainbow ? "Tęcza" : String.format("#%06X", cs.rgb() & 0xFFFFFF);
            txt(c, hex, sx - 8 - Ui.width(hex), y + 5, mix(C_MUTED, txtC, 0.35f * hv), 0.9f);
        }
        boolean click(double mx, double my, int b) {
            if (justClosed == cs) { justClosed = null; return true; }
            if (popup != null && popup.cs == cs) { popup = null; return true; }
            popup = new ColorPopup(label, cs, pal, ch, rainbow);
            int px = x + w + 12;
            if (px + ColorPopup.W > wx + ww - 6) px = x - ColorPopup.W - 12;
            popup.x = Math.max(4, px);
            popup.y = y - 6;
            return true;
        }
    }

    /**
     * Okienko wyboru koloru (jak w programach graficznych): pole nasycenia i jasności, pasek odcienia,
     * porównanie poprzedniego i nowego koloru (klik w poprzedni = cofnij), pole HEX do wpisania, paleta, tęcza.
     */
    private class ColorPopup {
        static final int W = 200;
        final String title; final HoloConfig.ColorSetting cs;
        final List<Setting> items = new ArrayList<>();
        final int oldRgb; final boolean oldRainbow;
        final HexSet hex;
        int x, y, h = 100;
        float open;
        ColorPopup(String title, HoloConfig.ColorSetting cs, int[] pal, Runnable ch, boolean rainbow) {
            this.title = title; this.cs = cs;
            oldRgb = cs.rgb() & 0xFFFFFF;
            oldRainbow = cs.rainbow;
            items.add(new SvSet(cs, ch));
            items.add(new HueSet(cs, ch));
            hex = new HexSet(this, ch);
            items.add(hex);
            items.add(new SwatchSet(cs, pal, ch));
            if (rainbow) items.add(new ToggleSet("Tęcza (zmiana odcieni)", () -> cs.rainbow, v -> { cs.rainbow = v; ch.run(); }));
        }
        boolean contains(double mx, double my) { return mx >= x && mx < x + W && my >= y && my < y + h; }
        void draw(DrawContext c, int mx, int my) {
            open += (1f - open) * Math.min(1f, frameDt * 18f);
            int sy = 30;
            for (Setting st : items) sy += st.h() + 6;
            h = sy + 6;
            y = Math.max(6, Math.min(y, height - 6 - h));
            float a = open;
            Ui.shadow(c, x, y, W, h, 12, 0.9f * a);
            Ui.rrect(c, x, y, W, h, 12, argb(mix(C_CARD, bgc, 0.25f), 0.99f * a));
            Ui.rrectV(c, x, y, W, 40, 12, argb(accent, 0.10f * a), argb(accent, 0f));
            Ui.outline(c, x, y, W, h, 12, argb(0xFFFFFF, 0.08f * a));
            Ui.bold(c, Ui.trim(title, W - 60, true), x + 12, y + 11, argb(txtC, a));
            String esc = "Esc";
            Ui.small(c, esc, x + W - 12 - Ui.widthF(esc, false, 7f), y + 12, argb(C_MUTED, 0.8f * a));
            sy = y + 30;
            for (Setting st : items) {
                st.x = x + 12; st.y = sy; st.w = W - 24; st.visible = true;
                st.draw(c, mx, my);
                sy += st.h() + 6;
            }
        }
    }

    /** Pole nasycenia (poziomo) i jasności (pionowo) dla bieżącego odcienia - płynne przejścia, bez pikseli. */
    private class SvSet extends Setting {
        final HoloConfig.ColorSetting cs; final Runnable ch;
        SvSet(HoloConfig.ColorSetting cs, Runnable ch) { this.cs = cs; this.ch = ch; }
        int h() { return 112; }
        boolean draggable() { return true; }
        void draw(DrawContext c, int mx, int my) {
            int hue = HoloConfig.hsv(cs.h, 1f, 1f);
            Ui.rrectH(c, x, y, w, h(), 7, argb(0xFFFFFF, 1f), argb(hue, 1f));
            Ui.rrectV(c, x, y, w, h(), 7, 0x00000000, argb(0x000000, 1f));
            Ui.outline(c, x, y, w, h(), 7, argb(0xFFFFFF, 0.08f));
            float kx = x + cs.s * w, ky = y + (1f - cs.b) * h();
            kx = MathHelper.clamp(kx, x + 3, x + w - 3);
            ky = MathHelper.clamp(ky, y + 3, y + h() - 3);
            boolean act = dragging == this;
            float r = act ? 7f : 6f;
            Ui.circle(c, kx, ky, r + 1.5f, argb(0x000000, 0.35f));
            Ui.circle(c, kx, ky, r, argb(0xFFFFFF, 1f));
            Ui.circle(c, kx, ky, r - 2f, argb(HoloConfig.hsv(cs.h, cs.s, cs.b), 1f));
        }
        void pick(double mx, double my) {
            cs.s = MathHelper.clamp((float) ((mx - x) / Math.max(1, w)), 0f, 1f);
            cs.b = 1f - MathHelper.clamp((float) ((my - y) / (double) h()), 0f, 1f);
            cs.rainbow = false;
            ch.run();
        }
        boolean click(double mx, double my, int b) { pick(mx, my); return true; }
        void drag(double mx, double my) { pick(mx, my); }
    }

    /** Pasek odcienia (tęcza) z zaokrąglonymi końcami. */
    private class HueSet extends Setting {
        final HoloConfig.ColorSetting cs; final Runnable ch;
        HueSet(HoloConfig.ColorSetting cs, Runnable ch) { this.cs = cs; this.ch = ch; }
        int h() { return 14; }
        boolean draggable() { return true; }
        void draw(DrawContext c, int mx, int my) {
            int bh = 10, by = y + 2;
            float r = bh / 2f;
            float seg = w / 6f;
            for (int i = 0; i < 6; i++) {
                // każdy odcinek zachodzi w lewo o promień zaokrąglenia: łączenia są gładkie, końce okrągłe
                float xa = x + i * seg - (i > 0 ? r : 0f), xb = x + (i + 1) * seg;
                int ca = HoloConfig.hsv((xa - x) / w, 1f, 1f), cb = HoloConfig.hsv(i == 5 ? 0.9999f : (xb - x) / w, 1f, 1f);
                Ui.rrectH(c, xa, by, xb - xa, bh, r, argb(ca, 1f), argb(cb, 1f));
            }
            float kx = MathHelper.clamp(x + cs.h * w, x + 4, x + w - 4);
            boolean act = dragging == this;
            float kw = act ? 9f : 8f, kh = bh + 6f;
            Ui.rrect(c, kx - kw / 2f - 1f, by - 4f, kw + 2f, kh + 2f, (kw + 2f) / 2f, argb(0x000000, 0.35f));
            Ui.rrect(c, kx - kw / 2f, by - 3f, kw, kh, kw / 2f, argb(0xFFFFFF, 1f));
            Ui.rrect(c, kx - kw / 2f + 2f, by - 1f, kw - 4f, kh - 4f, (kw - 4f) / 2f, argb(HoloConfig.hsv(cs.h, 1f, 1f), 1f));
        }
        void pick(double mx) {
            cs.h = MathHelper.clamp((float) ((mx - x) / Math.max(1, w)), 0f, 0.9999f);
            cs.rainbow = false;
            ch.run();
        }
        boolean click(double mx, double my, int b) { pick(mx); return true; }
        void drag(double mx, double my) { pick(mx); }
    }

    /** Poprzedni | nowy kolor (klik w poprzedni = cofnij) oraz pole HEX (klik, wpisz 6 znaków, Enter). */
    private class HexSet extends Setting {
        final ColorPopup p; final Runnable ch;
        boolean focus;
        String buf = "";
        HexSet(ColorPopup p, Runnable ch) { this.p = p; this.ch = ch; }
        int h() { return 22; }
        int cmpW() { return 56; }
        void draw(DrawContext c, int mx, int my) {
            HoloConfig.ColorSetting cs = p.cs;
            int cw = cmpW(), half = cw / 2;
            boolean hovOld = mx >= x && mx < x + half && my >= y && my < y + h();
            // porównanie: lewa połowa = poprzedni kolor, prawa = nowy
            Ui.rrect(c, x, y, half + 4, h(), 6, argb(p.oldRgb, 1f));
            Ui.rrect(c, x + half, y, cw - half, h(), 6, argb(cs.rgb(), 1f));
            Ui.rrect(c, x + half - 2, y, 4, h(), 0, argb(cs.rgb(), 1f));
            Ui.outline(c, x, y, cw, h(), 6, argb(0xFFFFFF, 0.12f));
            if (hovOld) Ui.icon(c, Ui.icon("undo"), x + half / 2f - 5, y + 6, 10,
                    argb(luma(p.oldRgb) > 0.6f ? 0x000000 : 0xFFFFFF, 0.85f));
            // pole HEX
            int fx = x + cw + 8, fw = w - cw - 8;
            float f = anim(this, focus ? 1f : (hover(mx, my) && mx >= fx ? 0.5f : 0f), 14f);
            Ui.rrect(c, fx, y, fw, h(), 6, argb(C_FIELD, 1f));
            Ui.outline(c, fx, y, fw, h(), 6, argb(mix(C_LINE, accent, f), 1f));
            Ui.text(c, "#", fx + 9, y + 7, argb(C_MUTED, 1f));
            String shown = focus ? buf : String.format("%06X", cs.rgb() & 0xFFFFFF);
            Ui.text(c, shown, fx + 19, y + 7, argb(focus ? txtC : mix(C_MUTED, txtC, 0.7f), 1f));
            if (focus && (Util.getMeasuringTimeMs() / 500) % 2 == 0) {
                float cx = fx + 19 + Ui.widthF(shown, false, Ui.SIZE) + 1;
                Ui.rrect(c, cx, y + 6, 1, 10, 0, argb(accent, 1f));
            }
            if (!focus) {
                String t = "HEX";
                Ui.small(c, t, fx + fw - 9 - Ui.widthF(t, false, 7f), y + 8, argb(C_MUTED, 0.7f));
            }
        }
        boolean click(double mx, double my, int b) {
            int cw = cmpW();
            if (mx < x + cw / 2) {                       // cofnij do poprzedniego koloru
                p.cs.set(p.oldRgb);
                p.cs.rainbow = p.oldRainbow;
                focus = false;
                ch.run();
                HoloConfig.save();
                return true;
            }
            if (mx >= x + cw + 8) { focus = true; buf = ""; }
            return true;
        }
        boolean type(char chr) {
            if (!focus) return false;
            char u = Character.toUpperCase(chr);
            if ("0123456789ABCDEF".indexOf(u) >= 0 && buf.length() < 6) {
                buf += u;
                if (buf.length() == 6) apply();
            }
            return true;
        }
        boolean key(int key) {
            if (!focus) return false;
            if (key == GLFW.GLFW_KEY_BACKSPACE && !buf.isEmpty()) buf = buf.substring(0, buf.length() - 1);
            else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) { apply(); focus = false; }
            else if (key == GLFW.GLFW_KEY_ESCAPE) focus = false;
            return true;
        }
        void apply() {
            if (buf.length() == 3) buf = "" + buf.charAt(0) + buf.charAt(0) + buf.charAt(1) + buf.charAt(1) + buf.charAt(2) + buf.charAt(2);
            if (buf.length() != 6) return;
            try {
                p.cs.set(Integer.parseInt(buf, 16));
                p.cs.rainbow = false;
                ch.run();
                HoloConfig.save();
            } catch (NumberFormatException ignored) { }
        }
    }

    /** Paleta szybkich kolorów: zaokrąglone kwadraty, wybrany z obwódką akcentu. */
    private class SwatchSet extends Setting {
        final HoloConfig.ColorSetting cs; final int[] pal; final Runnable ch;
        SwatchSet(HoloConfig.ColorSetting cs, int[] pal, Runnable ch) { this.cs = cs; this.pal = pal; this.ch = ch; }
        int h() { return 16; }
        float step() { return (w + 4f) / Math.max(1, pal.length); }
        void draw(DrawContext c, int mx, int my) {
            float st = step(), sz = Math.min(16f, st - 4f);
            for (int i = 0; i < pal.length; i++) {
                float sx = x + i * st, sy = y + (h() - sz) / 2f;
                boolean hov = mx >= sx && mx < sx + sz && my >= y && my < y + h();
                boolean sel = !cs.rainbow && (cs.rgb() & 0xFFFFFF) == (pal[i] & 0xFFFFFF);
                float g = hov ? 1.5f : 0f;
                Ui.rrect(c, sx - g / 2f, sy - g / 2f, sz + g, sz + g, 4, argb(pal[i], 1f));
                if (sel) {
                    Ui.outline(c, sx - 2, sy - 2, sz + 4, sz + 4, 5, argb(accentLight(), 1f));
                    Ui.circle(c, sx + sz / 2f, sy + sz / 2f, 2f, argb(luma(pal[i]) > 0.6f ? 0x000000 : 0xFFFFFF, 0.9f));
                } else {
                    Ui.outline(c, sx, sy, sz, sz, 4, argb(0xFFFFFF, hov ? 0.4f : 0.1f));
                }
            }
        }
        boolean click(double mx, double my, int b) {
            float st = step();
            int i = (int) Math.floor((mx - x) / st);
            if (i >= 0 && i < pal.length) {
                cs.set(pal[i]);
                cs.rainbow = false;
                ch.run();
                HoloConfig.save();
            }
            return true;
        }
    }

    private class ToggleSet extends Setting {
        final String label; final BooleanSupplier get; final Consumer<Boolean> set;
        ToggleSet(String l, BooleanSupplier g, Consumer<Boolean> s) { label = l; get = g; set = s; }
        int h() { return 18; }
        void draw(DrawContext c, int mx, int my) {
            float hv = anim(this, hover(mx, my) ? 1f : 0f, 14f);
            if (hv > 0.01f) rrect(c, x - 3, y, w + 6, 18, 5, argb(0xFFFFFF, 0.04f * hv));
            txt(c, Ui.trim(label, w - 28, false), x, y + 5, txtC, 0.9f);
            toggle(c, get, x + w - 20, y + 4, get.getAsBoolean());
        }
        boolean click(double mx, double my, int b) { set.accept(!get.getAsBoolean()); HoloConfig.save(); return true; }
    }

    private class SliderSet extends Setting {
        final String label; final Supplier<Float> get; final Consumer<Float> set;
        final DoubleToIntFunction track; final Function<Float, String> fmt;
        SliderSet(String l, Supplier<Float> g, Consumer<Float> s, DoubleToIntFunction t, Function<Float, String> f) {
            label = l; get = g; set = s; track = t; fmt = f;
        }
        int h() { return 24; }
        boolean draggable() { return true; }
        void draw(DrawContext c, int mx, int my) {
            float v = MathHelper.clamp(get.get(), 0f, 1f);
            boolean act = dragging == this;
            float hv = anim(this, act ? 1f : (hover(mx, my) ? 0.6f : 0f), 14f);
            String s = fmt.apply(v);
            int sw = Ui.width(s);
            txt(c, Ui.trim(label, w - sw - 8, false), x, y + 2, txtC, 0.9f);
            txt(c, s, x + w - sw, y + 2, mix(C_MUTED, accentLight(), 0.4f + 0.6f * hv), 1f);
            int ty = y + 15, tw = w, tx = x, th = 4;
            int knobCol;
            if (track != null) {
                Gfx.rboxH(c, tx, ty, tw, th, 2, argb(track.applyAsInt(0), 1f), argb(track.applyAsInt(1), 1f));
                knobCol = track.applyAsInt(v);
            } else {
                rrect(c, tx, ty, tw, th, 2, argb(C_TRACK, 1f));
                int fw = Math.round(tw * v);
                if (fw > 0) accentFill(c, tx, ty, Math.max(th, fw), th, 2, 1f);
                knobCol = accent;
            }
            int kx = tx + Math.round(v * tw), ky = ty + th / 2;
            int r = 4 + Math.round(hv);
            if (hv > 0.01f) Gfx.circle(c, kx, ky, r + 3, argb(knobCol, 0.18f * hv));
            // obwódka gałki kontrastowa do jej koloru (biały akcent = ciemna obwódka)
            Gfx.circle(c, kx, ky, r, argb(luma(knobCol) > 0.7f ? 0x2A2A38 : 0xFFFFFF, 1f));
            Gfx.circle(c, kx, ky, r - 2, argb(knobCol, 1f));
        }
        boolean click(double mx, double my, int b) { drag(mx, my); return true; }
        void drag(double mx, double my) { set.accept(MathHelper.clamp((float) ((mx - x) / Math.max(1, w)), 0f, 1f)); }
    }

    private class ButtonRow extends Setting {
        final String[] labels; final Runnable[] actions; final float[] hovA;
        ButtonRow(String[] l, Runnable[] a) { labels = l; actions = a; hovA = new float[l.length]; }
        int h() { return 18; }
        int bw() { return (w - 5 * (labels.length - 1)) / labels.length; }
        void draw(DrawContext c, int mx, int my) {
            int bw = bw();
            for (int i = 0; i < labels.length; i++) {
                int bx = x + i * (bw + 5);
                boolean hov = mx >= bx && mx < bx + bw && my >= y && my < y + 18;
                hovA[i] += ((hov ? 1f : 0f) - hovA[i]) * Math.min(1f, frameDt * 16f);
                float hv = hovA[i];
                panel(c, bx, y, bw, 18, 5, argb(mix(0x1C1C28, mix(0x1C1C28, accent, 0.35f), hv), 1f),
                        argb(mix(C_LINE, accent, 0.25f + 0.5f * hv), 1f));
                String t = Ui.trim(labels[i], bw - 6, false);
                int tw = Ui.width(t);
                txt(c, t, bx + (bw - tw) / 2, y + 5, txtC, 1f);
            }
        }
        boolean click(double mx, double my, int b) {
            int bw = bw();
            int i = (int) ((mx - x) / (bw + 5));
            if (i >= 0 && i < actions.length && (mx - x) - i * (bw + 5) < bw) actions[i].run();
            return true;
        }
    }

    private class DropdownSet extends Setting {
        static final int IH = 14, MAXV = 6;
        final String label; final Supplier<List<String>> opts; final IntSupplier get; final IntConsumer set;
        boolean open;
        int scroll;
        DropdownSet(String l, Supplier<List<String>> o, IntSupplier g, IntConsumer s) { label = l; opts = o; get = g; set = s; }
        int rows() { return Math.min(MAXV, opts.get().size()); }
        int h() { return 18 + (open ? rows() * IH + 6 : 0); }
        void draw(DrawContext c, int mx, int my) {
            boolean hovHead = mx >= x && mx < x + w && my >= y && my < y + 18;
            List<String> o = opts.get();
            int sel = get.getAsInt();
            String cur = sel >= 0 && sel < o.size() ? o.get(sel) : "?";
            int lw0 = Math.min(Ui.width(label), w / 2 - 4);
            txt(c, Ui.trim(label, lw0, false), x, y + 5, txtC, 0.9f);
            int fx = x + lw0 + 8, fw = w - lw0 - 8;
            float hv = anim(this, open ? 1f : (hovHead ? 0.6f : 0f), 14f);
            panel(c, fx, y, fw, 18, 5, argb(C_FIELD, 1f), argb(mix(C_LINE, accent, hv), 1f));
            txt(c, Ui.trim(cur, fw - 22, false), fx + 7, y + 5, open ? accentLight() : txtC, 1f);
            Ui.icon(c, Ui.icon(open ? "chev_up" : "chev_down"), fx + fw - 13, y + 5, 8, argb(open ? accent : C_MUTED, 1f));
            if (!open) return;
            int n = o.size(), r = rows();
            scroll = MathHelper.clamp(scroll, 0, Math.max(0, n - r));
            int top = y + 21;
            panel(c, fx, top, fw, r * IH + 4, 5, argb(mix(C_FIELD, 0x000000, 0.2f), 1f), argb(C_LINE, 1f));
            for (int i = 0; i < r; i++) {
                int idx = scroll + i;
                int iy = top + 2 + i * IH;
                boolean hov = mx >= fx && mx < fx + fw - 6 && my >= iy && my < iy + IH;
                if (idx == sel) rrect(c, fx + 2, iy, fw - 8, IH, 4, argb(accent, 0.22f));
                else if (hov) rrect(c, fx + 2, iy, fw - 8, IH, 4, argb(0xFFFFFF, 0.06f));
                String t = Ui.trim(o.get(idx), fw - 20, false);
                txt(c, t, fx + 8, iy + 3, idx == sel ? accentLight() : txtC, 1f);
            }
            if (n > r) {
                int trackH = r * IH;
                int knobH = Math.max(8, trackH * r / n);
                int knobY = top + 2 + (trackH - knobH) * scroll / Math.max(1, n - r);
                rrect(c, fx + fw - 4, top + 2, 2, trackH, 1, argb(0xFFFFFF, 0.06f));
                rrect(c, fx + fw - 4, knobY, 2, knobH, 1, argb(accent, 0.8f));
            }
        }
        int fieldX() { return x + Math.min(Ui.width(label), w / 2 - 4) + 8; }
        boolean click(double mx, double my, int b) {
            if (my < y + 18) { open = !open; return true; }
            if (!open) return true;
            List<String> o = opts.get();
            int idx = scroll + (int) ((my - (y + 23)) / IH);
            if (mx >= fieldX() && my >= y + 23 && idx >= 0 && idx < o.size() && idx < scroll + rows()) {
                set.accept(idx);
                open = false;
                HoloConfig.save();
            }
            return true;
        }
        boolean onScroll(double mx, double my, double amount) {
            if (!open || !hit(mx, my)) return false;
            scroll -= (int) Math.signum(amount);
            return true;
        }
    }

    private class LiveInfoSet extends Setting {
        final Supplier<String> text; final String prefix;
        LiveInfoSet(Supplier<String> t) { this(t, "Teraz"); }
        LiveInfoSet(Supplier<String> t, String prefix) { text = t; this.prefix = prefix; }
        int h() { return 16; }
        void draw(DrawContext c, int mx, int my) {
            String p = prefix + ":";
            int pw = Ui.width(p);
            rrect(c, x - 3, y, w + 6, 16, 5, argb(accent, 0.10f));
            txt(c, p, x + 3, y + 4, C_MUTED, 1f);
            txt(c, Ui.trim(text.get(), w - pw - 12, false), x + pw + 8, y + 4, accentLight(), 1f);
        }
    }

    /** Opis modułu: linijki łączone w akapit i zawijane do szerokości. */
    private class InfoSet extends Setting {
        final String text;
        List<String> wrapped = List.of();
        int wrappedW = -1;
        InfoSet(String... l) { text = String.join(" ", l).replace("  ", " "); }
        private void wrap() {
            if (wrappedW == w) return;
            wrappedW = w;
            wrapped = Ui.wrap(text, Math.max(40, w));
        }
        int h() { wrap(); return wrapped.size() * 10; }
        void draw(DrawContext c, int mx, int my) {
            wrap();
            int col = argb(C_MUTED, 1f);
            if ((col >>> 24) < 6) return;
            for (int i = 0; i < wrapped.size(); i++)
                Ui.text(c, wrapped.get(i), x, y + i * 10, col);
        }
    }
}
