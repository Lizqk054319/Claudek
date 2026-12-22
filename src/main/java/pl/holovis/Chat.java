package pl.holovis;

import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

/**
 * Wiadomości moda na czacie, np.:  Kosa Visuals ›  Duch TestBot pojawił się obok ciebie.  [Usuń]
 * Czytelne na tle czatu (bez czarnego tekstu), ważne słowa wyróżnione kolorem akcentu, przyciski klikalne.
 */
public final class Chat {
    private Chat() {}

    public static final int ACCENT = 0xA78BFA, TEXT = 0xE4E1F0, MUTED = 0x9A96B0, OK = 0x6EE7A0, WARN = 0xFFB454;

    public static MutableText part(String s, int rgb) {
        return Text.literal(s).setStyle(Style.EMPTY.withColor(rgb));
    }

    public static MutableText prefix() {
        return part("Kosa", ACCENT).styled(s -> s.withBold(true))
                .append(part("Visuals", 0xD8D2F2))
                .append(part(" › ", 0x6E6A85));
    }

    /** Zwykła wiadomość. */
    public static MutableText msg(String s) {
        return prefix().append(part(s, TEXT));
    }

    /** Wiadomość z wyróżnionym fragmentem: przed + [wyróżnione] + po. */
    public static MutableText msg(String before, String accent, String after) {
        return prefix().append(part(before, TEXT)).append(part(accent, ACCENT)).append(part(after, TEXT));
    }

    /** Druga linia z podpowiedzią (wcięta, przygaszona). */
    public static MutableText hint(String s) {
        return part("   " + s, MUTED);
    }

    /** Klikalny przycisk w czacie: uruchamia komendę, po najechaniu pokazuje opis. */
    public static MutableText button(String label, String command, String hover, int rgb) {
        return Text.literal("[" + label + "]").setStyle(Style.EMPTY.withColor(rgb)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, part(hover, TEXT))));
    }
}
