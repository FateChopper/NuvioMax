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
// Distance to a triangle that points right, with round corners.
float shape(vec2 p) {
  p = spin() * p;
  p = vec2(p.y, p.x) / radius;
  const float k = 1.7320508, r = .78;
  p.x = abs(p.x) - r;
  p.y += r / k;
  if (p.x + k * p.y > 0.) p = vec2(p.x - k * p.y, -k * p.x - p.y) / 2.;
  p.x -= clamp(p.x, -2. * r, 0.);
  return (-length(p) * sign(p.y) - .13) * radius;
}
// Which way the surface leans: the three sides blended, so the lens has no creases.
vec2 lean(vec2 p) {
  p = spin() * p / radius;
  const vec2 a = vec2(-1., 0.), b = vec2(.5, -.866), c = vec2(.5, .866);
  vec3 near = exp(-7. * (.58 - vec3(dot(a, p), dot(b, p), dot(c, p))));
  return (a * near.x + b * near.y + c * near.z) / (near.x + near.y + near.z) * spin();
}
vec3 ramp(float t) {
  vec3 a = vec3(.56,.95,1.), b = vec3(.24,.48,1.), c = vec3(.48,.24,1.), d = vec3(1.,.31,.6), e = vec3(1.,.71,.37);
  return t < .25 ? mix(a,b,t*4.) : t < .5 ? mix(b,c,t*4.-1.) : t < .75 ? mix(c,d,t*4.-2.) : mix(d,e,t*4.-3.);
}
vec3 look(vec2 at) { return texture2D(scene, clamp(at / size, 0., 1.)).rgb; }

void main() {
  vec2 at = vec2(gl_FragCoord.x, size.y - gl_FragCoord.y);
  vec2 p = at - centre;
  float d = shape(p);
  vec3 colour = look(at);
  // A soft coloured light under the glass.
  float shade = smoothstep(radius * .55, 0., shape(p - vec2(0., radius * .12)));
  colour = mix(colour, colour * .78 + ramp(clamp(.5 + (p.x + p.y) / radius * .3, 0., 1.)) * .1, shade * step(0., d) * .75);
  if (d < 1.) {
    vec2 n = lean(p);
    float depth = clamp(-d / (radius * .42), 0., 1.);
    float slope = pow(1. - depth, 2.2);
    // The middle enlarges, the edge bends hard. Each colour bends a little differently.
    vec2 bend = -p * .2 * depth - n * slope * radius * .42;
    vec3 inside = vec3(look(at + bend * .93).r, look(at + bend).g, look(at + bend * 1.08).b);
    vec3 tint = ramp(clamp(.5 + (p.x * .75 + p.y * .8) / radius * .48, 0., 1.));
    vec3 glass = mix(inside, tint, .24 + .3 * slope);
    glass += tint * inside * .38;
    float light = dot(normalize(n + 1e-5), normalize(vec2(-.55, -.83)));
    float rim = smoothstep(radius * .035, 0., -d);
    float band = smoothstep(.06, .1, -d / radius) * smoothstep(.2, .12, -d / radius);
    glass += band * pow(max(light, 0.), 3.) * .55;
    glass += band * pow(max(-light, 0.), 4.) * .3 * vec3(1.,.85,.7);
    glass += rim * (.28 + .6 * abs(light));
    colour = mix(colour, glass, smoothstep(1., -1., d));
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
    radius = tall ? width * .4 : Math.min(width * .2, height * .33)
    home = tall ? { x: width * .56, y: name.bottom - box.top + radius * .75 } : { x: width * .56, y: name.bottom - box.top + radius * .42 }
    Object.assign(goal, home)
    if (!first || calm.matches) Object.assign(now, home, { turn: 0 })
    else Object.assign(now, { x: width * .2, y: home.y })
    draw()
    hero.classList.add('live')
    wake()
  }

  const follow = event => {
    if (calm.matches) return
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
