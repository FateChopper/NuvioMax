// Moves the page with the scroll, and tells the background what to draw.
import { startScene, calmMotion, rgb } from './scene.js?3'

const $ = selector => document.querySelector(selector)
const $$ = selector => [...document.querySelectorAll(selector)]
const clamp = (x, low = 0, high = 1) => Math.min(high, Math.max(low, x))
const ease = x => { x = clamp(x); return x * x * (3 - 2 * x) }
const mix = (a, b, x) => a + (b - a) * x
const blend = (a, b, x) => a.map((colour, i) => colour.map((part, j) => mix(part, b[i][j], x)))

// Base colour, then the waves from back to front. They come from the logo.
const LIGHTS = {
  dawn: ['#07071f', '#2b46f0', '#7a2bf0', '#e0407c', '#ee8f4c'],
  night: ['#06061a', '#2336b8', '#4a22b4', '#7c2a9c', '#2a3fc4'],
  ember: ['#0b0716', '#6a22b8', '#b02f72', '#c8603a', '#5a2bd0'],
  deep: ['#050a20', '#1f4fe0', '#2a7fd8', '#4a2be0', '#46b4e6'],
}
for (const name in LIGHTS) LIGHTS[name] = LIGHTS[name].map(rgb)

const state = {
  drift: 0, calm: 0, pointer: [0, 0, 0], page: LIGHTS.dawn, theme: LIGHTS.night, band: [1e6, 1e6],
  wordBox: [0, 0, 1, 1], wordOn: 0, pane: [0, 0, 0, 0], paneTime: 0,
}

/** The colours of the waves in the themes part. They glide to the new ones. */
let themeGoal = LIGHTS.night
let themeLight = false
export const setThemeLight = ({ background, accent, glow, ink }) => {
  const base = rgb(background[0]), end = rgb(background[1] ?? background[0])
  const first = rgb(accent), second = rgb(glow ?? accent)
  const to = (a, b, x) => a.map((part, i) => mix(part, b[i], x))
  themeLight = rgb(ink)[1] < .5
  const k = themeLight ? .26 : .5
  themeGoal = [base, to(end, first, k), to(end, second, k * .8), to(end, first, k * .5), to(end, second, k * .5)]
}

const hero = $('.hero'), name = $('#name'), stage = $('.stage'), set = $('.set'), themes = $('#themes')
const film = $('#film'), does = $('.follow'), devices = $('#devices'), dock = $('#dock')
const scenes = $$('[data-scene]')

// ---- Three devices that gather on the screen

const captions = $$('.captions li')
const [tv, laptop, phone] = ['.tv', '.laptop', '.phone'].map(kind => set.querySelector(kind))
const RATIO = { tv: 1920 / 1080, laptop: 1.711, phone: .458 }
let W = 0, H = 0

// Places are the middle of each device, as parts of the space, and a height in pixels.
const places = () => {
  const tall = W < H * 1.15
  const fit = (kind, wide, high) => Math.min(H * high, W * wide / RATIO[kind])
  return tall
    ? {
        phone: [[.5, .5, fit('phone', .8, 1)], [.80, .70, fit('phone', .30, .6)]],
        tv: [[.5, .3, fit('tv', 1, .6)], [.5, .27, fit('tv', .98, .5)]],
        laptop: [[.36, .74, fit('laptop', .8, .5)], [.36, .74, fit('laptop', .62, .42)]],
      }
    : {
        phone: [[.5, .5, fit('phone', .5, 1)], [.845, .60, fit('phone', .2, .78)]],
        tv: [[.5, .46, fit('tv', .9, .92)], [.5, .41, fit('tv', .60, .80)]],
        laptop: [[.2, .66, fit('laptop', .4, .6)], [.185, .68, fit('laptop', .36, .56)]],
      }
}
const put = (element, kind, x, y, height, turn, seen) => {
  const width = height * RATIO[kind]
  element.style.width = `${width.toFixed(1)}px`
  element.style.setProperty('--u', `${width.toFixed(1)}px`)
  element.style.transform = `translate3d(${(x - width / 2).toFixed(1)}px,${(y - height / 2).toFixed(1)}px,0) rotateY(${turn.toFixed(2)}deg)`
  element.style.opacity = seen
}
const moveStage = view => {
  const box = stage.getBoundingClientRect()
  if (box.bottom < -50 || box.top > view + 50) return
  W = set.clientWidth
  H = set.clientHeight
  const p = calmMotion.matches ? 1 : clamp(-box.top / (box.height - view))
  const at = places()
  const go = (kind, x) => at[kind][0].map((part, i) => mix(part, at[kind][1][i], x))
  const a = ease((p - .08) / .38), b = ease((p - .48) / .36)
  const [px, py, ph] = go('phone', a)
  const [tx, ty, th] = go('tv', b)
  const [lx, ly, lh] = go('laptop', b)
  put(tv, 'tv', W * tx, H * ty + (1 - a) * H * .5, th * mix(.8, 1, a), 0, ease(a * 1.6))
  put(laptop, 'laptop', W * lx - (1 - b) * W * .5, H * ly, lh, (1 - b) * 24, ease(b * 2))
  put(phone, 'phone', W * px, H * py, ph, (1 - Math.abs(a * 2 - 1)) * -16, 1)
  const on = [1, a, b]
  captions.forEach((caption, i) => caption.style.setProperty('--on', mix(.4, 1, on[i]).toFixed(2)))
}

