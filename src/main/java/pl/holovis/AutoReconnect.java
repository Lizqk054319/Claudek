package pl.holovis;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.text.Text;

/**
 * Reconnect: po wyrzuceniu z serwera (np. AFK w nocy) mod sam łączy ponownie.
 * Na ekranie rozłączenia pojawia się odliczanie; każda kolejna próba czeka dłużej (5, 10, 15... do 60 s),
 * żeby nie zasypywać serwera. "Anuluj" wyłącza ponowne łączenie do następnego wejścia na serwer.
 * Konta non-premium z /login - hasła trzeba wpisać samemu (mod go nie zna i nie zapisuje).
 */
public final class AutoReconnect {
    private AutoReconnect() {}

    private static ServerInfo last;
    private static int attempts;
    private static boolean cancelled;

    public static void init() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> {
            ServerInfo si = mc.getCurrentServerEntry();
            if (si != null) last = si;
            attempts = 0;
            cancelled = false;
        });
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (screen instanceof DisconnectedScreen ds) setup(mc, ds, w, h);
        });
    }

    private static int delaySeconds() {
        int base = Math.max(3, HoloConfig.get().rcDelay);
        return Math.min(60, base * (attempts + 1));
    }

    private static void setup(MinecraftClient mc, Screen screen, int w, int h) {
        HoloConfig c = HoloConfig.get();
        if (!c.reconnect || last == null || cancelled) return;
        if (c.rcMax > 0 && attempts >= c.rcMax) return;
        final long[] at = {System.currentTimeMillis() + delaySeconds() * 1000L};
        ButtonWidget now = ButtonWidget.builder(label(at[0]), b -> connect(mc)).dimensions(w / 2 - 100, h - 52, 200, 20).build();
        ButtonWidget cancel = ButtonWidget.builder(Text.literal("Anuluj ponowne łączenie"), b -> {
            cancelled = true;
            b.active = false;
            now.active = false;
            now.setMessage(Text.literal("Ponowne łączenie wyłączone"));
        }).dimensions(w / 2 - 100, h - 28, 200, 20).build();
        Screens.getButtons(screen).add(now);
        Screens.getButtons(screen).add(cancel);
        ScreenEvents.afterTick(screen).register(s -> {
            if (cancelled) return;
            now.setMessage(label(at[0]));
            if (System.currentTimeMillis() >= at[0]) {
                at[0] = Long.MAX_VALUE;
                connect(mc);
            }
        });
    }

    private static Text label(long at) {
        long left = Math.max(0, (at - System.currentTimeMillis() + 999) / 1000);
        String srv = last == null ? "" : last.name;
        return Text.literal("Połącz ponownie z " + srv + " (" + left + " s)");
    }

    private static void connect(MinecraftClient mc) {
        if (last == null) return;
        attempts++;
        ServerInfo info = last;
        mc.execute(() -> ConnectScreen.connect(new MultiplayerScreen(new TitleScreen()), mc, ServerAddress.parse(info.address), info, false, null));
    }
}
