import sys, time, math
sys.argv = [sys.argv[0]] + sys.argv[1:]
from run import *
import os
os.makedirs(OUT, exist_ok=True)
def A(frac):  # kąt nieba: 0 południe, 0.25 zachód, 0.5 północ, 0.75 wschód
    return frac * 2 * math.pi
SCENES = {
  'poludnie':   dict(ang=A(0.04), pos=(0, 100, 0), fwd=(0.15, -0.35, -1)),
  'zachod':     dict(ang=A(0.238), pos=(30, 112, -10), fwd=(-1, 0.02, -0.25)),
  'noc':        dict(ang=A(0.52), pos=(0, 92, -8), fwd=(0.2, -0.55, -1)),
  'poranek':    dict(ang=A(0.765), pos=(-40, 118, 40), fwd=(0.55, -0.12, -1)),
  'deszcz':     dict(ang=A(0.1), pos=(0, 100, 0), fwd=(-0.4, -0.2, -1), rain=1.0),
}
which = os.environ.get('ONLY', '').split(',') if os.environ.get('ONLY') else list(SCENES)
for name in which:
    sc = SCENES[name]
    t = time.time(); st = render_scene(sc); before = g.read(sceneFbo, W, H)
    after, e = postfx(sc, dict(BASE), st)
    Image.fromarray(before).save(f'{OUT}/{name}_przed.png')
    Image.fromarray(after).save(f'{OUT}/{name}_po.png')
    print(name, 'ok', round(time.time() - t, 1), 's', 'rays' if e['rays'] else '', {k: round(v, 3) for k, v in e.items() if isinstance(v, float)})
