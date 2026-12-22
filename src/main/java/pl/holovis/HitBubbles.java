package pl.holovis;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Hit Bubbles: przy trafieniu z celu wylatują gwiazdki, serduszka, bąbelki albo świecące iskry
 * (lub mieszanka) - wyskakują z lekkim "podskokiem", obracają się, opadają (bąbelki unoszą się) i gasną.
 * Wyłącznie wizualne, tylko u ciebie.
 */
public final class HitBubbles {
    private HitBubbles() {}

    private static final Identifier[] TEX = {
            Identifier.of("holovis", "textures/gui/icons/star.png"),
            Identifier.of("holovis", "textures/gui/icons/heart.png"),
            Identifier.of("holovis", "textures/misc/bubble.png"),
            Identifier.of("holovis", "textures/misc/glow.png")};
    public static final String[] TYPES = {"Gwiazdki", "Serduszka", "Bąbelki", "Iskry", "Mix"};

    private static final class P {
        double x, y, z, vx, vy, vz;
        float rot, spin, size, life, age;
        int type, color;
    }

    private static final List<P> LIST = new ArrayList<>();
    private static final Random R = new Random();
    private static long lastNs = System.nanoTime();
    private static String debugVcp = "";
    private static final int LIGHT = 15728880;

    public static void spawn(LivingEntity e) {
        HoloConfig c = HoloConfig.get();
        if (!c.hitBubbles) return;
        int n = 4 + Math.round(MathHelper.clamp(c.hbAmount, 0f, 1f) * 20f);
        Vec3d p = e.getPos().add(0, e.getHeight() * 0.6, 0);
        for (int i = 0; i < n && LIST.size() < 320; i++) {
            P q = new P();
            q.type = c.hbType == 4 ? R.nextInt(4) : c.hbType;
            double a = R.nextDouble() * Math.PI * 2, up = 0.2 + R.nextDouble() * 0.9;
            double sp = 1.6 + R.nextDouble() * 2.6;
            q.x = p.x + (R.nextDouble() - 0.5) * e.getWidth();
            q.y = p.y + (R.nextDouble() - 0.5) * e.getHeight() * 0.5;
            q.z = p.z + (R.nextDouble() - 0.5) * e.getWidth();
            q.vx = Math.cos(a) * sp * (1 - up * 0.4);
            q.vz = Math.sin(a) * sp * (1 - up * 0.4);
            q.vy = up * sp * (q.type == 2 ? 0.5 : 1.0);
            q.rot = R.nextFloat() * 360f;
            q.spin = (R.nextFloat() - 0.5f) * 540f;
            q.size = (0.13f + R.nextFloat() * 0.12f) * MathHelper.clamp(c.hbSize, 0.4f, 3f) * (q.type == 3 ? 1.4f : 1f);
            q.life = 0.7f + R.nextFloat() * 0.6f;
            q.color = c.hbRandom ? HoloConfig.hsv(R.nextFloat(), 0.55f, 1f) : c.hbColor.rgb();
            LIST.add(q);
        }
    }

    /** Liczba żywych cząsteczek (test). */
    public static int count() { return LIST.size(); }
    /** Diagnostyka (test): ile narysowano w ostatniej klatce i gdzie był pierwszy punkt względem kamery. */
    public static String debug = "-";

