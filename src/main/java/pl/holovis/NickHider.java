package pl.holovis;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;

/**
 * Nick Hider (tylko u ciebie - inni gracze widzą wszystko normalnie):
 * <ul>
 *   <li>ukrywa nicki innych graczy nad ich głowami,</li>
 *   <li>Hide Your Nick: twój nick znika z ekranu (czat, tab, tablica wyników, nick nad głową w F5)
 *       i zamienia się na Your Fake Nick albo "Ty", gdy pole jest puste.</li>
 * </ul>
 * Zamiana działa w jednym miejscu, przez które przechodzi każdy tekst rysowany przez grę (TextVisitFactoryMixin).
 */
public final class NickHider {
    private NickHider() {}

    private static String realName;

    /** Prawdziwy nick gracza (z sesji). */
    public static String realName() {
        if (realName == null) {
            MinecraftClient mc = MinecraftClient.getInstance();
            realName = mc.getSession() == null ? "" : mc.getSession().getUsername();
        }
        return realName;
    }

    /** Czy nicki innych graczy mają zniknąć z ich głów. */
    public static boolean hideLabel(Entity e) {
        HoloConfig c = HoloConfig.get();
        if (!c.nickHider || !(e instanceof PlayerEntity)) return false;
        MinecraftClient mc = MinecraftClient.getInstance();
        return e != mc.player;
    }

    /** Zamiana nicku w tekście (wołane dla każdego rysowanego tekstu - szybka ścieżka, gdy wyłączone). */
    public static String filter(String text) {
        if (text == null || text.isEmpty()) return text;
        HoloConfig c = HoloConfig.get();
        if (!c.nickHider || !c.nhHideOwn) return text;
        String name = realName();
        if (name.length() < 3 || !text.contains(name)) return text;
        String fake = c.nhFakeNick == null || c.nhFakeNick.isBlank() ? "Ty" : c.nhFakeNick.trim();
        return text.replace(name, fake);
    }
}
