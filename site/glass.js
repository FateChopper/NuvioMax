// The logo as a real lens: it bends the film still and the name behind it, and follows the pointer.
// Without WebGL the page keeps the plain picture, the name and the still logo.
const hero = document.getElementById('hero')
const canvas = document.getElementById('glass')
const art = document.getElementById('art')
const wordmark = document.getElementById('wordmark')
const calm = matchMedia('(prefers-reduced-motion: reduce)')

const VERTEX = 'attribute vec2 p;void main(){gl_Position=vec4(p,0.,1.);}'
const FRAGMENT = `
precision highp float;
uniform sampler2D scene;
uniform vec2 size, centre;
uniform float radius, turn;

mat2 spin() { return mat2(cos(turn), -sin(turn), sin(turn), cos(turn)); }
// Distance to the logo's rounded triangle, in units of radius. Negative inside.
float shape(vec2 p) {
  const float corner = .17, h = (1.08 - corner) * .5;
  p = vec2(p.x + .18, abs(p.y));
  float inside = max(-p.x - h, p.x * .5 + p.y * .8660254 - h);
  if (inside < 0.) return inside - corner;
  vec2 a = vec2(-h, h * 1.7320508), e = vec2(3. * h, -a.y), w = p - a;
  return min(length(w - e * clamp(dot(w, e) / dot(e, e), 0., 1.)), length(vec2(p.x + h, max(w.y, 0.)))) - corner;
}
// The logo's colours, from the back to the tip.
vec3 ramp(float u) {
  vec3 c = mix(vec3(.434,.864,1.), vec3(.073,.409,1.), smoothstep(0., .2, u));
  c = mix(c, vec3(.026,.073,1.), smoothstep(.16, .46, u));
  c = mix(c, vec3(.252,.028,1.), smoothstep(.42, .7, u));
  c = mix(c, vec3(1.,.073,.252), smoothstep(.66, .88, u));
  return mix(c, vec3(1.,.384,.112), smoothstep(.86, 1.02, u));
}
vec3 light(vec2 p) { return ramp(dot(p, vec2(.93, .37)) * .6 + .5) * (1. - .25 * smoothstep(.1, 1.1, length(p + vec2(.2, .25)))); }
vec3 look(vec2 at) { return texture2D(scene, clamp(at / size, 0., 1.)).rgb; }

void main() {
  vec2 at = vec2(gl_FragCoord.x, size.y - gl_FragCoord.y);
  vec2 p = spin() * (at - centre) / radius;
  float d = shape(p), pixel = 1. / radius;
  vec3 colour = look(at);
  // A soft shadow under the glass.
  colour *= 1. - .3 * smoothstep(.3, -.2, shape(p - vec2(.02, .1)));
  if (d < pixel) {
    vec2 x = vec2(.028, 0.), y = vec2(0., .028);
    vec2 n = normalize(vec2(shape(p + x) - shape(p - x), shape(p + y) - shape(p - y)) + 1e-6);
    // The middle enlarges, the rounded lip bends hard. Each colour bends a little differently.
    float lip = clamp(1. + d / .155, 0., 1.);
    vec2 bend = n * lip * lip * .62;
    vec2 through = (-p * .14 - bend * .4) * spin() * radius;
    vec3 inside = vec3(look(at + through * .93).r, look(at + through).g, look(at + through * 1.08).b);
    vec3 pane = vec3(light(p - bend * .88).r, light(p - bend).g, light(p - bend * 1.14).b);
    inside *= inside;
    vec3 glass = pane * (.5 + .5 * lip) + inside * (.3 + .55 * pane);

    // Light from the top left: shade on the lip, light gathered on the far side, one highlight, a hairline edge.
    float facing = dot(n, normalize(vec2(-.5547, -.8321)));
    float lit = max(facing, 0.), far = max(-facing, 0.);
    glass *= 1. - .42 * lip * clamp(.4 - facing * .6, 0., 1.) * (1. - lip * .5);
    glass += glass * lip * lip * lip * far * 1.1;
    vec2 corner = p + vec2(.62, .72);
    float band = smoothstep(.56, .62, lip) * (1. - smoothstep(.74, .8, lip));
    glass += band * pow(lit, 1.5) * exp(-dot(corner, corner) * 3.2) * .95;
    float width = max(.0055, .9 * pixel), hair = (d + width * 1.3) / width;
    glass += exp(-hair * hair) * (.16 + .95 * pow(lit, 1.6) + .6 * pow(far, 2.6));
    glass = sqrt(clamp(glass / (1. + max(glass - .85, 0.) * .7), 0., 1.));
    colour = mix(colour, glass, smoothstep(pixel, -pixel, d));
  }
  gl_FragColor = vec4(colour, 1.);
}`

