"""Stanowisko testowe: scena -> dokładnie ten sam potok i te same shadery co PostFx.java -> PNG."""
import sys, re, math, textwrap, time, json
import numpy as np
from PIL import Image
import ctypes as C
import glw as g

SRC = sys.argv[1] if len(sys.argv) > 1 else '/home/claude/sudv/src/main/java/pl/holovis/PostFx.java'
OUT = sys.argv[2] if len(sys.argv) > 2 else '/home/claude/gltest/out'
W, H = 1280, 720
java = open(SRC, encoding='utf-8').read()
def block(name):
    m = re.search(name + r' = """\n(.*?)"""', java, re.S)
    return textwrap.dedent(m.group(1))
VS, FS = block('VS'), block('FS')
BLOOM_LEVELS = [int(x) for x in re.search(r'BLOOM_LEVELS = \{([^}]*)\}', java).group(1).split(',')]
SPREAD = float(re.search(r'BLOOM_SPREAD = ([0-9.]+)f', java).group(1))
GAIN = float(re.search(r'BLOOM_GAIN = ([0-9.]+)f', java).group(1))
RAY_SAMPLES = [int(x) for x in re.search(r'RAY_SAMPLES = \{([^}]*)\}', java).group(1).split(',')]

prog = g.shader(VS, FS)
scene = g.shader(VS, open('/home/claude/gltest/scene.glsl').read())
vao = C.c_uint(); g.glGenVertexArrays(1, C.byref(vao)); g.glBindVertexArray(vao.value)
L = lambda pr, n: g.glGetUniformLocation(pr, n.encode())
def U(n): return L(prog, n)

