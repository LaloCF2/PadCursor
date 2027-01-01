#version 300 es
precision highp float;
in vec3 vPos, vNor, vObj, vOn; in float vAo;
uniform vec3 uEye, uColor, uGlow, uLamp, uLampAt; uniform float uRough, uMetal, uClear, uBump, uPearl, uGlowK, uLampK, uBack, uFade;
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
    return c;
}
const vec3 KEY = vec3(-0.44, 0.62, 0.65), RIM = vec3(0.80, 0.10, -0.59);
vec3 dome(vec3 n){ float u = n.y * 0.5 + 0.5; return mix(vec3(0.13, 0.13, 0.20), vec3(0.46, 0.50, 0.62), u) + vec3(1.10, 1.06, 0.98) * pow(max(0.0, dot(n, KEY) * 0.82 + 0.18), 1.4) + vec3(0.25, 0.32, 0.55) * max(0.0, dot(n, RIM)); }
float shine(vec3 n, vec3 v, vec3 l, float r){ vec3 h = normalize(l + v); float a = r * r, d = max(0.0, dot(n, h)); float k = d * d * (a * a - 1.0) + 1.0; return max(0.0, dot(n, l)) * a * a / (3.1416 * k * k); }
float hash(vec3 p){ return fract(sin(dot(p, vec3(12.9898, 78.233, 37.719))) * 43758.5453); }
vec3 tone(vec3 x){ x *= 0.92; return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }
void main(){
    vec3 n = normalize(vNor), v = normalize(uEye - vPos); if (!gl_FrontFacing) n = -n;
    vec3 base = uColor; float rough = uRough; float ao = vAo;
    if (uBump > 0.0) {
        // Puntitos de agarre.
        vec3 a = abs(vOn); vec2 q = (a.z > a.x ? vObj.xy : vObj.zy) * 74.0; q.x += 0.5 * step(0.5, fract(q.y * 0.5)); vec2 f = fract(q) - 0.5; float l = length(f);
        float k = smoothstep(0.34, 0.16, l) * uBump; n = normalize(n + (mat3(1.0) * vec3(f * k * 1.1, 0.0))); ao *= 1.0 - 0.30 * uBump * smoothstep(0.20, 0.48, l);
    }
    float nv = clamp(dot(n, v), 0.0, 1.0); vec3 r = reflect(-v, n);
    vec3 f0 = mix(vec3(0.045), base, uMetal); float fr = pow(1.0 - nv, 5.0); vec3 F = f0 + (max(vec3(1.0 - rough), f0) - f0) * fr;
    vec3 spec = studio(r, rough) * F * mix(1.0, 0.55, rough) * smoothstep(0.0, 0.55, ao + 0.15);
    spec += F * (shine(n, v, KEY, max(rough, 0.16)) * vec3(1.9, 1.85, 1.75) + shine(n, v, RIM, max(rough, 0.22)) * vec3(0.9, 1.1, 1.6)) * ao;
    if (uPearl > 0.0) { float t = nv * 5.0 + vObj.x * 0.8; vec3 ir = 0.5 + 0.5 * cos(6.2831 * (vec3(0.0, 0.33, 0.67) + t * 0.22)); base = mix(base, base * (0.55 + 0.9 * ir), uPearl * 0.75); spec += ir * pow(1.0 - nv, 2.0) * 0.28 * uPearl; }
    vec3 dif = base * dome(n) * (1.0 - uMetal) * ao;
    // La luz del propio control ilumina lo que tiene cerca.
    vec3 ld = uLampAt - vPos; float dd = dot(ld, ld); vec3 lamp = uLamp * uLampK * (0.045 / (0.03 + dd)) * (0.35 + 0.65 * max(0.0, dot(n, normalize(ld)))) * ao;
    vec3 c = dif + spec + lamp * mix(base, vec3(1.0), 0.25) + uGlow * uGlowK; float al = 1.0;
    if (uClear > 0.0) {
        // Plástico transparente: se ve más en las orillas y deja pasar lo de adentro teñido.
        float e = pow(1.0 - nv, 2.2); al = mix(0.13 + 0.16 * uClear, 0.88, e); vec3 body = base * (dome(n) * 0.85 + 0.18 + 0.55 * e) + lamp * 1.5;
        if (uBack > 0.5) { al *= 0.75; c = body * 0.55 * al + spec * 0.35 + uGlow * uGlowK; } else c = body * al * mix(0.8, 1.0, ao) + spec * 1.25 + uGlow * uGlowK; al = clamp(al + dot(spec, vec3(0.33)) * 0.6, 0.0, 1.0);
        c = tone(c); oCol = vec4(pow(c, vec3(1.0 / 2.2)) * uFade, al * uFade); return;
    }
    c = pow(tone(c), vec3(1.0 / 2.2)); c += (hash(vPos) - 0.5) / 255.0; oCol = vec4(c * uFade, uFade);
}
