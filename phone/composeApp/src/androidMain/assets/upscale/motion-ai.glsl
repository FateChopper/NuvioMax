// NUVIO MAX, smooth motion with an AI model, on every device. GPL-3.0-only.
//
// The model is RIFE 4.6 by hzwer, Copyright (c) 2021, MIT licence, without its last round. Its numbers are in a file of
// their own, which `tools/motion_model.py` makes and the viewer downloads. It gets both frames in a small size, and says
// for the middle between them where every spot comes from in each frame, and which of the two shows more of it. That is
// worked out once for two frames. All pictures between them are then made of the full frames with it.
//
// It takes three rounds, on a quarter, half and all of the small size. Every texture holds one in four layers of four
// channels each, side by side in tiles, four to a row. Each tile has an empty line around it, as the model takes what
// lies outside for nothing.
//
// Before every step the app puts the version, `in vec2 at`, from 0 to 1, `out vec4 color` where OUT isn't used, and what
// the step needs of OUT, TILES and STRIDE. On phones Layer, Wider and Unfold do with `mediump`.

//!STEP Small
// A frame as small as the model wants it. Where MARKS says that subtitles are marked, the film around them takes their place.
uniform sampler2D FRAME;
uniform sampler2D MARKS;
uniform vec2 SMALL;
#ifdef HDR
// The light of an HDR film, where 1 is 1000 candelas, as a screen without HDR would show it. What moves is told by that.
vec3 seen(vec3 light) {
    vec3 bright = max(light, 0.0) * 4.926;
    return pow(min(bright * (1.0 + bright / 24.27) / (1.0 + bright), 1.0), vec3(1.0 / 2.2));
}
#else
#define seen(light) (light)
#endif
void main() {
    float marked = textureLod(MARKS, vec2(0.5), 0.0).r;
    vec4 sum = vec4(0.0);
    for (float wide = 1.0; wide < 20.0 && sum.a < 2.0; wide *= 2.0) {
        sum = vec4(0.0);
        for (int i = 0; i < 16; i++) {
            vec4 spot = textureLod(FRAME, at + (vec2(i % 4, i / 4) - 1.5) / 4.0 * wide / SMALL, 0.0);
            sum += vec4(seen(spot.rgb), 1.0) * (1.0 - step(0.02, spot.a) * marked);
        }
    }
    color = sum.a > 0.0 ? vec4(sum.rgb / sum.a, 1.0) : vec4(seen(textureLod(FRAME, at, 0.0).rgb), 1.0);
}

//!STEP Look
// What the model is given: both frames as they are moved up to now, how, and which of them shows more, at SCALE.
OUT(0) vec4 out0;
OUT(1) vec4 out1;
OUT(2) vec4 out2;
OUT(3) vec4 out3;

uniform sampler2D BEFORE;
uniform sampler2D AFTER;
uniform sampler2D MOVES;
uniform sampler2D SIDE;
uniform vec2 SMALL;
uniform float SCALE;
uniform float FIRST;
void main() {
    vec3 a = vec3(0.0), b = vec3(0.0);
    vec4 moves = vec4(0.0);
    float side = 0.0;
    // Half a texel to each side for all but the finest round, where these four fall together.
    float wide = SCALE > 1.0 ? 0.5 : 0.0;
    for (int i = 0; i < 4; i++) {
        vec2 spot = at + (vec2(i % 2, i / 2) * 2.0 - 1.0) * wide / SMALL;
        vec4 by = FIRST > 0.5 ? vec4(0.0) : textureLod(MOVES, spot, 0.0);
        a += 0.25 * textureLod(BEFORE, spot + by.xy / SMALL, 0.0).rgb;
        b += 0.25 * textureLod(AFTER, spot + by.zw / SMALL, 0.0).rgb;
        moves += 0.25 * by;
        side += FIRST > 0.5 ? 0.0 : 0.25 * textureLod(SIDE, spot, 0.0).r;
    }
    ivec2 here = ivec2(gl_FragCoord.xy) - 1;
    ivec2 size = ivec2(SMALL / SCALE);
    float inside = here.x >= 0 && here.y >= 0 && here.x < size.x && here.y < size.y ? 1.0 : 0.0;
    out0 = vec4(a, b.r) * inside;
    out1 = vec4(b.gb, 0.5, side) * inside;
    out2 = moves / SCALE * inside;
    out3 = vec4(0.0);
}

//!STEP Layer
// One layer of the model, four parts at a time. STRIDE 2 halves the size, and with 1 it is added to what it was given.
OUT(0) vec4 out0;
OUT(1) vec4 out1;
OUT(2) vec4 out2;
OUT(3) vec4 out3;

