package pl.holovis;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.Window;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.LightType;
import net.minecraft.world.World;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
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
 * Efekty pełnoekranowe KosaVisuals na własnym shaderze (czyste OpenGL, bez mixinów w potoku renderowania).
 *
 * Kolejność w klatce (koniec renderu świata, przed ręką i HUD):
 *  1. kopia klatki,
 *  2. Bloom: wycięcie jasnych miejsc -> łańcuch zmniejszeń (13 próbek) -> powiększenia (filtr namiotowy),
 *  3. Promienie słońca: rozmycie radialne nieba w stronę słońca (chmury i teren rzucają cień w promieniach),
 *  4. złożenie: wyostrzenie, atmosfera (mgła w oddali + mgła w dolinach + rozpraszanie światła wokół słońca),
 *     kolory pory dnia, bloom, promienie, winieta, dithering,
 *  5. Motion Blur, powrót do bufora gry.
 * Stan OpenGL jest zapisywany i przywracany. Błąd shadera wyłącza efekty zamiast wysypać grę.
 * Przy aktywnym shaderpacku Iris efekty świata są pomijane.
 */
public final class PostFx {
    private PostFx() {}

    static final String VS = """
            #version 150
            out vec2 uv;
            void main() {
                vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
                uv = p;
                gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
            }
            """;