const start = () => {
  const gl = canvas.getContext('webgl', { alpha: false, antialias: false })
  if (!gl) return
  const program = gl.createProgram()
  for (const [kind, source] of [[gl.VERTEX_SHADER, VERTEX], [gl.FRAGMENT_SHADER, FRAGMENT]]) {
    const shader = gl.createShader(kind)
    gl.shaderSource(shader, source)
    gl.compileShader(shader)
    gl.attachShader(program, shader)
  }
  gl.linkProgram(program)
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) return
  gl.useProgram(program)
  gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer())
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW)
  const corner = gl.getAttribLocation(program, 'p')
  gl.enableVertexAttribArray(corner)
  gl.vertexAttribPointer(corner, 2, gl.FLOAT, false, 0, 0)
  gl.bindTexture(gl.TEXTURE_2D, gl.createTexture())
  for (const [key, value] of [[gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE], [gl.TEXTURE_MIN_FILTER, gl.LINEAR]]) gl.texParameteri(gl.TEXTURE_2D, key, value)
  const at = Object.fromEntries(['size', 'centre', 'radius', 'turn'].map(name => [name, gl.getUniformLocation(program, name)]))

  let width, height, scale, radius, home
  const now = { x: 0, y: 0, turn: 0 }
  const goal = { x: 0, y: 0 }
  let running = false, visible = true, last = 0

  const draw = () => {
    gl.uniform2f(at.size, canvas.width, canvas.height)
    gl.uniform2f(at.centre, now.x * scale, now.y * scale)
    gl.uniform1f(at.radius, radius * scale)
    gl.uniform1f(at.turn, now.turn)
    gl.drawArrays(gl.TRIANGLES, 0, 3)
  }
  const frame = time => {
    const step = 1 - Math.exp(-Math.min(time - last, 50) / 260)
    last = time
    const dx = goal.x - now.x, dy = goal.y - now.y
    now.x += dx * step
    now.y += dy * step
    now.turn += (Math.max(-.35, Math.min(.35, dx / width * .9)) - now.turn) * step
    draw()
    running = visible && Math.abs(dx) + Math.abs(dy) + Math.abs(now.turn) * 100 > .4
    if (running) requestAnimationFrame(frame)
  }
  const wake = () => {
    if (running || !visible) return
    running = true
    last = performance.now()
    requestAnimationFrame(frame)
  }

  const layout = () => {
    const box = hero.getBoundingClientRect()
    if (box.width === width && box.height === height) return
    const first = !width
    width = box.width
    height = box.height
    scale = Math.min(devicePixelRatio || 1, 2, 2200 / width)
    canvas.width = Math.round(width * scale)
    canvas.height = Math.round(height * scale)
    gl.viewport(0, 0, canvas.width, canvas.height)

    // Draw the same picture and name the page shows, for the lens to look through.
    const scene = document.createElement('canvas')
    scene.width = canvas.width
    scene.height = canvas.height
    const pen = scene.getContext('2d')
    pen.scale(scale, scale)
    const fit = Math.max(width / art.naturalWidth, height / art.naturalHeight)
    const w = art.naturalWidth * fit, h = art.naturalHeight * fit
    const focus = parseFloat(getComputedStyle(art).objectPosition) / 100
    pen.drawImage(art, (width - w) * focus, height - h, w, h)
    const name = wordmark.getBoundingClientRect()
    pen.drawImage(wordmark, name.left - box.left, name.top - box.top, name.width, name.height)
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB, gl.RGB, gl.UNSIGNED_BYTE, scene)

    const tall = height > width
    radius = tall ? Math.min(width * .38, height * .28) : Math.min(width * .18, height * .29)
    home = tall ? { x: width * .56, y: name.bottom - box.top + radius * .86 } : { x: width * .56, y: name.bottom - box.top + radius * .66 }
    Object.assign(goal, home)
    if (!first || calm.matches) Object.assign(now, home, { turn: 0 })
    else Object.assign(now, { x: width * .2, y: home.y })
    draw()
    hero.classList.add('live')
    wake()
  }

  const follow = event => {
    if (calm.matches || !width) return
    const box = hero.getBoundingClientRect()
    goal.x = Math.max(radius * .5, Math.min(width - radius * .5, event.clientX - box.left))
    goal.y = Math.max(radius * .5, Math.min(height - radius * .5, event.clientY - box.top))
    wake()
  }
  const rest = () => { Object.assign(goal, home); wake() }
  hero.addEventListener('pointermove', follow)
  hero.addEventListener('pointerleave', rest)
  hero.addEventListener('pointercancel', rest)
  new ResizeObserver(layout).observe(hero)
  new IntersectionObserver(([entry]) => { visible = entry.isIntersecting; if (visible) wake() }).observe(hero)
  canvas.addEventListener('webglcontextlost', () => hero.classList.remove('live'))
}

Promise.all([art.decode(), wordmark.decode()]).then(start, () => {})