uniform sampler2D IN0;
uniform sampler2D IN1;
uniform sampler2D IN2;
uniform sampler2D IN3;
layout(std140) uniform Weights0 { mat4 weights0[TILES * 36]; vec4 plus0; };
layout(std140) uniform Weights1 { mat4 weights1[TILES * 36]; vec4 plus1; };
layout(std140) uniform Weights2 { mat4 weights2[TILES * 36]; vec4 plus2; };
layout(std140) uniform Weights3 { mat4 weights3[TILES * 36]; vec4 plus3; };
uniform ivec2 FROM;
uniform ivec2 STEP;
uniform int TILE;

void add(vec4 value, int from, inout vec4 a, inout vec4 b, inout vec4 c, inout vec4 d) {
    a += weights0[from] * value;
    b += weights1[from] * value;
    c += weights2[from] * value;
    d += weights3[from] * value;
}

void main() {
    ivec2 here = (ivec2(gl_FragCoord.xy) - FROM) * STRIDE + 1;
    vec4 a = plus0, b = plus1, c = plus2, d = plus3;
    for (int tile = 0; tile < TILES; tile++) {
        ivec2 middle = here + ivec2(tile % 4, tile / 4) * STEP;
        for (int i = 0; i < 9; i++) {
            ivec2 spot = middle + ivec2(i % 3, i / 3) - 1;
            int from = tile * 36 + i;
            add(texelFetch(IN0, spot, 0), from, a, b, c, d);
            add(texelFetch(IN1, spot, 0), from + 9, a, b, c, d);
            add(texelFetch(IN2, spot, 0), from + 18, a, b, c, d);
            add(texelFetch(IN3, spot, 0), from + 27, a, b, c, d);
        }
    }
#if STRIDE == 1
    ivec2 own = here + ivec2(TILE % 4, TILE / 4) * STEP;
    a += texelFetch(IN0, own, 0);
    b += texelFetch(IN1, own, 0);
    c += texelFetch(IN2, own, 0);
    d += texelFetch(IN3, own, 0);
#endif
    out0 = max(a, 0.2 * a);
    out1 = max(b, 0.2 * b);
    out2 = max(c, 0.2 * c);
    out3 = max(d, 0.2 * d);
}

//!STEP Wider
// The last layer of a round, which doubles the size.
OUT(0) vec4 out0;
OUT(1) vec4 out1;
OUT(2) vec4 out2;
OUT(3) vec4 out3;

uniform sampler2D IN0;
uniform sampler2D IN1;
uniform sampler2D IN2;
uniform sampler2D IN3;
layout(std140) uniform Weights0 { mat4 weights0[TILES * 64]; vec4 plus0; };
layout(std140) uniform Weights1 { mat4 weights1[TILES * 64]; vec4 plus1; };
layout(std140) uniform Weights2 { mat4 weights2[TILES * 64]; vec4 plus2; };
layout(std140) uniform Weights3 { mat4 weights3[TILES * 64]; vec4 plus3; };
uniform ivec2 FROM;
uniform ivec2 STEP;

void add(vec4 value, int from, inout vec4 a, inout vec4 b, inout vec4 c, inout vec4 d) {
    a += weights0[from] * value;
    b += weights1[from] * value;
    c += weights2[from] * value;
    d += weights3[from] * value;
}

void main() {
    ivec2 here = ivec2(gl_FragCoord.xy) - FROM;
    ivec2 odd = here % 2;
    ivec2 first = (here + 1) / 2;
    vec4 a = plus0, b = plus1, c = plus2, d = plus3;
    for (int tile = 0; tile < TILES; tile++) {
        ivec2 start = first + ivec2(tile % 4, tile / 4) * STEP;
        for (int i = 0; i < 4; i++) {
            ivec2 next = ivec2(i % 2, i / 2);
            ivec2 tap = 3 - odd - 2 * next;
            ivec2 spot = start + next;
            int from = tile * 64 + tap.y * 4 + tap.x;
            add(texelFetch(IN0, spot, 0), from, a, b, c, d);
            add(texelFetch(IN1, spot, 0), from + 16, a, b, c, d);
            add(texelFetch(IN2, spot, 0), from + 32, a, b, c, d);
            add(texelFetch(IN3, spot, 0), from + 48, a, b, c, d);
        }
    }
    out0 = a;
    out1 = b;
    out2 = c;
    out3 = d;
}

//!STEP Unfold
// Its numbers in their places: four in every square of pixels.
OUT(0) vec4 out0;
OUT(1) vec4 out1;

