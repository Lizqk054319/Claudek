package pl.holovis;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Kosiarz do Kill Effectu: postać w czarnej szacie z kapturem, świecącymi oczami i kosą.
 * Rysowana w układzie lokalnym: +X = w stronę zabitego gracza, Y = góra.
 */
public final class Reaper {
    private Reaper() {}

    private record Snd(long at, String id, float pitch, float vol) {}
    private static final List<Snd> SOUNDS = new ArrayList<>();

    public static void sounds(long start) {
        SOUNDS.add(new Snd(start + 80, "entity.wither.ambient", 1.6f, 0.35f));
        SOUNDS.add(new Snd(start + 600, "entity.player.attack.sweep", 0.8f, 1f));
        SOUNDS.add(new Snd(start + 720, "entity.player.attack.strong", 0.9f, 1f));
        SOUNDS.add(new Snd(start + 730, "entity.player.attack.knockback", 1f, 1f));
    }

    public static void tickSounds(long ignored) {
        if (SOUNDS.isEmpty()) return;
        long now = Util.getMeasuringTimeMs();
        Iterator<Snd> it = SOUNDS.iterator();
        while (it.hasNext()) {
            Snd s = it.next();
            if (now < s.at()) continue;
            it.remove();
            if (now - s.at() > 500) continue;
            SoundEvent ev = Registries.SOUND_EVENT.get(Identifier.of("minecraft", s.id()));
            if (ev != null) MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(ev, s.pitch(), s.vol()));
        }
    }

    // ------------------------------------------------------------------ geometria
    private static int shade(int rgb, float k) {
        int r = Math.min(255, (int) (((rgb >> 16) & 255) * k)), g = Math.min(255, (int) (((rgb >> 8) & 255) * k)),
                b = Math.min(255, (int) ((rgb & 255) * k));
        return (r << 16) | (g << 8) | b;
    }

    private static final int ROBE_TOP = 0x221B2E, ROBE_BOTTOM = 0x0B0910, BONE = 0xD8D0BE, WOOD = 0x2E2017, STEEL_DARK = 0x5E6370,
            STEEL_LIGHT = 0xE4E9F3;

    /**
     * Szata: ścięty stożek z gradientem (ciemniej przy ziemi), cieniowaniem od strony światła
     * i poszarpanym, falującym dołem. (ox, oz) przesuwa oś, flutter = siła falowania.
     */
    private static void robe(VertexConsumer vc, Matrix4f m, float ox, float oz, float y0, float r0, float y1, float r1,
                             int cBottom, int cTop, float a, int seg, float ragged, float flutter, float el) {
        for (int i = 0; i < seg; i++) {
            double a1 = i * Math.PI * 2 / seg, a2 = (i + 1) * Math.PI * 2 / seg;
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1), c2 = (float) Math.cos(a2), s2 = (float) Math.sin(a2);
            float k = 0.5f + 0.5f * Math.max(0f, (float) Math.cos((a1 + a2) / 2 - 0.6));
            float h1 = hem(i, seg, ragged, flutter, el), h2 = hem(i + 1, seg, ragged, flutter, el);
            float w1 = 1f + flutter * 0.5f * (float) Math.sin(el * 4.2 + i * 0.9);
            float w2 = 1f + flutter * 0.5f * (float) Math.sin(el * 4.2 + (i + 1) * 0.9);
            int cb = WorldFx.argb(shade(cBottom, k), a), ct = WorldFx.argb(shade(cTop, k), a);
            // dwie strony z kolorami w wierzchołkach (gradient wysokości)
            WorldFx.vtx(vc, m, ox + c1 * r0 * w1, y0 + h1, oz + s1 * r0 * w1, cb, 0.5f, 0.5f);
            WorldFx.vtx(vc, m, ox + c2 * r0 * w2, y0 + h2, oz + s2 * r0 * w2, cb, 0.5f, 0.5f);
            WorldFx.vtx(vc, m, ox + c2 * r1, y1, oz + s2 * r1, ct, 0.5f, 0.5f);
            WorldFx.vtx(vc, m, ox + c1 * r1, y1, oz + s1 * r1, ct, 0.5f, 0.5f);
            WorldFx.vtx(vc, m, ox + c1 * r1, y1, oz + s1 * r1, ct, 0.5f, 0.5f);
            WorldFx.vtx(vc, m, ox + c2 * r1, y1, oz + s2 * r1, ct, 0.5f, 0.5f);
            WorldFx.vtx(vc, m, ox + c2 * r0 * w2, y0 + h2, oz + s2 * r0 * w2, cb, 0.5f, 0.5f);
            WorldFx.vtx(vc, m, ox + c1 * r0 * w1, y0 + h1, oz + s1 * r0 * w1, cb, 0.5f, 0.5f);
        }
    }

    /** Wysokość dolnej krawędzi szaty: postrzępienie (stałe) + falowanie w czasie. */
    private static float hem(int i, int seg, float ragged, float flutter, float el) {
        int j = i % seg;
        float tear = ragged * (((j * 37 + 11) % 7) / 7f) * (j % 2 == 0 ? 1f : 0.35f);
        return tear + flutter * 0.06f * (float) Math.sin(el * 5.0 + j * 1.3);
    }

    /** Prostopadłościan (kości dłoni, okucie). */
    private static void box(VertexConsumer vc, Matrix4f m, float cx, float cy, float cz, float hx, float hy, float hz, int rgb, float a) {
        int top = WorldFx.argb(shade(rgb, 1.0f), a), side = WorldFx.argb(shade(rgb, 0.8f), a), bot = WorldFx.argb(shade(rgb, 0.6f), a);
        float x0 = cx - hx, x1 = cx + hx, y0 = cy - hy, y1 = cy + hy, z0 = cz - hz, z1 = cz + hz;
        WorldFx.quad2(vc, m, top, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1);
        WorldFx.quad2(vc, m, bot, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
        WorldFx.quad2(vc, m, side, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0);
        WorldFx.quad2(vc, m, side, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
        WorldFx.quad2(vc, m, side, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
        WorldFx.quad2(vc, m, side, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0);
    }

    /** Pręt między dwoma punktami w płaszczyźnie XY (dwie skrzyżowane wstęgi). */
    private static void rod(VertexConsumer vc, Matrix4f m, float x1, float y1, float x2, float y2, float w, int argb) {
        float dx = x2 - x1, dy = y2 - y1;
        float l = (float) Math.sqrt(dx * dx + dy * dy);
        if (l < 1e-5f) return;
        float nx = -dy / l * w, ny = dx / l * w;
        WorldFx.quad2(vc, m, argb, x1 + nx, y1 + ny, 0f, x2 + nx, y2 + ny, 0f, x2 - nx, y2 - ny, 0f, x1 - nx, y1 - ny, 0f);
        WorldFx.quad2(vc, m, argb, x1, y1, w, x2, y2, w, x2, y2, -w, x1, y1, -w);
    }

    private static float ease(float t) { t = Math.max(0f, Math.min(1f, t)); return t * t * (3 - 2 * t); }

    /** Kąt kosy (stopnie; 0 = pionowo, dodatni = pochylona do przodu). */
    private static float angle(float el) {
        if (el < 0.30f) return -15f;
        if (el < 0.60f) return -15f - 60f * ease((el - 0.30f) / 0.30f);
        if (el < 0.76f) return -75f + 195f * ease((el - 0.60f) / 0.16f);
        if (el < 2.2f) return 120f - 70f * ease((el - 0.76f) / 1.2f);
        return 50f;
    }

    private static final float PX = 0.36f, PY = 1.12f;   // dłoń trzymająca kosę

    /** Czubek ostrza w układzie lokalnym {x, y} (do poświaty). */
    public static float[] bladeTip(float el) {
        float ang = (float) Math.toRadians(angle(el));
        float dx = (float) Math.sin(ang), dy = (float) Math.cos(ang);
        float tx = PX + dx * 1.5f, ty = PY + dy * 1.5f;
        return new float[]{tx + dy * 1.0f - dx * 0.4f, ty - dx * 1.0f - dy * 0.4f};
    }

    public static void draw(MatrixStack ms, VertexConsumerProvider vcp, float el, float alpha, int glow) {
        Matrix4f m = ms.peek().getPositionMatrix();
        VertexConsumer vc = vcp.getBuffer(WorldFx.flat());

        // cień i poświata pod stopami
        WorldFx.flatRing(vc, m, 0f, 0.9f, 0.02f, WorldFx.argb(0x000000, 0.45f * alpha), WorldFx.argb(0x000000, 0f), 28);
        WorldFx.flatRing(vc, m, 0.2f, 1.0f, 0.03f, WorldFx.argb(glow, 0.0f), WorldFx.argb(glow, 0.22f * alpha), 28);

        // szata (dwie warstwy: spodnia ciemniejsza, wierzchnia z poszarpanym dołem), ramiona, kaptur
        robe(vc, m, 0f, 0f, -0.04f, 0.44f, 1.30f, 0.23f, 0x050407, 0x140F1A, alpha, 24, 0.0f, 0.4f, el);
        robe(vc, m, 0f, 0f, 0.0f, 0.52f, 1.45f, 0.23f, ROBE_BOTTOM, ROBE_TOP, alpha, 24, 0.16f, 1f, el);
        robe(vc, m, 0f, 0f, 1.38f, 0.25f, 1.62f, 0.30f, ROBE_TOP, shade(ROBE_TOP, 1.15f), alpha, 20, 0f, 0f, el);
        robe(vc, m, -0.05f, 0f, 1.58f, 0.30f, 1.95f, 0.18f, shade(ROBE_TOP, 1.1f), shade(ROBE_TOP, 1.2f), alpha, 20, 0f, 0f, el);
        robe(vc, m, -0.10f, 0f, 1.94f, 0.18f, 2.16f, 0.02f, shade(ROBE_TOP, 1.2f), shade(ROBE_TOP, 1.05f), alpha, 20, 0f, 0f, el);
        // otwór kaptura: głęboka czerń (oczy świecą w nim - poświata w KillEffects)
        WorldFx.quad2(vc, m, WorldFx.argb(0x000000, alpha), 0.265f, 1.60f, -0.15f, 0.265f, 1.60f, 0.15f, 0.215f, 1.93f, 0.11f, 0.215f, 1.93f, -0.11f);
        for (int s = -1; s <= 1; s += 2) {
            float z = s * 0.065f;
            WorldFx.quad2(vc, m, WorldFx.argb(Gfx.mix(glow, 0xFFFFFF, 0.55f), alpha),
                    0.27f, 1.735f, z - 0.024f, 0.27f, 1.735f, z + 0.024f, 0.27f, 1.775f, z + 0.024f, 0.27f, 1.775f, z - 0.024f);
        }

        // kosa: obrót wokół dłoni
        float ang = (float) Math.toRadians(angle(el));
        float dx = (float) Math.sin(ang), dy = (float) Math.cos(ang);
        // rękawy do trzonka i kościste dłonie
        for (int s = -1; s <= 1; s += 2) {
            ms.push();
            ms.translate(0f, 0f, s * 0.14f);
            Matrix4f ma = ms.peek().getPositionMatrix();
            float hx = PX + dx * 0.12f * s, hy = PY + dy * 0.12f * s;
            rod(vc, ma, 0.04f, 1.44f, hx - 0.05f, hy, 0.075f, WorldFx.argb(ROBE_TOP, alpha));
            box(vc, ma, hx, hy, 0f, 0.045f, 0.05f, 0.04f, BONE, alpha);
            ms.pop();
        }
        float bx = PX - dx * 0.75f, by = PY - dy * 0.75f, tx = PX + dx * 1.5f, ty = PY + dy * 1.5f;
        rod(vc, m, bx, by, tx, ty, 0.034f, WorldFx.argb(WOOD, alpha));
        rod(vc, m, bx + dy * 0.012f, by - dx * 0.012f, tx + dy * 0.012f, ty - dx * 0.012f, 0.01f, WorldFx.argb(shade(WOOD, 1.6f), alpha));
        // metalowe okucie przy ostrzu i na dole trzonka
        box(vc, m, tx - dx * 0.06f, ty - dy * 0.06f, 0f, 0.05f, 0.05f, 0.05f, STEEL_DARK, alpha);
        box(vc, m, bx + dx * 0.03f, by + dy * 0.03f, 0f, 0.042f, 0.042f, 0.042f, STEEL_DARK, alpha);

        // ostrze: łuk od czubka trzonka do przodu i w dół; grzbiet ciemny, krawędź jasna
        float nx = dy, ny = -dx;
        int segs = 14;
        float[] ex = new float[segs + 1], ey = new float[segs + 1], ix = new float[segs + 1], iy = new float[segs + 1];
        for (int i = 0; i <= segs; i++) {
            float sN = i / (float) segs;
            float cx = tx + nx * 1.0f * sN - dx * 0.4f * sN * sN;
            float cy = ty + ny * 1.0f * sN - dy * 0.4f * sN * sN;
            float w = 0.17f * (1f - sN * sN) + 0.006f;
            ex[i] = cx; ey[i] = cy;
            ix[i] = cx - dx * w; iy[i] = cy - dy * w;
        }
        for (int i = 0; i < segs; i++) {
            float sh = 0.85f + 0.15f * (float) Math.sin(i * 0.8 + el * 5.0);
            int edge = WorldFx.argb(shade(STEEL_LIGHT, sh), alpha), spine = WorldFx.argb(shade(STEEL_DARK, sh), alpha);
            for (int side = -1; side <= 1; side += 2) {
                float zz = side * 0.011f;
                WorldFx.vtx(vc, m, ex[i], ey[i], zz, edge, 0.5f, 0.5f);
                WorldFx.vtx(vc, m, ex[i + 1], ey[i + 1], zz, edge, 0.5f, 0.5f);
                WorldFx.vtx(vc, m, ix[i + 1], iy[i + 1], zz, spine, 0.5f, 0.5f);
                WorldFx.vtx(vc, m, ix[i], iy[i], zz, spine, 0.5f, 0.5f);
                WorldFx.vtx(vc, m, ix[i], iy[i], zz, spine, 0.5f, 0.5f);
                WorldFx.vtx(vc, m, ix[i + 1], iy[i + 1], zz, spine, 0.5f, 0.5f);
                WorldFx.vtx(vc, m, ex[i + 1], ey[i + 1], zz, edge, 0.5f, 0.5f);
                WorldFx.vtx(vc, m, ex[i], ey[i], zz, edge, 0.5f, 0.5f);
            }
        }

        // świecąca krawędź ostrza i łuk cięcia (addytywnie)
        org.joml.Vector3f camL = WorldFx.cameraLocal(m);
        float cxv = -camL.x, cyv = -camL.y, czv = -camL.z;
        float swing = el > 0.58f && el < 0.85f ? 1f : 0f;
        float[] zz = new float[segs + 1], fk = new float[segs + 1];
        for (int i = 0; i <= segs; i++) { zz[i] = 0.02f; fk[i] = 0.5f + 0.5f * (1f - i / (float) segs); }
        KillEffects.strip(vcp, m, ex, ey, zz, segs + 1, 0.05f + 0.05f * swing,
                KillEffects.add(glow, (0.35f + 0.5f * swing) * alpha), fk, cxv, cyv, czv);
        if (el > 0.58f && el < 1.1f) {
            float ta = el < 0.76f ? 1f : 1f - (el - 0.76f) / 0.34f;
            float a0 = (float) Math.toRadians(-75f), a1 = ang;
            int n = 24;
            float[] ax = new float[n + 1], ay = new float[n + 1], az = new float[n + 1], af = new float[n + 1];
            for (int ring = 0; ring < 3; ring++) {
                float rr = 1.75f + ring * 0.28f;
                for (int i = 0; i <= n; i++) {
                    float u = a0 + (a1 - a0) * i / n, f0 = i / (float) n;
                    ax[i] = PX + (float) Math.sin(u) * rr; ay[i] = PY + (float) Math.cos(u) * rr; az[i] = 0f;
                    af[i] = f0 * f0;   // łuk jaśnieje w stronę ostrza
                }
                KillEffects.strip(vcp, m, ax, ay, az, n + 1, ring == 1 ? 0.22f : 0.09f,
                        KillEffects.add(ring == 1 ? Gfx.mix(glow, 0xFFFFFF, 0.4f) : glow, 0.8f * ta * alpha), af, cxv, cyv, czv);
            }
        }
    }
}
