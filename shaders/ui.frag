#version 450
/* Porpoise UI fragment shader. One pipeline, one shader: p0.x picks what the
 * quad is.
 *
 *  p0 = (kind, corner radius px, border px, glow px)
 *  p1 = (quad w px, quad h px, shape w px, shape h px)   shape <= quad (glow margin)
 *  p2 = (bottom gradient multiplier, top sheen, subtype, rotation / extra)
 *  bcolor = border and glow colour
 */
layout(location = 0) in vec2 v_uv;
layout(location = 1) in vec2 v_local;
layout(location = 2) in vec4 v_color;
layout(location = 3) flat in vec4 v_p0;
layout(location = 4) flat in vec4 v_p1;
layout(location = 5) flat in vec4 v_p2;
layout(location = 6) flat in vec4 v_bcolor;

layout(set = 0, binding = 0) uniform sampler2D tex;
layout(push_constant) uniform Push {
    vec4 screen; /* width px, height px, time s, background dim 0..1 */
    vec4 extra;  /* still background (0/1), background kind, colour filter, panel style */
    vec4 look0;  /* the theme's first light (rgb), w: its effect strength */
    vec4 look1;  /* the theme's second light (rgb), w: spare */
    vec4 origin; /* xy: where the design area starts in the frame (Android's wider screens), zw: spare */
} pc;

layout(location = 0) out vec4 o;

const int K_IMAGE = 0;
const int K_PANEL = 1;
const int K_TEXT = 2;
const int K_BACKGROUND = 3;
const int K_GLYPH = 4;
const int K_COVER = 5;
const int K_BLOB = 6;
const int K_REFLECTION = 7;
const int K_GLASS = 8;
const int K_FX = 9; /* a full-screen overlay: p2.z picks it (1 tube, 2 terminal, 3 tape) */

/* Background kinds (pc.extra.y): the theme's room. */
const int BG_ROOM = 0;      /* Porpoise: the grid room */
const int BG_MIDNIGHT = 1;  /* black, for OLED screens */
const int BG_MINIMAL = 2;   /* a quiet gradient */
const int BG_CUBE = 3;      /* a glass cube turning over an endless grid */
const int BG_BROADCAST = 4; /* a tube TV between channels */
const int BG_TERMINAL = 5;  /* phosphor on black */
const int BG_DEPTH = 6;     /* a deep space of floating panes */
const int BG_AURORA = 7;    /* northern lights over a night sky */
const int BG_AERO = 8;      /* a bright sky with glossy bubbles */
const int BG_DOTS = 9;      /* a dark grid, a dot-matrix display's */
const int BG_SYNTH = 10;    /* a neon sunset over a racing grid */
const int BG_PAPER = 11;    /* warm paper */
const int BG_CRYSTAL = 12;  /* light split by a prism */
const int BG_STARCUBE = 13; /* black, a fine grid far below */
const int BG_PIXEL = 14;    /* 8-Bit: a pixel-art night, hills and clouds drifting */
const int BG_BEIGE = 15;    /* Beige: a home computer's warm plastic */
const int BG_CLEAR = 16;    /* Translucent: see-through colored plastic, its insides showing */
const int BG_ARCADE = 17;   /* Arcade: cabinets glowing along the wall, a carpet that glows */
const int BG_AMBIENT = 18;  /* Porpoise (4.1): a dark room lit by the chosen game's own colours */

float sdRoundBox(vec2 p, vec2 b, float r)
{
    r = min(r, min(b.x, b.y));
    vec2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float sdSegment(vec2 p, vec2 a, vec2 b)
{
    vec2 pa = p - a, ba = b - a;
    float h = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0);
    return length(pa - ba * h);
}

/* Equilateral triangle pointing up on screen (y grows downward). */
float sdTriangleUp(vec2 p, float r)
{
    p.y = -p.y;
    const float k = sqrt(3.0);
    p.x = abs(p.x) - r;
    p.y = p.y + r / k;
    if (p.x + k * p.y > 0.0)
        p = vec2(p.x - k * p.y, -k * p.x - p.y) / 2.0;
    p.x -= clamp(p.x, -2.0 * r, 0.0);
    return -length(p) * sign(p.y);
}

vec2 rotate(vec2 p, float a)
{
    float c = cos(a), s = sin(a);
    return vec2(c * p.x - s * p.y, s * p.x + c * p.y);
}

float coverage(float d)
{
    float aa = max(fwidth(d), 1e-4) * 0.75;
    return 1.0 - smoothstep(-aa, aa, d);
}

vec3 spectrum(float h)
{
    return 0.5 + 0.5 * cos(6.28318 * (h + vec3(0.0, 0.33, 0.67)));
}

float hash(vec2 q)
{
    return fract(sin(dot(q, vec2(12.9898, 78.233))) * 43758.5453);
}

float noise(vec2 q)
{
    vec2 i = floor(q), f = fract(q);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), u.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), u.x), u.y);
}

float fbm(vec2 q)
{
    float s = 0.0, a = 0.5;
    for (int i = 0; i < 4; ++i)
    {
        s += a * noise(q);
        q = q * 2.03 + vec2(1.7, 9.2);
        a *= 0.5;
    }
    return s;
}

float now()
{
    return pc.screen.z * (1.0 - pc.extra.x);
}

/* look1.w: 1 a flat theme; else 0..0.5, how calm (0..1) its room and glass are. */
float flat_k()
{
    return pc.look1.w > 0.75 ? 1.0 : 0.0;
}
float calm_k()
{
    return pc.look1.w > 0.75 ? 0.0 : clamp(pc.look1.w * 2.0, 0.0, 1.0);
}

/* Grid lines of cell size 1 at g, about one pixel wide. */
float grid_lines(vec2 g, float width)
{
    vec2 f = abs(fract(g + 0.5) - 0.5) / max(fwidth(g), vec2(1e-4));
    return 1.0 - min(min(f.x, f.y) / width, 1.0);
}

/* The grid room: a floor in perspective, a faint back wall, and slow light. */
vec3 room(vec2 uv)
{
    vec2 res = pc.screen.xy;
    float t = now();
    float aspect = res.x / res.y;
    float horizon = 0.53;
    vec3 c_cyan = pc.look0.rgb;
    vec3 c_lav = pc.look1.rgb;
    vec3 base = mix(vec3(0.010, 0.016, 0.040), c_cyan * 0.03 + c_lav * 0.02, 0.35);

    vec3 col = mix(base, base * 1.6 + vec3(0.0, 0.0, 0.005), smoothstep(0.0, horizon, uv.y));
    float lines = 0.0;

    if (uv.y > horizon)
    {
        float depth = 0.30 / (uv.y - horizon);
        vec2 g = vec2((uv.x - 0.5) * aspect * depth * 7.0, depth * 7.0 + t * 0.30);
        lines = grid_lines(g, 1.1) * 0.62 * exp(-depth * 0.10) * smoothstep(horizon, horizon + 0.05, uv.y);
        col += (c_cyan * 0.4 + c_lav * 0.3) * 0.07 * smoothstep(horizon, 1.0, uv.y);
    }
    else
    {
        vec2 g = vec2((uv.x - 0.5) * aspect * 16.0, (horizon - uv.y) * 16.0);
        lines = grid_lines(g, 1.1) * 0.30 * smoothstep(0.05, horizon, uv.y);
    }

    /* Broad soft lights that drift slowly. */
    vec2 p = vec2(uv.x * aspect, uv.y);
    vec2 cyan_at = vec2((0.16 + 0.05 * sin(t * 0.11)) * aspect, 0.86 + 0.03 * sin(t * 0.07));
    vec2 lav_at = vec2((0.86 + 0.04 * sin(t * 0.09 + 1.7)) * aspect, 0.74 + 0.04 * cos(t * 0.08));
    vec2 mid_at = vec2((0.5 + 0.18 * sin(t * 0.045)) * aspect, 0.95);
    float cyan = exp(-dot(p - cyan_at, p - cyan_at) / 0.10);
    float lav = exp(-dot(p - lav_at, p - lav_at) / 0.09);
    float mid = exp(-dot(p - mid_at, p - mid_at) / 0.05);
    /* Two soft beams from the top, swaying a little. */
    float beam_l = exp(-pow((uv.x - (0.22 + 0.02 * sin(t * 0.13))) / (0.06 + 0.10 * uv.y), 2.0)) * (1.0 - uv.y) * 0.55;
    float beam_r = exp(-pow((uv.x - (0.80 + 0.02 * cos(t * 0.12))) / (0.06 + 0.10 * uv.y), 2.0)) * (1.0 - uv.y) * 0.45;
    /* A slow sweep across the floor. */
    float sweep = exp(-pow((uv.x - fract(t * 0.025) * 1.6 + 0.3) / 0.18, 2.0)) * smoothstep(horizon, 1.0, uv.y);

    /* Calm: a fainter grid, no beams or sweep, softer light. */
    float calm = calm_k();
    lines *= mix(1.0, 0.30, calm);
    beam_l *= 1.0 - calm;
    beam_r *= 1.0 - calm;
    sweep *= 1.0 - calm;
    vec3 light = c_cyan * (cyan * 0.55 + mid * 0.30 + beam_l * 0.35 + sweep * 0.25) +
                 c_lav * (lav * 0.55 + beam_r * 0.35);
    col += light * 0.45 * mix(1.0, 0.70, calm);
    vec3 line_dim = mix(c_cyan, c_lav, 0.5) * vec3(0.3, 0.3, 0.55);
    vec3 line_col = mix(line_dim, mix(c_cyan, vec3(1.0), 0.25), clamp(cyan + mid + sweep, 0.0, 1.0));
    line_col = mix(line_col, mix(c_lav, vec3(1.0), 0.15), clamp(lav, 0.0, 1.0) * 0.6);
    col += line_col * lines * (0.22 + 0.9 * clamp(cyan + lav + mid + sweep + 0.15, 0.0, 1.0));

    vec2 vc = uv - 0.5;
    col *= 1.0 - dot(vc, vc) * 0.9;
    return col;
}

