#version 330 core
// Scena testowa w stylu Minecrafta: teren z bloków (heightfield), woda, lawa, pochodnie, glowstone, chmury, niebo.
// Zapisuje kolor (jak bufor gry przed efektami) i głębię w tej samej projekcji co MC 1.21.4.
in vec2 uv;
out vec4 frag;
uniform vec3 camPos;
uniform mat3 camRot;      // widok -> świat
uniform float P00, P11, m22, m32;
uniform vec3 sunDir;      // świat
uniform float dayL;       // jasność dnia 0..1
uniform vec3 skyTop, fogCol;
uniform float renderDist; // bloki
uniform float rain;

float h21(vec2 p){ p = fract(p*vec2(123.34,456.21)); p += dot(p,p+45.32); return fract(p.x*p.y); }
float vnoise(vec2 p){ vec2 i=floor(p), f=fract(p); f=f*f*(3.-2.*f);
  return mix(mix(h21(i),h21(i+vec2(1,0)),f.x), mix(h21(i+vec2(0,1)),h21(i+vec2(1,1)),f.x), f.y); }
float fbm(vec2 p){ float a=0., w=.5; for(int i=0;i<5;i++){ a+=w*vnoise(p); p*=2.03; w*=.5;} return a; }

float height(vec2 c){
  float h = 58.0 + fbm(c/90.0)*38.0;
  float m = smoothstep(0.55,0.8,fbm(c/260.0+7.3));
  h += m*70.0*fbm(c/50.0+3.1);
  // płaskowyż przy kamerze z jeziorkiem lawy
  float d = length(c - vec2(8.0, -26.0));
  h = mix(h, 76.0, smoothstep(30.0, 14.0, d));
  return floor(h);
}
bool isLava(vec2 c){ return length(c - vec2(6.0,-30.0)) < 4.5; }
int torchAt(vec2 c){ // 1 pochodnia, 2 glowstone
  vec2 a = c - vec2(-3.0,-22.0); if (all(equal(c, vec2(-3.0,-22.0))) || all(equal(c, vec2(14.0,-21.0))) || all(equal(c, vec2(1.0,-36.0)))) return 1;
  if (all(equal(c, vec2(-6.0,-31.0)))) return 2;
  return 0;
}

vec3 skyColor(vec3 rd){
  float up = clamp(rd.y,0.,1.);
  vec3 s = mix(fogCol, skyTop, pow(up, 0.6));
  // poświata zachodu/wschodu po stronie słońca
  float lowSun = 1.0 - smoothstep(0.0, 0.4, sunDir.y);
  float toward = max(dot(normalize(rd.xz+1e-4), normalize(sunDir.xz+1e-4)),0.);
  s = mix(s, vec3(1.0,0.55,0.25), lowSun*smoothstep(-0.2,0.5,sunDir.y+0.2)*pow(toward,3.)*exp(-abs(rd.y)*5.)*0.8*(1.-rain));
  // kwadratowe słońce MC
  vec3 sd = sunDir;
  vec3 r = normalize(cross(vec3(0,0,1), sd)); vec3 uu = cross(sd, r);
  float dd = dot(rd, sd);
  if (dd > 0.0) {
    vec2 q = vec2(dot(rd,r), dot(rd,uu))/dd;
    if (max(abs(q.x),abs(q.y)) < 0.085) s = mix(s, vec3(1.0,0.98,0.85), 1.0-rain*0.8);
    else if (max(abs(q.x),abs(q.y)) < 0.16) s += vec3(1.0,0.8,0.5)*0.25*(1.-rain);
  }
  // księżyc
  if (dot(rd,-sd) > 0.0) { vec3 md=-sd; vec2 q = vec2(dot(rd,r), dot(rd,uu))/dot(rd,md);
    if (max(abs(q.x),abs(q.y))<0.06) s = vec3(0.85,0.88,0.95); }
  // gwiazdy
  if (dayL < 0.4 && rd.y > 0.05) { vec2 g = floor(rd.xz/(rd.y+0.3)*300.); if (h21(g) > 0.997) s += vec3(0.7)*(0.4-dayL)*2.; }
  return s;
}