# tekstury jak w ensureFull()
sceneCol = g.tex(W, H)
depthTex = g.tex(W, H, 0x81A6, None, 0x1902, 0x1405, filt=0x2600)   # DEPTH_COMPONENT24, jak bufor głębi gry
sceneFbo = g.fbo(sceneCol, depthTex)
curTex = g.tex(W, H); compTex = g.tex(W, H); compFbo = g.fbo(compTex)
lv = []; w_, h_ = W, H
for i in range(6):
    w_, h_ = max(1, w_ // 2), max(1, h_ // 2)
    dn = g.tex(w_, h_, g.RGBA16F); up = g.tex(w_, h_, g.RGBA16F)
    lv.append(dict(w=w_, h=h_, dn=dn, dnF=g.fbo(dn), up=up, upF=g.fbo(up)))
rw4, rh4 = W // 4, H // 4
raysTex = g.tex(rw4, rh4, g.RGBA16F); raysFbo = g.fbo(raysTex)

def bind(unit, t):
    g.glActiveTexture(0x84C0 + unit); g.glBindTexture(g.TEX2D, t); g.glActiveTexture(0x84C0)
def pas(mode, t0, t1, w, h):
    g.glViewport(0, 0, w, h); g.glUniform1i(U('uMode'), mode)
    bind(1, t1); bind(0, t0); g.glDrawArrays(4, 0, 3)

def smooth(a, b, x):
    t = min(max((x - a) / (b - a), 0.0), 1.0); return t * t * (3 - 2 * t)
def lerp(a, b, t): return a + (b - a) * t

FOV, NEAR, RD = 70.0, 0.05, 12 * 16
FAR = RD * 4.0
P11 = 1 / math.tan(math.radians(FOV) / 2); P00 = P11 / (W / H)
M22 = -(FAR + NEAR) / (FAR - NEAR); M32 = -2 * FAR * NEAR / (FAR - NEAR)

def look(f):
    f = np.array(f, float); f /= np.linalg.norm(f)
    r = np.cross(f, [0, 1, 0]); r /= np.linalg.norm(r); u = np.cross(r, f)
    return np.stack([r, u, -f], axis=1)          # kolumny: widok -> świat

def vanilla_colors(sunH, rain, rd_fwd, sun):
    day = smooth(-0.25, 0.25, sunH)
    skyTop = np.array([0.47, 0.65, 1.0]) * lerp(0.02, 1.0, day)
    fog = np.array([0.75, 0.85, 1.0]) * lerp(0.04, 1.0, day)
    low = 1 - smooth(0.0, 0.4, abs(sunH))
    toward = max(np.dot(rd_fwd[[0, 2]] / (np.linalg.norm(rd_fwd[[0, 2]]) + 1e-6), sun[[0, 2]] / (np.linalg.norm(sun[[0, 2]]) + 1e-6)), 0)
    fog = fog + (np.array([1.0, 0.55, 0.28]) - fog) * low * toward * 0.7 * (1 if sunH > -0.2 else 0)
    gray = np.array([0.5, 0.53, 0.58]) * lerp(0.05, 1, day)
    return skyTop * (1 - rain) + gray * 0.8 * rain, fog * (1 - rain) + gray * rain, day

def render_scene(sc):
    ang = sc['ang']; sunH = math.cos(ang); sun = np.array([-math.sin(ang), sunH, 0.0])
    rot = look(sc['fwd']); fwd = -rot[:, 2]
    skyTop, fog, day = vanilla_colors(sunH, sc.get('rain', 0), fwd, sun)
    g.glUseProgram(scene); g.glBindFramebuffer(g.FB, sceneFbo); g.glViewport(0, 0, W, H)
    g.glEnable(0x0B71); g.glDepthFunc(0x0207)
    S = lambda n: L(scene, n)
    g.glUniform3f(S('camPos'), *sc['pos']); g.glUniformMatrix3fv(S('camRot'), 1, 0, (C.c_float * 9)(*rot.T.flatten()))
    for n, v in (('P00', P00), ('P11', P11), ('m22', M22), ('m32', M32), ('dayL', day), ('renderDist', RD), ('rain', sc.get('rain', 0))):
        g.glUniform1f(S(n), v)
    g.glUniform3f(S('sunDir'), *sun); g.glUniform3f(S('skyTop'), *skyTop); g.glUniform3f(S('fogCol'), *fog)
    g.glDrawArrays(4, 0, 3); g.glDisable(0x0B71); g.glFinish()
    return dict(sun=sun, sunH=sunH, rot=rot, fog=fog, ang=ang)

def env(sc, cfg, st):
    """Port Env/env() z PostFx.java."""
    e = dict(haze=False, tod=False, rays=False, sat=1., contrast=1., bright=0., warm=0.)
    if not cfg['atmosphere']: return e
    rain = sc.get('rain', 0.0); sunH = st['sunH']; ang = st['ang']
    day = smooth(-0.18, 0.22, sunH); night = 1 - day
    golden = math.exp(-((sunH - 0.03) ** 2) / 0.02) * (1 - rain)
    atm = smooth(0.2, 0.85, sc.get('skyVis', 1.0))
    if cfg['todColors']:
        s = cfg['todStrength'] * lerp(0.4, 1, atm)
        clear = day * (1 - golden) * (1 - rain)
        e['warm'] += s * (golden * 0.95 - night * 0.6)
        e['sat'] *= 1 + s * (clear * 0.14 + golden * 0.16 - night * 0.22 - rain * 0.12)
        e['contrast'] *= 1 + s * (clear * 0.06 + golden * 0.05 + night * 0.03)
        e['bright'] += s * (-night * 0.015); e['tod'] = True
    sx, sy = -math.sin(ang), sunH; moon = sunH < -0.06
    e['sun'] = np.array([-sx, -sy, 0.]) if moon else np.array([sx, sy, 0.])
    if not moon:
        low = 1 - smooth(0.0, 0.45, sunH)
        e['sunCol'] = (1.0, lerp(0.95, 0.6, low), lerp(0.86, 0.3, low)); e['sunVis'] = smooth(-0.06, 0.06, sunH) * (1 - 0.85 * rain)
    else:
        e['sunCol'] = (0.45, 0.55, 0.85); e['sunVis'] = smooth(0.06, 0.2, -sunH) * 0.5 * (1 - rain)
    e['viewInv'] = st['rot']; e['camH'] = sc['pos'][1] - 63
    k = cfg['hazeStrength']; r, gg, b = st['fog']
    gt = golden * 0.35 * (1 if cfg['todColors'] else 0)
    e['hazeC'] = (r + (1 - r) * gt, gg + (0.7 - gg) * gt, b + (0.48 - b) * gt)
    e['start'] = max(12, RD * 0.12); e['end'] = max(e['start'] + 16, RD * 0.92)
    e['hazeA'] = k * 0.6 * (1 + 0.35 * rain) * atm
    e['heightDensity'] = cfg['heightFog'] * (0.0010 + 0.0080 * golden + 0.0025 * night + 0.0040 * rain) * atm
    e['scatter'] = cfg['sunScatter'] * atm
    e['haze'] = e['hazeA'] > 0.001 or e['heightDensity'] > 0
    if cfg['godRays'] and not moon and e['sunVis'] > 0.02 and cfg['godRaysIntensity'] > 0.01:
        vs = st['rot'].T @ e['sun']
        if vs[2] < -0.05:
            cx, cy, cw = P00 * vs[0], P11 * vs[1], -vs[2]
            nx, ny = cx / cw, cy / cw
            edge = 1 - smooth(0.9, 1.6, max(abs(nx), abs(ny))); facing = smooth(0.05, 0.4, -vs[2])
            e['sunUv'] = (nx * .5 + .5, ny * .5 + .5)
            e['raysK'] = cfg['godRaysIntensity'] * e['sunVis'] * edge * facing * (1 + 0.6 * golden) * atm
            e['rays'] = e['raysK'] > 0.005
    return e

def postfx(sc, cfg, st):
    """Odpowiednik onWorldEnd() (bez motion blura)."""
    q = cfg['gfxQuality']
    g.glUseProgram(prog)
    for n, uidx in (('uTex', 0), ('uPrev', 1), ('uDepth', 2), ('uRays', 3)): g.glUniform1i(U(n), uidx)
    g.glBindFramebuffer(g.RFB, sceneFbo); bind(0, curTex); g.glCopyTexSubImage2D(g.TEX2D, 0, 0, 0, 0, 0, W, H)
    e = env(sc, cfg, st)
    bloom = cfg['bloom'] and cfg['bloomIntensity'] > 0.01
    haze, rays = e['haze'], e['rays']
    grade = e['tod']
    vig = cfg['vignette'] * 0.6 if cfg['imageFx'] else 0
    sharp = cfg['sharpen'] * 0.9 if cfg['imageFx'] else 0
    bind(2, depthTex)
    g.glUniform1i(U('uFlags'), 16)
    levels = 0
    if bloom:
        levels = min(BLOOM_LEVELS[q], 6)
        g.glBindFramebuffer(g.DFB, lv[0]['dnF']); g.glUniform1f(U('uMix'), min(max(cfg['bloomThreshold'], 0.4), 0.98))
        g.glUniform2f(U('uStep'), 1 / W, 1 / H); pas(4, curTex, curTex, lv[0]['w'], lv[0]['h'])
        for i in range(1, levels):
            g.glBindFramebuffer(g.DFB, lv[i]['dnF']); g.glUniform2f(U('uStep'), 1 / lv[i - 1]['w'], 1 / lv[i - 1]['h'])
            pas(6, lv[i - 1]['dn'], lv[i - 1]['dn'], lv[i]['w'], lv[i]['h'])
        g.glUniform1f(U('uMix'), SPREAD)
        for i in range(levels - 2, 0, -1):
            frm = lv[levels - 1]['dn'] if i == levels - 2 else lv[i + 1]['up']
            g.glBindFramebuffer(g.DFB, lv[i]['upF']); g.glUniform2f(U('uStep'), 1 / lv[i + 1]['w'], 1 / lv[i + 1]['h'])
            pas(7, lv[i]['dn'], frm, lv[i]['w'], lv[i]['h'])
    if rays:
        g.glBindFramebuffer(g.DFB, raysFbo); g.glUniform2f(U('uSunUv'), *e['sunUv']); g.glUniform1f(U('uMix'), W / H)
        g.glUniform1i(U('uIters'), RAY_SAMPLES[q]); pas(8, curTex, curTex, rw4, rh4)
    flags = (1 if haze else 0) | (2 if bloom else 0) | (4 if grade else 0) | (8 if rays else 0) | 16
    g.glBindFramebuffer(g.DFB, compFbo); g.glUniform1i(U('uFlags'), flags)
    g.glUniform2f(U('uStep'), 1 / W, 1 / H)
    g.glUniform4f(U('uGrade'), e['sat'], e['contrast'], e['bright'], e['warm'])
    if 'sun' in e:
        g.glUniform4f(U('uProj'), M22, M32, e['start'], e['end']); g.glUniform4f(U('uCam'), P00, P11, e['camH'], 0)
        g.glUniform4f(U('uHaze'), *e['hazeC'], e['hazeA']); g.glUniform4f(U('uHeight'), e['heightDensity'], 14.0, e['scatter'], 0)
        g.glUniform4f(U('uSun'), *e['sun'], e['sunVis']); g.glUniform4f(U('uSunCol'), *e['sunCol'], 0)
        g.glUniformMatrix3fv(U('uViewInv'), 1, 0, (C.c_float * 9)(*e['viewInv'].T.flatten()))
    bk = cfg['bloomIntensity'] * GAIN
    g.glUniform4f(U('uFx'), bk, vig, sharp, e.get('raysK', 0))
    bind(3, raysTex if rays else 0)
    pas(5, curTex, lv[1]['up'] if bloom else curTex, W, H)
    g.glFinish()
    return g.read(compFbo, W, H), e

BASE = dict(gfxQuality=1, bloom=True, bloomIntensity=0.55, bloomThreshold=0.72, atmosphere=True, hazeStrength=0.45,
            todColors=True, todStrength=0.6, heightFog=0.5, sunScatter=0.6, godRays=True, godRaysIntensity=0.5,
            imageFx=True, vignette=0.28, sharpen=0.0)
