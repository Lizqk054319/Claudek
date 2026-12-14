package pl.holovis;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.Window;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GLCapabilities;

/**
 * Efekty pełnoekranowe na własnym shaderze (czyste OpenGL, bez mixinów w potoku renderowania):
 *  - Bloom: jasne miejsca (słońce, lawa, pochodnie, glowstone) delikatnie świecą,
 *  - Atmosfera: mgła powietrzna w oddali (z bufora głębi) w kolorze mgły gry + kolory pory dnia,
 *  - Obraz: winieta i wyostrzenie,
 *  - Motion Blur, Color Saturation (korekcja kolorów), rozmycie tła menu.
 * Przed każdym przejściem zapisujemy stan OpenGL, a po nim go przywracamy, żeby nie psuć renderowania gry.
 * Gdy coś się nie uda (np. shader się nie skompiluje), efekty się wyłączają zamiast wysypać grę.
 * Przy aktywnym shaderpacku Iris efekty świata są pomijane (shaderpack robi własne).
 */
public final class PostFx {
    private PostFx() {}

    private static final String VS = """
            #version 150
            out vec2 uv;
            void main() {
                vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
                uv = p;
                gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
            }
            """;

    private static final String FS = """
            #version 150
            uniform sampler2D uTex;
            uniform sampler2D uPrev;
            uniform sampler2D uDepth;
            uniform int uMode;      // 0 mieszanie z poprz. klatką, 1 rozmycie, 2 kopia, 3 kolory, 4 jasne miejsca, 5 złożenie
            uniform int uFlags;     // dla 5: 1 mgła, 2 bloom, 4 kolory
            uniform float uMix;
            uniform vec2 uStep;
            uniform vec4 uGrade;    // nasycenie, kontrast, jasność, ciepło
            uniform vec4 uProj;     // m22, m32, początek mgły, koniec mgły (bloki)
            uniform vec4 uHaze;     // kolor mgły rgb, siła
            uniform vec4 uFx;       // moc bloomu, winieta, wyostrzenie, -
            in vec2 uv;
            out vec4 frag;

            vec3 grade(vec3 c) {
                c = (c - 0.5) * uGrade.y + 0.5;
                c += uGrade.z;
                float l = dot(c, vec3(0.299, 0.587, 0.114));
                c = mix(vec3(l), c, uGrade.x);
                c *= vec3(1.0 + uGrade.w * 0.12, 1.0 + uGrade.w * 0.02, 1.0 - uGrade.w * 0.12);
                return clamp(c, 0.0, 1.0);
            }

            float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }

            void main() {
                if (uMode == 0) {
                    vec3 c = texture(uTex, uv).rgb;
                    vec3 p = texture(uPrev, uv).rgb;
                    frag = vec4(mix(c, p, uMix), 1.0);
                } else if (uMode == 1) {
                    vec3 c = texture(uTex, uv).rgb * 0.2270270270;
                    c += (texture(uTex, uv + uStep).rgb + texture(uTex, uv - uStep).rgb) * 0.1945945946;
                    c += (texture(uTex, uv + uStep * 2.0).rgb + texture(uTex, uv - uStep * 2.0).rgb) * 0.1216216216;
                    c += (texture(uTex, uv + uStep * 3.0).rgb + texture(uTex, uv - uStep * 3.0).rgb) * 0.0540540541;
                    c += (texture(uTex, uv + uStep * 4.0).rgb + texture(uTex, uv - uStep * 4.0).rgb) * 0.0162162162;
                    frag = vec4(c, 1.0);
                } else if (uMode == 2) {
                    frag = vec4(texture(uTex, uv).rgb, 1.0);
                } else if (uMode == 3) {
                    frag = vec4(grade(texture(uTex, uv).rgb), 1.0);
                } else if (uMode == 4) {
                    // jasne miejsca: 4 próbki (stabilny obraz bez migotania) + miękki próg
                    vec3 c = texture(uTex, uv + vec2(uStep.x, uStep.y)).rgb + texture(uTex, uv + vec2(-uStep.x, uStep.y)).rgb
                           + texture(uTex, uv + vec2(uStep.x, -uStep.y)).rgb + texture(uTex, uv - uStep).rgb;
                    c *= 0.25;
                    float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
                    float mx = max(c.r, max(c.g, c.b)), mn = min(c.r, min(c.g, c.b));
                    float sat = (mx - mn) / max(mx, 0.0001);
                    float knee = 0.12;
                    float s = clamp(l - uMix + knee, 0.0, 2.0 * knee);
                    s = s * s / (4.0 * knee + 0.0001);
                    float w = max(s, l - uMix) / max(l, 0.0001);
                    w *= 0.55 + 0.45 * sat;   // ciepłe, nasycone światła (lawa, pochodnie) mocniej niż biały śnieg
                    frag = vec4(c * w, 1.0);
                } else {
                    vec3 c = texture(uTex, uv).rgb;
                    if (uFx.z > 0.001) {
                        vec3 n = texture(uTex, uv + vec2(uStep.x, 0.0)).rgb + texture(uTex, uv - vec2(uStep.x, 0.0)).rgb
                               + texture(uTex, uv + vec2(0.0, uStep.y)).rgb + texture(uTex, uv - vec2(0.0, uStep.y)).rgb;
                        c = clamp(c + (c - n * 0.25) * uFx.z, 0.0, 1.0);
                    }
                    if ((uFlags & 1) != 0) {
                        float d = texture(uDepth, uv).r;
                        if (d < 0.99999) {
                            float dist = uProj.y / ((d * 2.0 - 1.0) + uProj.x);
                            float t = clamp((dist - uProj.z) / max(uProj.w - uProj.z, 1.0), 0.0, 1.0);
                            float f = (1.0 - exp(-2.4 * t)) / (1.0 - exp(-2.4));
                            c = mix(c, uHaze.rgb, f * uHaze.a);
                        }
                    }
                    if ((uFlags & 4) != 0) c = grade(c);
                    if ((uFlags & 2) != 0) {
                        vec3 b = clamp(texture(uPrev, uv).rgb * uFx.x, 0.0, 1.0);
                        c = 1.0 - (1.0 - c) * (1.0 - b);
                    }
                    if (uFx.y > 0.001) {
                        vec2 q = (uv - 0.5) * vec2(1.0, 0.82);
                        float r = length(q) * 1.414;
                        c *= 1.0 - uFx.y * smoothstep(0.42, 1.05, r);
                    }
                    c += (hash(uv * 1013.7) - 0.5) / 255.0;   // lekki dithering: brak "pasków" w gradientach nieba
                    frag = vec4(c, 1.0);
                }
            }
            """;

