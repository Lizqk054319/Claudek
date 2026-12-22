package pl.holovis.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import pl.holovis.HoloConfig;
import pl.holovis.gui.HoloScreen;

/**
 * Zrzuty ekranu z prawdziwego Minecrafta (GitHub Actions, programowy OpenGL):
 * menu KosaVisuals w kilku kategoriach oraz te same widoki świata z efektami grafiki i bez nich.
 */
public class Screenshots implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            mc.options.getViewDistance().setValue(6);
            mc.options.getSimulationDistance().setValue(5);
            mc.options.getGuiScale().setValue(0);      // auto, jak u większości graczy
        });

        try (TestSingleplayerContext sp = ctx.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(c -> c.setSeed("kosavisuals"))
                .create()) {
            TestServerContext srv = sp.getServer();
            srv.runCommand("gamemode spectator @a");
            srv.runCommand("gamerule doDaylightCycle false");
            srv.runCommand("gamerule doWeatherCycle false");
            srv.runCommand("weather clear");
            chunks(ctx, sp);

            // scena nocna z lawą, glowstonem i pochodniami (bloom)
            srv.runCommand("execute positioned 0 0 18 positioned over motion_blocking_no_leaves run fill ~-3 ~-1 ~-3 ~3 ~-1 ~3 lava");
            srv.runCommand("execute positioned 6 0 14 positioned over motion_blocking_no_leaves run setblock ~ ~ ~ glowstone");
            srv.runCommand("execute positioned -6 0 14 positioned over motion_blocking_no_leaves run setblock ~ ~ ~ torch");
            srv.runCommand("execute positioned -3 0 22 positioned over motion_blocking_no_leaves run setblock ~ ~ ~ torch");

            // ---- menu ----
            look(ctx, srv, "6000", "execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~30 ~ -90 8");
            setEffects(ctx, true);
            menu(ctx, "Graphics", "Atmosfera", "01_menu_graphics");
            menu(ctx, "PVP", "Hitbox Customizer", "02_menu_pvp");
            menu(ctx, "HUD", null, "03_menu_hud");
            menu(ctx, "Client", "Akcent GUI", "04_menu_client");
            ctx.runOnClient(mc -> { mc.options.getGuiScale().setValue(2); mc.onResolutionChanged(); });
            menu(ctx, "World", "Jump Circles", "05_menu_world_skala2");
            ctx.runOnClient(mc -> { mc.options.getGuiScale().setValue(0); mc.onResolutionChanged(); });
            ctx.runOnClient(mc -> {
                pl.holovis.Profiles.saveCurrent("PvP ranked");
                pl.holovis.Profiles.saveCurrent("Nagrywanie");
                pl.holovis.Profiles.saveCurrent("FPS boost");
            });
            ctx.setScreen(pl.holovis.gui.ConfigScreen::new);
            ctx.waitTicks(20);
            ctx.takeScreenshot("06_configi");
            ctx.setScreen(pl.holovis.gui.AccountScreen::new);
            ctx.waitTicks(20);
            ctx.takeScreenshot("07_konto");
            ctx.runOnClient(mc -> {
                HoloConfig c = HoloConfig.get();
                c.targetHud = true; c.targetArmor = true; c.targetHearts = true;
                c.armorStatus = true; c.watermark = true; c.potions = true; c.cooldowns = true;
            });
            ctx.setScreen(() -> new pl.holovis.gui.HudEditScreen(null));
            ctx.waitTicks(20);
            ctx.takeScreenshot("08_hud_edytor");
            ctx.runOnClient(mc -> { mc.options.getGuiScale().setValue(2); mc.onResolutionChanged(); });
            ctx.waitTicks(10);
            ctx.takeScreenshot("09_hud_edytor_skala2");
            ctx.runOnClient(mc -> { mc.options.getGuiScale().setValue(0); mc.onResolutionChanged(); });
            ctx.setScreen(() -> null);

            // ---- HUD w prawdziwej grze (nie w edytorze): zbroja, keystrokes, celownik, spotify, niskie HP ----
            srv.runCommand("gamemode survival @a");
            srv.runCommand("item replace entity @a armor.head with minecraft:diamond_helmet");
            srv.runCommand("item replace entity @a armor.chest with minecraft:netherite_chestplate");
            srv.runCommand("item replace entity @a armor.legs with minecraft:iron_leggings");
            srv.runCommand("item replace entity @a armor.feet with minecraft:golden_boots");
            srv.runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_sword");
            srv.runCommand("effect give @a minecraft:slow_falling 600 1 true");
            srv.runCommand("time set 6000");
            ctx.runOnClient(mc -> {
                HoloConfig c = HoloConfig.get();
                c.keystrokes = true; c.crosshair = true; c.lowHp = true; c.spotify = true;
                c.armorStatus = true; c.watermark = true;
            });
            srv.runCommand("execute as @a run damage @s 16 minecraft:generic");
            ctx.waitTicks(40);
            ctx.takeScreenshot("12_hud_w_grze");
            // Target Effect: podgląd na sobie w widoku z tyłu (F5), wszystkie style
            ctx.runOnClient(mc -> {
                HoloConfig c = HoloConfig.get();
                c.targetEsp = true; c.espPreview = true; c.lowHp = false;
                mc.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_BACK);
            });
            srv.runCommand("time set 18000");
            String[] styles = {"pierscien", "okrag", "duszki", "aura"};
            for (int i = 0; i < 4; i++) {
                final int st = i;
                ctx.runOnClient(mc -> HoloConfig.get().espStyle = st);
                ctx.waitTicks(15);
                ctx.takeScreenshot("13_target_effect_" + styles[i]);
            }
            ctx.runOnClient(mc -> {
                HoloConfig.get().espPreview = false;
                mc.options.setPerspective(net.minecraft.client.option.Perspective.FIRST_PERSON);
            });
            srv.runCommand("gamemode spectator @a");
            srv.runCommand("effect clear @a");

            // ---- Custom Sky w świecie o własnej nazwie (jak lobby na serwerach Paper/Spigot, np. skyhub.pl) ----
            ctx.runOnClient(mc -> { HoloConfig c = HoloConfig.get(); pl.holovis.SkyHelper.applyPreset(3); c.skyEnabled = true; });
            srv.runCommand("time set 6000");
            srv.runCommand("execute in kosatest:lobby run tp @a 0 7 0 0 -25");
            ctx.waitTicks(60);
            ctx.runOnClient(mc -> System.out.println("[kosatest] wymiar: " + (mc.world == null ? "?" : mc.world.getRegistryKey().getValue())
                    + ", zwykle niebo: " + pl.holovis.SkyHelper.normalSky(mc.world) + ", Custom Sky aktywne: " + pl.holovis.SkyHelper.active(mc.world)));
            ctx.takeScreenshot("13b_custom_sky_lobby");
            ctx.runOnClient(mc -> HoloConfig.get().skyEnabled = false);
            srv.runCommand("execute in minecraft:overworld run tp @a 0 120 0");
            ctx.waitTicks(40);

            // ---- Cinematic Text (tryb podglądu z własnym tekstem demo, bez Spotify) ----
            menu(ctx, "Client", "Cinematic Text", "14_menu_cinematic");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> {
                HoloConfig c = HoloConfig.get();
                c.cinematic = true; c.cinDemo = true; c.spotify = true; c.keystrokes = false;
            });
            look(ctx, srv, "6000", "execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~1 ~ -90 0");
            ctx.runOnClient(mc -> pl.holovis.gui.CinematicText.resetPlace());
            ctx.waitTicks(30);
            ctx.takeScreenshot("15_cinematic_tytul");
            ctx.runOnClient(mc -> { pl.holovis.Spotify.demoAt(9000); pl.holovis.gui.CinematicText.skipIntro(); });
            ctx.waitTicks(20);
            ctx.takeScreenshot("16_cinematic_przed_graczem");
            // w trakcie pojawiania się frazy (półprzezroczysta): litery mają być całe, bez ucięć
            ctx.runOnClient(mc -> pl.holovis.Spotify.demoAt(11400));
            ctx.waitTicks(1);
            ctx.takeScreenshot("16a_cinematic_pojawianie");
            // obrót kamery o 40°: napisy mają zostać w miejscu
            srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~1 ~ -50 0");
            ctx.waitTicks(3);
            ctx.takeScreenshot("16b_cinematic_po_obrocie");
            // gracz odchodzi 12 bloków w bok i patrzy na stare miejsce: napisy jeszcze tam stoją
            srv.runCommand("execute positioned 0 0 12 positioned over motion_blocking_no_leaves run tp @a ~ ~1 ~ -150 0");
            ctx.waitTicks(10);
            ctx.takeScreenshot("16c_cinematic_odszedl");
            // po ponad 5 s nowe frazy pojawiają się przed graczem w nowym miejscu
            ctx.waitTicks(140);
            ctx.takeScreenshot("16d_cinematic_nowe_miejsce");
            look(ctx, srv, "12700", "execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~1 ~ 90 0");
            ctx.runOnClient(mc -> { pl.holovis.gui.CinematicText.resetPlace(); pl.holovis.Spotify.demoAt(1500); pl.holovis.gui.CinematicText.skipIntro(); });
            ctx.waitTicks(20);
            ctx.takeScreenshot("17_cinematic_zachod");
            look(ctx, srv, "18000", "execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~1 ~ -90 0");
            ctx.runOnClient(mc -> { pl.holovis.gui.CinematicText.resetPlace(); HoloConfig.get().cinTextColor.set(0xFFE2A8); pl.holovis.Spotify.demoAt(16000); pl.holovis.gui.CinematicText.skipIntro(); });
            ctx.waitTicks(20);
            ctx.takeScreenshot("18_cinematic_noc");
            ctx.runOnClient(mc -> HoloConfig.get().cinTextColor.set(0xFFFFFF));
            // nowe okienko wyboru koloru
            ctx.setScreen(() -> {
                HoloScreen s = new HoloScreen();
                s.showCategory("Client");
                s.openModule("Cinematic Text");
                return s;
            });
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> { if (mc.currentScreen instanceof HoloScreen hs) hs.openColor("Kolor napisów"); });
            ctx.waitTicks(15);
            ctx.takeScreenshot("18b_wybor_koloru");
            ctx.setScreen(() -> null);
            // karta Spotify w czacie (T) - przypięta, jakby kursor był nad elementem
            look(ctx, srv, "6000", "execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~1 ~ -90 0");
            ctx.runOnClient(mc -> pl.holovis.gui.CinematicText.resetPlace());
            ctx.setScreen(() -> new net.minecraft.client.gui.screen.ChatScreen(""));
            ctx.runOnClient(mc -> { pl.holovis.SpotifyOverlay.pinned = true; pl.holovis.Spotify.demoAt(9500); });
            ctx.waitTicks(25);
            ctx.takeScreenshot("19_spotify_czat");
            ctx.runOnClient(mc -> pl.holovis.Spotify.demoAt(9300));
            ctx.waitTicks(2);
            ctx.takeScreenshot("19b_spotify_czat_karaoke");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> { pl.holovis.Spotify.demoAt(9300); pl.holovis.gui.CinematicText.skipIntro(); });
            ctx.waitTicks(2);
            ctx.takeScreenshot("19c_cinematic_karaoke");
            ctx.runOnClient(mc -> {
                pl.holovis.SpotifyOverlay.pinned = false;
                HoloConfig c = HoloConfig.get();
                c.cinematic = false; c.cinDemo = false; c.spotify = false;
                pl.holovis.Spotify.setDemo(false);
            });
            ctx.setScreen(() -> null);

            // ---- świat: bez efektów / z efektami ----
            scene(ctx, srv, "10_poludnie", "6000", "execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~30 ~ -90 8");
            scene(ctx, srv, "20_zachod", "12600", "execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~30 ~ 90 -4");
            scene(ctx, srv, "30_wschod", "23400", "execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~40 ~ -90 6");
            scene(ctx, srv, "40_noc_lawa", "18000", "execute positioned 0 0 4 positioned over motion_blocking_no_leaves run tp @a ~ ~10 ~ 0 32");

            // ---- PVP: Hit Marker, Combo Counter, Hit Particles ----
            menu(ctx, "PVP", "Hit Marker", "50_menu_pvp");
            ctx.setScreen(() -> null);
            srv.runCommand("time set 6000");
            srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~1 ~ -90 10");
            srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run summon husk ~2.6 ~ ~ {NoAI:1b,Silent:1b,Tags:[\"kosacel\"]}");
            ctx.runOnClient(mc -> {
                HoloConfig c = HoloConfig.get();
                c.hitMarker = true; c.combo = true; c.hitParticles = true; c.hpType = 2; c.hpAmount = 0.7f;
            });
            ctx.waitTicks(30);
            ctx.runOnClient(mc -> {
                net.minecraft.entity.LivingEntity t = null;
                for (net.minecraft.entity.Entity e : mc.world.getEntities())
                    if (e instanceof net.minecraft.entity.mob.ZombieEntity z) { t = z; break; }
                if (t != null) pl.holovis.PvpHits.demoHit(t, 7, false);
            });
            ctx.waitTicks(2);
            ctx.takeScreenshot("51_pvp_trafienie_combo");
            ctx.runOnClient(mc -> {
                for (net.minecraft.entity.Entity e : mc.world.getEntities())
                    if (e instanceof net.minecraft.entity.mob.ZombieEntity z) { pl.holovis.PvpHits.demoHit(z, 8, true); break; }
            });
            ctx.waitTicks(2);
            ctx.takeScreenshot("52_pvp_zabojstwo");
            srv.runCommand("kill @e[type=husk]");
            ctx.runOnClient(mc -> { HoloConfig c = HoloConfig.get(); c.hitMarker = false; c.combo = false; c.hitParticles = false; });

            // ---- Kill Effect: piorun, duch, kosiarz (kilka chwil animacji) ----
            srv.runCommand("time set 13500");
            srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~1 ~ -90 -5");
            ctx.waitTicks(20);
            int[][] killShots = {{1, 2}, {1, 6}, {0, 18}, {0, 36}, {3, 10}, {3, 16}, {3, 30}};
            for (int[] ks : killShots) {
                int mode = ks[0], wait = ks[1];
                ctx.runOnClient(mc -> { HoloConfig.get().killMode = mode; pl.holovis.KillEffects.spawnTest(); });
                ctx.waitTicks(wait);
                ctx.takeScreenshot("60_kill_" + (mode == 1 ? "piorun" : mode == 0 ? "duch" : "kosiarz") + "_" + wait);
                ctx.waitTicks(Math.max(0, 70 - wait));
            }

            // ---- Custom Sky w nocy i o zachodzie (te same kolory o każdej porze) ----
            ctx.runOnClient(mc -> { pl.holovis.SkyHelper.applyPreset(1); HoloConfig.get().skyEnabled = true; });
            srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~2 ~ -90 -20");
            for (String[] tm : new String[][]{{"12500", "zachod"}, {"18000", "noc"}}) {
                srv.runCommand("time set " + tm[0]);
                ctx.waitTicks(20);
                ctx.takeScreenshot("61_sky_" + tm[1]);
            }
            ctx.runOnClient(mc -> HoloConfig.get().skyEnabled = false);
            srv.runCommand("time set 6000");

            // ---- Duch (komenda) + Damage Numbers z krytykiem + czat ----
            ctx.runOnClient(mc -> { HoloConfig c = HoloConfig.get(); c.dmgNumbers = true; c.killFx = false; });
            ctx.runOnClient(mc -> pl.holovis.GhostBot.spawn(mc));
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                for (net.minecraft.entity.Entity e : mc.world.getEntities())
                    if (pl.holovis.GhostBot.isBot(e) && e instanceof net.minecraft.entity.LivingEntity le) {
                        pl.holovis.DamageNumbers.show(le, 4f, false);
                        pl.holovis.DamageNumbers.show(le, 7.5f, true);
                    }
            });
            ctx.setScreen(() -> new net.minecraft.client.gui.screen.ChatScreen(""));
            ctx.waitTicks(6);
            ctx.takeScreenshot("62_duch_czat_dmg");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> pl.holovis.GhostBot.remove(mc));

            // ---- Health Indicators: serca / pasek / liczba + zbroja (mob z nazwą i zbroją) ----
            srv.runCommand("time set 6000");
            srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~1 ~ -90 5");
            srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run summon husk ~4 ~ ~ {NoAI:1b,Silent:1b,Health:13f,AbsorptionAmount:4f,CustomName:'\"Przeciwnik\"',ArmorItems:[{id:\"minecraft:diamond_boots\",count:1,components:{\"minecraft:damage\":300}},{id:\"minecraft:iron_leggings\",count:1},{id:\"minecraft:diamond_chestplate\",count:1,components:{\"minecraft:damage\":420}},{id:\"minecraft:golden_helmet\",count:1}]}");
            ctx.runOnClient(mc -> { HoloConfig c = HoloConfig.get(); c.healthInd = true; c.hiMobs = true; c.hiArmor = true; c.hiSize = 1.4f; });
            for (int mode = 0; mode < 3; mode++) {
                int md = mode;
                ctx.runOnClient(mc -> HoloConfig.get().hiMode = md);
                ctx.waitTicks(8);
                ctx.takeScreenshot("64_health_" + (md == 0 ? "serca" : md == 1 ? "pasek" : "liczba"));
            }
            ctx.runOnClient(mc -> { HoloConfig.get().hiMode = 0; pl.holovis.HealthIndicators.nudge(mc, true); pl.holovis.HealthIndicators.nudge(mc, true); pl.holovis.HealthIndicators.nudge(mc, true); });
            ctx.waitTicks(4);
            ctx.takeScreenshot("65_health_wyzej_komunikat");
            ctx.runOnClient(mc -> { HoloConfig c = HoloConfig.get(); c.healthInd = false; c.hiOffset = 0f; });
            srv.runCommand("kill @e[type=husk]");

            // ---- Nick Hider: twój nick na czacie zamieniony na Fake Nick (tylko u ciebie) ----
            ctx.runOnClient(mc -> {
                HoloConfig c = HoloConfig.get(); c.nickHider = true; c.nhHideOwn = true; c.nhFakeNick = "KosaFan";
                String me = mc.getSession().getUsername();
                mc.inGameHud.getChatHud().addMessage(net.minecraft.text.Text.literal("<" + me + "> to jest moja wiadomość (prawdziwy nick: ukryty)"));
            });
            ctx.setScreen(() -> new net.minecraft.client.gui.screen.ChatScreen(""));
            ctx.waitTicks(5);
            ctx.takeScreenshot("66_nickhider_czat");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> { HoloConfig c = HoloConfig.get(); c.nickHider = false; c.nhHideOwn = false; });

            // ---- Waypointy: punkty w świecie + okno ----
            srv.runCommand("time set 6000");
            srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~1 ~ -90 0");
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                pl.holovis.Waypoints.list().clear();
                var a1 = pl.holovis.Waypoints.addHere(); a1.name = "Baza"; a1.icon = 1; a1.x += 40; a1.z -= 12; a1.color = 0x60A5FA;
                var a2 = pl.holovis.Waypoints.addHere(); a2.name = "Diamenty"; a2.icon = 4; a2.x += 160; a2.z += 30; a2.color = 0x22D3EE;
                var a3 = pl.holovis.Waypoints.addHere(); a3.name = "Śmierć"; a3.icon = 6; a3.death = true; a3.x += 18; a3.z += 9; a3.color = 0xF87171;
                pl.holovis.Waypoints.save();
            });
            ctx.waitTicks(5);
            ctx.takeScreenshot("67_waypointy_swiat");
            ctx.setScreen(() -> new pl.holovis.gui.WaypointScreen());
            ctx.waitTicks(10);
            ctx.takeScreenshot("68_waypointy_okno");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> { pl.holovis.Waypoints.list().clear(); pl.holovis.Waypoints.save(); });

            // ---- Item Info i Hit Bubbles ----
            srv.runCommand("time set 6000");
            srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~1 ~ -90 40");
            srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run summon item ~3 ~0.1 ~ {Item:{id:\"minecraft:diamond_sword\",count:1},PickupDelay:32767s,Age:-32768s}");
            ctx.runOnClient(mc -> { HoloConfig c = HoloConfig.get(); c.itemInfo = true; c.itemInfoSize = 1.3f; });
            ctx.waitTicks(12);
            ctx.takeScreenshot("69_item_info");
            ctx.runOnClient(mc -> HoloConfig.get().itemInfo = false);
            srv.runCommand("kill @e[type=item]");
            srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~1 ~ -90 5");
            srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run summon husk ~3 ~ ~ {NoAI:1b,Silent:1b}");
            ctx.waitTicks(10);
            for (int ty = 0; ty < 5; ty++) {
                int tt = ty;
                ctx.runOnClient(mc -> {
                    HoloConfig c = HoloConfig.get(); c.hitBubbles = true; c.hbType = tt == 4 ? 4 : tt; c.hbAmount = 0.7f; c.hbRandom = tt == 4;
                    net.minecraft.entity.mob.HuskEntity near = null;   // najbliższy husk (nie stare moby z wcześniejszych scen)
                    for (net.minecraft.entity.Entity e : mc.world.getEntities())
                        if (e instanceof net.minecraft.entity.mob.HuskEntity h && (near == null || h.squaredDistanceTo(mc.player) < near.squaredDistanceTo(mc.player))) near = h;
                    if (near != null) pl.holovis.PvpHits.demoHit(near, 3, false);
                });
                ctx.waitTicks(3);
                ctx.runOnClient(mc -> System.out.println("[kosatest] Hit Bubbles: " + pl.holovis.HitBubbles.count() + " cząsteczek"));
                ctx.takeScreenshot("70_hit_bubbles_" + pl.holovis.HitBubbles.TYPES[tt == 4 ? 4 : tt]);
                ctx.waitTicks(30);
            }
            ctx.runOnClient(mc -> HoloConfig.get().hitBubbles = false);
            srv.runCommand("kill @e[type=husk]");

            // ---- menu z białym akcentem (kontrast przełączników) ----
            ctx.runOnClient(mc -> HoloConfig.get().guiColor.set(0xFFFFFF));
            menu(ctx, "World", null, "63_menu_bialy");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> HoloConfig.get().guiColor.set(0x8B5CF6));

            // ---- pomiary wydajności (wyniki w logu: [kosaperf]) ----
            if (Boolean.getBoolean("kosa.perf")) perfSuite(ctx, srv);   // pomiary tylko na żądanie (-Dkosa.perf=true)
        }
    }

    /** Ustawia wszystkie przełączniki (boolean) konfiguracji na podaną wartość. */
    private static void allToggles(boolean v) {
        try {
            for (java.lang.reflect.Field f : HoloConfig.class.getFields()) {
                if (f.getType() != boolean.class || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                String n = f.getName();
                if (n.equals("ytMusic") || n.equals("fullbright") || n.equals("aspectOn") || n.equals("hurtCamOn")) continue;
                f.setBoolean(HoloConfig.get(), v);
            }
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    /** Przywraca domyślne ustawienia (kopiuje pola nowej konfiguracji). */
    private static void defaults() {
        try {
            HoloConfig d = new HoloConfig();
            for (java.lang.reflect.Field f : HoloConfig.class.getFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || java.lang.reflect.Modifier.isFinal(f.getModifiers())) continue;
                f.set(HoloConfig.get(), f.get(d));
            }
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    private static void measure(ClientGameTestContext ctx, String label) {
        ctx.waitTicks(40);                                    // rozgrzanie (shadery, bufory)
        float[] acc = new float[3];
        int[] n = new int[1];
        for (int i = 0; i < 6; i++) {
            ctx.waitTicks(14);
            ctx.runOnClient(mc -> {
                acc[0] += pl.holovis.Perf.frameMs();
                acc[1] += pl.holovis.Perf.totalMs();
                n[0]++;
            });
        }
        ctx.runOnClient(mc -> {
            float fm = acc[0] / n[0], cpu = acc[1] / n[0];
            System.out.println(String.format(java.util.Locale.ROOT, "[kosaperf] %-34s klatka %7.2f ms (%5.1f FPS) | CPU modu %5.2f ms | %s",
                    label, fm, fm > 0 ? 1000f / fm : 0f, cpu, String.join(", ", pl.holovis.Perf.top(6))));
        });
    }

    private static void perfSuite(ClientGameTestContext ctx, TestServerContext srv) {
        srv.runCommand("time set 6000");
        srv.runCommand("weather clear");
        srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run tp @a ~ ~2 ~ -90 5");
        // trochę mobów w polu widzenia (efekty działające na encjach)
        for (int i = 0; i < 16; i++)
            srv.runCommand("execute positioned 0 0 0 positioned over motion_blocking_no_leaves run summon villager ~" + (6 + (i % 4) * 2)
                    + " ~ ~" + ((i / 4) * 2 - 3) + " {NoAI:1b,Silent:1b}");
        ctx.setScreen(() -> null);
        ctx.waitTicks(60);
        ctx.runOnClient(mc -> allToggles(false));
        measure(ctx, "wszystko wylaczone");
        ctx.runOnClient(mc -> defaults());
        measure(ctx, "ustawienia domyslne");
        ctx.runOnClient(mc -> { defaults(); HoloConfig.get().bloom = false; });
        measure(ctx, "domyslne bez Bloom");
        ctx.runOnClient(mc -> { defaults(); HoloConfig.get().atmosphere = false; });
        measure(ctx, "domyslne bez Atmosfery");
        ctx.runOnClient(mc -> { defaults(); HoloConfig.get().godRays = false; });
        measure(ctx, "domyslne bez promieni");
        ctx.runOnClient(mc -> { defaults(); HoloConfig.get().imageFx = false; });
        measure(ctx, "domyslne bez efektow obrazu");
        ctx.runOnClient(mc -> { allToggles(true); HoloConfig.get().cinDemo = true; });
        measure(ctx, "wszystko wlaczone");
        ctx.runOnClient(mc -> { defaults(); pl.holovis.Spotify.setDemo(false); });
        srv.runCommand("kill @e[type=villager]");
    }

    private static TestSingleplayerContext cur;

    /** Czeka na wyrenderowanie chunków; na wolnym programowym OpenGL nie przerywa testu, gdy trwa to za długo. */
    private static void chunks(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        cur = sp;
        try {
            sp.getClientWorld().waitForChunksRender(true, 3000);
        } catch (Throwable t) {
            System.out.println("[KosaVisuals test] chunki nie skończyły się renderować: " + t);
            ctx.waitTicks(100);
        }
    }

    private static void look(ClientGameTestContext ctx, TestServerContext srv, String time, String tp) {
        srv.runCommand("time set " + time);
        srv.runCommand(tp);
        ctx.waitTicks(5);
        if (cur != null) chunks(ctx, cur);
    }

    private static void setEffects(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            HoloConfig c = HoloConfig.get();
            c.motionBlur = false;
            c.bloom = on;
            c.atmosphere = on;
            c.godRays = on;
            c.imageFx = on;
            c.colorGrade = false;
        });
    }

    private static void menu(ClientGameTestContext ctx, String category, String module, String name) {
        ctx.setScreen(() -> {
            HoloScreen s = new HoloScreen();
            s.showCategory(category);
            if (module != null) s.openModule(module);
            return s;
        });
        ctx.waitTicks(30);
        ctx.takeScreenshot(name);
    }

    private static void scene(ClientGameTestContext ctx, TestServerContext srv, String name, String time, String tp) {
        look(ctx, srv, time, tp);
        ctx.waitTicks(20);
        setEffects(ctx, false);
        ctx.waitTicks(3);
        ctx.takeScreenshot(name + "_a_bez_efektow");
        setEffects(ctx, true);
        ctx.waitTicks(40);       // wygładzanie światła nieba i pomiar GPU
        ctx.takeScreenshot(name + "_b_kosavisuals");
    }
}
