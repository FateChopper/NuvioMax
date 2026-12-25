// The living background: waves of light behind the whole page, the glass name and the Pane logo.
// One fixed canvas draws it all. Without WebGL the page keeps a still gradient and a picture of the logo.

const VERTEX = 'attribute vec2 p;void main(){gl_Position=vec4(p,0.,1.);}'
const FRAGMENT = `
precision highp float;
uniform vec2 size;          // canvas, in its own pixels
uniform float unit;         // canvas pixels per CSS pixel
uniform float time, drift, calm;
uniform vec3 pointer;       // CSS pixels, and how strongly it pushes
uniform vec3 page[5];       // base colour and four waves
uniform vec3 theme[5];
uniform vec2 band;          // top and bottom of the part in the theme's colours, CSS pixels
uniform sampler2D word;     // r: letters, g: the same, softened, for the bevel
uniform vec4 wordBox;       // CSS pixels
uniform float wordOn;
uniform vec4 pane;          // centre, size, turn
uniform float paneTime;

#define PI 3.14159265

float sat(float x) { return clamp(x, 0., 1.); }

// Hills of light, back to front. Each has a bright crest and falls away into the dark.
vec3 waves(vec2 at, vec3 c0, vec3 c1, vec3 c2, vec3 c3, vec3 c4, float quiet) {
  vec2 view = size / unit;
  float span = max(view.x, view.y * .9);
  float x = (at.x - view.x * .5) / span * 6.2;
  float y = at.y / view.y;
  float light = dot(c0, vec3(.3, .59, .11));
  float bright = smoothstep(.45, .8, light);
  vec3 colour = mix(c0, mix(c0, c1, .55), smoothstep(.75, -.1, y) * (1. - quiet * .6));
  float push = pointer.z * exp(-pow((at.x - pointer.x) / span * 5., 2.));
  for (int i = 0; i < 5; i++) {
    float n = float(i);
    float slow = time * (.055 + n * .013) + drift * (.35 + n * .22);
    float crest = .20 + n * .175 + quiet * .1
      + sin(x * (.62 + n * .09) + slow * 2.1 + n * 2.4) * .105
      + sin(x * (1.31 - n * .1) - slow * 1.6 + n * 1.3) * .052
      + sin(x * 2.7 + slow * 1.2 + n * 4.) * .012;
    crest -= push * .05 * (1. - abs(pointer.y / view.y - crest));
    float d = y - crest;
    vec3 top = i == 0 ? c1 : i == 1 ? c2 : i == 2 ? c3 : i == 3 ? c4 : c1;
    vec3 next = i == 0 ? c2 : i == 1 ? c3 : i == 2 ? c4 : i == 3 ? c1 : c2;
    float along = .5 + .5 * sin(x * .8 + n * 1.9 + slow);
    top = mix(top, next, along * .75);
    float fall = exp(-max(d, 0.) * (5.2 + quiet * 3.));
    vec3 hill = mix(mix(c0, top, .10), top, fall * (1. - quiet * .45));
    float edge = 1.4 / view.y;
    // The crest catches a line of light, brighter where the wave turns towards you.
    float line = exp(-max(d, 0.) * 210.) * (.18 + .55 * along * along);
    hill += (mix(top, vec3(1.), .55)) * line * (1. - bright * .4) * (1. - quiet * .5);
    // Shade under the wave behind it.
    colour *= 1. - .34 * exp(min(d, 0.) * 16.) * (1. - bright * .8);
    colour = mix(colour, hill, smoothstep(-edge, edge, d));
  }
  // Two loose threads of light.
  for (int i = 0; i < 2; i++) {
    float n = float(i);
    float s = time * (.10 + n * .04) + drift * (.8 + n * .5);
    float thread = .42 + n * .2 + sin(x * (.9 + n * .5) + s + n * 3.) * .17 + sin(x * 2.1 - s * 1.7) * .045;
    float d = abs(y - thread) * view.y;
    float glow = exp(-d * d * .55) * .75 + exp(-d * .16) * .13;
    colour += mix(c1, vec3(1.), .35) * glow * pow(.5 + .5 * sin(x * 1.1 - s * 3. + n * 2.), 3.) * (1. - quiet * .55) * (1. - bright * .75);
  }
  return colour;
}

float edgeWave(float x, float k) {
  return sin(x * .006 + time * .35 + k) * 16. + sin(x * .0023 - time * .22 + k * 2.) * 24.;
}

vec3 look(vec2 at) {
  float quiet = calm;
  float top = at.y - band.x + edgeWave(at.x, 0.), bottom = band.y + edgeWave(at.x, 3.) - at.y;
  float inside = min(top, bottom);
  vec3 colour;
  if (inside > 1.) colour = waves(at, theme[0], theme[1], theme[2], theme[3], theme[4], .72);
  else colour = waves(at, page[0], page[1], page[2], page[3], page[4], quiet);
  float rim = exp(-abs(inside) * .5) * .5 + exp(-abs(inside) * .06) * .12;
  return colour + mix(theme[1], vec3(1.), .4) * rim * step(-900., inside);
}

// The name, as polished glass letters over the waves.
vec3 named(vec2 at) {
  vec2 uv = (at - wordBox.xy) / wordBox.zw;
  if (wordOn < .01 || uv.x < 0. || uv.x > 1. || uv.y < 0. || uv.y > 1.) return look(at);
  vec4 t = texture2D(word, uv);
  if (t.r < .01) {
    // A little shade around the letters lifts them off bright crests.
    return look(at) * (1. - t.g * .5 * wordOn);
  }
  vec2 e = vec2(2.2) / wordBox.zw;
  vec2 slope = vec2(texture2D(word, uv - vec2(e.x, 0.)).g - texture2D(word, uv + vec2(e.x, 0.)).g,
                    texture2D(word, uv - vec2(0., e.y)).g - texture2D(word, uv + vec2(0., e.y)).g);
  float lip = sat(1.7 - t.g * 1.75);
  vec3 through = look(at + slope * wordBox.w * 1.5);
  vec2 n = slope / (length(slope) + .02);
  float facing = dot(n, vec2(-.45, -.89));
  vec3 glass = mix(through * 1.2 + .1, vec3(1.), .93 - .3 * smoothstep(.2, .85, uv.y));
  glass = mix(glass, through * 1.6 + .2, lip * .42);
  glass += lip * (pow(max(facing, 0.), 2.) * .6 + pow(max(-facing, 0.), 3.) * .22);
  return mix(look(at), glass, t.r * wordOn);
}

// The Pane logo. The same glass and start-up animation as in the apps.
float shape(vec2 p) {
  const float corner = .17, h = (1.08 - corner) * .5;
  p = vec2(p.x + .18, abs(p.y));
  float inside = max(-p.x - h, p.x * .5 + p.y * .8660254 - h);
  if (inside < 0.) return inside - corner;
  vec2 a = vec2(-h, h * 1.7320508), e = vec2(3. * h, -a.y), w = p - a;
  return min(length(w - e * sat(dot(w, e) / dot(e, e))), length(vec2(p.x + h, max(w.y, 0.)))) - corner;
}
float quint(float a, float b, float t) { float x = sat((t - a) / (b - a)); return x * x * x * (x * (x * 6. - 15.) + 10.); }
vec3 ramp(float u) {
  vec3 c = mix(vec3(.434,.864,1.), vec3(.073,.409,1.), smoothstep(0., .2, u));
  c = mix(c, vec3(.026,.073,1.), smoothstep(.16, .46, u));
  c = mix(c, vec3(.252,.028,1.), smoothstep(.42, .7, u));
  c = mix(c, vec3(1.,.073,.252), smoothstep(.66, .88, u));
  return mix(c, vec3(1.,.384,.112), smoothstep(.86, 1.02, u));
}
vec3 behind(vec2 p) {
  float flow = (1. - quint(.15, 1.05, paneTime)) * .35 + sin(time * .5) * .02;
  return ramp(dot(p, vec2(.93, .37)) * .6 + .5 + flow) * (1. - .25 * smoothstep(.1, 1.1, length(p + vec2(.2, .25))));
}

void main() {
  vec2 at = vec2(gl_FragCoord.x, size.y - gl_FragCoord.y) / unit;
  vec3 colour = named(at);
  float radius = pane.z;
  if (radius > 1. && paneTime > 0.) {
    mat2 spin = mat2(cos(pane.w), -sin(pane.w), sin(pane.w), cos(pane.w));
    vec2 p = spin * (at - pane.xy) / radius;
    float pixel = 1. / (radius * unit);
    if (dot(p, p) < 2.6) {
      float d = shape(p);
      float along = p.x + .72;
      float fill = quint(0., .5, paneTime - along * .38);
      colour *= 1. - .34 * smoothstep(.34, -.2, shape(p - vec2(.02, .12))) * fill;
      if (d < pixel) {
        const vec2 dx = vec2(.028, 0.), dy = vec2(0., .028);
        vec2 n = normalize(vec2(shape(p + dx) - shape(p - dx), shape(p + dy) - shape(p - dy)) + 1e-6);
        // The middle enlarges, the rounded lip bends hard.
        float lip = sat(1. + d / .155);
        vec2 bend = n * lip * lip * .62;
        vec3 inside = named(at + (-p * .15 - bend * .42) * spin * radius);
        vec3 glass = vec3(behind(p - bend * .88).r, behind(p - bend).g, behind(p - bend * 1.14).b);
        inside *= inside;
        glass = glass * (.56 + .44 * lip) + inside * (.2 + .5 * glass);

        float facing = dot(n, vec2(-.5547, -.8321));
        float lit = max(facing, 0.), far = max(-facing, 0.);
        glass *= 1. - .42 * lip * sat(.4 - facing * .6) * (1. - lip * .5);
        glass += glass * lip * lip * lip * far * 1.1;
        vec2 corner = p + vec2(.62, .72);
        float strip = smoothstep(.56, .62, lip) * (1. - smoothstep(.74, .8, lip));
        glass += strip * pow(lit, 1.5) * exp(-dot(corner, corner) * 3.2) * .95;
        float width = max(.0055, .9 * pixel), hair = (d + width * 1.3) / width;
        glass += exp(-hair * hair) * (.16 + .95 * pow(lit, 1.6) + .6 * pow(far, 2.6));
        // One pass of light once the glass is whole.
        float sweep = dot(p, vec2(.866, .5)) - mix(-1.6, 1.9, quint(.45, 1.45, paneTime));
        glass += vec3(.8, .9, 1.) * .5 * exp(-sweep * sweep * 70.) * (1. - lip * .5);
        // Before the colour arrives only the outline is there, drawn from the back to the tip.
        float turned = abs(atan(-p.y, -.18 - p.x)) / PI;
        float edge = exp(-(d + .01) * (d + .01) * 9000.) * sat((quint(0., .55, paneTime) * 1.15 - turned) * 8.);
        glass = max(glass, vec3(.75, .88, 1.) * edge * (1. - fill));
        glass = sqrt(clamp(glass / (1. + max(glass - .85, 0.) * .7), 0., 1.));
        colour = mix(colour, glass, smoothstep(pixel, -pixel, d) * max(edge, fill));
      }
    }
  }
  // A touch of noise, so the soft colours don't band.
  colour += (fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453) - .5) / 128.;
  gl_FragColor = vec4(colour, 1.);
}`