/* OLED: true black, a whisper of the accent at the very bottom. */
vec3 midnight(vec2 uv)
{
    float t = now();
    float glow = exp(-pow((uv.y - 1.08) / 0.16, 2.0)) * (0.6 + 0.4 * sin(uv.x * 3.0 + t * 0.2));
    return pc.look0.rgb * glow * 0.10;
}

/* Minimal: two quiet tones and a soft light from the top left. */
vec3 minimal(vec2 uv)
{
    vec3 top = pc.look0.rgb, bottom = pc.look1.rgb;
    vec3 col = mix(top, bottom, smoothstep(0.0, 1.0, uv.y * 0.8 + uv.x * 0.2));
    float light = exp(-dot(uv - vec2(0.15, -0.1), uv - vec2(0.15, -0.1)) / 0.35);
    col += vec3(light * 0.035);
    col += (hash(floor(uv * pc.screen.xy)) - 0.5) * 0.006; /* a little grain, no banding */
    return col;
}

/* A rounded box's distance, for the cube. */
float sd_cube(vec3 p, float b, float r)
{
    vec3 q = abs(p) - vec3(b - r);
    return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0) - r;
}

mat3 turn(float yaw, float pitch)
{
    float cy = cos(yaw), sy = sin(yaw), cp = cos(pitch), sp = sin(pitch);
    return mat3(cy, 0, -sy, 0, 1, 0, sy, 0, cy) * mat3(1, 0, 0, 0, cp, sp, 0, -sp, cp);
}

/* Cube: black, an indigo grid floor that runs on forever, and a translucent
 * cube turning over it with light catching its edges. */
vec3 cube(vec2 uv)
{
    vec2 res = pc.screen.xy;
    float t = now();
    float aspect = res.x / res.y;
    vec3 violet = pc.look0.rgb, glow_c = pc.look1.rgb;
    vec3 col = vec3(0.006, 0.004, 0.016) + violet * 0.025 * (1.0 - uv.y);

    float horizon = 0.62;
    if (uv.y > horizon)
    {
        float depth = 0.25 / (uv.y - horizon);
        vec2 g = vec2((uv.x - 0.5) * aspect * depth * 5.0, depth * 5.0 + t * 0.18);
        float l = grid_lines(g, 1.2) * exp(-depth * 0.12) * smoothstep(horizon, horizon + 0.06, uv.y);
        col += mix(violet, glow_c, 0.3) * l * 0.55;
        col += violet * 0.06 * smoothstep(horizon, 1.0, uv.y);
    }
    /* The horizon line glows. */
    col += glow_c * exp(-pow((uv.y - horizon) / 0.006, 2.0)) * 0.35;

    /* The cube: large, far back and dim, its edges lit; ray-marched only
     * where its bounding sphere is. */
    vec2 q = vec2((uv.x - 0.5) * aspect, uv.y - 0.40);
    vec3 ro = vec3(0.0, 0.0, -5.0), rd = normalize(vec3(q, 1.6));
    float size = 1.05;
    float bsr = size * 1.75;
    float bq = dot(ro, rd), bc = dot(ro, ro) - bsr * bsr;
    if (bq * bq - bc > 0.0)
    {
        mat3 m = turn(t * 0.12 + 0.6, 0.62 + 0.12 * sin(t * 0.09));
        float dist = max(-bq - sqrt(bq * bq - bc), 0.0), hit = 0.0;
        vec3 pos = ro;
        for (int i = 0; i < 48; ++i)
        {
            pos = ro + rd * dist;
            float d = sd_cube(m * pos, size, 0.10);
            if (d < 0.002)
            {
                hit = 1.0;
                break;
            }
            dist += d;
            if (dist > 9.0)
                break;
        }
        if (hit > 0.0)
        {
            vec3 lp = m * pos;
            vec3 e = vec3(0.002, 0.0, 0.0);
            vec3 n = normalize(vec3(sd_cube(lp + e.xyy, size, 0.10) - sd_cube(lp - e.xyy, size, 0.10),
                                    sd_cube(lp + e.yxy, size, 0.10) - sd_cube(lp - e.yxy, size, 0.10),
                                    sd_cube(lp + e.yyx, size, 0.10) - sd_cube(lp - e.yyx, size, 0.10)));
            vec3 a = abs(lp) / size;
            float mx = max(a.x, max(a.y, a.z));
            float second = a.x + a.y + a.z - mx - min(a.x, min(a.y, a.z));
            float edges = smoothstep(0.80, 0.93, second);
            /* Faces: a soft grid of tiles, as if the cube were made of them. */
            vec2 fuv = (a.x >= mx - 1e-3) ? lp.yz : (a.y >= mx - 1e-3) ? lp.xz : lp.xy;
            float tiles = grid_lines(fuv / size * 2.0, 1.4) * 0.5;
            float light = clamp(dot(n, normalize(vec3(-0.4, -0.7, -0.6))), 0.0, 1.0);
            vec3 body = violet * (0.10 + 0.22 * light) + glow_c * tiles * 0.20;
            col = mix(col, body, 0.55);
            col += mix(glow_c, vec3(1.0), 0.35) * edges * 0.38;
        }
    }
    col += violet * exp(-dot(q, q) / 0.10) * 0.06;
    vec2 vc = uv - 0.5;
    col *= 1.0 - dot(vc, vc) * 0.8;
    return col;
}

/* Broadcast: a tube TV's glass, a little bent, between channels: deep blue
 * light, rolling bars and grain. */
vec2 bend(vec2 uv, float k)
{
    vec2 c = uv * 2.0 - 1.0;
    c *= 1.0 + k * dot(c, c) * vec2(0.6, 0.9);
    return c * 0.5 + 0.5;
}

vec3 broadcast(vec2 uv)
{
    float t = now();
    vec2 b = bend(uv, 0.06 * pc.look0.w);
    vec3 col = mix(pc.look0.rgb, pc.look1.rgb, smoothstep(0.0, 1.0, b.y));
    float roll = smoothstep(0.0, 0.25, abs(fract(b.y * 0.7 - t * 0.05) - 0.5));
    col *= 0.85 + 0.15 * roll;
    col += (hash(floor(b * pc.screen.xy * 0.5) + floor(t * 24.0)) - 0.5) * 0.035;
    vec2 vc = b - 0.5;
    col *= 1.0 - dot(vc, vc) * 1.4;
    return max(col, 0.0);
}

/* Terminal: phosphor green on black, the glow of the tube's middle. */
vec3 terminal(vec2 uv)
{
    vec2 vc = uv - 0.5;
    vec3 col = pc.look0.rgb * (0.035 * exp(-dot(vc, vc) * 2.5));
    vec2 cell = uv * pc.screen.xy / 24.0;
    vec2 f = abs(fract(cell) - 0.5);
    float dot_ = smoothstep(0.06, 0.0, length(f - 0.5) - 0.0); /* dots at the cell corners */
    col += pc.look0.rgb * dot_ * 0.03;
    return col;
}

/* Depth: panes of glass floating at many depths, drifting toward you. */
vec3 depth_space(vec2 uv)
{
    vec2 res = pc.screen.xy;
    float t = now();
    float aspect = res.x / res.y;
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - 0.5);
    vec3 col = mix(vec3(0.004, 0.006, 0.02), pc.look1.rgb * 0.05, length(p));
    for (int layer = 0; layer < 6; ++layer)
    {
        float z = fract(float(layer) / 6.0 - t * 0.02); /* 0 far .. 1 near */
        float scale = mix(9.0, 1.4, z);
        vec2 g = p * scale + vec2(float(layer) * 7.3, float(layer) * 3.1);
        vec2 id = floor(g);
        vec2 f = fract(g) - 0.5;
        float r = hash(id + float(layer));
        if (r > 0.88)
        {
            float d = max(abs(f.x), abs(f.y)) - 0.28 - 0.1 * hash(id * 1.7);
            float rim = exp(-pow(d / (0.012 * scale), 2.0));
            float body = step(d, 0.0) * 0.12;
            float fade = smoothstep(0.0, 0.25, z) * smoothstep(1.0, 0.75, z);
            vec3 c = mix(pc.look0.rgb, pc.look1.rgb, hash(id + 3.0));
            col += c * (rim * 0.32 + body * 0.7) * fade * 0.45;
        }
    }
    /* A bright core far away that everything drifts out of. */
    col += pc.look0.rgb * exp(-dot(p, p) / 0.02) * 0.10;
    return col;
}