// ---- Smaller moves

const steps = $$('.steps article'), shots = $$('.follow-phone img')
const pair = $$('.two .phone'), together = $('.together'), stand = $('.stand')
const near = (element, view) => {
  const box = element.getBoundingClientRect()
  return box.bottom > -80 && box.top < view + 80 ? box : null
}
const moveRest = view => {
  let box = near(film, view)
  if (box) film.style.setProperty('--grow', calmMotion.matches ? 1 : mix(.82, 1, ease((view - box.top) / (view * .75))).toFixed(4))
  if (near(does, view)) {
    // Each picture slides up over the one before it as its text arrives.
    steps.forEach((step, i) => {
      const middle = step.getBoundingClientRect().top / view
      // On a phone the text is below the picture, and it fades before it reaches it.
      step.style.setProperty('--seen', ease((middle - .5) / .12).toFixed(2))
      const arrived = i === 0 ? 1 : ease((.62 - middle) / .34)
      shots[i].style.setProperty('--show', arrived > 0 ? 1 : 0)
      shots[i].style.setProperty('--y', `${((1 - arrived) * 102).toFixed(2)}%`)
    })
  }
  box = near(together, view)
  if (box && !calmMotion.matches) {
    const seen = (view * .5 - (box.top + box.height / 2)) / view
    pair.forEach((one, i) => one.style.setProperty('--slide', `${(seen * [-60, 90][i]).toFixed(1)}px`))
  }
  box = near(stand, view)
  if (box && !calmMotion.matches) stand.style.setProperty('--fold', ease((view - box.top) / (view * .8)).toFixed(3))
}

// ---- The dock

const links = [...dock.querySelectorAll('a')]
const targets = links.map(link => $(link.getAttribute('href')))
let current = -1
const moveDock = view => {
  let next = 0
  targets.forEach((target, i) => { if (target.getBoundingClientRect().top < view * .5) next = i })
  if (next !== current) {
    current = next
    links.forEach((link, i) => i === next ? link.setAttribute('aria-current', 'true') : link.removeAttribute('aria-current'))
    placeBubble()
  }
  const under = view - 50
  dock.classList.toggle('day', themeLight && state.band[0] < under && state.band[1] > under)
}
const placeBubble = () => {
  const link = links[Math.max(current, 0)]
  dock.style.setProperty('--bx', `${link.offsetLeft}px`)
  dock.style.setProperty('--bw', `${link.offsetWidth}px`)
}

// In Chromium the dock is a real lens: this picture says how far each point bends what is behind it.
const shapeLens = () => {
  if (!navigator.userAgentData?.brands?.some(({ brand }) => brand === 'Chromium')) return
  const { offsetWidth: w, offsetHeight: h } = dock
  if (!w) return
  const map = Object.assign(document.createElement('canvas'), { width: w, height: h })
  const pen = map.getContext('2d')
  const data = pen.createImageData(w, h)
  const r = h / 2
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    const cx = clamp(x + .5, r, w - r), dx = x + .5 - cx, dy = y + .5 - r
    const far = Math.hypot(dx, dy) || 1
    const lip = clamp((far - r + 17) / 17) ** 2
    const at = (y * w + x) * 4
    data.data[at] = 128 - dx / far * lip * 127
    data.data[at + 1] = 128 - dy / far * lip * 127
    data.data[at + 2] = 128
    data.data[at + 3] = 255
  }
  pen.putImageData(data, 0, 0)
  const image = $('#lens-map')
  image.setAttribute('href', map.toDataURL())
  image.setAttribute('width', w)
  image.setAttribute('height', h)
  dock.classList.add('lens')
}

