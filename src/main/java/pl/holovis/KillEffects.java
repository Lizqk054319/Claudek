package pl.holovis;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Kill Effect - efekt po zabiciu gracza (wyłącznie wizualny, tylko u ciebie).
 * <ul>
 *   <li>Duch: eteryczna postać ze skina z poświatą unosi się w górę wśród dusz, na końcu rozpada się w płomienie dusz.</li>
 *   <li>Piorun: wyładowanie wstępne rośnie z nieba, potem główny błysk i 2 powtórne; świecące (addytywne) kanały
 *       z rozgałęzieniami, błysk nieba, iskry, dym i fala uderzeniowa przy ziemi; zabity wylatuje w górę.</li>
 *   <li>Kosiarz: wyłania się z dymu, zamach kosą ze świecącym łukiem cięcia; zabity odlatuje; kosiarz znika w dymie.</li>
 * </ul>
 * Świecące elementy rysujemy warstwą addytywną (jak Target Effect), cząsteczki to zwykłe cząsteczki gry (tylko u ciebie).
 */
public final class KillEffects {
    private KillEffects() {}

    private static final int LIGHT = 15728880, OVERLAY = 655360;

    private static final class Fx {
        final Vec3d pos; final float yaw; final long start; final int kind; final float secs; final int color;
        final float height; final long seed; final Identifier skin; final float speed;
        int fired;            // jednorazowe zdarzenia (cząsteczki, dźwięki) - bity
        Fx(Vec3d pos, float yaw, long start, int kind, float secs, int color, float height, long seed, Identifier skin, float speed) {
            this.pos = pos; this.yaw = yaw; this.start = start; this.kind = kind; this.secs = secs; this.color = color;
            this.height = height; this.seed = seed; this.skin = skin; this.speed = speed;
        }
        float el(long now) { return (now - start) / 1000f; }
        boolean once(int bit) { if ((fired & bit) != 0) return false; fired |= bit; return true; }
    }

    private static final List<Fx> LIST = new ArrayList<>();
    private static final Random RND = new Random();
    private static float skyFlash;           // 0..1 błysk nieba (piorun) - rysowany na HUD
    private static int skyFlashColor = 0xFFFFFF;

    /** Nazwa wybranego efektu (do komunikatów). */
    public static String currentName() {
        return switch (HoloConfig.get().killMode) {
            case 0 -> "Duch";
            case 1 -> "Piorun";
            case 2 -> "Duch + Piorun";
            default -> "Kosiarz";
        };
    }

    /** Wywołanie po zabiciu (sprawdza, czy efekt jest włączony). */
    public static void spawn(Vec3d pos, float yaw, Identifier skin) {
        if (!HoloConfig.get().killFx) return;
        add(pos, yaw, skin);
    }

    private static void add(Vec3d pos, float yaw, Identifier skin) {
        HoloConfig c = HoloConfig.get();
        Identifier sk = skin == null ? WorldFx.STEVE : skin;
        long now = Util.getMeasuringTimeMs();
        long seed = now ^ RND.nextLong();
        // tryb: 0 = tylko duch, 1 = tylko piorun, 2 = oba, 3 = kosiarz
        if (c.killMode == 0 || c.killMode == 2)
            LIST.add(new Fx(pos, yaw, now, 0, Math.max(0.8f, c.killGhostSecs), c.killGhostColor.rgb(), 0f, seed, sk, 1f));
        if (c.killMode == 3) {
            // Kosiarz: kierunek "w lewo" patrząc z kamery
            float camYaw = MinecraftClient.getInstance().gameRenderer.getCamera().getYaw();
            float spd = Math.max(0.15f, c.killLaunchSpeed);
            LIST.add(new Fx(pos, camYaw, now, 2, 3.0f, c.killGhostColor.rgb(), 0f, seed, sk, spd));
            Reaper.sounds(now);
        }
        if (c.killMode == 1 || c.killMode == 2) {
            float spd = Math.max(0.15f, c.killLaunchSpeed);
            float secs = Math.max(2.2f, 0.2f + 1.55f / spd + 0.3f);
            LIST.add(new Fx(pos, yaw, now, 1, secs, c.killBoltColor.rgb(), Math.max(1f, c.killBoltHeight), seed, sk, spd));
            sound("entity.lightning_bolt.thunder", 1f, 0.8f);
            sound("entity.lightning_bolt.impact", 1f, 0.9f);
        }
        if (LIST.size() > 12) LIST.remove(0);
    }

