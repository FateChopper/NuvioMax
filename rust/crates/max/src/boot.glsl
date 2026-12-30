// Light that passes over the logo while the app opens. boot.rs adds the first lines, which differ between versions of
// OpenGL. Premultiplied, and transparent outside the glass.
uniform vec2 uCenter;  // of the logo's picture, in pixels
uniform float uHeight; // of the window, in pixels: OpenGL counts from the bottom
uniform float uSide;   // of the logo's picture, in pixels
uniform float uSweep;  // where the light is, from -1 before the logo to 1 behind it

// The shape has a unit of its own, and sits a little to the right in the picture.
const float Unit = 525.0 / 1014.0;
const float Shift = 0.054;
const float Size = 1.08;
const float Corner = 0.17;
const vec2 Middle = vec2(-0.18, 0.0);

float sat(float x) { return clamp(x, 0.0, 1.0); }

// Signed distance to the rounded triangle, negative inside.
float shape(vec2 point) {
    vec2 p = vec2(point.x - Middle.x, abs(point.y));
    float h = (Size - Corner) * 0.5;
    float inside = max(-p.x - h, p.x * 0.5 + p.y * 0.8660254 - h);
    if (inside < 0.0) return inside - Corner;
    vec2 a = vec2(-h, h * 1.7320508);
    vec2 e = vec2(3.0 * h, -a.y);
    vec2 w = p - a;
    vec2 slope = w - e * sat(dot(w, e) / dot(e, e));
    vec2 back = vec2(p.x + h, max(w.y, 0.0));
    return min(length(slope), length(back)) - Corner;
}

void main() {
    vec2 at = (vec2(gl_FragCoord.x, uHeight - gl_FragCoord.y) - uCenter) / uSide;
    float edge = shape(at / Unit - vec2(Shift, 0.0)) * Unit * uSide;
    // A band of light that leans a little, soft on both sides.
    float band = sat(1.0 - abs(dot(at - vec2(uSweep * 1.2, 0.0), vec2(0.9063, 0.4226))) / 0.15);
    float light = 0.8 * band * band * (3.0 - 2.0 * band) * sat(0.5 - edge);
    color = vec4(light);
}
