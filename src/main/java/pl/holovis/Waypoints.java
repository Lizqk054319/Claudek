package pl.holovis;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Waypointy: punkty z nazwą, ikoną i kolorem, widoczne w świecie z każdej odległości i przez ściany
 * (ikona u góry, nazwa i odległość w metrach na dole, stała wielkość na ekranie).
 * Osobna lista dla każdego serwera i świata jednoosobowego; tylko w swoim wymiarze.
 * Death Waypoint: po śmierci automatycznie powstaje punkt w miejscu śmierci (znika, gdy do niego dojdziesz).
 * Zapis: config/kosavisuals/waypoints.json.
 */
public final class Waypoints {
    private Waypoints() {}

    public static final String[] ICONS = {"wp_pin", "wp_home", "wp_flag", "wp_star", "wp_gem", "wp_sword", "wp_skull"};
    public static final String[] ICON_NAMES = {"Pinezka", "Dom", "Flaga", "Gwiazda", "Diament", "Miecz", "Czaszka"};
    public static final int[] COLORS = {0xA78BFA, 0x60A5FA, 0x34D399, 0xFACC15, 0xFB923C, 0xF87171, 0xF472B6, 0x22D3EE, 0xFFFFFF, 0x94A3B8};

    public static final class Waypoint {
        public String name = "Waypoint";
        public int x, y, z;
        public String dim = "minecraft:overworld";
        public int color = 0xA78BFA;
        public int icon = 0;
        public boolean visible = true;
        public boolean death;
    }

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("kosavisuals").resolve("waypoints.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Map<String, List<Waypoint>> all;
    private static boolean wasDead;

    // ------------------------------------------------------------------ zapis
    private static Map<String, List<Waypoint>> data() {
        if (all == null) {
            all = new HashMap<>();
            try {
                if (Files.exists(FILE)) {
                    Map<String, List<Waypoint>> m = GSON.fromJson(Files.readString(FILE), new TypeToken<Map<String, List<Waypoint>>>() {}.getType());
                    if (m != null) all = m;
                }
            } catch (Exception ignored) { }
        }
        return all;
    }

    public static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(data()));
        } catch (Exception ignored) { }
    }

    /** Klucz listy: adres serwera albo nazwa świata jednoosobowego. */
    public static String context() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ServerInfo si = mc.getCurrentServerEntry();
        if (si != null) return "mp:" + si.address.toLowerCase(java.util.Locale.ROOT);
        if (mc.getServer() != null) return "sp:" + mc.getServer().getSaveProperties().getLevelName();
        return "inne";
    }

    public static List<Waypoint> list() {
        return data().computeIfAbsent(context(), k -> new ArrayList<>());
    }

    public static String dim() {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc.world == null ? "minecraft:overworld" : mc.world.getRegistryKey().getValue().toString();
    }

    /** Nowy waypoint w miejscu gracza (nazwa z numerem). */
    public static Waypoint addHere() {
        MinecraftClient mc = MinecraftClient.getInstance();
        Waypoint w = new Waypoint();
        if (mc.player != null) { w.x = mc.player.getBlockX(); w.y = mc.player.getBlockY(); w.z = mc.player.getBlockZ(); }
        w.dim = dim();
        int n = 1;
        for (Waypoint o : list()) if (!o.death) n++;
        w.name = "Waypoint " + n;
        w.color = COLORS[(n - 1) % 6];
        list().add(w);
        save();
        return w;
    }

    public static double distance(Waypoint w) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return 0;
        return Math.sqrt(mc.player.squaredDistanceTo(w.x + 0.5, w.y + 0.5, w.z + 0.5));
    }

    // ------------------------------------------------------------------ śmierć
    public static void tick(MinecraftClient mc) {
        if (mc.player == null || mc.world == null) { wasDead = false; return; }
        boolean dead = mc.player.isDead() || mc.player.getHealth() <= 0f;
        HoloConfig c = HoloConfig.get();
        if (dead && !wasDead && c.wpDeath) {
            List<Waypoint> l = list();
            l.removeIf(w -> w.death);
            Waypoint w = new Waypoint();
            w.death = true;
            w.name = "Śmierć";
            w.icon = 6;
            w.color = 0xF87171;
            w.x = mc.player.getBlockX(); w.y = mc.player.getBlockY(); w.z = mc.player.getBlockZ();
            w.dim = dim();
            l.add(w);
            save();
        }
        wasDead = dead;
        // dotarłeś do miejsca śmierci - punkt znika
        if (!dead && mc.player.age % 10 == 0) {
            String d = dim();
            List<Waypoint> l = list();
            for (int i = 0; i < l.size(); i++) {
                Waypoint w = l.get(i);
                if (w.death && w.dim.equals(d) && distance(w) < 4.0) {
                    l.remove(i);
                    save();
                    mc.player.sendMessage(Chat.msg("Dotarłeś do miejsca śmierci - ", "Death Waypoint", " usunięty."), true);
                    break;
                }
            }
        }
    }

    // ------------------------------------------------------------------ rysowanie w świecie
    private static final Identifier ROUND = Identifier.of("holovis", "textures/misc/round.png");
    private static final Map<String, Identifier> ICON_TEX = new HashMap<>();
    private static final int LIGHT = 15728880;

    private static Identifier iconTex(int i) {
        String n = ICONS[Math.max(0, Math.min(ICONS.length - 1, i))];
        String file = n.equals("wp_star") ? "star" : n;
        return ICON_TEX.computeIfAbsent(file, f -> Identifier.of("holovis", "textures/gui/icons/" + f + ".png"));
    }

    public static void render(WorldRenderContext ctx) {
        HoloConfig c = HoloConfig.get();
        if (!c.waypoints) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null || mc.options.hudHidden) return;
        List<Waypoint> l = list();
        if (l.isEmpty()) return;
        MatrixStack ms = ctx.matrixStack();
        VertexConsumerProvider vcp = ctx.consumers();
        if (ms == null || vcp == null) return;
        Vec3d cam = ctx.camera().getPos();
        String d = dim();
        TextRenderer tr = mc.textRenderer;
        float maxD = Math.max(16f, mc.options.getClampedViewDistance() * 16f * 0.8f);
        boolean any = false;
        for (Waypoint w : l) {
            if (!w.visible || !w.dim.equals(d)) continue;
            double wx = w.x + 0.5, wy = w.y + 1.4, wz = w.z + 0.5;
            double dx = wx - cam.x, dy = wy - cam.y, dz = wz - cam.z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist < 0.5) continue;
            // daleko: rysujemy bliżej po tej samej linii (zawsze widoczny), wielkość stała na ekranie
            double shown = Math.min(dist, maxD);
            double k = shown / dist;
            float near = (float) MathHelper.clamp((dist - 1.5) / 3.0, 0.15, 1.0);   // tuż przy punkcie: przygaszony
            ms.push();
            ms.translate(dx * k, dy * k, dz * k);
            ms.multiply(ctx.camera().getRotation());
            float s = (float) (0.0042 * Math.max(4.0, shown)) * MathHelper.clamp(c.wayptSize, 0.5f, 2.5f);
            ms.scale(s, -s, s);
            draw(ms, vcp, tr, w, dist, near);
            ms.pop();
            any = true;
        }
        if (any && vcp instanceof VertexConsumerProvider.Immediate imm) imm.draw();
    }

    private static void draw(MatrixStack ms, VertexConsumerProvider vcp, TextRenderer tr, Waypoint w, double dist, float a) {
        Matrix4f m = ms.peek().getPositionMatrix();
        int al = (int) (255 * a);
        // ikona u góry: krążek w kolorze waypointa z obwódką i białym symbolem
        VertexConsumer v = vcp.getBuffer(RenderLayer.getTextSeeThrough(ROUND));
        quad(v, m, -11, -34, 11, -12, (al << 24));                                    // cień/obwódka
        quad(v, m, -10, -33, 10, -13, (al << 24) | (w.color & 0xFFFFFF));
        v = vcp.getBuffer(RenderLayer.getTextSeeThrough(iconTex(w.icon)));
        int fg = luma(w.color) > 0.7f ? 0x15151D : 0xFFFFFF;
        quad(v, m, -6, -29, 6, -17, (al << 24) | fg);
        // nazwa i odległość na dole
        String dTxt = dist >= 1000 ? String.format(java.util.Locale.ROOT, "%.1f km", dist / 1000.0) : Math.round(dist) + " m";
        float nw = tr.getWidth(w.name), dw = tr.getWidth(dTxt);
        VertexConsumer bg = vcp.getBuffer(RenderLayer.getTextBackgroundSeeThrough());
        float bw = Math.max(nw, dw) + 8;
        rect(bg, m, -bw / 2f, -9, bw, 21, ((int) (0x70 * a) << 24));
        tr.draw(w.name, -nw / 2f, -7, (al << 24) | 0xFFFFFF, false, m, vcp, TextRenderer.TextLayerType.SEE_THROUGH, 0, LIGHT);
        tr.draw(dTxt, -dw / 2f, 3, (al << 24) | (w.color & 0xFFFFFF), false, m, vcp, TextRenderer.TextLayerType.SEE_THROUGH, 0, LIGHT);
    }

    private static float luma(int rgb) {
        return (0.299f * ((rgb >> 16) & 255) + 0.587f * ((rgb >> 8) & 255) + 0.114f * (rgb & 255)) / 255f;
    }

    private static void quad(VertexConsumer v, Matrix4f m, float x0, float y0, float x1, float y1, int argb) {
        v.vertex(m, x0, y0, 0f).color(argb).texture(0f, 0f).light(LIGHT);
        v.vertex(m, x0, y1, 0f).color(argb).texture(0f, 1f).light(LIGHT);
        v.vertex(m, x1, y1, 0f).color(argb).texture(1f, 1f).light(LIGHT);
        v.vertex(m, x1, y0, 0f).color(argb).texture(1f, 0f).light(LIGHT);
    }

    private static void rect(VertexConsumer v, Matrix4f m, float x, float y, float w, float h, int argb) {
        v.vertex(m, x, y, 0f).color(argb).light(LIGHT);
        v.vertex(m, x, y + h, 0f).color(argb).light(LIGHT);
        v.vertex(m, x + w, y + h, 0f).color(argb).light(LIGHT);
        v.vertex(m, x + w, y, 0f).color(argb).light(LIGHT);
    }
}