// ---- What the background shows

const pointer = { x: 0, y: 0, push: 0, goal: 0, seen: false }
const glide = { x: 0, y: 0, vx: 0, vy: 0, turn: 0 }
let began = 0
let scene = null
let held = false

const moveScene = (now, gap, view) => {
  const width = innerWidth
  state.drift = calmMotion.matches ? 0 : scrollY / view * .55

  // Colours change from one part to the next around the middle of the screen.
  let before = LIGHTS.dawn, page = LIGHTS.dawn, calm = 0
  for (const part of scenes) {
    const top = part.getBoundingClientRect().top
    const here = ease((view * .95 - top) / (view * .8))
    const goal = LIGHTS[part.dataset.scene]
    if (here > 0) page = blend(before, goal, part === hero ? 1 : here)
    if (part !== hero) calm = Math.max(calm, here)
    before = page
  }
  state.page = page
  state.calm = calm * .62
  state.theme = blend(state.theme, themeGoal, 1 - Math.exp(-gap / 170))
  const band = themes.getBoundingClientRect()
  state.band = [band.top + 34, band.bottom - 34]

  pointer.push += (pointer.goal - pointer.push) * (1 - Math.exp(-gap / 220))
  state.pointer = [pointer.x, pointer.y, calmMotion.matches ? 0 : pointer.push]

  // The logo rests on the name, leans towards the pointer and comes back with a little swing.
  const box = name.getBoundingClientRect()
  const tall = view > width
  const size = tall ? Math.min(width * .43, view * .215) : Math.min(width * .2, view * .3)
  const low = view < 521 && !tall
  const top = hero.getBoundingClientRect().top
  const home = low ? [width * .81, top + view * .4] : tall ? [width * .5, box.bottom + size * .98] : [width * .575, box.bottom + size * .72]
  const reach = held ? 1 : tall ? 0 : .32
  const goal = pointer.seen && top > -view * .6 && !calmMotion.matches
    ? [(pointer.x - home[0]) * reach, (pointer.y - home[1]) * reach] : [0, 0]
  const dt = gap / 1000
  for (const [axis, speed, i] of [['x', 'vx', 0], ['y', 'vy', 1]]) {
    glide[speed] += ((goal[i] - glide[axis]) * 46 - glide[speed] * 8.5) * dt
    glide[axis] += glide[speed] * dt
  }
  const lean = clamp(glide.vx / width * .55, -.4, .4)
  glide.turn += (lean - glide.turn) * (1 - Math.exp(-gap / 90))
  if (top > -view * 1.3) {
    // It drifts up a little slower than the page, turning as it leaves.
    const left = clamp(-top / view, 0, 1.3)
    state.pane = [home[0] + glide.x, home[1] + glide.y + left * view * .16, size * (1 - left * .12), glide.turn - left * .5]
  } else {
    // And it comes back, large and half off the edge, beside the downloads.
    const get = devices.getBoundingClientRect()
    const large = Math.min(width * (tall ? .4 : .2), 330)
    state.pane = get.top < view * 1.2
      ? [width - large * (tall ? .1 : .5), get.top + large * (tall ? .2 : .9) + (get.top - view * .2) * .14, large, .5 * clamp(get.top / view, -1, 1)]
      : [0, 0, 0, 0]
  }
  state.paneTime = calmMotion.matches ? 9 : began ? (now - began) / 1000 : 0
  state.wordBox = [box.left - wordPad.x * box.width, box.top - wordPad.y * box.height, box.width * (1 + 2 * wordPad.x), box.height * (1 + 2 * wordPad.y)]
  state.wordOn = began ? calmMotion.matches ? 1 : ease((now - began - 420) / 700) : 0
}

// ---- The name as a picture for the background: red holds the letters, green a softened copy