/* Aurora: ribbons of light over a starry night. */
vec3 aurora(vec2 uv)
{
    vec2 res = pc.screen.xy;
    float t = now();
    float aspect = res.x / res.y;
    vec3 col = mix(vec3(0.004, 0.010, 0.030), vec3(0.012, 0.030, 0.060), uv.y);
    float stars = step(0.9975, hash(floor(uv * res * 0.5))) * (0.5 + 0.5 * sin(t * 2.0 + hash(floor(uv * res)) * 30.0));
    col += vec3(stars) * 0.7 * (1.0 - uv.y);
    for (int i = 0; i < 3; ++i)
    {
        float fi = float(i);
        float x = uv.x * aspect * (1.2 + fi * 0.3) + fi * 2.1;
        float curve = 0.30 + 0.10 * fi + 0.10 * sin(x * 1.3 + t * 0.12 + fi) + 0.05 * fbm(vec2(x * 1.5, t * 0.05 + fi));
        float band = exp(-pow((uv.y - curve) / (0.05 + 0.03 * fi), 2.0));
        float rays = 0.5 + 0.5 * fbm(vec2(x * 6.0, t * 0.1 + fi * 4.0));
        float above = smoothstep(curve + 0.02, curve - 0.25, uv.y);
        vec3 c = mix(pc.look0.rgb, pc.look1.rgb, fi / 2.0);
        col += c * (band * 0.55 + above * band * 0.0 + exp(-pow((uv.y - curve + 0.12) / 0.14, 2.0)) * 0.12 * rays) *
               rays;
    }
    /* A dark hill line along the bottom. */
    float hill = 0.90 + 0.04 * sin(uv.x * 5.0) + 0.02 * sin(uv.x * 13.0 + 1.0);
    col = mix(col, vec3(0.002, 0.004, 0.010), smoothstep(hill - 0.003, hill + 0.003, uv.y));
    return col;
}

/* Aero: a bright sky, a glossy wave of light and soft bubbles. */
vec3 aero(vec2 uv)
{
    vec2 res = pc.screen.xy;
    float t = now();
    float aspect = res.x / res.y;
    vec3 col = mix(pc.look0.rgb, pc.look1.rgb, smoothstep(0.0, 1.0, uv.y));
    /* Two glossy swooshes across the lower half. */
    for (int i = 0; i < 2; ++i)
    {
        float fi = float(i);
        float y = 0.72 + fi * 0.08 + 0.06 * sin(uv.x * 3.0 + t * 0.15 + fi * 2.0);
        float d = uv.y - y;
        col += vec3(1.0) * exp(-pow(d / 0.012, 2.0)) * 0.25;
        col += vec3(1.0) * smoothstep(0.0, -0.12, d) * smoothstep(-0.25, -0.12, d) * 0.05;
    }
    /* Bubbles rising slowly. */
    vec2 p = vec2(uv.x * aspect, uv.y);
    for (int i = 0; i < 9; ++i)
    {
        float fi = float(i);
        vec2 c = vec2(hash(vec2(fi, 1.0)) * aspect, 1.15 - fract(hash(vec2(fi, 2.0)) + t * (0.010 + 0.006 * hash(vec2(fi, 3.0)))) * 1.4);
        float r = 0.03 + 0.07 * hash(vec2(fi, 4.0));
        float d = length(p - c) - r;
        float ring = exp(-pow(d / 0.004, 2.0)) * 0.35 + smoothstep(0.0, -r, d) * 0.06;
        float spec = exp(-dot(p - c + vec2(r * 0.4, r * 0.45), p - c + vec2(r * 0.4, r * 0.45)) / (r * r * 0.04)) * 0.5;
        col += vec3(1.0) * (ring + spec);
    }
    return col;
}

/* Dot Matrix: a dark grid of small squares, faintly lit in the middle. */
vec3 dots(vec2 uv)
{
    vec2 px = uv * pc.screen.xy / (pc.screen.y / 1080.0);
    vec2 cell = abs(fract(px / 34.0) - 0.5);
    float line = smoothstep(0.47, 0.5, max(cell.x, cell.y));
    vec2 vc = uv - 0.5;
    vec3 col = vec3(0.012) + pc.look0.rgb * 0.035 * exp(-dot(vc, vc) * 3.0);
    col += vec3(0.07, 0.08, 0.075) * line;
    return col;
}

/* Synthwave: a striped sun sinking behind mountains, a neon grid racing in. */
vec3 synth(vec2 uv)
{
    vec2 res = pc.screen.xy;
    float t = now();
    float aspect = res.x / res.y;
    float horizon = 0.60;
    vec3 col;
    if (uv.y < horizon)
    {
        float k = uv.y / horizon;
        col = mix(vec3(0.03, 0.01, 0.10), vec3(0.45, 0.06, 0.38), pow(k, 2.2));
        col = mix(col, vec3(1.0, 0.45, 0.20), pow(k, 9.0) * 0.6);
        float stars = step(0.9985, hash(floor(uv * res * 0.5))) * (1.0 - k);
        col += vec3(stars) * 0.8;
        /* The sun, cut by bars that thicken toward the horizon. */
        vec2 sp = vec2((uv.x - 0.5) * aspect, uv.y - (horizon - 0.02));
        float r = length(sp);
        if (r < 0.26 && sp.y < 0.0)
        {
            float bars = step(0.5, fract(-sp.y * 26.0 + t * 0.15)) + step(-0.10, sp.y + 0.0);
            float cut = sp.y > -0.12 ? step(0.38 + sp.y * 2.5, fract(-sp.y * 30.0 + t * 0.2)) : 1.0;
            vec3 sun = mix(vec3(1.0, 0.85, 0.25), vec3(1.0, 0.25, 0.55), smoothstep(-0.26, 0.0, sp.y));
            col = mix(col, sun, smoothstep(0.26, 0.255, r) * cut);
        }
        col += vec3(1.0, 0.3, 0.6) * exp(-pow(length(sp) / 0.35, 2.0)) * 0.12;
        /* Mountains. */
        float m = horizon - 0.05 - 0.06 * abs(sin(uv.x * 7.0 + 1.3)) - 0.03 * abs(sin(uv.x * 19.0));
        col = mix(col, vec3(0.05, 0.01, 0.10), smoothstep(m - 0.002, m + 0.002, uv.y));
    }
    else
    {
        float depth = 0.28 / (uv.y - horizon + 0.001);
        vec2 g = vec2((uv.x - 0.5) * aspect * depth * 6.0, depth * 6.0 + t * 0.9);
        float l = grid_lines(g, 1.4) * exp(-depth * 0.06);
        col = vec3(0.04, 0.0, 0.08) + mix(pc.look0.rgb, pc.look1.rgb, uv.x) * l * 0.9;
        col += pc.look0.rgb * exp(-pow((uv.y - horizon) / 0.01, 2.0)) * 0.8;
    }
    return col;
}

/* Paper: warm, with a little grain and fibre. */
vec3 paper(vec2 uv)
{
    vec3 col = mix(vec3(0.965, 0.950, 0.915), vec3(0.925, 0.905, 0.860), uv.y);
    float grain = hash(floor(uv * pc.screen.xy)) - 0.5;
    float fibre = noise(uv * vec2(900.0, 120.0)) - 0.5;
    col += grain * 0.018 + fibre * 0.012;
    vec2 vc = uv - 0.5;
    col *= 1.0 - dot(vc, vc) * 0.18;
    return col;
}

/* Crystal: dark, with light through a prism laid across it in slow bands. */
vec3 crystal(vec2 uv)
{
    vec2 res = pc.screen.xy;
    float t = now();
    float aspect = res.x / res.y;
    vec2 p = vec2(uv.x * aspect, uv.y);
    /* A cool, bright room: light from above, prisms of colour across it. */
    vec3 col = mix(vec3(0.10, 0.13, 0.20), vec3(0.03, 0.04, 0.08), smoothstep(0.0, 1.0, uv.y));
    col += mix(pc.look0.rgb, pc.look1.rgb, uv.x) * exp(-dot(uv - vec2(0.5, -0.1), uv - vec2(0.5, -0.1)) / 0.35) * 0.16;
    for (int i = 0; i < 3; ++i)
    {
        float fi = float(i);
        float a = 0.6 + fi * 0.9 + 0.1 * sin(t * 0.05 + fi);
        vec2 d = vec2(cos(a), sin(a));
        float s = dot(p, d) + fi * 0.37 + t * 0.012 * (fi + 1.0);
        float band = exp(-pow((fract(s * 0.7) - 0.5) / 0.09, 2.0));
        vec3 split = spectrum(fract(s * 0.7) * 2.0 + fi * 0.3);
        col += split * band * 0.22 * (0.6 + 0.4 * noise(p * 3.0 + fi));
    }
    col += mix(pc.look0.rgb, pc.look1.rgb, uv.x) * exp(-dot(uv - vec2(0.5, 1.1), uv - vec2(0.5, 1.1)) / 0.2) * 0.18;
    return col;
}

