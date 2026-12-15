package pl.holovis;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Target Effect: efekt świetlny wokół gracza, którego bijesz. Rysowany miękkimi "duszkami" światła
 * (tekstura poświaty) z mieszaniem addytywnym: światło się sumuje i naprawdę świeci, bez twardych krawędzi.
 * Style: Pierścień, Okrąg pod nogami, Duszki, Aura. Ustawienia: kolory (gradient), szybkość, rozmiar,
 * liczba duszków, długość smugi, jasność.
 */
public final class TargetEsp {
    private TargetEsp() {}

    private static final Identifier GLOW = Identifier.of("holovis", "textures/misc/glow.png");
    private static final Identifier STREAK = Identifier.of("holovis", "textures/misc/streak.png");

    // kierunki "w prawo" i "w górę" kamery (billboardy zawsze zwrócone do gracza)
    private static final Vector3f R = new Vector3f(), U = new Vector3f();

    /** Kolor przemnożony przez jasność (mieszanie addytywne ignoruje kanał alfa). */
    private static int add(int rgb, float a) {
        a = MathHelper.clamp(a, 0f, 1f);
        int r = (int) (((rgb >> 16) & 255) * a), g = (int) (((rgb >> 8) & 255) * a), b = (int) ((rgb & 255) * a);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Miękki świecący punkt (kwadrat zwrócony do kamery). */
    private static void sprite(VertexConsumer vc, Matrix4f m, float x, float y, float z, float s, int col) {
        float rx = R.x * s, ry = R.y * s, rz = R.z * s, ux = U.x * s, uy = U.y * s, uz = U.z * s;
        float x1 = x - rx - ux, y1 = y - ry - uy, z1 = z - rz - uz;
        float x2 = x + rx - ux, y2 = y + ry - uy, z2 = z + rz - uz;
        float x3 = x + rx + ux, y3 = y + ry + uy, z3 = z + rz + uz;
        float x4 = x - rx + ux, y4 = y - ry + uy, z4 = z - rz + uz;
        WorldFx.vtx(vc, m, x1, y1, z1, col, 0f, 1f); WorldFx.vtx(vc, m, x2, y2, z2, col, 1f, 1f);
        WorldFx.vtx(vc, m, x3, y3, z3, col, 1f, 0f); WorldFx.vtx(vc, m, x4, y4, z4, col, 0f, 0f);
        WorldFx.vtx(vc, m, x4, y4, z4, col, 0f, 0f); WorldFx.vtx(vc, m, x3, y3, z3, col, 1f, 0f);
        WorldFx.vtx(vc, m, x2, y2, z2, col, 1f, 1f); WorldFx.vtx(vc, m, x1, y1, z1, col, 0f, 1f);
    }

    /** Pionowa świetlista smuga (aura): szerokość wzdłuż "prawo" kamery, wysokość w pionie świata. */
    private static void streak(VertexConsumer vc, Matrix4f m, float x, float y0, float z, float hw, float h, int col) {
        float rx = R.x * hw, rz = R.z * hw;
        float l = (float) Math.sqrt(R.x * R.x + R.z * R.z);
        if (l > 1e-3f) { rx = R.x / l * hw; rz = R.z / l * hw; }
        float y1 = y0 + h;
        WorldFx.vtx(vc, m, x - rx, y0, z - rz, col, 0f, 1f); WorldFx.vtx(vc, m, x + rx, y0, z + rz, col, 1f, 1f);
        WorldFx.vtx(vc, m, x + rx, y1, z + rz, col, 1f, 0f); WorldFx.vtx(vc, m, x - rx, y1, z - rz, col, 0f, 0f);
        WorldFx.vtx(vc, m, x - rx, y1, z - rz, col, 0f, 0f); WorldFx.vtx(vc, m, x + rx, y1, z + rz, col, 1f, 0f);
        WorldFx.vtx(vc, m, x + rx, y0, z + rz, col, 1f, 1f); WorldFx.vtx(vc, m, x - rx, y0, z - rz, col, 0f, 1f);
    }

    public static void render(WorldRenderContext ctx) {
        HoloConfig cfg = HoloConfig.get();
        if (!cfg.targetEsp) return;
        LivingEntity t = TargetHud.currentTarget();
        // podgląd: efekt na sobie (widoczny z widoku F5), żeby dobrać styl bez walki
        if (t == null && cfg.espPreview && net.minecraft.client.MinecraftClient.getInstance().player != null
                && !net.minecraft.client.MinecraftClient.getInstance().options.getPerspective().isFirstPerson())
            t = net.minecraft.client.MinecraftClient.getInstance().player;
        if (t == null || ctx.camera() == null) return;
        MatrixStack ms = ctx.matrixStack();
        VertexConsumerProvider vcp = ctx.consumers();
        if (ms == null || vcp == null) return;

        Quaternionf q = ctx.camera().getRotation();
        R.set(1f, 0f, 0f).rotate(q);
        U.set(0f, 1f, 0f).rotate(q);

        Vec3d cam = ctx.camera().getPos();
        float td = ctx.tickCounter().getTickDelta(false);
        Vec3d lp = t.getLerpedPos(td);
        float speed = MathHelper.clamp(cfg.espSpeed, 0.1f, 4f);
        double time = Util.getMeasuringTimeMs() / 1000.0 * speed;
        int c1 = cfg.espColor.rgb();
        int c2 = cfg.espGradient ? cfg.espColor2.rgb() : c1;
        float size = MathHelper.clamp(cfg.espSize, 0.3f, 3f);
        float glow = MathHelper.clamp(cfg.espGlow, 0.1f, 1.5f);
        float h = t.getHeight(), w = Math.max(0.5f, t.getWidth());

        ms.push();
        ms.translate((float) (lp.x - cam.x), (float) (lp.y - cam.y), (float) (lp.z - cam.z));
        Matrix4f m = ms.peek().getPositionMatrix();

        RenderLayer glowLayer = RenderLayer.getEyes(GLOW);
        VertexConsumer vc = vcp.getBuffer(glowLayer);
        switch (cfg.espStyle) {
            case 2 -> wisps(vc, m, cfg, time, h, w, c1, c2, size, glow, speed);
            case 1 -> ground(vc, m, time, w, c1, c2, size, glow);
            case 3 -> {
                aura(vcp, m, time, h, w, c1, c2, size, glow);
                vc = vcp.getBuffer(glowLayer);
            }
            default -> ring(vc, m, time, h, w, c1, c2, size, glow);
        }
        ms.pop();
        if (vcp instanceof VertexConsumerProvider.Immediate imm) {
            imm.draw(glowLayer);
            imm.draw(RenderLayer.getEyes(STREAK));
        }
    }

    /** Duszki: świetliste kule krążące po spirali wokół całego celu, z długą miękką smugą. */
    private static void wisps(VertexConsumer vc, Matrix4f m, HoloConfig cfg, double time, float h, float w,
                              int c1, int c2, float size, float glow, float speed) {
        int n = MathHelper.clamp(cfg.espCount, 1, 4);
        float rad = w * 0.5f + 0.5f;
        int trail = Math.max(4, Math.round(24 * MathHelper.clamp(cfg.espTrailLen, 0.2f, 2.5f)));
        double stepT = 0.028;
        for (int o = 0; o < n; o++) {
            double off = o * Math.PI * 2 / n;
            int col = n == 1 ? c1 : Gfx.mix(c1, c2, o / (float) (n - 1));
            for (int k = trail; k >= 0; k--) {
                double tt = time - k * stepT;
                float ang = (float) (tt * 3.0 + off);
                float up = (float) (0.5 + 0.5 * Math.sin(tt * 1.6 + off * 1.3));
                float x = MathHelper.cos(ang) * rad, z = MathHelper.sin(ang) * rad;
                float y = 0.15f + up * Math.max(0.2f, h - 0.25f);
                float f = k / (float) trail;                    // 0 = głowa, 1 = koniec smugi
                if (k == 0) {
                    sprite(vc, m, x, y, z, 0.6f * size, add(col, 0.75f * glow));
                    sprite(vc, m, x, y, z, 0.26f * size, add(Gfx.mix(col, 0xFFFFFF, 0.45f), 1.2f * glow));
                    sprite(vc, m, x, y, z, 0.1f * size, add(0xFFFFFF, 1.3f * glow));
                } else {
                    float fade = (float) Math.pow(1f - f, 1.4);
                    int tc = cfg.espGradient ? Gfx.mix(col, c2 == col ? c1 : c2, f) : col;
                    sprite(vc, m, x, y, z, (0.07f + 0.24f * (1f - f)) * size, add(Gfx.mix(tc, 0xFFFFFF, 0.2f * (1f - f)), 0.95f * fade * glow));
                }
            }
        }
    }

    /** Pierścień: świetlny okrąg płynący w górę i w dół wokół celu, z delikatnym echem. */
    private static void ring(VertexConsumer vc, Matrix4f m, double time, float h, float w,
                             int c1, int c2, float size, float glow) {
        float r = w * 0.5f + 0.35f;
        final int N = 36;
        for (int echo = 3; echo >= 0; echo--) {
            double p = time * 0.6 - echo * 0.035;
            float y = (float) (0.5 + 0.5 * Math.sin(p * Math.PI * 2)) * (h - 0.1f) + 0.05f;
            float a = echo == 0 ? 1f : 0.45f / echo;
            for (int i = 0; i < N; i++) {
                float ang = (float) (i * Math.PI * 2 / N + time * 0.8);
                int col = Gfx.mix(c1, c2, 0.5f + 0.5f * MathHelper.sin(ang));
                float s = (echo == 0 ? 0.16f : 0.12f) * size;
                sprite(vc, m, MathHelper.cos(ang) * r, y, MathHelper.sin(ang) * r, s, add(Gfx.mix(col, 0xFFFFFF, echo == 0 ? 0.25f : 0f), 0.95f * a * glow));
            }
        }
    }

    /** Okrąg pod nogami: świecący pierścień na ziemi, który delikatnie pulsuje, z wirującymi iskrami. */
    private static void ground(VertexConsumer vc, Matrix4f m, double time, float w,
                               int c1, int c2, float size, float glow) {
        float pulse = (float) (0.5 + 0.5 * Math.sin(time * 2.6));
        float r = w * 0.5f + 0.45f + 0.08f * pulse;
        final int N = 44;
        for (int i = 0; i < N; i++) {
            float ang = (float) (i * Math.PI * 2 / N);
            int col = Gfx.mix(c1, c2, 0.5f + 0.5f * MathHelper.sin(ang + (float) time));
            sprite(vc, m, MathHelper.cos(ang) * r, 0.1f, MathHelper.sin(ang) * r, 0.16f * size, add(Gfx.mix(col, 0xFFFFFF, 0.2f), 0.95f * glow));
        }
        for (int i = 0; i < 6; i++) {
            float ang = (float) (time * 1.8 + i * Math.PI / 3);
            sprite(vc, m, MathHelper.cos(ang) * r, 0.14f, MathHelper.sin(ang) * r, 0.26f * size, add(Gfx.mix(c1, 0xFFFFFF, 0.5f), 1.2f * glow));
        }
    }

    /** Aura: miękkie pionowe smugi światła krążące wokół celu. */
    private static void aura(VertexConsumerProvider vcp, Matrix4f m, double time, float h, float w,
                             int c1, int c2, float size, float glow) {
        VertexConsumer vc = vcp.getBuffer(RenderLayer.getEyes(STREAK));
        float r = w * 0.5f + 0.25f;
        final int N = 10;
        for (int i = 0; i < N; i++) {
            float ang = (float) (i * Math.PI * 2 / N + time * 0.9);
            float flick = (float) (0.6 + 0.4 * Math.sin(time * 3.1 + i * 1.7));
            int col = Gfx.mix(c1, c2, i / (float) (N - 1));
            float hh = (h + 0.5f) * (0.75f + 0.25f * flick);
            streak(vc, m, MathHelper.cos(ang) * r, -0.05f, MathHelper.sin(ang) * r, 0.22f * size, hh, add(Gfx.mix(col, 0xFFFFFF, 0.2f), 0.9f * flick * glow));
        }
    }
}
