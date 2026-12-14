import numpy as np, sys
from PIL import Image
def st(p):
    a=np.asarray(Image.open(p)).astype(float)/255
    mx=a.max(2); mn=a.min(2); sat=((mx-mn)/np.maximum(mx,1e-4)).mean()
    lum=(a@[0.2126,0.7152,0.0722])
    return sat, lum.mean(), lum.std()
for n in sys.argv[1:]:
    b=st(f'out/{n}_przed.png'); a=st(f'out/{n}_po.png')
    print(f'{n:9s} nasycenie {b[0]:.3f}->{a[0]:.3f}  jasnosc {b[1]:.3f}->{a[1]:.3f}  kontrast {b[2]:.3f}->{a[2]:.3f}')