/* Star Cube: black, and far below, a fine grid that fades into the dark. */
vec3 starcube(vec2 uv)
{
    vec2 res = pc.screen.xy;
    float t = now();
    float aspect = res.x / res.y;
    vec3 col = vec3(0.0);
    vec2 px = uv * res / (res.y / 1080.0);
    vec2 cell = abs(fract(px / 40.0) - 0.5);
    float line = smoothstep(0.475, 0.5, max(cell.x, cell.y));
    vec2 vc = uv - 0.5;
    col += vec3(0.10, 0.10, 0.13) * line * (1.0 - smoothstep(0.05, 0.45, dot(vc, vc)));
    col += pc.look0.rgb * 0.05 * exp(-dot(vc, vc) * 5.0) * (0.8 + 0.2 * sin(t * 0.3));
    return col;
}

/* 8-Bit: a night drawn in big pixels (a 320 x 180 screen): a dithered sky,
 * blocky clouds and two rows of hills drifting past, stars blinking. */
float bayer4(vec2 p)
{
    ivec2 i = ivec2(mod(p, 4.0));
    int m[16] = int[16](0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5);
    return (float(m[i.y * 4 + i.x]) + 0.5) / 16.0;
}

vec3 pixel_night(vec2 uv)
{
    vec2 res = pc.screen.xy;
    float t = now();
    vec2 virt = vec2(180.0 * res.x / res.y, 180.0);
    vec2 px = floor(uv * virt);              /* the big pixel this is in */
    vec2 pu = (px + 0.5) / virt;
    float th = bayer4(px);
    /* The sky: four bands, dithered where they meet. */
    float k = clamp(pu.y / 0.70, 0.0, 1.0) * 3.0;
    float band = floor(k + (fract(k) > th ? 1.0 : 0.0));
    vec3 deep = vec3(0.02, 0.02, 0.07), dusk = pc.look1.rgb * 0.30 + vec3(0.03, 0.01, 0.06);
    vec3 col = mix(deep, dusk, band / 3.0);
    /* Stars, a few of them blinking. */
    float s = hash(px);
    if (pu.y < 0.55 && s > 0.992)
        col = mix(col, vec3(0.85, 0.88, 1.0), step(0.3, sin(t * (1.0 + 3.0 * hash(px + 7.0)) + s * 40.0)) * 0.9);
    /* Clouds: blocks that drift. */
    vec2 cq = vec2(px.x + floor(t * 2.0), px.y);
    float cloud = noise(cq / vec2(22.0, 6.0)) * 0.7 + noise(cq / vec2(9.0, 3.0)) * 0.3;
    if (pu.y > 0.10 && pu.y < 0.40 && cloud > 0.68)
        col = mix(col, pc.look0.rgb * 0.22 + vec3(0.06, 0.06, 0.10), cloud > 0.74 ? 1.0 : (th > 0.5 ? 1.0 : 0.0));
    /* The moon, round in big pixels, a few craters on it (in front of the clouds). */
    vec2 mc = vec2(0.80 * virt.x, 0.16 * virt.y);
    vec2 mp = px + 0.5 - mc;
    float md = length(mp);
    vec3 moon = vec3(0.94, 0.91, 0.79);
    if (length(mp - vec2(-3.0, -2.0)) < 2.5 || length(mp - vec2(3.5, 3.0)) < 2.0 || length(mp - vec2(4.0, -4.0)) < 1.2)
        moon = vec3(0.80, 0.77, 0.66);
    if (md > 9.5)
        moon = vec3(0.82, 0.79, 0.68); /* its rim */
    if (md < 11.0)
        col = moon;
    /* Two rows of hills, the near one quicker. */
    for (int layer = 0; layer < 2; ++layer)
    {
        float fl = float(layer);
        float x = px.x + floor(t * (3.0 + 6.0 * fl));
        float step_x = floor(x / 6.0);
        float h0 = hash(vec2(step_x, fl)), h1 = hash(vec2(step_x + 1.0, fl));
        float h = mix(h0, h1, smoothstep(0.0, 1.0, fract(x / 6.0)));
        float top = virt.y * (0.62 + 0.10 * fl) - floor((0.10 + 0.06 * fl) * virt.y * (0.5 + 0.5 * sin(x * 0.035 + fl * 2.0)) + 6.0 * h);
        if (px.y >= top)
        {
            vec3 hill = layer == 0 ? pc.look1.rgb * 0.16 + vec3(0.03, 0.02, 0.07) : pc.look0.rgb * 0.12 + vec3(0.02, 0.05, 0.05);
            col = px.y < top + 1.0 ? hill * 1.8 : hill; /* a lit edge on top */
        }
    }
    /* The ground: a checker strip running by. */
    float ground = virt.y * 0.86;
    if (px.y >= ground)
    {
        float c = mod(floor((px.x + floor(t * 12.0)) / 8.0) + floor((px.y - ground) / 4.0), 2.0);
        col = mix(pc.look0.rgb * 0.10, pc.look0.rgb * 0.16, c) + vec3(0.02);
        if (px.y < ground + 1.0)
            col = pc.look0.rgb * 0.45;
    }
    return col;
}

/* Beige: a home computer's plastic, warm and lit from the top left, with the
 * fine texture of a molded case. */
vec3 beige(vec2 uv)
{
    vec2 res = pc.screen.xy;
    vec3 col = mix(vec3(0.880, 0.845, 0.765), vec3(0.775, 0.740, 0.660), smoothstep(0.0, 1.0, uv.y * 0.8 + uv.x * 0.2));
    col += vec3(0.04, 0.035, 0.02) * exp(-dot(uv - vec2(0.1, -0.1), uv - vec2(0.1, -0.1)) / 0.4);
    /* The molded texture: a little grain and a faint ribbing. */
    col += (hash(floor(uv * res)) - 0.5) * 0.012;
    col += (noise(uv * vec2(6.0, 700.0)) - 0.5) * 0.010;
    vec2 vc = uv - 0.5;
    col *= 1.0 - dot(vc, vc) * 0.12;
    return col;
}

/* Translucent: colored see-through plastic with light through it, its
 * insides showing soft and blurred, a gloss across the top. */
vec3 clear_plastic(vec2 uv)
{
    vec2 res = pc.screen.xy;
    float t = now();
    float aspect = res.x / res.y;
    vec2 p = vec2(uv.x * aspect, uv.y);
    vec3 tint = pc.look0.rgb, glow_c = pc.look1.rgb;
    /* Thicker plastic is deeper in color: two slow curved layers. */
    float layers = 0.5 + 0.25 * sin(p.x * 2.2 + p.y * 1.4 + t * 0.05) + 0.25 * sin(p.x * 1.1 - p.y * 2.7 + 1.3 - t * 0.04);
    vec3 col = tint * mix(0.24, 0.48, layers) + vec3(0.015, 0.015, 0.03);
    /* The insides: soft dark shapes seen through it. */
    for (int i = 0; i < 7; ++i)
    {
        float fi = float(i);
        vec2 c = vec2(hash(vec2(fi, 11.0)) * aspect, 0.15 + 0.75 * hash(vec2(fi, 12.0)));
        vec2 b = vec2(0.06 + 0.16 * hash(vec2(fi, 13.0)), 0.03 + 0.10 * hash(vec2(fi, 14.0)));
        float d = sdRoundBox(p - c, b, 0.02);
        col *= 1.0 - 0.28 * smoothstep(0.05, -0.02, d);
    }
    /* Light through it from below, and the color it throws. */
    col += glow_c * 0.20 * exp(-dot(uv - vec2(0.5, 1.15), uv - vec2(0.5, 1.15)) / 0.25);
    /* A gloss along the top, and a long highlight that drifts. */
    col += vec3(1.0) * 0.10 * smoothstep(0.30, 0.0, uv.y);
    float streak = exp(-pow((uv.y - 0.12 - 0.05 * sin(uv.x * 2.0 + t * 0.07)) / 0.012, 2.0));
    col += vec3(1.0) * streak * 0.16;
    vec2 vc = uv - 0.5;
    col *= 1.0 - dot(vc, vc) * 0.5;
    return col;
}

/* Arcade: a dark arcade at night: cabinets along the back wall, their
 * screens and marquees lit, and a carpet whose shapes glow under black light. */