    static final String FS = """
            #version 150
            uniform sampler2D uTex;
            uniform sampler2D uPrev;
            uniform sampler2D uDepth;
            uniform sampler2D uRays;
            uniform int uMode;      // 0 motion blur, 1 gauss, 2 kopia, 3 kolory, 4 jasne miejsca, 5 złożenie, 6 zmniejszenie, 7 powiększenie, 8 promienie
            uniform int uFlags;     // dla 5: 1 atmosfera, 2 bloom, 4 kolory, 8 promienie
            uniform int uIters;
            uniform float uMix;
            uniform vec2 uStep;
            uniform vec2 uSunUv;
            uniform vec4 uGrade;    // nasycenie, kontrast, jasność, ciepło
            uniform vec4 uProj;     // m22, m32, początek mgły, koniec mgły (bloki)
            uniform vec4 uCam;      // P00, P11, wysokość kamery nad poziomem morza, -
            uniform vec4 uHaze;     // kolor mgły rgb, siła mgły w oddali
            uniform vec4 uHeight;   // gęstość mgły w dolinach, spadek z wysokością (bloki), siła rozpraszania, -
            uniform vec4 uSun;      // kierunek światła (świat) xyz, widoczność
            uniform vec4 uSunCol;   // kolor światła rgb, -
            uniform vec4 uFx;       // moc bloomu, winieta, wyostrzenie, moc promieni
            uniform mat3 uViewInv;  // obrót widok -> świat
            in vec2 uv;
            out vec4 frag;

            const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

            vec3 grade(vec3 c) {
                c = (c - 0.5) * uGrade.y + 0.5;
                c += uGrade.z;
                float l = dot(c, vec3(0.299, 0.587, 0.114));
                c = mix(vec3(l), c, uGrade.x);
                c *= vec3(1.0 + uGrade.w * 0.12, 1.0 + uGrade.w * 0.02, 1.0 - uGrade.w * 0.12);
                return clamp(c, 0.0, 1.0);
            }

            float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }

            vec3 tap(sampler2D s, vec2 o) { return texture(s, uv + o * uStep).rgb; }

            // jasność do bloomu: kolorowe światła (lawa, pochodnie) liczą się mocniej niż biały śnieg czy chmury
            vec3 brightPart(vec3 c) {
                float mx = max(c.r, max(c.g, c.b));
                float mn = min(c.r, min(c.g, c.b));
                float sat = (mx - mn) / max(mx, 1e-4);
                // obraz gry jest w zakresie 0..1, więc próg jest miękki: pełna jasność = pełny udział
                float w = smoothstep(uMix - 0.1, 1.0, mx);
                w *= mix(0.12, 1.0, smoothstep(0.2, 0.65, sat));
                return c * w;
            }

            // niebo (brak głębi) świeci tylko przy samym słońcu/księżycu: bez mlecznej mgiełki z jasnego nieba
            float skyMask(vec2 o) {
                if ((uFlags & 16) == 0) return 1.0;
                return texture(uDepth, uv + o * uStep).r >= 0.99999 ? 0.0 : 1.0;
            }

            void main() {
                if (uMode == 0) {
                    frag = vec4(mix(texture(uTex, uv).rgb, texture(uPrev, uv).rgb, uMix), 1.0);
                } else if (uMode == 1) {
                    vec3 c = texture(uTex, uv).rgb * 0.2270270270;
                    c += (tap(uTex, vec2(1.0)) + tap(uTex, vec2(-1.0))) * 0.1945945946;
                    c += (tap(uTex, vec2(2.0)) + tap(uTex, vec2(-2.0))) * 0.1216216216;
                    c += (tap(uTex, vec2(3.0)) + tap(uTex, vec2(-3.0))) * 0.0540540541;
                    c += (tap(uTex, vec2(4.0)) + tap(uTex, vec2(-4.0))) * 0.0162162162;
                    frag = vec4(c, 1.0);
                } else if (uMode == 2) {
                    frag = vec4(texture(uTex, uv).rgb, 1.0);
                } else if (uMode == 3) {
                    frag = vec4(grade(texture(uTex, uv).rgb), 1.0);
                } else if (uMode == 4) {
                    // 4 próbki dwuliniowe (= 16 pikseli) ze średnią ważoną jasnością: brak migających pojedynczych pikseli
                    vec3 a = tap(uTex, vec2(-1.0, 1.0)), b = tap(uTex, vec2(1.0, 1.0));
                    vec3 c = tap(uTex, vec2(-1.0, -1.0)), d = tap(uTex, vec2(1.0, -1.0));
                    float wa = 1.0 / (1.0 + dot(a, LUMA)), wb = 1.0 / (1.0 + dot(b, LUMA));
                    float wc = 1.0 / (1.0 + dot(c, LUMA)), wd = 1.0 / (1.0 + dot(d, LUMA));
                    vec3 m = (a * wa + b * wb + c * wc + d * wd) / (wa + wb + wc + wd);
                    float solid = 0.25 * (skyMask(vec2(-1.0, 1.0)) + skyMask(vec2(1.0, 1.0)) + skyMask(vec2(-1.0, -1.0)) + skyMask(vec2(1.0, -1.0)));
                    float sun = smoothstep(0.93, 0.99, min(m.r, min(m.g, m.b)));
                    frag = vec4(brightPart(m) * solid + m * (1.0 - solid) * sun * 0.6, 1.0);
                } else if (uMode == 6) {
                    vec3 e = tap(uTex, vec2(0.0));
                    vec3 a = tap(uTex, vec2(-2.0, 2.0)), b = tap(uTex, vec2(0.0, 2.0)), c = tap(uTex, vec2(2.0, 2.0));
                    vec3 d = tap(uTex, vec2(-2.0, 0.0)), f = tap(uTex, vec2(2.0, 0.0));
                    vec3 g = tap(uTex, vec2(-2.0, -2.0)), h = tap(uTex, vec2(0.0, -2.0)), i = tap(uTex, vec2(2.0, -2.0));
                    vec3 j = tap(uTex, vec2(-1.0, 1.0)), k = tap(uTex, vec2(1.0, 1.0));
                    vec3 l = tap(uTex, vec2(-1.0, -1.0)), m = tap(uTex, vec2(1.0, -1.0));
                    vec3 r = e * 0.125 + (a + c + g + i) * 0.03125 + (b + d + f + h) * 0.0625 + (j + k + l + m) * 0.125;
                    frag = vec4(r, 1.0);
                } else if (uMode == 7) {
                    vec3 t = (tap(uPrev, vec2(-1.0, 1.0)) + tap(uPrev, vec2(1.0, 1.0)) + tap(uPrev, vec2(-1.0, -1.0)) + tap(uPrev, vec2(1.0, -1.0)))
                           + (tap(uPrev, vec2(0.0, 1.0)) + tap(uPrev, vec2(-1.0, 0.0)) + tap(uPrev, vec2(1.0, 0.0)) + tap(uPrev, vec2(0.0, -1.0))) * 2.0
                           + tap(uPrev, vec2(0.0)) * 4.0;
                    frag = vec4(texture(uTex, uv).rgb + t * (uMix / 16.0), 1.0);
                } else if (uMode == 8) {
                    // promienie: zbieramy jasne niebo na drodze do słońca; teren i chmury (mają głębię) przesłaniają
                    vec2 d = (uSunUv - uv) / float(uIters) * 0.92;
                    vec2 p = uv + d * hash(uv * 517.3);
                    float acc = 0.0, decay = 1.0;
                    for (int i = 0; i < uIters; i++) {
                        p += d;
                        vec2 q = clamp(p, vec2(0.001), vec2(0.999));
                        if (texture(uDepth, q).r >= 0.99999) {
                            float l = max(dot(texture(uTex, q).rgb, LUMA) - 0.3, 0.0);
                            vec2 s = (q - uSunUv) * vec2(uMix, 1.0);
                            acc += l * exp(-dot(s, s) * 14.0) * decay;
                        }
                        decay *= 0.975;
                    }
                    frag = vec4(vec3(acc * 2.4 / float(uIters)), 1.0);
                } else {
                    vec3 c = texture(uTex, uv).rgb;
                    if (uFx.z > 0.001) {
                        vec3 nr = tap(uTex, vec2(1.0, 0.0)), nl = tap(uTex, vec2(-1.0, 0.0));
                        vec3 nu = tap(uTex, vec2(0.0, 1.0)), nd = tap(uTex, vec2(0.0, -1.0));
                        vec3 sharp = c + (c - (nr + nl + nu + nd) * 0.25) * uFx.z;
                        // bez jasnych/ciemnych obwódek: wynik zostaje w zakresie sąsiadów
                        vec3 lo = min(min(c, min(nr, nl)), min(nu, nd));
                        vec3 hi = max(max(c, max(nr, nl)), max(nu, nd));
                        c = clamp(sharp, lo - 0.04, hi + 0.04);
                    }
                    if ((uFlags & 1) != 0) {
                        float dz = texture(uDepth, uv).r;
                        if (dz < 0.99999) {
                            vec2 ndc = uv * 2.0 - 1.0;
                            vec3 rv = vec3(ndc.x / uCam.x, ndc.y / uCam.y, -1.0);
                            float zl = uProj.y / ((dz * 2.0 - 1.0) + uProj.x);
                            float dist = zl * length(rv);
                            vec3 rw = normalize(uViewInv * rv);

                            // mgła w oddali (zlewanie z niebem)
                            float t = clamp((dist - uProj.z) / max(uProj.w - uProj.z, 1.0), 0.0, 1.0);
                            float f1 = pow(t, 2.0) * uHaze.a;     // bliski teren zostaje czysty, mgła narasta z odległością

                            // mgła w dolinach: gęstsza nisko, liczona analitycznie wzdłuż promienia
                            float tau = 0.0;
                            if (uHeight.x > 0.0) {
                                float H = uHeight.y;
                                float k = rw.y * dist / H;
                                float shape = abs(k) > 1e-3 ? (1.0 - exp(-k)) / k : 1.0;
                                tau = uHeight.x * exp(-clamp(uCam.z, -8.0, 200.0) / H) * dist * shape * smoothstep(16.0, 64.0, dist);
                            }
                            float f = 1.0 - (1.0 - f1) * exp(-tau);

                            // rozpraszanie: mgła w stronę słońca świeci jego kolorem (złota godzina!)
                            float mu = dot(rw, uSun.xyz);
                            float g = 0.72;
                            float phase = (1.0 - g * g) / pow(1.0 + g * g - 2.0 * g * mu, 1.5);
                            vec3 fogC = uHaze.rgb + uSunCol.rgb * (phase * 0.032 * uHeight.z * uSun.w);
                            c = mix(c, min(fogC, vec3(1.0)), clamp(f, 0.0, 0.9));
                        }
                    }
                    if ((uFlags & 4) != 0) c = grade(c);
                    if ((uFlags & 2) != 0) {
                        vec3 b = texture(uPrev, uv).rgb * uFx.x;
                        b = b / (1.0 + b);                 // miękkie ograniczenie, bez przepaleń
                        // źródło światła zachowuje swój kolor (lawa zostaje pomarańczowa), poświata idzie na otoczenie
                        b *= 1.0 - 0.65 * smoothstep(0.55, 1.0, max(c.r, max(c.g, c.b)));
                        c = 1.0 - (1.0 - c) * (1.0 - b);
                    }
                    if ((uFlags & 8) != 0) {
                        vec3 r = clamp(texture(uRays, uv).r * uFx.w * uSunCol.rgb, 0.0, 1.0);
                        c = 1.0 - (1.0 - c) * (1.0 - r);
                    }
                    if (uFx.y > 0.001) {
                        vec2 q = (uv - 0.5) * vec2(1.0, 0.82);
                        float r = length(q) * 1.414;
                        c *= 1.0 - uFx.y * smoothstep(0.42, 1.05, r);
                    }
                    c += (hash(uv * 1013.7) - 0.5) / 255.0;
                    frag = vec4(c, 1.0);
                }
            }
            """;