void main(){
  vec2 ndc = uv*2.0-1.0;
  vec3 rv = vec3(ndc.x/P00, ndc.y/P11, -1.0);
  vec3 rd = normalize(camRot * rv);
  vec3 ro = camPos;
  float tHit = 1e9; vec3 col = vec3(0); vec3 nrm = vec3(0); int mat = 0; vec3 hp;

  // DDA po kolumnach
  vec2 cell = floor(ro.xz);
  vec2 stp = sign(rd.xz);
  vec2 tDelta = abs(1.0/max(abs(rd.xz),1e-6));
  vec2 tMax = (stp*(cell-ro.xz) + stp*0.5 + 0.5)*tDelta;
  float t0 = 0.0;
  for (int i=0;i<700;i++){
    float tExit = min(tMax.x, tMax.y);
    float h = height(cell);
    float top = h;
    bool water = h < 63.0;
    float surf = max(h, 63.0);
    // przecięcie z kolumną: y od ro.y+rd.y*t0 do ro.y+rd.y*tExit
    float y0 = ro.y + rd.y*t0, y1 = ro.y + rd.y*tExit;
    if (min(y0,y1) <= surf) {
      float th;
      if (y0 <= surf) { th = t0; nrm = (tMax.x - tDelta.x > tMax.y - tDelta.y) ? vec3(-stp.x,0,0) : vec3(0,0,-stp.y); }
      else { th = (surf - ro.y)/rd.y; nrm = vec3(0,1,0); }
      tHit = th; hp = ro + rd*th;
      if (water && nrm.y > 0.5) mat = 3; else mat = 1;
      if (isLava(cell) && nrm.y > 0.5) mat = 4;
      int tt = torchAt(cell); if (tt==1 && nrm.y>0.5) mat=5; if (tt==2) mat=6;
      break;
    }
    t0 = tExit;
    if (t0 > renderDist*1.05) break;
    if (tMax.x < tMax.y) { tMax.x += tDelta.x; cell.x += stp.x; } else { tMax.y += tDelta.y; cell.y += stp.y; }
  }
  // pochodnia: patyk nad blokiem
  // chmury (płaska warstwa jak "Fast" w MC, y=192)
  float tc = (192.33 - ro.y)/rd.y;
  bool cloud = false;
  if (rd.y > 0.0 && tc > 0.0 && tc < tHit && tc < renderDist*4.0) {
    vec2 cp = (ro.xz + rd.xz*tc)/12.0;
    if (vnoise(floor(cp)*0.37) > 0.62) { cloud = true; tHit = tc; }
  }

  float depth = 1.0;
  if (tHit < 1e8) {
    float zv = tHit * dot(rd, camRot*vec3(0,0,-1));
    float nd = (m22*(-zv) + m32)/zv;
    depth = nd*0.5+0.5;
    float amb = mix(0.12, 1.0, dayL);
    if (cloud) {
      col = mix(vec3(0.12,0.13,0.16), vec3(1.0), dayL) * mix(vec3(1), vec3(1.0,0.8,0.7), (1.0-smoothstep(0.,0.4,sunDir.y))*dayL);
    } else {
      vec2 bc = floor(hp.xz + nrm.xz*-0.01);
      float y = hp.y;
      float n = h21(floor(hp.xz*16.0 - nrm.xz*0.01) + floor(y*16.0)*7.1)*0.18 - 0.09;
      vec3 base;
      float hh = height(bc);
      if (mat==3) base = vec3(0.17,0.32,0.62) + n*0.3;
      else if (mat==4) base = vec3(1.0,0.48,0.08) + vec3(n*0.4, n*0.6, 0.0);
      else if (mat==5) base = vec3(1.0,0.85,0.45);
      else if (mat==6) base = vec3(0.98,0.85,0.55)+n*0.4;
      else if (hh > 118.0 && nrm.y>0.5) base = vec3(0.95,0.97,1.0)+n*0.2;
      else if (hh > 100.0) base = vec3(0.5,0.5,0.52)+n;
      else if (hh < 65.0) base = vec3(0.86,0.8,0.58)+n;
      else if (nrm.y>0.5) base = vec3(0.36,0.6,0.22)+n;
      else base = (fract(y) > 0.8 ? vec3(0.36,0.6,0.22) : vec3(0.52,0.37,0.24))+n;
      float face = nrm.y > 0.5 ? 1.0 : (abs(nrm.x) > 0.5 ? 0.6 : 0.8);
      // światło bloków (pochodnie, lawa) przy płaskowyżu
      float bl = 0.0;
      bl = max(bl, 1.0 - length(hp.xz - vec2(6.0,-30.0))/12.0);
      bl = max(bl, 1.0 - length(hp.xz - vec2(-3.0,-22.0))/9.0);
      bl = max(bl, 1.0 - length(hp.xz - vec2(14.0,-21.0))/9.0);
      bl = max(bl, 1.0 - length(hp.xz - vec2(-6.0,-31.0))/10.0);
      vec3 light = vec3(amb) + vec3(1.0,0.8,0.55)*clamp(bl,0.,1.)*0.9*(1.0-dayL*0.6);
      if (mat>=4) col = base; else col = base*face*min(light, vec3(1.1));
    }
    // vanilla mgła odległości (jak MC: koniec = render distance)
    float fs = renderDist - clamp(renderDist/10.0, 4.0, 64.0);
    float fo = clamp((tHit - fs)/(renderDist - fs), 0.0, 1.0);
    if (!cloud) col = mix(col, fogCol, fo);
  } else {
    col = skyColor(rd);
  }
  frag = vec4(clamp(col,0.,1.),1.0);
  gl_FragDepth = depth;
}