vec3 arcade(vec2 uv)
{
    vec2 res = pc.screen.xy;
    float t = now();
    float aspect = res.x / res.y;
    vec3 a = pc.look0.rgb, b = pc.look1.rgb, c3 = vec3(1.0, 0.85, 0.25);
    float horizon = 0.60;
    vec3 col = mix(vec3(0.012, 0.006, 0.030), vec3(0.030, 0.012, 0.060), smoothstep(0.0, horizon, uv.y));
    /* A neon line along the top of the wall. */
    col += a * exp(-pow((uv.y - 0.06) / 0.004, 2.0)) * 0.45 + a * exp(-pow((uv.y - 0.06) / 0.05, 2.0)) * 0.08;
    /* The cabinets: dark bodies with lit edges, a marquee, a glowing screen
     * in its bezel, a control panel and two coin slots. */
    float w = 0.115;
    float x = uv.x * aspect / w + 0.5;
    float id = floor(x), f = fract(x);
    float top = horizon - 0.33 - 0.03 * hash(vec2(id, 2.0));
    float half_w = 0.36 + 0.03 * hash(vec2(id, 5.0));
    float cx = abs(f - 0.5);
    if (uv.y < horizon && uv.y > top && cx < half_w)
    {
        vec3 tone = mix(a, mix(b, c3, step(0.6, hash(vec2(id, 3.0)))), step(0.35, hash(vec2(id, 4.0))));
        float my = (uv.y - top) / (horizon - top); /* 0 top .. 1 floor */
        col = vec3(0.016, 0.010, 0.028);
        col += tone * 0.10 * smoothstep(half_w - 0.025, half_w, cx); /* the lit edges */
        if (my < 0.10 && cx < half_w - 0.03) /* the marquee */
            col = tone * (0.24 + 0.05 * sin(t * 2.0 + id)) * (0.8 + 0.2 * smoothstep(0.10, 0.0, abs(my - 0.05)));
        else if (my > 0.16 && my < 0.46 && cx < half_w - 0.07) /* the screen in its bezel */
        {
            float flick = 0.75 + 0.25 * noise(vec2(id * 3.0, t * 4.0));
            float lines = 0.85 + 0.15 * sin(uv.y * res.y * 1.5);
            col = mix(tone, vec3(0.55, 0.75, 1.0), 0.35) * 0.17 * flick * lines;
        }
        else if (my > 0.50 && my < 0.56) /* the control panel */
            col = vec3(0.045, 0.035, 0.07) + tone * 0.04;
        else if (my > 0.70 && my < 0.74 && abs(cx - 0.07) < 0.025) /* the coin slots */
            col = vec3(0.45, 0.12, 0.05);
    }
    /* A neon sign high on the wall between them. */
    col += b * 0.05 * exp(-pow((uv.y - 0.14) / 0.04, 2.0)) * (0.6 + 0.4 * sin(uv.x * 3.0 + t * 0.3));
    /* Their glow on the floor. */
    if (uv.y >= horizon)
    {
        float depth = 0.25 / (uv.y - horizon + 0.002);
        vec2 g = vec2((uv.x - 0.5) * aspect * depth * 4.0, depth * 4.0 + t * 0.05);
        vec2 cid = floor(g), cf = fract(g) - 0.5;
        float h = hash(cid);
        float shape;
        if (h < 0.33)
            shape = abs(length(cf) - 0.22) - 0.035;                     /* a ring */
        else if (h < 0.66)
            shape = abs(sdTriangleUp(rotate(cf, h * 6.28), 0.18)) - 0.03; /* a triangle */
        else
            shape = abs(cf.y - 0.10 * sin(cf.x * 18.0 + h * 9.0)) - 0.03; /* a squiggle */
        vec3 sc = h < 0.33 ? a : h < 0.66 ? b : c3;
        float lit = smoothstep(0.03, 0.0, shape) * exp(-depth * 0.18) * (0.5 + 0.5 * hash(cid + 1.0));
        lit *= 1.0 - 0.7 * smoothstep(0.86, 0.96, uv.y); /* quiet under the button hints */
        col = vec3(0.010, 0.006, 0.022) + sc * lit * 0.32;
        col += mix(a, b, uv.x) * 0.05 * exp(-pow((uv.y - horizon) / 0.10, 2.0));
    }
    vec2 vc = uv - 0.5;
    col *= 1.0 - dot(vc, vc) * 0.6;
    return col;
}

/* Porpoise (4.1): the room takes the light of the game you're on. Its two
 * colours (look0, look1: from the cover, eased as you move) glow from above
 * and from the sides; look0.w is the mode: 0 dark, 1 OLED black, 2 light. */
vec3 ambient(vec2 uv)
{
    float t = now();
    float mode = pc.look0.w;
    float aspect = pc.screen.x / max(pc.screen.y, 1.0);
    vec2 p = vec2(uv.x * aspect, uv.y);
    vec3 a = pc.look0.rgb, b = pc.look1.rgb;
    /* The glows drift a little, slowly, like light through water. */
    vec2 c1 = vec2(0.5 * aspect + 0.10 * sin(t * 0.050), 0.10 + 0.04 * cos(t * 0.043));
    vec2 c2 = vec2(0.10 * aspect + 0.06 * cos(t * 0.037), 0.92 + 0.05 * sin(t * 0.031));
    vec2 c3 = vec2(0.92 * aspect + 0.05 * sin(t * 0.029), 0.70 + 0.06 * cos(t * 0.041));
    vec2 d1 = (p - c1) / vec2(0.95, 0.62), d2 = (p - c2) / vec2(0.70, 0.55), d3 = (p - c3) / vec2(0.62, 0.50);
    float g1 = exp(-dot(d1, d1) * 1.6), g2 = exp(-dot(d2, d2) * 1.8), g3 = exp(-dot(d3, d3) * 1.9);
    vec3 col;
    if (mode > 1.5)
    {
        /* Light: clean frosted white - a touch brighter at the top - and the
         * game's colours only a breath along the bottom, where the cases
         * stand. (A wash across the top looked smudged.) */
        vec3 base = mix(vec3(0.952, 0.958, 0.968), vec3(0.918, 0.926, 0.942), smoothstep(0.0, 1.0, uv.y));
        col = base;
        float low = smoothstep(0.40, 1.0, uv.y);
        vec2 d4 = (p - vec2(0.5 * aspect, 1.05)) / vec2(1.10, 0.42);
        float g4 = exp(-dot(d4, d4) * 1.5);
        col = mix(col, mix(base, a, 0.32), g4 * 0.20);
        col = mix(col, mix(base, b, 0.28), g2 * 0.14 * low);
        col = mix(col, mix(base, a, 0.26), g3 * 0.10 * low);
    }
    else if (mode > 0.5)
        return vec3(0.0); /* OLED Black: black, nothing lit, for a TV whose black is off */
    else
    {
        /* Dark: a room of its own - deep slate, a little lighter up top - and
         * the game's colours as accents only: a soft light low behind the
         * cases and a breath in the corners (they filled the screen). */
        vec3 base = mix(vec3(0.050, 0.056, 0.072), vec3(0.016, 0.018, 0.026), smoothstep(0.0, 1.0, uv.y));
        vec2 d5 = (p - vec2(0.5 * aspect, 0.86)) / vec2(0.85, 0.30);
        float g5 = exp(-dot(d5, d5) * 1.6);
        col = base + a * g5 * 0.20 + a * g1 * 0.07 + b * g2 * 0.12 + a * g3 * 0.08;
    }
    vec2 vc = uv - 0.5;
    col *= 1.0 - dot(vc, vc) * (mode > 1.5 ? 0.10 : 0.45);
    col += (hash(floor(uv * pc.screen.xy)) - 0.5) * 0.008; /* grain: no banding in the glow */
    return max(col, vec3(0.0));
}

vec3 background_at(vec2 uv)
{
    int kind = int(pc.extra.y + 0.5);
    vec3 col;
    if (kind == BG_MIDNIGHT)
        col = midnight(uv);
    else if (kind == BG_MINIMAL)
        col = minimal(uv);
    else if (kind == BG_CUBE)
        col = cube(uv);
    else if (kind == BG_BROADCAST)
        col = broadcast(uv);
    else if (kind == BG_TERMINAL)
        col = terminal(uv);
    else if (kind == BG_DEPTH)
        col = depth_space(uv);
    else if (kind == BG_AURORA)
        col = aurora(uv);
    else if (kind == BG_AERO)
        col = aero(uv);
    else if (kind == BG_DOTS)
        col = dots(uv);
    else if (kind == BG_SYNTH)
        col = synth(uv);
    else if (kind == BG_PAPER)
        col = paper(uv);
    else if (kind == BG_CRYSTAL)
        col = crystal(uv);
    else if (kind == BG_STARCUBE)
        col = starcube(uv);
    else if (kind == BG_PIXEL)
        col = pixel_night(uv);
    else if (kind == BG_BEIGE)
        col = beige(uv);
    else if (kind == BG_CLEAR)
        col = clear_plastic(uv);
    else if (kind == BG_ARCADE)
        col = arcade(uv);
    else if (kind == BG_AMBIENT)
        col = ambient(uv);
    else
        col = room(uv);
    /* Dim darkens for the launch screen (not the Porpoise look's Light: its
     * room stays white - dimmed, it went grey while the game loaded). */
    if (kind == BG_AMBIENT && pc.look0.w > 1.5)
        return col;
    return col * (1.0 - pc.screen.w * 0.65);
}