    private static boolean inited, failed, depthFailed;
    private static int prog, vao;
    private static int uTex, uPrev, uDepth, uMode, uFlags, uMix, uStep, uGrade, uProj, uHaze, uFx;

    // pełna rozdzielczość: kopia klatki, złożony obraz, dwie tekstury na wynik (ping-pong dla motion blura)
    private static int fw, fh;
    private static int curTex, compTex, compFbo;
    private static final int[] resTex = new int[2], resFbo = new int[2];
    private static int rd;
    private static boolean havePrev;
    private static long lastNs = System.nanoTime();

    // bloom: 1/2 (zmniejszenie) i 1/4 rozdzielczości (jasne miejsca + rozmycie)
    private static int hw, hh, halfTex, halfFbo, qw, qh;
    private static final int[] bloomTex = new int[2], bloomFbo = new int[2];

    // 1/4 rozdzielczości: rozmycie tła menu
    private static int bw, bh;
    private static final int[] blurTex = new int[2], blurFbo = new int[2];

    // zapisany stan OpenGL
    private static int sDraw, sRead, sProg, sVao, sActive, sTex0, sTex1, sTex2;
    private static final int[] sVp = new int[4];
    private static boolean sBlend, sDepth, sCull, sScissor;

    private static void save() {
        sDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        sRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        sProg = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        sVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        sActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        sTex0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        sTex1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        sTex2 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL13.glActiveTexture(sActive);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, sVp);
        sBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        sDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        sCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        sScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
    }

    private static void restore() {
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, sDraw);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, sRead);
        GL20.glUseProgram(sProg);
        GL30.glBindVertexArray(sVao);
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sTex2);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sTex1);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sTex0);
        GL13.glActiveTexture(sActive);
        GL11.glViewport(sVp[0], sVp[1], sVp[2], sVp[3]);
        setCap(GL11.GL_BLEND, sBlend);
        setCap(GL11.GL_DEPTH_TEST, sDepth);
        setCap(GL11.GL_CULL_FACE, sCull);
        setCap(GL11.GL_SCISSOR_TEST, sScissor);
    }

    private static void setCap(int cap, boolean on) {
        if (on) GL11.glEnable(cap); else GL11.glDisable(cap);
    }

    private static int compile(int type, String src) {
        int s = GL20.glCreateShader(type);
        GL20.glShaderSource(s, src);
        GL20.glCompileShader(s);
        if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == 0)
            throw new IllegalStateException("shader: " + GL20.glGetShaderInfoLog(s, 2048));
        return s;
    }

    private static void init() {
        if (inited) return;
        inited = true;
        try {
            int vs = compile(GL20.GL_VERTEX_SHADER, VS), fs = compile(GL20.GL_FRAGMENT_SHADER, FS);
            prog = GL20.glCreateProgram();
            GL20.glAttachShader(prog, vs);
            GL20.glAttachShader(prog, fs);
            GL20.glLinkProgram(prog);
            if (GL20.glGetProgrami(prog, GL20.GL_LINK_STATUS) == 0)
                throw new IllegalStateException("link: " + GL20.glGetProgramInfoLog(prog, 2048));
            GL20.glDeleteShader(vs);
            GL20.glDeleteShader(fs);
            uTex = GL20.glGetUniformLocation(prog, "uTex");
            uPrev = GL20.glGetUniformLocation(prog, "uPrev");
            uDepth = GL20.glGetUniformLocation(prog, "uDepth");
            uMode = GL20.glGetUniformLocation(prog, "uMode");
            uFlags = GL20.glGetUniformLocation(prog, "uFlags");
            uMix = GL20.glGetUniformLocation(prog, "uMix");
            uStep = GL20.glGetUniformLocation(prog, "uStep");
            uGrade = GL20.glGetUniformLocation(prog, "uGrade");
            uProj = GL20.glGetUniformLocation(prog, "uProj");
            uHaze = GL20.glGetUniformLocation(prog, "uHaze");
            uFx = GL20.glGetUniformLocation(prog, "uFx");
            vao = GL30.glGenVertexArrays();
            GL20.glUseProgram(prog);
            GL20.glUniform1i(uTex, 0);
            GL20.glUniform1i(uPrev, 1);
            GL20.glUniform1i(uDepth, 2);
        } catch (Throwable t) {
            failed = true;
            System.err.println("[KosaVisuals] PostFx wyłączony: " + t);
        }
    }

    private static int newTexture(int w, int h, int internalFormat) {
        int t = GL11.glGenTextures();
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, t);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFormat, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
        return t;
    }

    private static int newFbo(int tex) {
        int f = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, f);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, tex, 0);
        if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE)
            throw new IllegalStateException("framebuffer incomplete");
        return f;
    }

    private static void del(int tex, int fbo) {
        if (tex != 0) GL11.glDeleteTextures(tex);
        if (fbo != 0) GL30.glDeleteFramebuffers(fbo);
    }

    private static void freeFull() {
        del(curTex, 0);
        del(compTex, compFbo);
        del(halfTex, halfFbo);
        for (int i = 0; i < 2; i++) {
            del(resTex[i], resFbo[i]);
            del(bloomTex[i], bloomFbo[i]);
            resTex[i] = resFbo[i] = bloomTex[i] = bloomFbo[i] = 0;
        }
        curTex = compTex = compFbo = halfTex = halfFbo = 0;
    }

    /** Tekstury pełnej rozdzielczości; tworzone od nowa tylko przy zmianie rozmiaru okna. */
    private static void ensureFull(int w, int h) {
        if (curTex != 0 && w == fw && h == fh) return;
        freeFull();
        fw = w;
        fh = h;
        curTex = newTexture(w, h, GL11.GL_RGBA8);
        compTex = newTexture(w, h, GL11.GL_RGBA8);
        compFbo = newFbo(compTex);
        for (int i = 0; i < 2; i++) {
            // wynik motion blura w 16-bitowych floatach: bez tego przy setkach FPS obraz się "przykleja" i migocze
            resTex[i] = newTexture(w, h, GL30.GL_RGBA16F);
            resFbo[i] = newFbo(resTex[i]);
        }
        hw = Math.max(2, w / 2);
        hh = Math.max(2, h / 2);
        qw = Math.max(2, w / 4);
        qh = Math.max(2, h / 4);
        halfTex = newTexture(hw, hh, GL11.GL_RGBA8);
        halfFbo = newFbo(halfTex);
        for (int i = 0; i < 2; i++) {
            bloomTex[i] = newTexture(qw, qh, GL30.GL_RGBA16F);
            bloomFbo[i] = newFbo(bloomTex[i]);
        }
        havePrev = false;
        rd = 0;
    }

    private static void ensureBlur(int w, int h) {
        if (blurTex[0] != 0 && w == bw && h == bh) return;
        for (int i = 0; i < 2; i++) del(blurTex[i], blurFbo[i]);
        bw = w;
        bh = h;
        for (int i = 0; i < 2; i++) {
            blurTex[i] = newTexture(w, h, GL11.GL_RGBA8);
            blurFbo[i] = newFbo(blurTex[i]);
        }
    }

    /** Rysuje pełnoekranowy trójkąt wybranym trybem shadera do aktualnego celu. */
    private static void pass(int mode, int tex0, int tex1, int w, int h) {
        GL11.glViewport(0, 0, w, h);
        GL20.glUniform1i(uMode, mode);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex1);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex0);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
    }

    private static void prepare() {
        GL20.glUseProgram(prog);
        GL30.glBindVertexArray(vao);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }

    // ------------------------------------------------------------------ Iris (shaderpacki)

    private static long irisCheck;
    private static boolean irisOn;

    /** true, gdy Iris ma włączony shaderpack: wtedy nasze efekty świata się nie nakładają. */
    public static boolean shaderPackActive() {
        long now = System.currentTimeMillis();
        if (now - irisCheck < 1000) return irisOn;
        irisCheck = now;
        irisOn = false;
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object inst = api.getMethod("getInstance").invoke(null);
            irisOn = (Boolean) api.getMethod("isShaderPackInUse").invoke(inst);
        } catch (Throwable ignored) {}
        return irisOn;
    }

    // ------------------------------------------------------------------ pomiar czasu GPU

    private static int[] qStart, qEnd;
    private static boolean[] qBusy;
    private static int qIdx;
    private static boolean timerOk, timerChecked;
    private static volatile float gpuMs = -1f;
    private static volatile long gpuStamp;

    /** Średni czas GPU efektów KosaVisuals w ms (albo -1, gdy brak pomiaru / karta go nie obsługuje). */
    public static float gpuMs() { return System.currentTimeMillis() - gpuStamp > 1500 ? -1f : gpuMs; }

    private static void timerBegin() {
        if (!timerChecked) {
            timerChecked = true;
            try {
                GLCapabilities caps = GL.getCapabilities();
                timerOk = caps.OpenGL33 || caps.GL_ARB_timer_query;
                if (timerOk) {
                    qStart = new int[4]; qEnd = new int[4]; qBusy = new boolean[4];
                    for (int i = 0; i < 4; i++) { qStart[i] = GL15.glGenQueries(); qEnd[i] = GL15.glGenQueries(); }
                }
            } catch (Throwable t) { timerOk = false; }
        }
        if (!timerOk) return;
        // odczyt gotowych pomiarów z poprzednich klatek (bez czekania na GPU)
        for (int i = 0; i < 4; i++) {
            if (!qBusy[i]) continue;
            if (GL15.glGetQueryObjecti(qEnd[i], GL15.GL_QUERY_RESULT_AVAILABLE) == 0) continue;
            long a = GL33.glGetQueryObjecti64(qStart[i], GL15.GL_QUERY_RESULT);
            long b = GL33.glGetQueryObjecti64(qEnd[i], GL15.GL_QUERY_RESULT);
            qBusy[i] = false;
            float ms = (b - a) / 1_000_000f;
            if (ms >= 0f && ms < 100f) {
                gpuMs = gpuMs < 0f ? ms : gpuMs * 0.9f + ms * 0.1f;
                gpuStamp = System.currentTimeMillis();
            }
        }
        qIdx = (qIdx + 1) & 3;
        if (qBusy[qIdx]) { qIdx = -1; return; }
        GL33.glQueryCounter(qStart[qIdx], GL33.GL_TIMESTAMP);
    }

    private static void timerEnd() {
        if (!timerOk || qIdx < 0) return;
        GL33.glQueryCounter(qEnd[qIdx], GL33.GL_TIMESTAMP);
        qBusy[qIdx] = true;
    }

    // ------------------------------------------------------------------ parametry jakości

    private static final int[] BLOOM_ITERS = {2, 3, 4, 5};

    private static int quality() { return MathHelper.clamp(HoloConfig.get().gfxQuality, 0, 3); }

    // ------------------------------------------------------------------ efekty świata

    /** Przed rysowaniem entity: korekcja kolorów tylko terenu (gdy "Na mobach" jest wyłączone). */
    public static void onBeforeEntities(WorldRenderContext ctx) {
        HoloConfig cfg = HoloConfig.get();
        if (!cfg.colorGrade || cfg.cgEntities || failed || shaderPackActive()) return;
        Window win = MinecraftClient.getInstance().getWindow();
        if (win == null) return;
        int w = win.getFramebufferWidth(), h = win.getFramebufferHeight();
        if (w < 2 || h < 2) return;
        save();
        try {
            init();
            if (failed) return;
            ensureFull(w, h);
            prepare();
            int target = sDraw;
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, target);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, curTex);
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target);
            GL20.glUniform4f(uGrade, cfg.cgSat, cfg.cgContrast, cfg.cgBright, cfg.cgWarm);
            pass(3, curTex, curTex, w, h);
        } catch (Throwable t) {
            failed = true;
            System.err.println("[KosaVisuals] PostFx (kolory terenu) wyłączony: " + t);
        } finally {
            restore();
        }
    }

    /** Parametry pory dnia i mgły, liczone raz na klatkę. */
    private static final class Env {
        boolean haze, tod;
        float hazeR, hazeG, hazeB, hazeA, start, end, m22, m32;
        float sat = 1f, contrast = 1f, bright = 0f, warm = 0f;
    }

    private static final Env ENV = new Env();

    private static float smooth(float e0, float e1, float x) {
        float t = MathHelper.clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private static Env env(WorldRenderContext ctx, HoloConfig cfg) {
        Env e = ENV;
        e.haze = false;
        e.tod = false;
        e.sat = 1f; e.contrast = 1f; e.bright = 0f; e.warm = 0f;
        if (cfg.colorGrade && cfg.cgEntities) { e.sat = cfg.cgSat; e.contrast = cfg.cgContrast; e.bright = cfg.cgBright; e.warm = cfg.cgWarm; }
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientWorld w = mc.world;
        if (!cfg.atmosphere || w == null || mc.player == null) return e;
        if (mc.player.isSubmergedInWater() || mc.player.isInLava()) return e;
        if (mc.player.hasStatusEffect(StatusEffects.BLINDNESS) || mc.player.hasStatusEffect(StatusEffects.DARKNESS)) return e;

        float td = ctx.tickCounter().getTickDelta(false);
        boolean overworld = w.getRegistryKey() == World.OVERWORLD;
        float rain = w.getRainGradient(td);
        float sunH = MathHelper.cos(w.getSkyAngle(td) * (float) Math.PI * 2f);   // 1 południe, 0 wschód/zachód, -1 północ
        float day = smooth(-0.18f, 0.22f, sunH);
        float night = 1f - day;
        float golden = overworld ? (float) Math.exp(-((sunH - 0.03f) * (sunH - 0.03f)) / 0.02f) * (1f - rain) : 0f;

        // kolory pory dnia (tylko Overworld): złota godzina cieplej i żywiej, noc chłodniej i spokojniej
        if (cfg.todColors && overworld) {
            float s = MathHelper.clamp(cfg.todStrength, 0f, 1f);
            e.warm += s * (golden * 0.95f - night * 0.6f);
            e.sat *= 1f + s * (golden * 0.16f - night * 0.22f - rain * 0.12f);
            e.contrast *= 1f + s * (golden * 0.05f + night * 0.03f);
            e.bright += s * (-night * 0.015f);
            e.tod = true;
        }

        // mgła powietrzna: kolor mgły gry, ocieplony o złotej godzinie
        float k = MathHelper.clamp(cfg.hazeStrength, 0f, 1f);
        if (k > 0.01f) {
            Matrix4f p = ctx.projectionMatrix();
            if (p != null) {
                float r = SkyHelper.fogR, g = SkyHelper.fogG, b = SkyHelper.fogB;
                float gt = golden * 0.35f * (cfg.todColors ? 1f : 0f);
                e.hazeR = r + (1.0f - r) * gt;
                e.hazeG = g + (0.70f - g) * gt;
                e.hazeB = b + (0.48f - b) * gt;
                int view = mc.options.getClampedViewDistance() * 16;
                e.start = Math.max(12f, view * 0.12f);
                e.end = Math.max(e.start + 16f, view * 0.92f);
                e.hazeA = k * 0.72f * (overworld ? 1f : 0.5f) * (1f + 0.35f * rain);
                e.m22 = p.m22();
                e.m32 = p.m32();
                e.haze = SkyHelper.fogSet;
            }
        }
        return e;
    }

    /** Koniec renderu świata: Bloom, Atmosfera, Obraz, korekcja kolorów i Motion Blur. */
    public static void onWorldEnd(WorldRenderContext ctx) {
        HoloConfig cfg = HoloConfig.get();
        long now = System.nanoTime();
        frameDt = MathHelper.clamp((now - lastNs) / 1_000_000_000f, 0.001f, 0.1f);
        lastNs = now;
        boolean mb = cfg.motionBlur && cfg.motionBlurAmount > 0.01f;
        if (!mb) havePrev = false;
        if (failed || shaderPackActive()) return;

        Env e = env(ctx, cfg);
        boolean bloom = cfg.bloom && cfg.bloomIntensity > 0.01f;
        boolean haze = e.haze && !depthFailed;
        boolean grade = e.tod || (cfg.colorGrade && cfg.cgEntities);
        float vig = cfg.imageFx ? MathHelper.clamp(cfg.vignette, 0f, 1f) * 0.6f : 0f;
        float sharp = cfg.imageFx ? MathHelper.clamp(cfg.sharpen, 0f, 1f) * 0.9f : 0f;
        boolean composite = bloom || haze || grade || vig > 0.001f || sharp > 0.001f;
        if (!mb && !composite) return;

        Window win = MinecraftClient.getInstance().getWindow();
        if (win == null) return;
        int w = win.getFramebufferWidth(), h = win.getFramebufferHeight();
        if (w < 8 || h < 8) return;

        save();
        try {
            init();
            if (failed) return;
            timerBegin();
            ensureFull(w, h);
            prepare();
            int target = sDraw;

            // 1) kopia aktualnej klatki
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, target);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, curTex);
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
            int src = curTex;

            if (composite) {
                // 2) bloom: 1/2 -> jasne miejsca na 1/4 -> rozmycie (liczba przejść zależy od jakości)
                if (bloom) {
                    GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, target);
                    GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, halfFbo);
                    GL30.glBlitFramebuffer(0, 0, w, h, 0, 0, hw, hh, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
                    GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, bloomFbo[0]);
                    GL20.glUniform1f(uMix, MathHelper.clamp(cfg.bloomThreshold, 0.4f, 0.98f));
                    GL20.glUniform2f(uStep, 1f / hw, 1f / hh);
                    pass(4, halfTex, halfTex, qw, qh);
                    int iters = BLOOM_ITERS[quality()];
                    for (int i = 0; i < iters; i++) {
                        float st = 1f + i * 0.75f;
                        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, bloomFbo[1]);
                        GL20.glUniform2f(uStep, st / qw, 0f);
                        pass(1, bloomTex[0], bloomTex[0], qw, qh);
                        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, bloomFbo[0]);
                        GL20.glUniform2f(uStep, 0f, st / qh);
                        pass(1, bloomTex[1], bloomTex[1], qw, qh);
                    }
                }

                // 3) złożenie: wyostrzenie, mgła z głębi, kolory, bloom, winieta -> compTex
                int flags = 0;
                int depthTex = 0;
                if (haze) {
                    try {
                        Framebuffer fb = MinecraftClient.getInstance().getFramebuffer();
                        depthTex = fb == null ? 0 : fb.getDepthAttachment();
                        if (depthTex > 0) {
                            // głębia czytana jako zwykła tekstura (bez porównywania jak przy cieniach)
                            GL13.glActiveTexture(GL13.GL_TEXTURE2);
                            GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTex);
                            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
                            flags |= 1;
                        }
                    } catch (Throwable t) {
                        depthFailed = true;
                        depthTex = 0;
                        System.err.println("[KosaVisuals] Atmosfera: brak dostępu do głębi, mgła wyłączona: " + t);
                    }
                }
                if (bloom) flags |= 2;
                if (grade) flags |= 4;
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, compFbo);
                GL20.glUniform1i(uFlags, flags);
                GL20.glUniform2f(uStep, 1f / w, 1f / h);
                GL20.glUniform4f(uGrade, e.sat, e.contrast, e.bright, e.warm);
                GL20.glUniform4f(uProj, e.m22, e.m32, e.start, e.end);
                GL20.glUniform4f(uHaze, e.hazeR, e.hazeG, e.hazeB, e.hazeA);
                GL20.glUniform4f(uFx, MathHelper.clamp(cfg.bloomIntensity, 0f, 1f) * 1.6f, vig, sharp, 0f);
                GL13.glActiveTexture(GL13.GL_TEXTURE2);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTex);
                pass(5, curTex, bloom ? bloomTex[0] : curTex, w, h);
                GL13.glActiveTexture(GL13.GL_TEXTURE2);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
                src = compTex;
            }

            // 4) motion blur: wynik = mix(klatka, poprzedni wynik, k), niezależnie od FPS
            if (mb) {
                float amt = MathHelper.clamp(cfg.motionBlurAmount, 0f, 2f) / 2f;
                float keep = 0.78f * (float) Math.pow(amt, 0.9);
                float k = havePrev ? (float) Math.pow(keep, frameDt * 60.0) : 0f;
                int wr = 1 - rd;
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, resFbo[wr]);
                GL20.glUniform1f(uMix, k);
                pass(0, src, resTex[rd], w, h);
                rd = wr;
                havePrev = true;
                src = resTex[rd];
            }

            // 5) z powrotem do gry
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target);
            pass(2, src, src, w, h);
            timerEnd();
        } catch (Throwable t) {
            failed = true;
            System.err.println("[KosaVisuals] PostFx (świat) wyłączony: " + t);
        } finally {
            restore();
        }
    }

    private static float frameDt = 0.016f;

    // ------------------------------------------------------------------ Rozmycie klienta (tło menu)

    /**
     * Rozmywa to, co jest już narysowane w grze (świat + HUD) - wołać na początku render() własnego menu,
     * przed rysowaniem jego elementów. amount: 0..1.
     */
    public static void blurBackground(DrawContext ctx, float amount) {
        if (failed || amount < 0.01f) return;
        Window win = MinecraftClient.getInstance().getWindow();
        if (win == null) return;
        int w = win.getFramebufferWidth(), h = win.getFramebufferHeight();
        if (w < 8 || h < 8) return;
        ctx.draw();   // dokończ to, co czeka w buforze rysowania GUI

        save();
        try {
            init();
            if (failed) return;
            int aw = Math.max(2, w / 4), ah = Math.max(2, h / 4);
            ensureBlur(aw, ah);
            prepare();
            int target = sDraw;

            // zmniejszenie klatki (filtrowane) do 1/4
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, target);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, blurFbo[0]);
            GL30.glBlitFramebuffer(0, 0, w, h, 0, 0, aw, ah, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);

            float t = MathHelper.clamp(amount, 0f, 1f);
            int iters = 1 + Math.round(3f * t);
            float step = 0.6f + 1.7f * t;
            for (int i = 0; i < iters; i++) {
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, blurFbo[1]);
                GL20.glUniform2f(uStep, step / aw, 0f);
                pass(1, blurTex[0], blurTex[0], aw, ah);
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, blurFbo[0]);
                GL20.glUniform2f(uStep, 0f, step / ah);
                pass(1, blurTex[1], blurTex[1], aw, ah);
            }

            // powiększenie z powrotem na ekran
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target);
            pass(2, blurTex[0], blurTex[0], w, h);
        } catch (Throwable t) {
            failed = true;
            System.err.println("[KosaVisuals] PostFx (rozmycie) wyłączony: " + t);
        } finally {
            restore();
        }
    }
}