    private static void sound(String id, float pitch, float vol) {
        SoundEvent ev = Registries.SOUND_EVENT.get(Identifier.of("minecraft", id));
        if (ev != null) MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(ev, pitch, vol));
    }

    /** Przycisk "Test" w menu / komenda /kosa killtest: efekt 3 bloki przed graczem, nawet gdy moduł jest wyłączony. */
    public static void spawnTest() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return;
        Vec3d look = mc.player.getRotationVec(1f);
        Vec3d flat = new Vec3d(look.x, 0, look.z);
        flat = flat.lengthSquared() < 1e-4 ? new Vec3d(0, 0, 1) : flat.normalize();
        add(mc.player.getPos().add(flat.multiply(3.0)), mc.player.getYaw() + 180f, mc.player.getSkinTextures().texture());
    }

    // ====================================================================== cząsteczki (tick klienta)
    private static void particle(ClientWorld w, ParticleEffect p, double x, double y, double z, double vx, double vy, double vz) {
        w.addParticle(p, x, y, z, vx, vy, vz);
    }

    private static double r(double s) { return (RND.nextDouble() - 0.5) * 2 * s; }

    /** Cząsteczki efektów (wołane co tick klienta). */
    public static void tick(MinecraftClient mc) {
        if (LIST.isEmpty() || mc.world == null) return;
        ClientWorld w = mc.world;
        long now = Util.getMeasuringTimeMs();
        for (Fx f : LIST) {
            float el = f.el(now);
            double x = f.pos.x, y = f.pos.y, z = f.pos.z;
            switch (f.kind) {
                case 0 -> {   // duch
                    float t = el / f.secs;
                    if (f.once(1)) for (int i = 0; i < 18; i++) {
                        double a = i / 18.0 * Math.PI * 2;
                        particle(w, ParticleTypes.SOUL, x + Math.cos(a) * 0.7, y + 0.1, z + Math.sin(a) * 0.7, 0, 0.04, 0);
                    }
                    if (t < 0.85f) {
                        float bodyY = (float) (y + ghostRise(f, t) + 1.0);
                        for (int i = 0; i < 2; i++)
                            particle(w, ParticleTypes.SOUL, x + r(0.55), bodyY + r(0.8), z + r(0.55), 0, 0.03 + RND.nextDouble() * 0.03, 0);
                        if (RND.nextFloat() < 0.35f)
                            particle(w, ParticleTypes.END_ROD, x + r(0.6), bodyY + r(0.9), z + r(0.6), r(0.01), 0.02, r(0.01));
                    } else if (f.once(2)) {
                        float bodyY = (float) (y + ghostRise(f, 0.85f) + 1.0);
                        for (int i = 0; i < 26; i++)
                            particle(w, ParticleTypes.SOUL_FIRE_FLAME, x + r(0.3), bodyY + r(0.6), z + r(0.3), r(0.12), r(0.1) + 0.03, r(0.12));
                        for (int i = 0; i < 8; i++)
                            particle(w, ParticleTypes.SCULK_SOUL, x + r(0.3), bodyY + r(0.5), z + r(0.3), r(0.05), 0.05, r(0.05));
                    }
                }
                case 1 -> {   // piorun
                    if (el > 0.07f && f.once(1)) {          // główny błysk
                        for (int i = 0; i < 46; i++)
                            particle(w, ParticleTypes.ELECTRIC_SPARK, x + r(0.4), y + 0.15, z + r(0.4), r(0.45), 0.15 + RND.nextDouble() * 0.45, r(0.45));
                        for (int i = 0; i < 10; i++)
                            particle(w, ParticleTypes.LARGE_SMOKE, x + r(0.8), y + 0.2, z + r(0.8), r(0.03), 0.04 + RND.nextDouble() * 0.04, r(0.03));
                        for (int i = 0; i < 12; i++)
                            particle(w, ParticleTypes.END_ROD, x + r(0.3), y + 0.3, z + r(0.3), r(0.12), 0.18 + RND.nextDouble() * 0.2, r(0.12));
                    }
                    if (el > 0.22f && f.once(2)) for (int i = 0; i < 16; i++)
                        particle(w, ParticleTypes.ELECTRIC_SPARK, x + r(0.3), y + 0.2, z + r(0.3), r(0.35), 0.2 + RND.nextDouble() * 0.3, r(0.35));
                    if (el > 0.36f && f.once(4)) for (int i = 0; i < 10; i++)
                        particle(w, ParticleTypes.ELECTRIC_SPARK, x + r(0.3), y + 0.2, z + r(0.3), r(0.3), 0.15 + RND.nextDouble() * 0.25, r(0.3));
                    // ślad za wystrzelonym graczem
                    float lt = MathHelper.clamp((el - 0.12f) / (1.55f / f.speed), 0f, 1f);
                    if (lt > 0f && lt < 0.9f) {
                        float ease = 1f - (1f - lt) * (1f - lt);
                        double py = y + f.height * ease + 0.9;
                        particle(w, ParticleTypes.SOUL_FIRE_FLAME, x + r(0.25), py + r(0.4), z + r(0.25), 0, -0.02, 0);
                        if (RND.nextFloat() < 0.5f) particle(w, ParticleTypes.ELECTRIC_SPARK, x + r(0.3), py + r(0.5), z + r(0.3), r(0.05), 0, r(0.05));
                    }
                }
                default -> {  // kosiarz
                    double yr = Math.toRadians(f.yaw);
                    double rX = -Math.cos(yr), rZ = -Math.sin(yr);
                    double bx = x + rX * 1.6, bz = z + rZ * 1.6;
                    if (f.once(1)) for (int i = 0; i < 10; i++)   // wyłania się z dymu
                        particle(w, ParticleTypes.LARGE_SMOKE, bx + r(0.5), y + RND.nextDouble() * 2.0, bz + r(0.5), r(0.04), 0.02, r(0.04));
                    if (el < 2.25f && RND.nextFloat() < 0.18f)   // delikatny dym spod szaty
                        particle(w, ParticleTypes.SMOKE, bx + r(0.45), y + 0.05, bz + r(0.45), r(0.01), 0.01, r(0.01));
                    if (el > 0.72f && f.once(2)) {               // cios
                        particle(w, ParticleTypes.SWEEP_ATTACK, x, y + 1.1, z, 0, 0, 0);
                        for (int i = 0; i < 14; i++)
                            particle(w, ParticleTypes.CRIT, x + r(0.3), y + 1.0 + r(0.5), z + r(0.3), -rX * 0.4 + r(0.2), 0.15 + r(0.15), -rZ * 0.4 + r(0.2));
                        for (int i = 0; i < 8; i++)
                            particle(w, ParticleTypes.SOUL, x + r(0.3), y + 1.0 + r(0.5), z + r(0.3), r(0.05), 0.05, r(0.05));
                    }
                    if (el > 2.2f && f.once(4)) for (int i = 0; i < 12; i++)   // znika w dymie
                        particle(w, ParticleTypes.LARGE_SMOKE, bx + r(0.5), y + RND.nextDouble() * 2.1, bz + r(0.5), r(0.05), 0.03, r(0.05));
                }
            }
        }
    }

    // ====================================================================== rysowanie
    private static int argb(int rgb, float a) { return WorldFx.argb(rgb, a); }

    /**
     * Kolor świecenia: jasność w kanale alfa. Warstwa błyskawicy z gry (getLightning) dodaje kolor * alfa
     * do obrazu (prawdziwe świecenie - jaśniej, nigdy ciemniej).
     */
    static int add(int rgb, float k) {
        return ((int) (MathHelper.clamp(k, 0f, 1f) * 255f) << 24) | (rgb & 0xFFFFFF);
    }

    private static final Vector3f CAM_R = new Vector3f(), CAM_U = new Vector3f();

    public static void render(WorldRenderContext ctx) {
        if (LIST.isEmpty()) { skyFlash = 0f; return; }
        MatrixStack ms = ctx.matrixStack();
        VertexConsumerProvider vcp = ctx.consumers();
        if (ms == null || vcp == null) return;
        Vec3d cam = ctx.camera().getPos();
        Quaternionf q = ctx.camera().getRotation();
        CAM_R.set(1, 0, 0).rotate(q);
        CAM_U.set(0, 1, 0).rotate(q);
        long now = Util.getMeasuringTimeMs();
        float flash = 0f;

        Set<Identifier> used = new HashSet<>();
        Iterator<Fx> it = LIST.iterator();
        while (it.hasNext()) {
            Fx f = it.next();
            float t = (now - f.start) / (f.secs * 1000f);
            if (t >= 1f) { it.remove(); continue; }
            double rx = f.pos.x - cam.x, ry = f.pos.y - cam.y, rz = f.pos.z - cam.z;
            if (f.kind == 0) ghost(ms, vcp, used, f, t, rx, ry, rz);
            else if (f.kind == 2) reaper(ms, vcp, used, f, t, rx, ry, rz);
            else flash = Math.max(flash, bolt(ms, vcp, used, f, t, rx, ry, rz));
            if (f.kind == 1) skyFlashColor = Gfx.mix(f.color, 0xFFFFFF, 0.6f);
        }
        skyFlash = flash;
        if (vcp instanceof VertexConsumerProvider.Immediate imm) {
            for (Identifier id : used) imm.draw(WorldFx.skin(id));
            imm.draw(WorldFx.flat());
            imm.draw(RenderLayer.getLightning());
        }
    }

    /** Błysk nieba przy uderzeniu pioruna (lekka, krótka poświata całego ekranu). */
    public static void hudFlash(DrawContext c) {
        if (skyFlash < 0.01f) return;
        c.fill(0, 0, c.getScaledWindowWidth(), c.getScaledWindowHeight(), argb(skyFlashColor, 0.16f * skyFlash));
    }

    /** Miękka świecąca kula zwrócona do kamery: wachlarz od pełnego środka do przezroczystego brzegu (addytywnie). */
    private static void glow(VertexConsumerProvider vcp, Matrix4f m, float x, float y, float z, float r, int addCol) {
        if ((addCol >>> 24) < 2) return;
        VertexConsumer v = vcp.getBuffer(RenderLayer.getLightning());
        int edge = addCol & 0x00FFFFFF;
        int mid = (((addCol >>> 24) * 45 / 100) << 24) | (addCol & 0xFFFFFF);   // miękki spadek jasności
        int seg = 20;
        for (int i = 0; i < seg; i++) {
            double a1 = i * Math.PI * 2 / seg, a2 = (i + 1) * Math.PI * 2 / seg;
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1), c2 = (float) Math.cos(a2), s2 = (float) Math.sin(a2);
            // pierścień wewnętrzny (środek -> połowa promienia) i zewnętrzny (połowa -> brzeg)
            for (int ring = 0; ring < 2; ring++) {
                float r0 = ring == 0 ? 0f : r * 0.4f, r1 = ring == 0 ? r * 0.4f : r;
                int ci = ring == 0 ? addCol : mid, co = ring == 0 ? mid : edge;
                float ax = (CAM_R.x * c1 + CAM_U.x * s1), ay = (CAM_R.y * c1 + CAM_U.y * s1), az = (CAM_R.z * c1 + CAM_U.z * s1);
                float bx = (CAM_R.x * c2 + CAM_U.x * s2), by = (CAM_R.y * c2 + CAM_U.y * s2), bz = (CAM_R.z * c2 + CAM_U.z * s2);
                quadL(v, m, x + ax * r0, y + ay * r0, z + az * r0, ci, x + ax * r1, y + ay * r1, z + az * r1, co,
                        x + bx * r1, y + by * r1, z + bz * r1, co, x + bx * r0, y + by * r0, z + bz * r0, ci);
            }
        }
    }

    /** Czworokąt warstwy błyskawicy (pozycja + kolor), obie strony - gra odrzuca tylną, zostaje jedna. */
    static void quadL(VertexConsumer v, Matrix4f m, float x1, float y1, float z1, int c1, float x2, float y2, float z2, int c2,
                      float x3, float y3, float z3, int c3, float x4, float y4, float z4, int c4) {
        v.vertex(m, x1, y1, z1).color(c1); v.vertex(m, x2, y2, z2).color(c2);
        v.vertex(m, x3, y3, z3).color(c3); v.vertex(m, x4, y4, z4).color(c4);
        v.vertex(m, x4, y4, z4).color(c4); v.vertex(m, x3, y3, z3).color(c3);
        v.vertex(m, x2, y2, z2).color(c2); v.vertex(m, x1, y1, z1).color(c1);
    }

    private static void vtx(VertexConsumer vc, Matrix4f m, float x, float y, float z, int c, float u, float v) {
        vc.vertex(m, x, y, z).color(c).texture(u, v).overlay(OVERLAY).light(LIGHT).normal(0f, 1f, 0f);
    }


    /**
     * Ciągła świecąca wstęga przez punkty (n punktów): szerokość prostopadła do kamery liczona w każdym punkcie
     * ze średniego kierunku sąsiednich odcinków - bez szczelin i nakładających się trójkątów na łączeniach.
     * (cx,cy,cz) = wektor od kamery do początku układu.
     */
    static void strip(VertexConsumerProvider vcp, Matrix4f m, float[] xs, float[] ys, float[] zs, int n, float hw, int addCol,
                      float cx, float cy, float cz) {
        strip(vcp, m, xs, ys, zs, n, hw, addCol, null, cx, cy, cz);
    }

    /** Jak wyżej, z jasnością w każdym punkcie (fade[i] 0..1) - np. łuk cięcia gasnący ku końcowi. */
    static void strip(VertexConsumerProvider vcp, Matrix4f m, float[] xs, float[] ys, float[] zs, int n, float hw, int addCol,
                      float[] fade, float cx, float cy, float cz) {
        if (n < 2 || (addCol >>> 24) < 2) return;
        VertexConsumer v = vcp.getBuffer(RenderLayer.getLightning());
        float[] ox = new float[n], oy = new float[n], oz = new float[n];
        for (int i = 0; i < n; i++) {
            int a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
            float tx = xs[b] - xs[a], ty = ys[b] - ys[a], tz = zs[b] - zs[a];
            float vx = xs[i] + cx, vy = ys[i] + cy, vz = zs[i] + cz;   // od kamery do punktu
            float px = ty * vz - tz * vy, py = tz * vx - tx * vz, pz = tx * vy - ty * vx;
            float l = (float) Math.sqrt(px * px + py * py + pz * pz);
            if (l < 1e-6f) { px = 1; py = 0; pz = 0; l = 1; }
            ox[i] = px / l * hw; oy[i] = py / l * hw; oz[i] = pz / l * hw;
        }
        int edge = addCol & 0x00FFFFFF;
        int baseA = addCol >>> 24;
        for (int i = 0; i + 1 < n; i++) {
            int c0 = fade == null ? addCol : ((int) (baseA * MathHelper.clamp(fade[i], 0f, 1f)) << 24) | edge;
            int c1 = fade == null ? addCol : ((int) (baseA * MathHelper.clamp(fade[i + 1], 0f, 1f)) << 24) | edge;
            quadL(v, m, xs[i] + ox[i], ys[i] + oy[i], zs[i] + oz[i], edge, xs[i], ys[i], zs[i], c0,
                    xs[i + 1], ys[i + 1], zs[i + 1], c1, xs[i + 1] + ox[i + 1], ys[i + 1] + oy[i + 1], zs[i + 1] + oz[i + 1], edge);
            quadL(v, m, xs[i], ys[i], zs[i], c0, xs[i] - ox[i], ys[i] - oy[i], zs[i] - oz[i], edge,
                    xs[i + 1] - ox[i + 1], ys[i + 1] - oy[i + 1], zs[i + 1] - oz[i + 1], edge, xs[i + 1], ys[i + 1], zs[i + 1], c1);
        }
    }

    /** Model gracza ze skina: skin (wybarwiony) + półprzezroczysta poświata w kolorze efektu. */
    private static void playerModel(MatrixStack ms, VertexConsumerProvider vcp, Set<Identifier> used, Identifier skin,
                                    int color, float skinAlpha, float skinTint, float auraAlpha) {
        Matrix4f m = ms.peek().getPositionMatrix();
        Vector3f camL = WorldFx.cameraLocal(m);
        if (skinAlpha > 0.01f) {
            used.add(skin);
            VertexConsumer sv = vcp.getBuffer(WorldFx.skin(skin));
            WorldFx.player(sv, m, camL, argb(Gfx.mix(0xFFFFFF, color, skinTint), skinAlpha), 0f, true);
        }
        if (auraAlpha > 0.01f) {
            VertexConsumer fv = vcp.getBuffer(WorldFx.flat());
            WorldFx.player(fv, m, camL, argb(color, auraAlpha), 1.1f, false);
        }
    }

    // ---------------------------------------------------------------------- Duch
    private static float ghostRise(Fx f, float t) {
        float e = 1f - (1f - t) * (1f - t) * (1f - t);
        return e * (3.0f + f.secs * 0.9f);
    }

    private static void ghost(MatrixStack ms, VertexConsumerProvider vcp, Set<Identifier> used, Fx f, float t,
                              double rx, double ry, double rz) {
        float fadeIn = Math.min(1f, t / 0.10f);
        float fadeOut = t < 0.62f ? 1f : Math.max(0f, 1f - (t - 0.62f) / 0.26f);
        float base = fadeIn * fadeOut;
        float rise = ghostRise(f, t);
        Matrix4f m0 = ms.peek().getPositionMatrix();

        // poświata wokół ducha (addytywna, oddycha)
        float breathe = 0.85f + 0.15f * (float) Math.sin(t * 18.0);
        if (base > 0.01f) {
            glow(vcp, m0, (float) rx, (float) ry + rise + 1.0f, (float) rz, 1.55f, add(f.color, 0.42f * base * breathe));
            glow(vcp, m0, (float) rx, (float) ry + rise + 1.3f, (float) rz, 0.65f, add(Gfx.mix(f.color, 0xFFFFFF, 0.5f), 0.35f * base));
        }
        // pierścień dusz na ziemi na początku
        float ringT = Math.min(1f, t / 0.35f);
        if (ringT < 1f) {
            ms.push();
            ms.translate((float) rx, (float) ry + 0.03f, (float) rz);
            VertexConsumer fv = vcp.getBuffer(WorldFx.flat());
            float rr = 0.3f + ringT * 1.6f;
            WorldFx.flatRing(fv, ms.peek().getPositionMatrix(), Math.max(0f, rr - 0.35f), rr, 0f,
                    argb(f.color, 0f), argb(f.color, 0.55f * (1f - ringT)), 32);
            ms.pop();
        }

        // ciało: główna postać + 2 echa, eteryczne (mocno wybarwione, półprzezroczyste)
        for (int k = 0; k < 3; k++) {
            float tk = t - k * 0.035f;
            if (tk <= 0f) continue;
            float fi = Math.min(1f, tk / 0.10f);
            float fo = tk < 0.62f ? 1f : Math.max(0f, 1f - (tk - 0.62f) / 0.26f);
            float k0 = k == 0 ? 1f : (k == 1 ? 0.32f : 0.15f);
            float a = fi * fo * k0;
            if (a < 0.01f) continue;
            float sway = (float) Math.sin(tk * 6.0) * 0.08f;
            ms.push();
            ms.translate((float) rx + sway, (float) ry + ghostRise(f, tk), (float) rz);
            ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-f.yaw + tk * 50f));
            ms.scale(WorldFx.PX, WorldFx.PX, WorldFx.PX);
            playerModel(ms, vcp, used, f.skin, f.color, a * 0.62f, 0.62f, a * 0.32f);
            ms.pop();
        }
    }

    // ---------------------------------------------------------------------- Piorun
    /** Kanał wyładowania: przemieszczanie punktów środkowych (naturalne zygzaki na każdą skalę). */
    private static int channel(Random r, float[] xs, float[] ys, float[] zs, int idx, float x0, float y0, float z0,
                               float x1, float y1, float z1, float rough, int depth) {
        if (depth == 0) { xs[idx] = x1; ys[idx] = y1; zs[idx] = z1; return idx + 1; }
        float len = (float) Math.sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0) + (z1 - z0) * (z1 - z0));
        float mx = (x0 + x1) / 2f + (r.nextFloat() - 0.5f) * len * rough;
        float my = (y0 + y1) / 2f + (r.nextFloat() - 0.5f) * len * rough * 0.25f;
        float mz = (z0 + z1) / 2f + (r.nextFloat() - 0.5f) * len * rough;
        idx = channel(r, xs, ys, zs, idx, x0, y0, z0, mx, my, mz, rough, depth - 1);
        return channel(r, xs, ys, zs, idx, mx, my, mz, x1, y1, z1, rough, depth - 1);
    }

    /** Jasność wyładowania w czasie: wstępne, główny błysk, 2 powtórne, zanikanie. Zwraca {jasność, odsłonięcie 0..1}. */
    private static float[] strokes(float el, long seed) {
        float b, reveal = 1f;
        if (el < 0.07f) { reveal = el / 0.07f; b = 0.35f; }
        else if (el < 0.16f) b = 1f;
        else if (el < 0.22f) b = 0.12f;
        else if (el < 0.29f) b = 0.9f;
        else if (el < 0.36f) b = 0.1f;
        else if (el < 0.42f) b = 0.75f;
        else if (el < 0.95f) {
            Random fl = new Random(seed + (long) (el * 40));
            b = (1f - (el - 0.42f) / 0.53f) * (0.45f + 0.35f * fl.nextFloat());
        } else b = 0f;
        return new float[]{MathHelper.clamp(b, 0f, 1f), reveal};
    }

    /** Zwraca siłę błysku nieba (0..1). */
    private static float bolt(MatrixStack ms, VertexConsumerProvider vcp, Set<Identifier> used, Fx f, float t,
                              double rx, double ry, double rz) {
        float el = t * f.secs;
        float[] sb = strokes(el, f.seed);
        float ba = sb[0], reveal = sb[1];
        float skyF = el > 0.07f && el < 0.42f ? ba : 0f;

        if (ba > 0.01f) {
            ms.push();
            ms.translate((float) rx, (float) ry, (float) rz);
            Matrix4f m = ms.peek().getPositionMatrix();
            float cx = (float) rx, cy = (float) ry, cz = (float) rz;
            float topY = Math.max(40f, f.height + 30f);
            Random r = new Random(f.seed * 31 + 7);
            int N = 32;
            float[] xs = new float[N + 1], ys = new float[N + 1], zs = new float[N + 1];
            float tx = (r.nextFloat() - 0.5f) * 10f, tz = (r.nextFloat() - 0.5f) * 10f;
            xs[0] = tx; ys[0] = topY; zs[0] = tz;
            channel(r, xs, ys, zs, 1, tx, topY, tz, 0f, 0f, 0f, 0.55f, 5);
            int core = Gfx.mix(f.color, 0xFFFFFF, 0.75f), mid = Gfx.mix(f.color, 0xFFFFFF, 0.35f);
            float cutY = topY * (1f - reveal);
            int shownN = N + 1;
            if (reveal < 1f) {   // wyładowanie wstępne: rośnie z nieba w dół
                shownN = 1;
                while (shownN <= N && ys[shownN] >= cutY) shownN++;
            }
            float w = reveal < 1f ? 0.55f : 1f;
            strip(vcp, m, xs, ys, zs, shownN, 1.5f * w, add(f.color, 0.32f * ba), cx, cy, cz);
            strip(vcp, m, xs, ys, zs, shownN, 0.45f * w, add(mid, 0.75f * ba), cx, cy, cz);
            strip(vcp, m, xs, ys, zs, shownN, 0.13f * w, add(core, ba), cx, cy, cz);
            // rozgałęzienia (każdy błysk ma trochę inne)
            Random br = new Random(f.seed * 17 + (el < 0.22f ? 1 : el < 0.36f ? 2 : 3));
            float[] bxs = new float[9], bys = new float[9], bzs = new float[9];
            for (int bi = 0; bi < 5; bi++) {
                int s0 = 3 + br.nextInt(N - 10);
                if (ys[s0] < cutY && reveal < 1f) continue;
                float sx = xs[s0], sy = ys[s0], sz = zs[s0];
                float lenB = (3f + br.nextFloat() * 5f);
                float ex = sx + (br.nextFloat() - 0.5f) * lenB * 1.4f, ey = Math.max(0.5f, sy - lenB), ez = sz + (br.nextFloat() - 0.5f) * lenB * 1.4f;
                bxs[0] = sx; bys[0] = sy; bzs[0] = sz;
                channel(br, bxs, bys, bzs, 1, sx, sy, sz, ex, ey, ez, 0.6f, 3);
                strip(vcp, m, bxs, bys, bzs, 9, 0.6f, add(f.color, 0.2f * ba), cx, cy, cz);
                strip(vcp, m, bxs, bys, bzs, 9, 0.07f, add(core, 0.75f * ba), cx, cy, cz);
            }
            // miejsce uderzenia: błysk przy ziemi
            if (reveal >= 1f) {
                glow(vcp, m, 0f, 0.4f, 0f, 3.2f, add(f.color, 0.55f * ba));
                glow(vcp, m, 0f, 0.3f, 0f, 1.1f, add(core, 0.9f * ba));
            }
            ms.pop();
        }

        // fala uderzeniowa i przypalenie ziemi
        if (el > 0.07f && el < 2.4f) {
            ms.push();
            ms.translate((float) rx, (float) ry + 0.02f, (float) rz);
            Matrix4f m = ms.peek().getPositionMatrix();
            VertexConsumer vc = vcp.getBuffer(WorldFx.flat());
            float wt = (el - 0.07f) / 0.9f;
            if (wt < 1f) {
                float rr = 0.5f + wt * 5.5f;
                WorldFx.flatRing(vc, m, Math.max(0f, rr - 0.6f), rr, 0f, argb(f.color, 0f), argb(Gfx.mix(f.color, 0xFFFFFF, 0.4f), 0.7f * (1f - wt)), 40);
            }
            float sc = 1f - MathHelper.clamp((el - 1.4f) / 1.0f, 0f, 1f);
            WorldFx.flatRing(vc, m, 0f, 1.1f, -0.005f, argb(0x050505, 0.55f * sc), argb(0x050505, 0f), 28);
            ms.pop();
        }

        // zabity gracz wystrzelony w górę
        float lt = MathHelper.clamp((el - 0.12f) / (1.55f / f.speed), 0f, 1f);
        if (lt > 0f && lt < 1f) {
            float ease = 1f - (1f - lt) * (1f - lt);
            float a = (lt < 0.08f ? lt / 0.08f : 1f) * (lt > 0.72f ? 1f - (lt - 0.72f) / 0.28f : 1f);
            float fl = Math.max(0f, 1f - lt * 4f);
            Matrix4f m0 = ms.peek().getPositionMatrix();
            glow(vcp, m0, (float) rx, (float) ry + f.height * ease + 1.0f, (float) rz, 1.2f, add(f.color, 0.35f * a));
            ms.push();
            ms.translate((float) rx, (float) ry + f.height * ease, (float) rz);
            ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-f.yaw + lt * 160f));
            ms.translate(0f, 0.9f, 0f);
            ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(lt * 300f));
            ms.translate(0f, -0.9f, 0f);
            ms.scale(WorldFx.PX, WorldFx.PX, WorldFx.PX);
            playerModel(ms, vcp, used, f.skin, f.color, a, 0.25f + 0.55f * fl, a * fl * 0.5f);
            ms.pop();
        }
        return skyF;
    }

    // ---------------------------------------------------------------------- Kosiarz
    private static void reaper(MatrixStack ms, VertexConsumerProvider vcp, Set<Identifier> used, Fx f, float t,
                               double rx, double ry, double rz) {
        float el = t * f.secs;
        double yr = Math.toRadians(f.yaw);
        float rX = (float) -Math.cos(yr), rZ = (float) -Math.sin(yr);
        Reaper.tickSounds(f.start);

        float app = MathHelper.clamp(el / 0.4f, 0f, 1f);
        float gone = el > 2.2f ? MathHelper.clamp(1f - (el - 2.2f) / 0.55f, 0f, 1f) : 1f;
        float ra = app * gone;
        if (ra > 0.01f) {
            float face = (float) Math.atan2(rZ, -rX);   // lokalne +X -> w stronę zabitego gracza
            float bob = 0.12f + (float) Math.sin(el * 2.6) * 0.06f;
            float bx = (float) rx + rX * 1.6f, by = (float) ry + bob + (1f - app) * -0.4f, bz = (float) rz + rZ * 1.6f;
            ms.push();
            ms.translate(bx, by, bz);
            ms.multiply(RotationAxis.POSITIVE_Y.rotation(face));
            Reaper.draw(ms, vcp, el, ra, f.color);
            ms.pop();
            // świecące oczy i ostrze: poświata addytywna liczona w świecie
            Quaternionf rot = new Quaternionf().rotationY(face);
            Matrix4f m0 = ms.peek().getPositionMatrix();
            Vector3f p = new Vector3f();
            for (int s = -1; s <= 1; s += 2) {
                p.set(0.26f, 1.76f, s * 0.065f).rotate(rot);
                glow(vcp, m0, bx + p.x, by + p.y, bz + p.z, 0.16f, add(f.color, 0.95f * ra));
                glow(vcp, m0, bx + p.x, by + p.y, bz + p.z, 0.05f, add(0xFFFFFF, 0.9f * ra));
            }
            p.set(0.2f, 1.75f, 0f).rotate(rot);
            glow(vcp, m0, bx + p.x, by + p.y, bz + p.z, 0.55f, add(f.color, 0.22f * ra));
            float[] tip = Reaper.bladeTip(el);
            p.set(tip[0], tip[1], 0f).rotate(rot);
            glow(vcp, m0, bx + p.x, by + p.y, bz + p.z, 0.45f, add(f.color, (0.25f + (el > 0.6f && el < 0.8f ? 0.5f : 0f)) * ra));
        }

        // zabity gracz: stoi do uderzenia (0,72 s), potem leci w lewo i w górę, kręcąc się
        float hit = 0.72f;
        float fly = 1.6f / Math.max(0.3f, f.speed);
        float lt = MathHelper.clamp((el - hit) / fly, 0f, 1f);
        if (lt < 1f) {
            float dist = 9f * (1f - (1f - lt) * (1f - lt));
            float up = 3.2f * (float) Math.sin(lt * Math.PI * 0.85);
            float a = el < 0.15f ? el / 0.15f : (lt > 0.7f ? 1f - (lt - 0.7f) / 0.3f : 1f);
            float fl = el > hit ? Math.max(0f, 1f - (el - hit) * 4f) : 0f;
            if (fl > 0.01f) {
                Matrix4f m0 = ms.peek().getPositionMatrix();
                glow(vcp, m0, (float) rx - rX * dist, (float) ry + up + 1.0f, (float) rz - rZ * dist, 1.4f, add(f.color, 0.6f * fl));
            }
            ms.push();
            ms.translate((float) rx - rX * dist, (float) ry + up, (float) rz - rZ * dist);
            ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-f.yaw));
            ms.translate(0f, 0.9f, 0f);
            ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(lt * 540f));
            ms.translate(0f, -0.9f, 0f);
            ms.scale(WorldFx.PX, WorldFx.PX, WorldFx.PX);
            playerModel(ms, vcp, used, f.skin, f.color, a, 0.15f + 0.6f * fl, a * fl * 0.6f);
            ms.pop();
        }
    }
}