    public static void render(WorldRenderContext ctx) {
        long ns = System.nanoTime();
        float dt = Math.min(0.05f, (ns - lastNs) / 1e9f);
        lastNs = ns;
        if (LIST.isEmpty()) return;
        MatrixStack ms = ctx.matrixStack();
        VertexConsumerProvider vcp = ctx.consumers();
        if (ms == null || vcp == null) return;
        Vec3d cam = ctx.camera().getPos();
        Quaternionf q = ctx.camera().getRotation();
        Vector3f right = new Vector3f(1, 0, 0).rotate(q), up = new Vector3f(0, 1, 0).rotate(q);
        Matrix4f m = ms.peek().getPositionMatrix();
        if (!LIST.isEmpty()) {
            P f0 = LIST.get(0);
            debug = String.format(java.util.Locale.ROOT, "n=%d rel=(%.2f,%.2f,%.2f) age=%.2f/%.2f size=%.2f vcp=%s m00=%.2f",
                    LIST.size(), f0.x - cam.x, f0.y - cam.y, f0.z - cam.z, f0.age, f0.life, f0.size, vcp.getClass().getSimpleName(), m.m00());
        }
        float drag = (float) Math.pow(0.18, dt);   // silne wyhamowanie: szybki wyskok, potem powolny lot
        // fizyka
        for (int i = LIST.size() - 1; i >= 0; i--) {
            P p = LIST.get(i);
            p.age += dt;
            if (p.age >= p.life) { LIST.remove(i); continue; }
            p.vx *= drag; p.vz *= drag;
            if (p.type == 2) { p.vy = p.vy * drag + 0.9 * dt; p.vx += Math.sin(p.age * 9 + i) * 0.4 * dt; }
            else p.vy = p.vy * drag - 2.2 * dt;
            p.x += p.vx * dt; p.y += p.vy * dt; p.z += p.vz * dt;
            p.rot += p.spin * dt;
        }
        // rysowanie: każda tekstura osobno (warstwa addytywna dla iskier)
        for (int t = 0; t < 4; t++) {
            boolean any = false;
            for (P p : LIST) if (p.type == t) { any = true; break; }
            if (!any) continue;
            RenderLayer layer = t == 3 ? RenderLayer.getLightning() : RenderLayer.getText(TEX[t]);
            VertexConsumer v = vcp.getBuffer(layer);
            for (P p : LIST) {
                if (p.type != t) continue;
                float k = p.age / p.life;
                float pop = k < 0.12f ? 1.25f * (k / 0.12f) : (k < 0.25f ? 1.25f - 0.25f * ((k - 0.12f) / 0.13f) : 1f);
                float fade = k > 0.65f ? 1f - (k - 0.65f) / 0.35f : 1f;
                float s = p.size * pop;
                float cr = (float) Math.cos(Math.toRadians(p.rot)) * s, sr = (float) Math.sin(Math.toRadians(p.rot)) * s;
                if (t == 2) { cr = s; sr = 0f; }   // bąbelki się nie obracają (błysk zostaje u góry)
                float ax = right.x * cr + up.x * sr, ay = right.y * cr + up.y * sr, az = right.z * cr + up.z * sr;
                float bx = -right.x * sr + up.x * cr, by = -right.y * sr + up.y * cr, bz = -right.z * sr + up.z * cr;
                float cx = (float) (p.x - cam.x), cy = (float) (p.y - cam.y), cz = (float) (p.z - cam.z);
                int col = ((int) (255 * fade) << 24) | (p.color & 0xFFFFFF);
                if (t == 3) {
                    // iskra: świecący punkt (addytywnie) - jasny środek, miękki brzeg, krótki ogon w stronę lotu
                    int edge = col & 0x00FFFFFF;
                    for (int sgm = 0; sgm < 10; sgm++) {
                        double a1 = sgm * Math.PI * 2 / 10, a2 = (sgm + 1) * Math.PI * 2 / 10;
                        float c1 = (float) Math.cos(a1) * s, s1 = (float) Math.sin(a1) * s, c2 = (float) Math.cos(a2) * s, s2 = (float) Math.sin(a2) * s;
                        KillEffects.quadL(v, m, cx, cy, cz, col,
                                cx + right.x * c1 + up.x * s1, cy + right.y * c1 + up.y * s1, cz + right.z * c1 + up.z * s1, edge,
                                cx + right.x * c2 + up.x * s2, cy + right.y * c2 + up.y * s2, cz + right.z * c2 + up.z * s2, edge,
                                cx, cy, cz, col);
                    }
                    continue;
                }
                // obie strony: gra odrzuca tylną, zostaje ta zwrócona do kamery
                vtx(v, m, cx - ax + bx, cy - ay + by, cz - az + bz, col, 0, 0, false);
                vtx(v, m, cx - ax - bx, cy - ay - by, cz - az - bz, col, 0, 1, false);
                vtx(v, m, cx + ax - bx, cy + ay - by, cz + az - bz, col, 1, 1, false);
                vtx(v, m, cx + ax + bx, cy + ay + by, cz + az + bz, col, 1, 0, false);
                vtx(v, m, cx + ax + bx, cy + ay + by, cz + az + bz, col, 1, 0, false);
                vtx(v, m, cx + ax - bx, cy + ay - by, cz + az - bz, col, 1, 1, false);
                vtx(v, m, cx - ax - bx, cy - ay - by, cz - az - bz, col, 0, 1, false);
                vtx(v, m, cx - ax + bx, cy - ay + by, cz - az + bz, col, 0, 0, false);
            }
            if (vcp instanceof VertexConsumerProvider.Immediate imm) imm.draw(layer);
            else debugVcp = vcp.getClass().getSimpleName();
        }
    }

    private static void vtx(VertexConsumer v, Matrix4f m, float x, float y, float z, int col, float u, float vv, boolean entity) {
        if (entity) v.vertex(m, x, y, z).color(col).texture(u, vv).overlay(655360).light(LIGHT).normal(0f, 1f, 0f);
        else v.vertex(m, x, y, z).color(col).texture(u, vv).light(LIGHT);
    }
}
