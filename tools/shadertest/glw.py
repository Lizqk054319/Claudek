"""Cienka warstwa nad funkcjami OpenGL (ctypes) do stanowiska testowego."""
import ctypes as C
import numpy as np
import egl
egl.init()
u, i, f, p, b = C.c_uint, C.c_int, C.c_float, C.c_void_p, C.c_ubyte
SIG = {
 'glCreateShader': (u, u), 'glShaderSource': (None, u, i, C.POINTER(C.c_char_p), p), 'glCompileShader': (None, u),
 'glGetShaderiv': (None, u, u, C.POINTER(i)), 'glGetShaderInfoLog': (None, u, i, p, C.c_char_p),
 'glCreateProgram': (u,), 'glAttachShader': (None, u, u), 'glLinkProgram': (None, u), 'glGetProgramiv': (None, u, u, C.POINTER(i)),
 'glGetProgramInfoLog': (None, u, i, p, C.c_char_p), 'glUseProgram': (None, u), 'glGetUniformLocation': (i, u, C.c_char_p),
 'glUniform1i': (None, i, i), 'glUniform1f': (None, i, f), 'glUniform2f': (None, i, f, f), 'glUniform3f': (None, i, f, f, f),
 'glUniform4f': (None, i, f, f, f, f), 'glUniformMatrix3fv': (None, i, i, b, C.POINTER(f)), 'glUniformMatrix4fv': (None, i, i, b, C.POINTER(f)),
 'glGenVertexArrays': (None, i, C.POINTER(u)), 'glBindVertexArray': (None, u),
 'glGenTextures': (None, i, C.POINTER(u)), 'glBindTexture': (None, u, u), 'glActiveTexture': (None, u),
 'glTexParameteri': (None, u, u, i), 'glTexImage2D': (None, u, i, i, i, i, i, u, u, p),
 'glGenFramebuffers': (None, i, C.POINTER(u)), 'glBindFramebuffer': (None, u, u),
 'glFramebufferTexture2D': (None, u, u, u, u, i), 'glCheckFramebufferStatus': (u, u),
 'glViewport': (None, i, i, i, i), 'glDrawArrays': (None, u, i, i), 'glEnable': (None, u), 'glDisable': (None, u),
 'glReadPixels': (None, i, i, i, i, u, u, p), 'glCopyTexSubImage2D': (None, u, i, i, i, i, i, i, i),
 'glBlitFramebuffer': (None, i, i, i, i, i, i, i, i, u, u), 'glFinish': (None,), 'glGetError': (u,),
 'glPixelStorei': (None, u, i), 'glDepthFunc': (None, u),
}
G = {}
for n, s in SIG.items():
    G[n] = egl.gl(n, s[0], *s[1:])
def __getattr__(n): return G[n]

TEX2D, FB, DFB, RFB = 0x0DE1, 0x8D40, 0x8CA9, 0x8CA8
RGBA8, RGBA16F, RGBA, UBYTE, FLOAT = 0x8058, 0x881A, 0x1908, 0x1401, 0x1406

def shader(vs, fs):
    def comp(t, src):
        s = G['glCreateShader'](t)
        arr = (C.c_char_p * 1)(src.encode())
        G['glShaderSource'](s, 1, arr, None)
        G['glCompileShader'](s)
        ok = i(); G['glGetShaderiv'](s, 0x8B81, C.byref(ok))
        if not ok.value:
            buf = C.create_string_buffer(8192); G['glGetShaderInfoLog'](s, 8192, None, buf)
            raise RuntimeError('compile: ' + buf.value.decode())
        return s
    pr = G['glCreateProgram']()
    G['glAttachShader'](pr, comp(0x8B31, vs)); G['glAttachShader'](pr, comp(0x8B30, fs))
    G['glLinkProgram'](pr)
    ok = i(); G['glGetProgramiv'](pr, 0x8B82, C.byref(ok))
    if not ok.value:
        buf = C.create_string_buffer(8192); G['glGetProgramInfoLog'](pr, 8192, None, buf)
        raise RuntimeError('link: ' + buf.value.decode())
    return pr

def tex(w, h, fmt=RGBA8, data=None, ext=RGBA, typ=UBYTE, filt=0x2601):
    t = u(); G['glGenTextures'](1, C.byref(t))
    G['glActiveTexture'](0x84C0); G['glBindTexture'](TEX2D, t.value)
    for k, v in ((0x2801, filt), (0x2800, filt), (0x2802, 0x812F), (0x2803, 0x812F)): G['glTexParameteri'](TEX2D, k, v)
    G['glTexImage2D'](TEX2D, 0, fmt, w, h, 0, ext, typ, None if data is None else data.ctypes.data)
    return t.value

def fbo(color, depth=0):
    fb = u(); G['glGenFramebuffers'](1, C.byref(fb)); G['glBindFramebuffer'](FB, fb.value)
    G['glFramebufferTexture2D'](FB, 0x8CE0, TEX2D, color, 0)
    if depth: G['glFramebufferTexture2D'](FB, 0x8D00, TEX2D, depth, 0)
    st = G['glCheckFramebufferStatus'](FB)
    assert st == 0x8CD5, hex(st)
    return fb.value

def read(fb, w, h):
    G['glBindFramebuffer'](RFB, fb)
    a = np.zeros((h, w, 4), np.uint8)
    G['glPixelStorei'](0x0D05, 1)
    G['glReadPixels'](0, 0, w, h, RGBA, UBYTE, a.ctypes.data)
    return a[::-1, :, :3].copy()
