"""Minimalny kontekst OpenGL 3.3 core na Mesa llvmpipe (bez okna), przez ctypes."""
import ctypes as C, os
os.environ.setdefault("EGL_PLATFORM", "surfaceless")
os.environ.setdefault("LIBGL_ALWAYS_SOFTWARE", "1")
egl = C.CDLL("libEGL.so.1")
egl.eglGetProcAddress.restype = C.c_void_p
egl.eglGetProcAddress.argtypes = [C.c_char_p]
egl.eglGetDisplay.restype = C.c_void_p
egl.eglGetDisplay.argtypes = [C.c_void_p]
egl.eglInitialize.argtypes = [C.c_void_p, C.POINTER(C.c_int), C.POINTER(C.c_int)]
egl.eglChooseConfig.argtypes = [C.c_void_p, C.POINTER(C.c_int), C.POINTER(C.c_void_p), C.c_int, C.POINTER(C.c_int)]
egl.eglCreateContext.restype = C.c_void_p
egl.eglCreateContext.argtypes = [C.c_void_p, C.c_void_p, C.c_void_p, C.POINTER(C.c_int)]
egl.eglMakeCurrent.argtypes = [C.c_void_p, C.c_void_p, C.c_void_p, C.c_void_p]
egl.eglGetError.restype = C.c_int

def init():
    d = egl.eglGetDisplay(None)
    ma, mi = C.c_int(), C.c_int()
    assert egl.eglInitialize(d, C.byref(ma), C.byref(mi)), hex(egl.eglGetError())
    attrs = (C.c_int * 5)(0x3040, 0x0008, 0x3033, 0, 0x3038)  # RENDERABLE_TYPE=OPENGL_BIT, SURFACE_TYPE=0
    cfg = C.c_void_p(); n = C.c_int()
    assert egl.eglChooseConfig(d, attrs, C.byref(cfg), 1, C.byref(n)) and n.value, hex(egl.eglGetError())
    egl.eglBindAPI(0x30A2)
    ca = (C.c_int * 7)(0x3098, 3, 0x30FB, 3, 0x30FD, 1, 0x3038)  # 3.3 core
    ctx = egl.eglCreateContext(d, cfg, None, ca)
    assert ctx, hex(egl.eglGetError())
    assert egl.eglMakeCurrent(d, None, None, ctx), hex(egl.eglGetError())

_cache = {}
def gl(name, res=None, *args):
    key = name
    if key not in _cache:
        p = egl.eglGetProcAddress(name.encode())
        assert p, name
        _cache[key] = C.CFUNCTYPE(res, *args)(p)
    return _cache[key]