vec4 background()
{
    return vec4(background_at(v_local), v_color.a); /* below 1: a screen fading in over another */
}

/* A five-pointed star (after Inigo Quilez's sdStar5), point up on screen. */
float sdStar5(vec2 p, float r, float rf)
{
    const vec2 k1 = vec2(0.809016994375, -0.587785252292);
    const vec2 k2 = vec2(-k1.x, k1.y);
    p.y = -p.y;
    p.x = abs(p.x);
    p -= 2.0 * max(dot(k1, p), 0.0) * k1;
    p -= 2.0 * max(dot(k2, p), 0.0) * k2;
    p.x = abs(p.x);
    p.y -= r;
    vec2 ba = rf * vec2(-k1.y, k1.x) - vec2(0.0, 1.0);
    float h = clamp(dot(p, ba) / dot(ba, ba), 0.0, r);
    return length(p - ba * h) * sign(p.y * ba.x - p.x * ba.y);
}

vec4 glyph(vec2 p, float r)
{
    int subtype = int(v_p2.z + 0.5);
    float t = max(r * 0.085, 1.2);
    float d;
    if (subtype <= 3)
    {
        float ring = abs(length(p) - r * 0.90) - t;
        float inner;
        if (subtype == 0) /* cross */
        {
            float k = r * 0.36;
            inner = min(sdSegment(p, vec2(-k, -k), vec2(k, k)), sdSegment(p, vec2(-k, k), vec2(k, -k))) - t;
        }
        else if (subtype == 1) /* circle */
            inner = abs(length(p) - r * 0.42) - t;
        else if (subtype == 2) /* square */
            inner = abs(sdRoundBox(p, vec2(r * 0.38), r * 0.04)) - t;
        else /* triangle */
            inner = abs(sdTriangleUp(p + vec2(0.0, r * 0.05), r * 0.46)) - t;
        d = min(ring, inner);
    }
    else if (subtype == 4) /* filled arrow, rotated */
        d = sdTriangleUp(rotate(p, -v_p2.w), r * 0.85);
    else if (subtype == 5) /* outlined pointer triangle */
        d = abs(sdTriangleUp(p, r * 0.80)) - t * 1.3;
    else if (subtype == 7) /* filled star */
        d = sdStar5(p + vec2(0.0, -r * 0.06), r * 0.92, 0.45) - r * 0.04;
    else if (subtype == 8) /* outlined star */
        d = abs(sdStar5(p + vec2(0.0, -r * 0.06), r * 0.88, 0.45)) - t;
    else /* d-pad outline */
    {
        float arm = r * 0.30;
        float plus = min(sdRoundBox(p, vec2(r * 0.95, arm), r * 0.12), sdRoundBox(p, vec2(arm, r * 0.95), r * 0.12));
        d = abs(plus) - t;
    }
    return vec4(v_color.rgb, v_color.a * coverage(d));
}


/* Thick GameCube-style glass.
 *  p2 = (reflection phase, side light, face, fade)
 *  face 0: the front of a block - tinted body, a thick edge that catches the
 *          light in shifting colours, a chrome rim, a bevel line, gloss and
 *          a slow reflection sweeping across.
 *  face 1: one slice of the block's thickness - only its outer ring is drawn,
 *          so stacked slices make the side walls around rounded corners.
 *  face 2: gloss alone, laid over a cover or an icon. */
vec4 glass(vec2 p, vec2 shape)
{
    int face = int(v_p2.z + 0.5);
    float t = pc.screen.z * (1.0 - pc.extra.x);
    float d = sdRoundBox(p, shape * 0.5, v_p0.y);
    float inside = coverage(d);
    vec2 n = p / (shape * 0.5);
    float yn = clamp(p.y / shape.y + 0.5, 0.0, 1.0);
    float ang = atan(p.y, p.x) / 6.28318;
    vec3 rainbow = spectrum(ang + v_p2.x * 1.3 + t * 0.012);
    float calm = calm_k();
    /* plain themes: the rim's own colour, no spectrum (calm ones: nearly none) */
    rainbow = mix(rainbow, v_bcolor.rgb, max(flat_k(), calm * 0.85));

    if (face == 1)
    {
        float ring = coverage(-(d + 12.0)) * inside; /* the outer 12 px only */
        vec3 c = mix(v_color.rgb, mix(v_bcolor.rgb, rainbow, 0.65), 0.62 * mix(1.0, 0.35, calm)) * v_p2.y;
        c *= mix(1.0, 0.60, calm); /* calm: darker walls, the cover leads */
        c += vec3(0.10) * (1.0 - yn) * mix(1.0, 0.5, calm);
        return vec4(c, v_color.a * ring * v_p2.w);
    }

    float edge_w = max(min(shape.x, shape.y) * 0.075, 6.0);
    float band = clamp(1.0 + d / edge_w, 0.0, 1.0);

    vec3 c = v_color.rgb * mix(1.18, 0.62, yn);
    float a = v_color.a;
    if (face == 2)
    {
        c = vec3(1.0);
        a = 0.0;
    }
    else
    {
        /* The thick edge, bright and dispersing. */
        float e = pow(band, 1.7) * 0.62 * mix(1.0, 0.35, calm);
        c = mix(c, mix(v_bcolor.rgb, rainbow, 0.5) * 1.15, e);
        a = mix(a, 0.95, e);
    }

    /* Gloss on the upper part, curved like a lens. */
    float gloss = smoothstep(0.46, 0.04, yn + n.x * n.x * 0.06) * 0.20;
    /* The room reflected: a soft diagonal sweep that slides as the block moves. */
    float s = n.x * 0.50 + n.y * 0.30 - v_p2.x * 1.6 + t * 0.035;
    float sweep = exp(-pow((fract(s * 0.5) - 0.5) / 0.065, 2.0)) * 0.26 * (1.0 - 0.75 * calm);
    float sweep2 = exp(-pow((fract(s * 0.5 + 0.11) - 0.5) / 0.02, 2.0)) * 0.12 * (1.0 - calm);
    float hl = (gloss + sweep + sweep2) * (face == 2 ? 0.9 : 1.0);
    if (face == 2)
        a = hl;
    else
    {
        c += vec3(hl);
        a = max(a, hl);
    }

    /* Bevel: a fine bright line just inside the rim, strongest at the top. */
    float bevel = coverage(abs(d + v_p0.z + 3.0) - 0.7) * (0.45 - 0.30 * yn);
    c = mix(c, vec3(1.0), bevel);
    a = max(a, bevel);

    vec4 o4 = vec4(c, a * inside);
    if (v_p0.z > 0.0)
    {
        /* Chrome rim: the border colour with a sliver of spectrum in it. */
        float b = coverage(abs(d + v_p0.z * 0.5) - v_p0.z * 0.5);
        vec3 rim = mix(v_bcolor.rgb, rainbow * 1.25, 0.42) + vec3(0.18) * (1.0 - yn);
        float rim_a = v_bcolor.a * mix(1.0, 0.55, calm);
        o4.rgb = mix(o4.rgb, rim, b * rim_a);
        o4.a = max(o4.a, b * rim_a);
    }
    if (v_p0.w > 0.0)
    {
        float q = max(d, 0.0) / v_p0.w;
        float g = exp(-q * q * 0.9) * step(0.0, d) * 0.6;
        o4.rgb = mix(v_bcolor.rgb, o4.rgb, o4.a / max(o4.a + g * v_bcolor.a, 1e-4));
        o4.a = max(o4.a, g * v_bcolor.a);
    }
    o4.a *= v_p2.w;
    return o4;
}

/* Liquid glass (pc.extra.w == 1): a pane that bends the room behind it at
 * its rounded edges, splitting the light there into a thin spectrum, with a
 * bright rim on top, a soft shadow beneath and a tint of the panel's colour.
 * Only panels with a fill; outlines stay plain. */