    private static boolean inited, failed, depthFailed;
    private static int prog, vao;
    private static int uTex, uPrev, uDepth, uRays, uMode, uFlags, uIters, uMix, uStep, uSunUv, uGrade, uProj, uCam, uHaze, uHeight,
            uSun, uSunCol, uFx, uViewInv;

    // pełna rozdzielczość
    private static int fw, fh;
    private static int curTex, compTex, compFbo;
    private static final int[] resTex = new int[2], resFbo = new int[2];
    private static int rd;
    private static boolean havePrev;
    private static long lastNs = System.nanoTime();
    private static float frameDt = 0.016f;

    // bloom: poziomy 1/2, 1/4, 1/8 ... (w dół) i bufory powiększeń (w górę)
    private static final int MAX_LV = 6;
    private static final int[] lvW = new int[MAX_LV], lvH = new int[MAX_LV];
    private static final int[] dnTex = new int[MAX_LV], dnFbo = new int[MAX_LV], upTex = new int[MAX_LV], upFbo = new int[MAX_LV];

    // promienie: 1/4 rozdzielczości
    private static int rw4, rh4, raysTex, raysFbo;

    // rozmycie tła menu: 1/4
    private static int bw, bh;
    private static final int[] blurTex = new int[2], blurFbo = new int[2];

