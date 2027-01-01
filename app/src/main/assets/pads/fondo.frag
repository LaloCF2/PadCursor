#version 300 es
precision highp float;
// Fondo del fondo de pantalla vivo.
in vec2 vAt; out vec4 oCol; uniform vec3 uA, uB; uniform int uStyle; uniform float uTime, uAspect, uPulse; uniform vec2 uAt;
float hash(vec2 p){ return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float noise(vec2 p){ vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f); return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y); }
float fbm(vec2 p){ float a = 0.5, s = 0.0; for (int i = 0; i < 4; i++) { s += a * noise(p); p = p * 2.03 + 9.7; a *= 0.5; } return s; }
void main(){
    vec2 k = uAspect < 1.0 ? vec2(1.0, 1.0 / uAspect) : vec2(uAspect, 1.0); vec2 p = vAt * k - uAt * k; float l = length(p); vec3 c;
    vec3 base = mix(uA * 0.30, uA, clamp(0.5 + vAt.y * 0.35, 0.0, 1.0));
    if (uStyle == 0) {
        // Ondas que salen del control, como las de la app.
        c = base + uB * 0.35 * exp(-l * l * 1.1); float w = l * 2.6 - uTime * 0.16; float f = fract(w), a = exp(-l * 0.62); float e = fwidth(w) * 1.6;
        float r = smoothstep(0.0, e, f) * (1.0 - smoothstep(0.045, 0.045 + e, f)); c += uB * r * a * (0.34 + 0.9 * uPulse) + uB * (1.0 - f) * a * 0.06;
    } else if (uStyle == 1) {
        // Luces desenfocadas que flotan.
        c = base + uB * 0.16 * exp(-l * l); for (int i = 0; i < 16; i++) { float n = float(i); vec2 h = vec2(hash(vec2(n, 1.3)), hash(vec2(n, 7.7))); float s = 0.10 + 0.24 * hash(vec2(n, 3.1)); vec2 q = vec2(h.x * 2.4 - 1.2 + 0.10 * sin(uTime * 0.13 + n * 2.0), fract(h.y + uTime * (0.006 + 0.010 * h.x)) * 2.6 - 1.3) * k; float d = length(vAt * k - q); float o = (1.0 - smoothstep(s - 0.03, s + 0.02, d)) * (0.55 + 0.45 * smoothstep(0.0, s, d)); c += mix(uB, mix(uA, vec3(1.0), 0.5), h.x * 0.55) * o * 0.13 * (0.7 + 0.3 * sin(uTime * 0.5 + n)) * (1.0 + uPulse); }
    } else if (uStyle == 2) {
        // Nubes de color y estrellas.
        vec2 q = vAt * k * 1.1; float n = fbm(q * 1.5 + vec2(uTime * 0.012, 3.0)), m = fbm(q * 2.7 - vec2(uTime * 0.016, 0.0) + n * 1.6); c = uA * (0.14 + 0.35 * m) + uB * smoothstep(0.30, 0.85, n * 0.6 + m * 0.6) * (0.42 + 0.5 * uPulse) + uB.gbr * 0.22 * smoothstep(0.55, 0.9, m);
        for (int i = 0; i < 2; i++) { vec2 g = (vAt * k + float(i) * 3.1) * (i == 0 ? 15.0 : 28.0), id = floor(g); float h = hash(id); vec2 o = vec2(hash(id + 4.1), hash(id + 9.2)) * 0.6 + 0.2; c += vec3(0.9, 0.95, 1.0) * step(0.82, h) * smoothstep(0.075, 0.0, length(fract(g) - o)) * (0.45 + 0.55 * sin(uTime * (0.5 + h) + h * 60.0)); }
    } else if (uStyle == 3) {
        // Cinta de olas.
        c = base; for (int i = 0; i < 5; i++) { float n = float(i); float y = -0.25 - n * 0.24 + 0.16 * sin(vAt.x * k.x * (1.3 + n * 0.25) + uTime * (0.22 + n * 0.05) + n * 1.9) * (1.0 + uPulse); float d = y * k.y * 0.75 - vAt.y * k.y; float e = fwidth(d) * 1.5; c = mix(c, mix(uB, uA * 0.5, n / 5.0) * (0.55 + 0.25 * exp(-max(d, 0.0) * 5.0)), smoothstep(0.0, e, d) * 0.55); }
    } else c = base + uB * (0.30 + 0.3 * uPulse) * exp(-l * l * 0.9);
    c *= 1.0 - 0.28 * smoothstep(0.7, 2.2, length(vAt * k)); c = pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)); c += (hash(gl_FragCoord.xy) - 0.5) / 255.0; oCol = vec4(c, 1.0);
}