vec4 liquid_panel(vec2 p, vec2 shape, vec2 quad)
{
    float r = v_p0.y;
    vec2 b = shape * 0.5;
    float d = sdRoundBox(p, b, r);
    float inside = coverage(d);
    float fill_a = v_color.a;

    /* The shadow it casts: soft, a little below. */
    float ds = sdRoundBox(p - vec2(0.0, min(shape.y * 0.10, 10.0)), b, r);
    float spread = clamp(min(shape.x, shape.y) * 0.22, 6.0, 22.0);
    float shadow = (1.0 - smoothstep(-spread * 0.4, spread, ds)) * (1.0 - inside) * 0.38 * min(fill_a * 1.4, 1.0);

    /* Where it bends: within a band inside the rim, along the outward normal. */
    vec2 inner = clamp(p, -(b - r), b - r);
    vec2 n = p - inner;
    float nl = length(n);
    n = nl > 1e-3 ? n / nl : vec2(0.0, sign(p.y + 1e-3));
    float band_w = clamp(min(shape.x, shape.y) * 0.32, 8.0, 34.0);
    float band = clamp(1.0 + d / band_w, 0.0, 1.0); /* 1 at the rim, 0 deeper in */
    float bend = band * band * band;

    vec2 res = pc.screen.xy;
    vec2 suv = (gl_FragCoord.xy - pc.origin.xy) / res;
    /* How far the room is pulled, in screen units: small pieces bend it less. */
    float calm = calm_k();
    float k = bend * 26.0 / res.y * mix(0.25, 1.0, smoothstep(50.0, 220.0, min(shape.x, shape.y))) *
              mix(1.0, 0.45, calm);
    vec2 dir = -n * vec2(res.y / res.x, 1.0);
    vec3 behind;
    behind.r = background_at(suv + dir * k * 1.00).r;
    behind.g = background_at(suv + dir * k * 1.35).g;
    behind.b = background_at(suv + dir * k * 1.75).b;
    /* A little frosting: the room lifted toward the tint, never a flat colour. */
    vec3 tint = v_color.rgb;
    float yn = clamp(p.y / shape.y + 0.5, 0.0, 1.0);
    vec3 body = mix(behind * 1.12 + 0.025, tint, clamp(0.30 + fill_a * 0.50, 0.0, 0.9));
    body *= mix(1.10, 0.86, yn); /* lighter above, as light falls from the top */

    /* The rim: brightest where it faces up, with a sliver of spectrum that
     * is strongest at the ends, where the glass curves most. */
    float rim_line = coverage(abs(d + 0.9) - 0.9);
    float facing = clamp(-n.y * 0.6 + 0.55, 0.0, 1.0);
    float ang = atan(n.y, n.x) / 6.28318;
    vec3 rainbow = spectrum(ang * 2.0 + p.x / max(shape.x, 1.0) * 0.6 + now() * 0.01);
    float ends = clamp(abs(n.x) * 1.4, 0.0, 1.0);
    vec3 rim_c = mix(vec3(1.0), rainbow, (0.25 + 0.45 * ends) * (1.0 - 0.85 * calm));
    body += rim_c * bend * (0.16 + 0.22 * facing) * mix(1.0, 0.5, calm);
    body = mix(body, rim_c, rim_line * (0.40 + 0.50 * facing) * mix(1.0, 0.6, calm));
    /* A crisp highlight just inside the top edge, and a softer one below it. */
    float spec_line = coverage(abs(d + 3.2) - 0.8) * facing * facing * smoothstep(0.55, 0.0, yn);
    body = mix(body, vec3(1.0), spec_line * 0.55);
    float sheen = smoothstep(0.50, 0.0, yn) * 0.10;
    body += vec3(sheen);
    /* The inner shadow along the bottom edge gives it thickness. */
    body *= 1.0 - band * smoothstep(0.55, 1.0, yn) * 0.30;
    vec4 c = vec4(body, inside * mix(0.86, 0.97, fill_a));
    if (v_p0.z > 0.0)
    {
        float bline = coverage(abs(d + v_p0.z * 0.5) - v_p0.z * 0.5);
        vec3 bc = mix(v_bcolor.rgb, rim_c, 0.25);
        c.rgb = mix(c.rgb, bc, bline * v_bcolor.a * 0.85);
    }
    if (v_p0.w > 0.0)
    {
        float q = max(d, 0.0) / v_p0.w;
        float g = exp(-q * q * 0.9) * step(0.0, d) * 0.6;
        c.rgb = mix(v_bcolor.rgb, c.rgb, c.a / max(c.a + g * v_bcolor.a, 1e-4));
        c.a = max(c.a, g * v_bcolor.a);
    }
    /* Shadow under everything else. */
    float sa = shadow * (1.0 - c.a);
    c.rgb = (c.rgb * c.a) / max(c.a + sa, 1e-4);
    c.a = c.a + sa;
    return c;
}

/* Porpoise's glass (panel_style 2): thin and quiet. A frosting of the room
 * behind, a hairline edge, a highlight along the top inside edge, a soft sheen
 * across, and a soft shadow under it - no thick rim. */
/* over: drawn over a picture (the game, paused), not the room: smoky glass
 * that lets a little of the picture through instead of the room's frosting. */
vec4 frost_panel(vec2 p, vec2 shape, bool over)
{
    float r = v_p0.y;
    vec2 b = shape * 0.5;
    float d = sdRoundBox(p, b, r);
    float inside = coverage(d);
    float fill_a = v_color.a;
    bool light = pc.look0.w > 1.5;
    /* Its shadow: like 0 16px 40px rgba(0,0,0,.3), less on light. */
    float drop = min(shape.y * 0.22, 16.0);
    float ds = sdRoundBox(p - vec2(0.0, drop), b - vec2(2.0), r);
    float spread = clamp(min(shape.x, shape.y) * 0.45, 10.0, 40.0);
    float sh = exp(-pow(max(ds, 0.0) / spread, 2.0) * 1.6) * (1.0 - inside);
    sh *= (light ? 0.10 : 0.30) * clamp(fill_a * 4.0, 0.25, 1.0) *
          mix(0.45, 1.0, smoothstep(50.0, 220.0, max(shape.x, shape.y)));

    /* The room through it, bent a hair at the very edge. */
    vec2 res = pc.screen.xy;
    vec2 suv = (gl_FragCoord.xy - pc.origin.xy) / res;
    vec2 inner = clamp(p, -(b - r), b - r);
    vec2 n = p - inner;
    float nl = length(n);
    n = nl > 1e-3 ? n / nl : vec2(0.0, -1.0);
    float edge = clamp(1.0 + d / 6.0, 0.0, 1.0);
    vec2 bend = -n * vec2(res.y / res.x, 1.0) * edge * edge * 5.0 / res.y;
    vec3 behind = over ? (light ? vec3(0.93, 0.94, 0.96) : vec3(0.035, 0.04, 0.055)) : background_at(suv + bend);
    float yn = clamp(p.y / shape.y + 0.5, 0.0, 1.0);
    float xn = clamp(p.x / shape.x + 0.5, 0.0, 1.0);
    /* Dark and OLED: every fill is frost, as much as it is bright (a screen's
     * dark navy glass a faint frosting, its blue highlight a bright one), and
     * black stays black (shadows, dimming). Light: the colour as given. */
    float lum = dot(v_color.rgb, vec3(0.30, 0.55, 0.15));
    vec3 body;
    if (light)
        body = mix(behind, v_color.rgb, fill_a);
    else if (lum < 0.035)
        body = mix(behind, v_color.rgb, fill_a);
    else
        body = mix(behind, vec3(1.0), clamp(fill_a * (0.12 + 0.88 * lum), 0.0, 0.97));
    /* A sheen across, from the top left (linear-gradient 118deg). */
    float across = clamp(1.0 - (xn * 0.55 + yn * 1.0) / 0.62, 0.0, 1.0);
    body += vec3(1.0) * across * (light ? 0.10 : 0.05);
    body *= mix(1.04, 0.97, yn);
    /* The highlight inside the top edge (inset 0 1px 0 rgba(255,255,255,.4)). */
    float top_line = coverage(abs(d + 1.6) - 0.7) * smoothstep(0.0, -0.8, n.y);
    body = mix(body, vec3(1.0), top_line * (light ? 0.75 : 0.40));
    vec4 c = vec4(body, inside * (over ? (lum < 0.035 && !light ? fill_a : (light ? 0.90 : 0.82)) : 0.94));
    if (v_p0.z > 0.0)
    {
        float bline = coverage(abs(d + v_p0.z * 0.5) - v_p0.z * 0.5);
        c.rgb = mix(c.rgb, v_bcolor.rgb, bline * v_bcolor.a);
    }
    if (v_p0.w > 0.0)
    {
        float q = max(d, 0.0) / v_p0.w;
        float g = exp(-q * q * 0.9) * step(0.0, d) * 0.6;
        c.rgb = mix(v_bcolor.rgb, c.rgb, c.a / max(c.a + g * v_bcolor.a, 1e-4));
        c.a = max(c.a, g * v_bcolor.a);
    }
    float sa = sh * (1.0 - c.a);
    c.rgb = (c.rgb * c.a) / max(c.a + sa, 1e-4);
    c.a = c.a + sa;
    /* How present it is (fading in or out, its layer's fade): the frosting is
     * opaque by itself, so it popped in whole the moment it was drawn. */
    c.a *= clamp(v_p2.w, 0.0, 1.0);
    return c;
}