uniform sampler2D IN0;
uniform sampler2D IN1;
uniform sampler2D IN2;
uniform sampler2D IN3;
uniform ivec2 STEP;
void main() {
    ivec2 here = ivec2(gl_FragCoord.xy);
    int part = (here.y % 2) * 2 + here.x % 2;
    ivec2 spot = here / 2 + 1;
    out0 = vec4(texelFetch(IN0, spot, 0)[part], texelFetch(IN1, spot, 0)[part], texelFetch(IN2, spot, 0)[part], texelFetch(IN3, spot, 0)[part]);
    out1 = vec4(texelFetch(IN0, spot + ivec2(STEP.x, 0), 0)[part], 0.0, 0.0, 1.0);
}

//!STEP Add
// Puts a round together with those before it.
OUT(0) vec4 out0;
OUT(1) vec4 out1;

uniform sampler2D MOVES;
uniform sampler2D SIDE;
uniform sampler2D MORE;
uniform sampler2D MORESIDE;
uniform float SCALE;
uniform float FIRST;
void main() {
    out0 = textureLod(MORE, at, 0.0) * SCALE + (FIRST > 0.5 ? vec4(0.0) : textureLod(MOVES, at, 0.0));
    out1 = vec4(textureLod(MORESIDE, at, 0.0).r + (FIRST > 0.5 ? 0.0 : textureLod(SIDE, at, 0.0).r), 0.0, 0.0, 1.0);
}

//!STEP Fit
uniform sampler2D BEFORE;
uniform sampler2D AFTER;
uniform sampler2D MOVES;
uniform sampler2D MARKS;
uniform vec2 SMALL;
// How badly the two frames fit after moving them: after a cut they don't at all. Beside it, whether MARKS says that
// subtitles are marked in the second. Without MARKS they aren't.
void main() {
    float sum = 0.0;
    for (int y = 0; y < 12; y++) for (int x = 0; x < 20; x++) {
        vec2 spot = (vec2(x, y) + 0.5) / vec2(20.0, 12.0);
        vec4 by = textureLod(MOVES, spot, 0.0);
        vec3 off = abs(textureLod(BEFORE, spot + by.xy / SMALL, 0.0).rgb - textureLod(AFTER, spot + by.zw / SMALL, 0.0).rgb);
        sum += min(dot(off, vec3(0.2126, 0.7152, 0.0722)), 0.25);
    }
    color = vec4(sum / 240.0, textureLod(MARKS, vec2(0.5), 0.0).r, 0.0, 1.0);
}

//!STEP Shift
// The moves seen from the picture at TIME.
OUT(0) vec4 out0;
OUT(1) vec4 out1;

uniform sampler2D MOVES;
uniform sampler2D SIDE;
uniform vec2 SMALL;
uniform float TIME;
// The model tells how things move at the middle of the two frames. This finds which of them come by here at TIME.
void main() {
    vec2 spot = at;
    for (int i = 0; i < 4; i++) {
        vec4 by = textureLod(MOVES, spot, 0.0);
        spot = at - (by.zw - by.xy) * (TIME - 0.5) / SMALL;
    }
    out0 = textureLod(MOVES, spot, 0.0) * vec4(vec2(TIME), vec2(1.0 - TIME)) * 2.0 / SMALL.xyxy;
    out1 = vec4(textureLod(SIDE, spot, 0.0).r, 0.0, 0.0, 1.0);
}

//!STEP Between
// The full picture at TIME between the frames: 0 is the first, 1 the second.
uniform sampler2D BEFORE;
uniform sampler2D AFTER;
uniform sampler2D MOVES;
uniform sampler2D SIDE;
uniform sampler2D WHOLE;
uniform float TIME;
void main() {
    vec4 by = textureLod(MOVES, at, 0.0);
    vec2 whole = textureLod(WHOLE, vec2(0.5), 0.0).rg;
    vec4 a = textureLod(BEFORE, at + by.xy, 0.0);
    vec4 b = textureLod(AFTER, at + by.zw, 0.0);
    // Which of the two shows more of what is there. What a subtitle covers is no use.
    float side = 1.0 / (1.0 + exp(-textureLod(SIDE, at, 0.0).r));
    float hasA = step(a.a * whole.g, 0.02), hasB = step(b.a * whole.g, 0.02);
    vec3 moved = hasA == hasB ? mix(b.rgb, a.rgb, side) : (hasA > hasB ? a.rgb : b.rgb);
    vec4 still = TIME < 0.5 ? textureLod(BEFORE, at, 0.0) : textureLod(AFTER, at, 0.0);
    float words = max(smoothstep(0.0, 0.1, still.a * whole.g), 1.0 - max(hasA, hasB));
    color = vec4(mix(moved, still.rgb, max(words, smoothstep(0.055, 0.075, whole.r))), 1.0);
}