const wordPad = { x: .03, y: .22 }
const drawWord = picture => {
  const width = Math.min(2048, Math.round(name.clientWidth * Math.min(devicePixelRatio, 2) * 1.06))
  const inner = width / (1 + 2 * wordPad.x)
  const stacked = innerWidth < 760 && innerHeight > innerWidth
  // On a narrow phone the two words stand on top of each other. NUVIO ends at .567 of the picture, MAX starts at .604.
  const parts = stacked ? [[0, .5555, 0], [.604, 1, 1]] : [[0, 1, 0]]
  const full = picture.naturalWidth, high = picture.naturalHeight
  const grow = stacked ? 1 / .5555 : 1
  const line = inner * high / full * grow
  const height = stacked ? line * 2.12 : line
  name.style.height = `${height / inner * name.clientWidth}px`
  const canvas = Object.assign(document.createElement('canvas'), { width, height: Math.round(height * (1 + 2 * wordPad.y)) })
  const letters = blur => {
    const layer = Object.assign(document.createElement('canvas'), { width, height: canvas.height })
    const pen = layer.getContext('2d')
    if (blur) pen.filter = `blur(${blur}px)`
    for (const [from, to, row] of parts) {
      pen.drawImage(picture, full * from, 0, full * (to - from), high,
        wordPad.x * inner, wordPad.y * height + row * line * 1.12, inner * (to - from) * grow, line)
    }
    return pen.getImageData(0, 0, width, canvas.height)
  }
  const sharp = letters(0), soft = letters(Math.max(2, line * .035))
  for (let at = 0; at < sharp.data.length; at += 4) {
    sharp.data[at] = sharp.data[at + 3]
    sharp.data[at + 1] = soft.data[at + 3]
    sharp.data[at + 3] = 255
  }
  scene.word(sharp)
}

// ---- Start

const tick = (now, gap) => {
  const view = innerHeight
  moveScene(now, gap, view)
  moveStage(view)
  moveRest(view)
  moveDock(view)
}

scene = startScene($('#scene'), state, tick)
if (!scene) {
  let last = 0
  const frame = now => { tick(now, Math.min(now - last, 50)); last = now; requestAnimationFrame(frame) }
  requestAnimationFrame(frame)
}

const picture = name.querySelector('img')
picture.decode().then(() => {
  if (scene) {
    drawWord(picture)
    let width = innerWidth
    addEventListener('resize', () => { if (innerWidth !== width) { width = innerWidth; drawWord(picture) } })
  }
}).catch(console.warn).finally(() => { began = performance.now() + 120 })

const follow = event => {
  Object.assign(pointer, { x: event.clientX, y: event.clientY, goal: 1, seen: event.pointerType === 'mouse' || held })
}
addEventListener('pointermove', follow, { passive: true })
addEventListener('pointerdown', event => {
  const [x, y, size] = state.pane
  held = scene && scrollY < innerHeight * .5 && !event.target.closest('a,button') && Math.hypot(event.clientX - x, event.clientY - y) < size * .8
  follow(event)
}, { passive: true })
for (const kind of ['pointerup', 'pointercancel']) addEventListener(kind, event => {
  held = false
  if (event.pointerType !== 'mouse') Object.assign(pointer, { goal: 0, seen: false })
})
document.documentElement.addEventListener('pointerleave', () => Object.assign(pointer, { goal: 0, seen: false }))

new ResizeObserver(() => { placeBubble(); shapeLens() }).observe(dock)

const video = film.querySelector('video'), play = $('#play')
video.controls = false
// A sharp enough screen gets the 4K trailer, if its device can play that smoothly.
const longSide = Math.max(screen.width, screen.height) * devicePixelRatio
if (longSide > 2300 && Math.min(screen.width, screen.height) >= 700) {
  video.poster = 'site/trailer-4k.webp'
  const film4k = { contentType: 'video/mp4; codecs="avc1.640034"', width: 3840, height: 2160, bitrate: 10_300_000, framerate: 60 }
  navigator.mediaCapabilities?.decodingInfo({ type: 'file', video: film4k }).then(({ supported, smooth }) => {
    if (supported && smooth && !video.currentTime && video.paused) video.src = 'site/trailer-4k.mp4?2'
  }).catch(console.warn)
}
play.hidden = false
play.addEventListener('click', () => { video.controls = true; play.hidden = true; video.play(); video.focus() })
video.addEventListener('play', () => { video.controls = true; play.hidden = true })

// The question types itself once, then its answers arrive.
const ask = $('#ask'), typed = $('#typed')
if (!calmMotion.matches) {
  const text = typed.textContent
  typed.textContent = ''
  ask.classList.add('waiting')
  const watch = new IntersectionObserver(([entry]) => {
    if (!entry.isIntersecting) return
    watch.disconnect()
    typed.classList.add('typing')
    let shown = 0
    const type = setInterval(() => {
      typed.textContent = text.slice(0, ++shown)
      if (shown < text.length) return
      clearInterval(type)
      typed.classList.remove('typing')
      ask.classList.remove('waiting')
    }, 42)
  }, { threshold: .55 })
  watch.observe(ask)
}