/* Full-screen overlays a theme lays over everything. */
vec4 fx(vec2 uv)
{
    int which = int(v_p2.z + 0.5);
    float t = now();
    float y = gl_FragCoord.y;
    if (which == 1 || which == 3)
    {
        /* A tube: scanlines, the glass's dark edges and, for tape, a band of
         * tracking noise rolling down. */
        float scan = 0.5 + 0.5 * cos(6.28318 * y / 3.0);
        float a = scan * 0.16 * v_color.a;
        vec2 vc = uv - 0.5;
        a += smoothstep(0.18, 0.55, dot(vc, vc)) * 0.45;
        vec3 c = vec3(0.0);
        if (which == 3)
        {
            /* Now and then (a couple of seconds in every twelve) the tape's
             * tracking slips: a thin band of sparks rolls down. */
            float cycle = fract(t / 12.0);
            float on = smoothstep(0.0, 0.02, cycle) * smoothstep(0.20, 0.17, cycle);
            float band = exp(-pow((fract(uv.y - cycle * 5.0) - 0.5) / 0.006, 2.0)) * on;
            float nz = hash(vec2(floor(gl_FragCoord.x * 0.5), floor(y * 0.5)) + floor(t * 30.0));
            float spark = band * step(0.6, nz) * 0.40;
            a = max(a, spark);
            return vec4(mix(vec3(0.0), vec3(1.0), spark / max(a, 1e-4)), a);
        }
        return vec4(c, a);
    }
    if (which == 2)
    {
        /* Terminal: fine scanlines and a slow refresh line. */
        float scan = 0.5 + 0.5 * cos(6.28318 * y / 2.0);
        float sweep = exp(-pow((fract(uv.y * 0.5 - t * 0.04) - 0.5) / 0.03, 2.0)) * 0.05;
        vec4 o4 = vec4(0.0, 0.0, 0.0, scan * 0.18 * v_color.a);
        o4.rgb = pc.look0.rgb;
        o4.a = max(o4.a, sweep);
        o4.rgb = mix(vec3(0.0), pc.look0.rgb, sweep / max(o4.a, 1e-4));
        return o4;
    }
    return vec4(0.0);
}

/* Colour filters for colour blindness (pc.extra.z: 1 red-weak, 2 green-weak,
 * 3 blue-weak, 4 greyscale): what a viewer would miss is moved into the
 * channels they see well (daltonising, after Fidaner et al.), so reds and
 * greens, or blues and yellows, stay apart. */
vec3 colour_filter(vec3 c)
{
    int mode = int(pc.extra.z + 0.5);
    if (mode == 0)
        return c;
    if (mode == 4)
        return vec3(dot(c, vec3(0.299, 0.587, 0.114)));
    /* To LMS, simulate the deficiency, back. */
    mat3 rgb2lms = mat3(17.8824, 3.45565, 0.0299566, 43.5161, 27.1554, 0.184309, 4.11935, 3.86714, 1.46709);
    mat3 lms2rgb = mat3(0.0809444479, -0.0102485335, -0.000365296938, -0.130504409, 0.0540193266, -0.00412161469,
                        0.116721066, -0.113614708, 0.693511405);
    vec3 lms = rgb2lms * c;
    vec3 sim;
    if (mode == 1)
        sim = vec3(2.02344 * lms.y - 2.52581 * lms.z, lms.y, lms.z);
    else if (mode == 2)
        sim = vec3(lms.x, 0.494207 * lms.x + 1.24827 * lms.z, lms.z);
    else
        sim = vec3(lms.x, lms.y, -0.395913 * lms.x + 0.801109 * lms.y);
    vec3 seen = lms2rgb * sim;
    vec3 err = c - seen;
    vec3 shift = vec3(0.0, err.r * 0.7 + err.g, err.r * 0.7 + err.b);
    return clamp(c + shift, 0.0, 1.0);
}

vec4 shade()
{
    int kind = int(v_p0.x + 0.5);
    vec2 quad = v_p1.xy;
    vec2 shape = v_p1.zw;
    vec2 p = (v_local - 0.5) * quad; /* pixels from the quad's centre */

    if (kind == K_BACKGROUND)
        return background();
    if (kind == K_GLASS)
        return glass(p, shape);
    if (kind == K_FX)
        return fx(v_local);
    if (kind == K_IMAGE)
        return texture(tex, v_uv) * v_color;
    if (kind == K_TEXT)
    {
        float dist = texture(tex, v_uv).a;
        float edge = 0.5 - v_p0.y; /* p0.y > 0 makes the text heavier */
        float w = max(fwidth(dist) * 0.7, 1e-4);
        float a = smoothstep(edge - w, edge + w, dist);
        vec4 o4 = vec4(v_color.rgb, v_color.a * a);
        if (v_p0.w > 0.0) /* glow */
        {
            float g = smoothstep(edge - 0.25, edge, dist) * 0.55;
            o4 = vec4(mix(v_bcolor.rgb, v_color.rgb, a), max(o4.a, g * v_bcolor.a));
        }
        return o4;
    }
    if (kind == K_GLYPH)
        return glyph(p, min(shape.x, shape.y) * 0.5);
    if (kind == K_BLOB)
    {
        vec2 q = p / (shape * 0.5);
        /* Gone at its quad's edge: no faint rectangle round a big glow. */
        float k = max(exp(-dot(q, q) * 2.2) - 0.1108, 0.0) / 0.8892;
        return vec4(v_color.rgb, v_color.a * k);
    }
    if (kind == K_COVER || kind == K_REFLECTION)
    {
        float d = sdRoundBox(p, shape * 0.5, v_p0.y);
        /* Drawn smaller than it is (a cover across the room, a case turned
         * away): a few samples across the pixel, as a mipmap would give, so
         * its details don't shimmer and its edges don't jag. */
        vec2 ddx = dFdx(v_uv), ddy = dFdy(v_uv);
        vec2 ts = vec2(textureSize(tex, 0));
        float foot = max(length(ddx * ts), length(ddy * ts));
        /* Smaller than it is: samples spread along the way it's squeezed
         * most (a case turned edge-on is squeezed one way only), as many as
         * the squeeze, and two across the other way when that's squeezed
         * too - a mipmap's job, done here (the console's driver is kept to
         * single-level pictures). Few were too few for a spine seen edge-on:
         * it shimmered as the case turned. */
        vec4 c = texture(tex, v_uv);
        float fx = length(ddx * ts), fy = length(ddy * ts);
        vec2 major = fx > fy ? ddx : ddy, minor = fx > fy ? ddy : ddx;
        float fmaj = max(fx, fy), fmin = min(fx, fy);
        float spread = smoothstep(1.05, 1.5, fmaj);
        if (spread > 0.0)
        {
            int n = int(clamp(ceil(fmaj), 2.0, 14.0));
            bool both = fmin > 1.3;
            vec4 acc = vec4(0.0);
            for (int i = 0; i < 14; ++i)
            {
                if (i >= n)
                    break;
                vec2 at = v_uv + major * ((float(i) + 0.5) / float(n) - 0.5);
                if (both)
                    acc += 0.5 * (texture(tex, at + 0.25 * minor) + texture(tex, at - 0.25 * minor));
                else
                    acc += texture(tex, at);
            }
            c = mix(c, acc / float(n), spread);
        }
        c *= v_color;
        float a = coverage(d);
        if (kind == K_REFLECTION)
            a *= pow(clamp(1.0 - v_local.y, 0.0, 1.0), 2.2) * mix(1.0, 0.45, calm_k());
        return vec4(c.rgb, c.a * a);
    }

    /* K_PANEL: rounded rectangle with vertical gradient, sheen, border, glow. */
    if (int(pc.extra.w + 0.5) == 1 && v_color.a > 0.05 && v_p2.z < 0.5)
        return liquid_panel(p, shape, quad);
    if (int(pc.extra.w + 0.5) >= 2 && v_color.a > 0.02 && v_p2.z < 0.5)
        return frost_panel(p, shape, int(pc.extra.w + 0.5) == 3);
    float d = sdRoundBox(p, shape * 0.5, v_p0.y);
    float yn = clamp(p.y / shape.y + 0.5, 0.0, 1.0);
    vec3 fill = v_color.rgb * mix(1.0, v_p2.x, yn);
    float fill_a = v_color.a * coverage(d);
    /* Top sheen: a soft lighter band, as on glossy plastic. */
    fill += vec3(v_p2.y) * smoothstep(0.45, 0.0, yn) * 0.5;
    vec4 c = vec4(fill, fill_a);
    if (v_p0.z > 0.0)
    {
        float b = coverage(abs(d + v_p0.z * 0.5) - v_p0.z * 0.5);
        c.rgb = mix(c.rgb, v_bcolor.rgb, b * v_bcolor.a);
        c.a = max(c.a, b * v_bcolor.a);
    }
    if (v_p0.w > 0.0)
    {
        /* Gaussian falloff: gone well before the quad's edge (3x glow). */
        float q = max(d, 0.0) / v_p0.w;
        float g = exp(-q * q * 0.9) * step(0.0, d) * 0.6;
        c.rgb = mix(v_bcolor.rgb, c.rgb, c.a / max(c.a + g * v_bcolor.a, 1e-4));
        c.a = max(c.a, g * v_bcolor.a);
    }
    return c;
}

void main()
{
    o = shade();
    o.rgb = colour_filter(o.rgb);
}
