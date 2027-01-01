#version 300 es
precision highp float;
in vec3 vPos, vNor, vObj, vOn; in float vAo;
uniform vec3 uEye, uColor, uGlow, uLamp, uLampAt; uniform float uRough, uMetal, uClear, uBump, uPearl, uGlowK, uLampK, uBack, uFade;
// Segundo color y dibujo de la pintura, acabados especiales y calcomanías.
uniform vec3 uSecond; uniform vec4 uSpan; uniform int uStyle; uniform float uTime, uHue, uNeon, uSpark, uShift, uMist, uSoft; uniform vec2 uArtOn; uniform sampler2D uArtF, uArtB;
out vec4 oCol;
float band(float x, float a, float b, float s){ return smoothstep(a - s, a + s, x) * (1.0 - smoothstep(b - s, b + s, x)); }
// Un estudio de fotos inventado: luz grande arriba, dos tiras a los lados y piso oscuro.
vec3 studio(vec3 d, float r){
    float s = 0.05 + r * 0.75; float up = d.y * 0.5 + 0.5;
    vec3 c = mix(vec3(0.030, 0.036, 0.070), vec3(0.20, 0.23, 0.34), smoothstep(0.1, 1.0, up));
    vec2 p = d.xy / max(0.25, abs(d.z) + 0.35);
    float soft = mix(1.0, 0.42, r);
    c += vec3(2.6, 2.5, 2.35) * soft * band(d.y, 0.50, 0.93, s * 0.7) * band(p.x, -1.1, 0.75, s) * step(-0.6, d.z);
    c += vec3(0.75, 0.95, 1.5) * soft * band(p.x, 1.25, 2.1, s) * band(d.y, -0.55, 0.65, s);
    c += vec3(1.25, 0.85, 0.62) * 0.7 * soft * band(p.x, -2.3, -1.45, s) * band(d.y, -0.6, 0.5, s);
    // Cromo: cielo arriba, piso abajo y la línea del horizonte en medio.
    if (r < 0.08) { float h = d.y + 0.06 * sin(d.x * 5.0) - 0.02; c = c * 0.7 + (h > 0.0 ? mix(vec3(0.95, 1.0, 1.08), vec3(0.16, 0.26, 0.55), smoothstep(0.0, 0.75, h)) : mix(vec3(0.05, 0.05, 0.08), vec3(0.62, 0.60, 0.62), smoothstep(0.0, 0.65, -h))) * smoothstep(0.0, 0.03, abs(h)) ; }
    return c;
}
const vec3 KEY = vec3(-0.44, 0.62, 0.65), RIM = vec3(0.80, 0.10, -0.59);
vec3 dome(vec3 n){ float u = n.y * 0.5 + 0.5; return mix(vec3(0.13, 0.13, 0.20), vec3(0.46, 0.50, 0.62), u) + vec3(1.10, 1.06, 0.98) * pow(max(0.0, dot(n, KEY) * 0.82 + 0.18), 1.4) + vec3(0.25, 0.32, 0.55) * max(0.0, dot(n, RIM)); }
float shine(vec3 n, vec3 v, vec3 l, float r){ vec3 h = normalize(l + v); float a = r * r, d = max(0.0, dot(n, h)); float k = d * d * (a * a - 1.0) + 1.0; return max(0.0, dot(n, l)) * a * a / (3.1416 * k * k); }
float hash(vec3 p){ return fract(sin(dot(p, vec3(12.9898, 78.233, 37.719))) * 43758.5453); }
vec3 hash3(vec3 p){ return fract(sin(vec3(dot(p, vec3(127.1, 311.7, 74.7)), dot(p, vec3(269.5, 183.3, 246.1)), dot(p, vec3(113.5, 271.9, 124.6)))) * 43758.5453); }
float noise(vec3 p){ vec3 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f); vec2 e = vec2(0.0, 1.0);
    return mix(mix(mix(hash(i), hash(i + e.yxx), f.x), mix(hash(i + e.xyx), hash(i + e.yyx), f.x), f.y), mix(mix(hash(i + e.xxy), hash(i + e.yxy), f.x), mix(hash(i + e.xyy), hash(i + e.yyy), f.x), f.y), f.z); }