const NAMES = ['size', 'unit', 'time', 'drift', 'calm', 'pointer', 'page', 'theme', 'band', 'word', 'wordBox', 'wordOn', 'pane', 'paneTime']

/** Colours as numbers, '#2945ff' to [.16, .27, 1]. */
export const rgb = hex => [1, 3, 5].map(at => parseInt(hex.slice(at, at + 2), 16) / 255)

export const calmMotion = matchMedia('(prefers-reduced-motion: reduce)')

/**
 * Starts the background on a canvas. `state` is read for every frame, so the page only changes its numbers.
 * Returns null when the browser can't draw it.
 */
export const startScene = (canvas, state, onFrame) => {
  const gl = canvas.getContext('webgl', { alpha: false, antialias: false, powerPreference: 'high-performance' })
  if (!gl) return null
  const program = gl.createProgram()
  for (const [kind, source] of [[gl.VERTEX_SHADER, VERTEX], [gl.FRAGMENT_SHADER, FRAGMENT]]) {
    const shader = gl.createShader(kind)
    gl.shaderSource(shader, source)
    gl.compileShader(shader)
    if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) {
      console.warn(gl.getShaderInfoLog(shader))
      return null
    }
    gl.attachShader(program, shader)
  }
  gl.linkProgram(program)
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) return null
  gl.useProgram(program)
  gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer())
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW)
  const corner = gl.getAttribLocation(program, 'p')
  gl.enableVertexAttribArray(corner)
  gl.vertexAttribPointer(corner, 2, gl.FLOAT, false, 0, 0)
  const at = Object.fromEntries(NAMES.map(name => [name, gl.getUniformLocation(program, name)]))

  gl.bindTexture(gl.TEXTURE_2D, gl.createTexture())
  for (const [key, value] of [[gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE], [gl.TEXTURE_MIN_FILTER, gl.LINEAR]]) gl.texParameteri(gl.TEXTURE_2D, key, value)
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB, 1, 1, 0, gl.RGB, gl.UNSIGNED_BYTE, new Uint8Array(3))

  let width = 0, height = 0, quality = 1, unit = 1
  const resize = () => {
    width = canvas.clientWidth
    height = canvas.clientHeight
    // The waves are soft, so a phone needn't draw every one of its pixels.
    unit = Math.min(devicePixelRatio || 1, 2, Math.sqrt(2.6e6 / (width * height))) * quality
    canvas.width = Math.round(width * unit)
    canvas.height = Math.round(height * unit)
    unit = canvas.width / width
    gl.viewport(0, 0, canvas.width, canvas.height)
  }

  const draw = now => {
    gl.uniform2f(at.size, canvas.width, canvas.height)
    gl.uniform1f(at.unit, unit)
    gl.uniform1f(at.time, now / 1000 % 3600 + 40)
    gl.uniform1f(at.drift, state.drift)
    gl.uniform1f(at.calm, state.calm)
    gl.uniform3f(at.pointer, ...state.pointer)
    gl.uniform3fv(at.page, state.page.flat())
    gl.uniform3fv(at.theme, state.theme.flat())
    gl.uniform2f(at.band, ...state.band)
    gl.uniform4f(at.wordBox, ...state.wordBox)
    gl.uniform1f(at.wordOn, state.wordOn)
    gl.uniform4f(at.pane, ...state.pane)
    gl.uniform1f(at.paneTime, state.paneTime)
    gl.drawArrays(gl.TRIANGLES, 0, 3)
  }

  let last = 0, slow = 0, fast = 0, frames = 0
  const frame = now => {
    if (lost) return
    requestAnimationFrame(frame)
    if (document.hidden) return
    const gap = now - last
    last = now
    // Draw fewer pixels when the frames come late, more when there is time to spare.
    if (gap < 200 && ++frames > 30) {
      slow = gap > 22 ? slow + 1 : Math.max(0, slow - .5)
      fast = gap < 18 ? fast + 1 : 0
      if (slow > 14 && quality > .45) { quality *= .8; slow = 0; frames = 0; resize() }
      else if (fast > 900 && quality < 1) { quality = Math.min(1, quality * 1.2); fast = 0; frames = 0; resize() }
    }
    onFrame(now, Math.min(gap, 50))
    draw(calmMotion.matches ? 0 : now)
  }
  let lost = false
  canvas.addEventListener('webglcontextlost', () => { lost = true; document.documentElement.classList.remove('live') })
  new ResizeObserver(resize).observe(canvas)
  resize()
  requestAnimationFrame(frame)
  document.documentElement.classList.add('live')

  return {
    /** Puts the letters into the picture: red holds them sharp, green softened. */
    word(source) {
      gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1)
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, source)
    },
  }
}