    // zapisany stan OpenGL
    private static int sDraw, sRead, sProg, sVao, sActive;
    private static final int[] sTex = new int[4];
    private static final int[] sVp = new int[4];
    private static boolean sBlend, sDepth, sCull, sScissor;

    private static void save() {
        sDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        sRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        sProg = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        sVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        sActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        for (int i = 0; i < 4; i++) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
            sTex[i] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        }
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
        for (int i = 3; i >= 0; i--) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, sTex[i]);
        }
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

    private static int loc(String n) { return GL20.glGetUniformLocation(prog, n); }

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
            uTex = loc("uTex"); uPrev = loc("uPrev"); uDepth = loc("uDepth"); uRays = loc("uRays");
            uMode = loc("uMode"); uFlags = loc("uFlags"); uIters = loc("uIters"); uMix = loc("uMix");
            uStep = loc("uStep"); uSunUv = loc("uSunUv"); uGrade = loc("uGrade"); uProj = loc("uProj");
            uCam = loc("uCam"); uHaze = loc("uHaze"); uHeight = loc("uHeight"); uSun = loc("uSun");
            uSunCol = loc("uSunCol"); uFx = loc("uFx"); uViewInv = loc("uViewInv");
            vao = GL30.glGenVertexArrays();
            GL20.glUseProgram(prog);
            GL20.glUniform1i(uTex, 0);
            GL20.glUniform1i(uPrev, 1);
            GL20.glUniform1i(uDepth, 2);
            GL20.glUniform1i(uRays, 3);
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
        del(raysTex, raysFbo);
        curTex = compTex = compFbo = raysTex = raysFbo = 0;
        for (int i = 0; i < 2; i++) {
            del(resTex[i], resFbo[i]);
            resTex[i] = resFbo[i] = 0;
        }
        for (int i = 0; i < MAX_LV; i++) {
            del(dnTex[i], dnFbo[i]);
            del(upTex[i], upFbo[i]);
            dnTex[i] = dnFbo[i] = upTex[i] = upFbo[i] = 0;
        }
    }

    /** Tekstury efektów; tworzone od nowa tylko przy zmianie rozmiaru okna. */
    private static void ensureFull(int w, int h) {
        if (curTex != 0 && w == fw && h == fh) return;
        freeFull();
        fw = w;
        fh = h;
        curTex = newTexture(w, h, GL11.GL_RGBA8);
        compTex = newTexture(w, h, GL11.GL_RGBA8);
        compFbo = newFbo(compTex);
        int lw = Math.max(2, w / 2), lh = Math.max(2, h / 2);
        for (int i = 0; i < MAX_LV; i++) {
            lw = Math.max(1, lw / 2);
            lh = Math.max(1, lh / 2);
            lvW[i] = lw;
            lvH[i] = lh;
            dnTex[i] = newTexture(lw, lh, GL30.GL_RGBA16F);
            dnFbo[i] = newFbo(dnTex[i]);
            upTex[i] = newTexture(lw, lh, GL30.GL_RGBA16F);
            upFbo[i] = newFbo(upTex[i]);
        }
        rw4 = Math.max(1, w / 4);
        rh4 = Math.max(1, h / 4);
        raysTex = newTexture(rw4, rh4, GL30.GL_RGBA16F);
        raysFbo = newFbo(raysTex);
        havePrev = false;
        rd = 0;
    }

    /** Bufory motion blura (2x pełna rozdzielczość, 16-bit) - tworzone dopiero, gdy motion blur jest włączony. */
    private static void ensureMotion(int w, int h) {
        if (resTex[0] != 0) return;
        for (int i = 0; i < 2; i++) {
            // wynik motion blura w 16-bitowych floatach: bez tego przy setkach FPS obraz się "przykleja" i migocze
            resTex[i] = newTexture(w, h, GL30.GL_RGBA16F);
            resFbo[i] = newFbo(resTex[i]);
        }
        havePrev = false;
        rd = 0;
    }

    private static void freeMotion() {
        for (int i = 0; i < 2; i++) {
            del(resTex[i], resFbo[i]);
            resTex[i] = resFbo[i] = 0;
        }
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

    /** Pełnoekranowy trójkąt wybranym trybem shadera do aktualnego celu. */
    private static void pass(int mode, int tex0, int tex1, int w, int h) {
        GL11.glViewport(0, 0, w, h);
        GL20.glUniform1i(uMode, mode);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex1);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex0);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
    }

    private static void bindUnit(int unit, int tex) {
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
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

    private static volatile long measureUntil;

    /** Średni czas GPU efektów KosaVisuals w ms (albo -1, gdy brak pomiaru / karta go nie obsługuje).
     *  Wywołanie włącza pomiar na 2 s: mierzymy tylko wtedy, gdy ktoś patrzy na wynik (otwarte menu). */
    public static float gpuMs() {
        measureUntil = System.currentTimeMillis() + 2000;
        return System.currentTimeMillis() - gpuStamp > 1500 ? -1f : gpuMs;
    }

    private static void timerBegin() {
        if (System.currentTimeMillis() > measureUntil) { qIdx = -1; return; }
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
        if (!timerOk || qIdx < 0 || qBusy == null) return;
        GL33.glQueryCounter(qEnd[qIdx], GL33.GL_TIMESTAMP);
        qBusy[qIdx] = true;
    }

    // ------------------------------------------------------------------ parametry jakości

    /** Liczba poziomów bloomu (szerokość poświaty) dla Low..Ultra. */
    static final int[] BLOOM_LEVELS = {3, 4, 5, 5};
    /** Próbki promieni słońca dla Low..Ultra. */
    static final int[] RAY_SAMPLES = {12, 20, 32, 48};

    private static int quality() { return MathHelper.clamp(HoloConfig.get().gfxQuality, 0, 3); }

    // ------------------------------------------------------------------ efekty świata

    /** Przed rysowaniem entity: korekcja kolorów tylko terenu (gdy "Na mobach" jest wyłączone). */
    public static void onBeforeEntities(WorldRenderContext ctx) {
        HoloConfig cfg = HoloConfig.get();
        if (!cfg.colorGrade || cfg.cgEntities || failed || shaderPackActive()) return;
        Window win = MinecraftClient.getInstance().getWindow();
        if (win == null) return;
        int w = win.getFramebufferWidth(), h = win.getFramebufferHeight();
        if (w < 8 || h < 8) return;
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

    /** Parametry pory dnia, światła i mgły, liczone raz na klatkę. */
    static final class Env {
        boolean haze, tod, rays;
        float hazeR, hazeG, hazeB, hazeA, start, end, m22, m32, p00, p11, camH;
        float heightDensity, heightFalloff = 14f, scatter;
        float sunX, sunY = 1f, sunZ, sunVis, sunR = 1f, sunG = 1f, sunB = 1f;
        float sunU = 0.5f, sunV = 0.5f, raysK;
        float sat = 1f, contrast = 1f, bright = 0f, warm = 0f;
        final float[] viewInv = new float[9];
    }

    private static final Env ENV = new Env();
    private static float skyVis = 1f;          // wygładzone światło nieba przy kamerze (0 w jaskini)

    private static float smooth(float e0, float e1, float x) {
        float t = MathHelper.clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    private static Env env(WorldRenderContext ctx, HoloConfig cfg) {
        Env e = ENV;
        e.haze = false;
        e.tod = false;
        e.rays = false;
        e.sat = 1f; e.contrast = 1f; e.bright = 0f; e.warm = 0f;
        if (cfg.colorGrade && cfg.cgEntities) { e.sat = cfg.cgSat; e.contrast = cfg.cgContrast; e.bright = cfg.cgBright; e.warm = cfg.cgWarm; }
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientWorld w = mc.world;
        if (!cfg.atmosphere || w == null || mc.player == null || ctx.camera() == null) return e;
        if (mc.player.isSubmergedInWater() || mc.player.isInLava()) return e;
        if (mc.player.hasStatusEffect(StatusEffects.BLINDNESS) || mc.player.hasStatusEffect(StatusEffects.DARKNESS)) return e;

        float td = ctx.tickCounter().getTickDelta(false);
        boolean overworld = SkyHelper.normalSky(w);   // także światy serwerów o własnych nazwach (lobby itp.)
        float rain = w.getRainGradient(td);
        float ang = w.getSkyAngle(td) * (float) Math.PI * 2f;
        float sunH = MathHelper.cos(ang);           // 1 południe, 0 wschód/zachód, -1 północ
        float day = smooth(-0.18f, 0.22f, sunH);
        float night = 1f - day;
        float golden = overworld ? (float) Math.exp(-((sunH - 0.03f) * (sunH - 0.03f)) / 0.02f) * (1f - rain) : 0f;

        // światło nieba przy kamerze: w jaskiniach i budynkach atmosfera łagodnie znika
        Vec3d cam = ctx.camera().getPos();
        float sky = overworld ? w.getLightLevel(LightType.SKY, BlockPos.ofFloored(cam)) / 15f : 1f;
        skyVis += (sky - skyVis) * MathHelper.clamp(frameDt * 2.5f, 0f, 1f);
        float atm = smooth(0.2f, 0.85f, skyVis);

        // kolory pory dnia (tylko Overworld): złota godzina cieplej i żywiej, noc chłodniej i spokojniej
        if (cfg.todColors && overworld) {
            float s = MathHelper.clamp(cfg.todStrength, 0f, 1f) * lerp(0.4f, 1f, atm);
            float clear = day * (1f - golden) * (1f - rain);
            e.warm += s * (golden * 0.45f - night * 0.5f);
            e.sat *= 1f + s * (clear * 0.14f + golden * 0.12f - night * 0.2f - rain * 0.12f);
            e.contrast *= 1f + s * (clear * 0.06f + golden * 0.05f + night * 0.03f);
            e.bright += s * (-night * 0.015f);
            e.tod = true;
        }

        // światło: słońce w dzień, księżyc w nocy (słabe i chłodne)
        float sx = -MathHelper.sin(ang), sy = sunH;
        boolean moon = sunH < -0.06f;
        e.sunX = moon ? -sx : sx;
        e.sunY = moon ? -sy : sy;
        e.sunZ = 0f;
        if (!moon) {
            float low = 1f - smooth(0.0f, 0.45f, sunH);
            e.sunR = 1f;
            e.sunG = lerp(0.95f, 0.6f, low);
            e.sunB = lerp(0.86f, 0.3f, low);
            e.sunVis = smooth(-0.06f, 0.06f, sunH) * (1f - 0.85f * rain);
        } else {
            e.sunR = 0.45f; e.sunG = 0.55f; e.sunB = 0.85f;
            e.sunVis = smooth(0.06f, 0.2f, -sunH) * 0.5f * (1f - rain);
        }
        if (!overworld) e.sunVis = 0f;

        Matrix4f p = ctx.projectionMatrix();
        Matrix4f view = ctx.positionMatrix();
        if (p == null || view == null) return e;
        e.m22 = p.m22();
        e.m32 = p.m32();
        e.p00 = p.m00();
        e.p11 = p.m11();
        new Matrix3f(view).transpose().get(e.viewInv);
        e.camH = (float) cam.y - 63f;

        // atmosfera: mgła w oddali, mgła w dolinach, rozpraszanie światła
        float k = MathHelper.clamp(cfg.hazeStrength, 0f, 1f);
        float r = SkyHelper.fogR, g = SkyHelper.fogG, b = SkyHelper.fogB;
        float gt = golden * 0.2f * (cfg.todColors ? 1f : 0f);
        e.hazeR = r + (1.0f - r) * gt;
        e.hazeG = g + (0.70f - g) * gt;
        e.hazeB = b + (0.48f - b) * gt;
        int viewDist = mc.options.getClampedViewDistance() * 16;
        // odległości w blokach niezależne od zasięgu: przy małym zasięgu nie zamglamy bliskiego terenu
        e.start = Math.max(40f, viewDist * 0.2f);
        e.end = Math.max(e.start + 120f, viewDist * 0.95f);
        e.hazeA = k * 0.6f * (overworld ? 1f : 0.5f) * (1f + 0.35f * rain) * atm;
        float hf = overworld ? MathHelper.clamp(cfg.heightFog, 0f, 1f) : 0f;
        e.heightDensity = hf * (0.0008f + 0.0022f * golden + 0.0014f * night + 0.0028f * rain) * atm;
        e.scatter = overworld ? MathHelper.clamp(cfg.sunScatter, 0f, 1f) * atm : 0f;
        e.haze = SkyHelper.fogSet && (e.hazeA > 0.001f || e.heightDensity > 0f);

        // promienie słońca: tylko gdy słońce jest przed kamerą (lub tuż za krawędzią ekranu)
        if (cfg.godRays && overworld && !moon && e.sunVis > 0.02f && cfg.godRaysIntensity > 0.01f) {
            Vector3f vs = view.transformDirection(new Vector3f(e.sunX, e.sunY, e.sunZ));
            if (vs.z < -0.05f) {
                Vector4f cl = p.transform(new Vector4f(vs, 1f));
                if (Math.abs(cl.w) > 1e-4f) {
                    float nx = cl.x / cl.w, ny = cl.y / cl.w;
                    float edge = 1f - smooth(0.9f, 1.6f, Math.max(Math.abs(nx), Math.abs(ny)));
                    float facing = smooth(0.05f, 0.4f, -vs.z);
                    e.sunU = nx * 0.5f + 0.5f;
                    e.sunV = ny * 0.5f + 0.5f;
                    e.raysK = MathHelper.clamp(cfg.godRaysIntensity, 0f, 1f) * e.sunVis * edge * facing * (1f + 0.6f * golden) * atm;
                    e.rays = e.raysK > 0.005f;
                }
            }
        }
        return e;
    }

    /** Koniec renderu świata: Bloom, Promienie, Atmosfera, Obraz, kolory i Motion Blur. */
    public static void onWorldEnd(WorldRenderContext ctx) {
        HoloConfig cfg = HoloConfig.get();
        long now = System.nanoTime();
        frameDt = MathHelper.clamp((now - lastNs) / 1_000_000_000f, 0.001f, 0.1f);
        lastNs = now;
        boolean mb = cfg.motionBlur && cfg.motionBlurAmount > 0.01f;
        if (!mb) {
            havePrev = false;
            if (resTex[0] != 0) { save(); try { freeMotion(); } finally { restore(); } }   // zwalniamy ~33 MB VRAM (1080p)
        }
        if (failed || shaderPackActive()) return;

        Env e = env(ctx, cfg);
        boolean bloom = cfg.bloom && cfg.bloomIntensity > 0.01f;
        boolean haze = e.haze && !depthFailed;
        boolean rays = e.rays && !depthFailed;
        boolean grade = e.tod || (cfg.colorGrade && cfg.cgEntities);
        float vig = cfg.imageFx ? MathHelper.clamp(cfg.vignette, 0f, 1f) * 0.6f : 0f;
        float sharp = cfg.imageFx ? MathHelper.clamp(cfg.sharpen, 0f, 1f) * 0.9f : 0f;
        boolean composite = bloom || haze || rays || grade || vig > 0.001f || sharp > 0.001f;
        if (!mb && !composite) return;

        Window win = MinecraftClient.getInstance().getWindow();
        if (win == null) return;
        int w = win.getFramebufferWidth(), h = win.getFramebufferHeight();
        if (w < 16 || h < 16) return;

        save();
        try {
            init();
            if (failed) return;
            timerBegin();
            ensureFull(w, h);
            prepare();
            int target = sDraw;

            if (mb) ensureMotion(w, h);

            // 1) obraz gry: czytamy prosto z bufora gry (bez kopiowania całej klatki), a gdy to niemożliwe - kopia
            int frame = mainColor(target, w, h);
            int mainFilter = -1;
            if (frame > 0) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, frame);
                mainFilter = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER);
                // próbki dwuliniowe bloomu potrzebują filtrowania liniowego (przywracamy po efektach)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            } else {
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, target);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, curTex);
                GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
                frame = curTex;
            }
            int src = frame;

            if (composite) {
                int depthTex = 0;
                if (!depthFailed && (haze || rays || bloom)) {
                    try {
                        Framebuffer fb = MinecraftClient.getInstance().getFramebuffer();
                        depthTex = fb == null ? 0 : fb.getDepthAttachment();
                        if (depthTex > 0) {
                            // głębia czytana jako zwykła tekstura (bez porównywania jak przy cieniach)
                            bindUnit(2, depthTex);
                            GL13.glActiveTexture(GL13.GL_TEXTURE2);
                            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
                            GL13.glActiveTexture(GL13.GL_TEXTURE0);
                        }
                    } catch (Throwable t) {
                        depthFailed = true;
                        depthTex = 0;
                        System.err.println("[KosaVisuals] Atmosfera: brak dostępu do głębi, mgła i promienie wyłączone: " + t);
                    }
                    if (depthTex <= 0) { haze = false; rays = false; }
                }
                GL20.glUniform1i(uFlags, depthTex > 0 ? 16 : 0);

                int levels = 0;
                if (bloom) levels = bloomChain(cfg, frame, w, h);
                if (rays) {
                    GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, raysFbo);
                    GL20.glUniform2f(uSunUv, e.sunU, e.sunV);
                    GL20.glUniform1f(uMix, (float) w / h);
                    GL20.glUniform1i(uIters, RAY_SAMPLES[quality()]);
                    pass(8, frame, frame, rw4, rh4);
                }

                // złożenie -> compTex
                int flags = (haze ? 1 : 0) | (bloom ? 2 : 0) | (grade ? 4 : 0) | (rays ? 8 : 0) | (depthTex > 0 ? 16 : 0);
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, compFbo);
                GL20.glUniform1i(uFlags, flags);
                GL20.glUniform2f(uStep, 1f / w, 1f / h);
                GL20.glUniform4f(uGrade, e.sat, e.contrast, e.bright, e.warm);
                GL20.glUniform4f(uProj, e.m22, e.m32, e.start, e.end);
                GL20.glUniform4f(uCam, e.p00, e.p11, e.camH, 0f);
                GL20.glUniform4f(uHaze, e.hazeR, e.hazeG, e.hazeB, e.hazeA);
                GL20.glUniform4f(uHeight, e.heightDensity, e.heightFalloff, e.scatter, 0f);
                GL20.glUniform4f(uSun, e.sunX, e.sunY, e.sunZ, e.sunVis);
                GL20.glUniform4f(uSunCol, e.sunR, e.sunG, e.sunB, 0f);
                GL20.glUniformMatrix3fv(uViewInv, false, e.viewInv);
                float bk = MathHelper.clamp(cfg.bloomIntensity, 0f, 1f) * BLOOM_GAIN;
                GL20.glUniform4f(uFx, bk, vig, sharp, e.raysK * 0.45f);
                bindUnit(3, rays ? raysTex : 0);
                pass(5, frame, bloom ? upTex[0] : frame, w, h);
                bindUnit(2, 0);
                bindUnit(3, 0);
                src = compTex;
            }

            // motion blur: wynik = mix(klatka, poprzedni wynik, k), niezależnie od FPS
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

            // z powrotem do gry
            if (frame != curTex && mainFilter >= 0) {
                // przywracamy filtr bufora gry, zanim do niego zapiszemy (gra rysuje go dalej "piksel w piksel")
                bindUnit(0, frame);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, mainFilter);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, mainFilter == GL11.GL_LINEAR ? GL11.GL_LINEAR : GL11.GL_NEAREST);
                bindUnit(0, 0);
            }
            if (src == compTex) {
                // wynik złożenia (RGBA8) -> gra: szybkie kopiowanie sprzętowe zamiast przejścia shadera
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, compFbo);
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target);
                GL30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
            } else {
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target);
                pass(2, src, src, w, h);
            }
            timerEnd();
        } catch (Throwable t) {
            failed = true;
            System.err.println("[KosaVisuals] PostFx (świat) wyłączony: " + t);
        } finally {
            restore();
        }
    }

    /**
     * Tekstura koloru bufora gry, jeśli efekty mogą ją czytać bezpośrednio (bez kopii klatki):
     * rysujemy właśnie do głównego bufora i ma on nasz rozmiar. 0 = trzeba skopiować.
     */
    private static int mainColor(int target, int w, int h) {
        try {
            Framebuffer fb = MinecraftClient.getInstance().getFramebuffer();
            if (fb == null || fb.fbo != target || fb.textureWidth != w || fb.textureHeight != h) return 0;
            return Math.max(0, fb.getColorAttachment());
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Waga szerszych poziomów bloomu przy powiększaniu. */
    static final float BLOOM_SPREAD = 1.35f;
    /** Moc bloomu przy suwaku 100%. */
    static final float BLOOM_GAIN = 0.6f;

    /** Bloom: jasne miejsca od razu na 1/4, zmniejszenia do 1/2^n, powiększenia z sumowaniem. Wynik w upTex[0] (1/4). */
    private static int bloomChain(HoloConfig cfg, int frame, int w, int h) {
        int levels = Math.min(BLOOM_LEVELS[quality()], MAX_LV);
        while (levels > 2 && (lvW[levels - 1] < 4 || lvH[levels - 1] < 4)) levels--;
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, dnFbo[0]);
        GL20.glUniform1f(uMix, MathHelper.clamp(cfg.bloomThreshold, 0.4f, 0.98f));
        GL20.glUniform2f(uStep, 1.5f / w, 1.5f / h);   // poziom 0 = 1/4 rozdzielczości: 4 próbki dwuliniowe pokrywają 4x4 piksele
        pass(4, frame, frame, lvW[0], lvH[0]);
        for (int i = 1; i < levels; i++) {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, dnFbo[i]);
            GL20.glUniform2f(uStep, 1f / lvW[i - 1], 1f / lvH[i - 1]);
            pass(6, dnTex[i - 1], dnTex[i - 1], lvW[i], lvH[i]);
        }
        // powiększenia od najniższego poziomu; szersze poziomy ważone mocniej = miękka, szeroka poświata
        int lowest = dnTex[levels - 1];
        GL20.glUniform1f(uMix, BLOOM_SPREAD);
        for (int i = levels - 2; i >= 0; i--) {
            int from = i == levels - 2 ? lowest : upTex[i + 1];
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, upFbo[i]);
            GL20.glUniform2f(uStep, 1f / lvW[i + 1], 1f / lvH[i + 1]);
            pass(7, dnTex[i], from, lvW[i], lvH[i]);
        }
        return levels;
    }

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