float fbm(vec3 p){ float a = 0.5, s = 0.0; for (int i = 0; i < 4; i++) { s += a * noise(p); p = p * 2.03 + 17.1; a *= 0.5; } return s / 0.9375; }
// Distancia a la orilla entre dos celdas: grietas.
float cracks(vec2 p){ vec2 i = floor(p), f = fract(p), m = vec2(0.0), c = vec2(0.0); float d = 9.0;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) { vec2 g = vec2(x, y); vec2 q = g + hash3(vec3(i + g, 3.0)).xy - f; float l = dot(q, q); if (l < d) { d = l; m = q; c = g; } }
    d = 9.0; for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) { vec2 g = c + vec2(x, y); vec2 q = g + hash3(vec3(i + g, 3.0)).xy - f; vec2 e = q - m; if (dot(e, e) > 0.0001) d = min(d, dot(0.5 * (m + q), normalize(e))); } return d; }
float comb(vec2 p){ vec2 r = vec2(1.0, 1.7320508), h = r * 0.5; vec2 a = mod(p, r) - h, b = mod(p - h, r) - h; vec2 g = abs(dot(a, a) < dot(b, b) ? a : b); return max(dot(g, normalize(r)), g.x); }
vec3 turn(vec3 c, float a){ const vec3 k = vec3(0.57735); float q = cos(a); return max(vec3(0.0), c * q + cross(k, c) * sin(a) + k * dot(k, c) * (1.0 - q)); }
// Lo que va pintado. En "lit" regresa cuánto brilla con luz propia.
vec3 paint(vec3 o, out float lit, inout float rough){
    lit = 0.0; vec3 a = uColor, b = uSecond; vec2 q = (o.xy - uSpan.xy) / uSpan.zw; float t = 0.0, fl = uTime;
    if (uStyle == 0) return a;
    if (uStyle <= 4) { t = uStyle == 1 ? 0.5 - q.y * 0.5 : uStyle == 2 ? 0.5 + q.x * 0.5 : uStyle == 3 ? 0.5 + (q.x - q.y) * 0.30 : length(q) * 0.85; if (fl != 0.0) t = abs(fract(t * 0.5 + fl * 0.16) * 2.0 - 1.0); return mix(a, b, smoothstep(0.08, 0.92, t)); }
    if (uStyle == 5) { float n = fbm(o * 4.2 + 3.0), m = fbm(o * 4.2 + 31.0), d = fbm(o * 5.0 + 57.0); vec3 c = mix(a, b, smoothstep(0.50, 0.515, n)); c = mix(c, a * 0.38, smoothstep(0.555, 0.57, m)); return mix(c, mix(a, b, 0.5) * 1.5, smoothstep(0.60, 0.615, d)); }
    if (uStyle == 6) { vec2 p = o.xy * 26.0 + o.z * 9.0; vec2 i = floor(p), f = fract(p); float w = mod(i.x + i.y, 4.0); float up = step(w, 1.5); float s = up > 0.5 ? f.x : f.y; float k = 0.35 + 0.65 * sin(s * 3.1416); rough = mix(rough, 0.32, 0.7); return mix(a, b, clamp(k * (up > 0.5 ? 0.85 : 0.32), 0.0, 1.0)); }
    if (uStyle == 7) { float n = fbm(o * 2.6 + vec3(fl * 0.05)); float v = abs(sin((o.x * 1.3 + o.y * 2.1 + n * 4.6) * 2.4)); float w = abs(sin((o.x * 2.7 - o.y * 1.4 + n * 6.5) * 2.0)); t = pow(1.0 - v, 7.0) + 0.45 * pow(1.0 - w, 12.0); return mix(a * (0.86 + 0.24 * n), b, clamp(t, 0.0, 1.0)); }
    if (uStyle == 8) { float n = fbm(o * 2.1 + vec3(fl * 0.06, 0.0, 2.0)), m = fbm(o * 4.4 + 11.0); float c = smoothstep(0.40, 0.78, n) * (0.45 + 0.9 * m); vec3 col = a * (0.6 + 0.5 * m) + b * c * 1.25 + b.gbr * smoothstep(0.52, 0.85, m) * c * 0.7; vec3 g = o * 30.0, i = floor(g); vec3 h = hash3(i); float st = step(0.90, h.z) * smoothstep(0.30 * (0.35 + h.x), 0.0, length(fract(g) - 0.3 - 0.4 * h)); if (fl != 0.0) st *= 0.55 + 0.45 * sin(fl * 2.5 + h.x * 40.0); lit = c * 0.16 + st; return col + vec3(0.95, 0.97, 1.0) * st; }
    if (uStyle == 9) { float s = fract((o.x + o.y * 0.55 + o.z * 0.2) * 5.0 + fl * 0.35); float w = fwidth((o.x + o.y * 0.55) * 5.0) + 0.01; return mix(a, b, smoothstep(0.0, w, s) * (1.0 - smoothstep(0.42, 0.42 + w, s))); }
    if (uStyle == 10) { float d = 0.0; for (int j = 0; j < 3; j++) { float k = j == 0 ? 6.0 : j == 1 ? 13.0 : 27.0; vec3 g = o * k + float(j) * 7.3, i = floor(g), h = hash3(i); float r = (0.10 + 0.34 * h.x * h.x) * step(0.45, h.y); d = max(d, smoothstep(r, r - 0.06, length(fract(g) - 0.45 - 0.1 * h))); } return mix(a, b, d); }
    if (uStyle == 11) { float n = (noise(o * 2.6 + 4.0 + vec3(0.0, 0.0, fl * 0.07)) + 0.35 * noise(o * 5.2 + 9.0)) * 8.0; float w = fwidth(n) + 0.02; float l = abs(fract(n) - 0.5); return mix(a, b, 1.0 - smoothstep(0.045, 0.045 + w, l)); }
    if (uStyle == 12) { float d = cracks(o.xy * 3.6 + o.z * 1.4); float k = 1.0 - smoothstep(0.015, 0.055, d), e = exp(-d * 9.0); float p = fl != 0.0 ? 0.75 + 0.25 * sin(fl * 2.2 + o.x * 5.0) : 1.0; lit = (k * 0.9 + e * 0.16) * p; return mix(a * (0.75 + 0.5 * fbm(o * 7.0)), b, k); }
    if (uStyle == 13) { float d = comb((o.xy + o.z * 0.3) * 8.5); float w = fwidth(d) + 0.01; float k = smoothstep(0.43 - w, 0.43 + w, d); float p = fl != 0.0 ? 0.5 + 0.5 * sin(o.x * 4.0 - fl * 2.0) : 0.0; lit = k * p * 0.6; return mix(a, b, k); }
    // Hojas de tigre: rayas que se adelgazan y se rompen.
    { float n = fbm(o * 3.2 + 9.0); float s = sin(o.y * 30.0 + n * 11.0 + abs(o.x) * 9.0); return mix(a, b, smoothstep(0.30, 0.42, s * (0.55 + 0.75 * noise(o * 5.0 + 40.0)))); }
}
vec3 tone(vec3 x){ x *= 0.92; return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }
void main(){
    vec3 n = normalize(vNor), v = normalize(uEye - vPos); if (!gl_FrontFacing) n = -n;
    float rough = uRough, ao = vAo, lit; vec3 base = paint(vObj, lit, rough); if (uHue != 0.0) base = turn(base, uHue);
    if (uShift > 0.0) { float k = pow(1.0 - clamp(dot(n, v), 0.0, 1.0), 1.3); float h = clamp(k * 1.5 + 0.18 * sin(vObj.x * 3.0 + vObj.y * 2.0), 0.0, 1.0); base = mix(uColor, mix(uSecond, turn(uSecond, 1.4), smoothstep(0.55, 1.0, h)), smoothstep(0.05, 0.75, h)); if (uHue != 0.0) base = turn(base, uHue); }
    vec4 art = vec4(0.0); if (uArtOn.x + uArtOn.y > 0.0) { vec2 a = vec2(vObj.x * 0.45 + 0.5, 0.48276 - vObj.y * 0.62069); if (vOn.z > 0.06 && uArtOn.x > 0.0) art = texture(uArtF, a) * smoothstep(0.06, 0.20, vOn.z); else if (vOn.z < -0.06 && uArtOn.y > 0.0) art = texture(uArtB, vec2(1.0 - a.x, a.y)) * smoothstep(0.06, 0.20, -vOn.z); }
    if (art.a > 0.0) { vec3 ink = pow(clamp(art.rgb / max(art.a, 0.004), 0.0, 1.0), vec3(2.2)); base = mix(base, ink, art.a); lit *= 1.0 - art.a; }
    float metal = uMetal * (1.0 - art.a), clear = uClear * (1.0 - art.a * 0.96); rough = mix(rough, 0.34, art.a);
    if (uBump > 0.0) {
        // Puntitos de agarre.
        vec3 a = abs(vOn); vec2 q = (a.z > a.x ? vObj.xy : vObj.zy) * 74.0; q.x += 0.5 * step(0.5, fract(q.y * 0.5)); vec2 f = fract(q) - 0.5; float l = length(f);
        float k = smoothstep(0.34, 0.16, l) * uBump; n = normalize(n + (mat3(1.0) * vec3(f * k * 1.1, 0.0))); ao *= 1.0 - 0.30 * uBump * smoothstep(0.20, 0.48, l);
    }
    float nv = clamp(dot(n, v), 0.0, 1.0); vec3 r = reflect(-v, n);
    vec3 f0 = mix(vec3(0.045), base, metal); float fr = pow(1.0 - nv, 5.0); vec3 F = f0 + (max(vec3(1.0 - rough), f0) - f0) * fr;
    vec3 spec = studio(r, rough) * F * mix(1.0, 0.55, rough) * smoothstep(0.0, 0.55, ao + 0.15);
    spec += F * (shine(n, v, KEY, max(rough, 0.16)) * vec3(1.9, 1.85, 1.75) + shine(n, v, RIM, max(rough, 0.22)) * vec3(0.9, 1.1, 1.6)) * ao;
    if (uPearl > 0.0) { float t = nv * 5.0 + vObj.x * 0.8; vec3 ir = 0.5 + 0.5 * cos(6.2831 * (vec3(0.0, 0.33, 0.67) + t * 0.22)); base = mix(base, base * (0.55 + 0.9 * ir), uPearl * 0.75); spec += ir * pow(1.0 - nv, 2.0) * 0.28 * uPearl; }
    if (uSpark > 0.0) { for (int j = 0; j < 2; j++) { vec3 g = vObj * (j == 0 ? 95.0 : 160.0), i = floor(g), h = hash3(i); vec3 m = normalize(n + (h - 0.5) * 1.5); float k = pow(max(0.0, dot(m, normalize(KEY + v))), 48.0) + 0.55 * pow(max(0.0, dot(m, normalize(RIM + v))), 30.0) + 0.5 * pow(max(0.0, m.y), 60.0); k *= smoothstep(0.55, 0.2, length(fract(g) - 0.5)) * step(0.35, h.z); spec += mix(base, vec3(1.0), 0.55) * k * 3.2 * uSpark * ao * (1.0 - art.a); } }
    if (uSoft > 0.0) { spec *= 1.0 - 0.85 * uSoft; base += (base * 0.9 + 0.05) * pow(1.0 - nv, 2.4) * uSoft; }
    vec3 dif = base * dome(n) * (1.0 - metal) * ao;
    // La luz del propio control ilumina lo que tiene cerca.
    vec3 ld = uLampAt - vPos; float dd = dot(ld, ld); vec3 lamp = uLamp * uLampK * (0.045 / (0.03 + dd)) * (0.35 + 0.65 * max(0.0, dot(n, normalize(ld)))) * ao;
    vec3 c = dif + spec + lamp * mix(base, vec3(1.0), 0.25) + uGlow * uGlowK + base * lit * 1.5 + base * uNeon * (0.62 + 0.75 * pow(1.0 - nv, 2.0)) * (1.0 - art.a); float al = 1.0;
    if (uClear > 0.0 && clear > 0.03) {
        // Plástico transparente: se ve más en las orillas y deja pasar lo de adentro teñido.
        float e = pow(1.0 - nv, 2.2); al = mix(mix(0.13 + 0.16 * uClear, 0.90, max(uMist * 0.62, art.a)), 0.90, e); vec3 body = base * (dome(n) * 0.85 + 0.18 + 0.55 * e) + lamp * 1.5;
        if (uBack > 0.5) { al *= 0.75; c = body * 0.55 * al + spec * 0.35 + uGlow * uGlowK; } else c = body * al * mix(0.8, 1.0, ao) + spec * 1.25 + uGlow * uGlowK; al = clamp(al + dot(spec, vec3(0.33)) * 0.6, 0.0, 1.0);
        c = tone(c); oCol = vec4(pow(c, vec3(1.0 / 2.2)) * uFade, al * uFade); return;
    }
    c = pow(tone(c), vec3(1.0 / 2.2)); c += (hash(vPos) - 0.5) / 255.0; oCol = vec4(c * uFade, uFade);
}
