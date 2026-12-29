// A scroll bar made of liquid glass: light runs through a tube, and a drop that stretches as it moves shows the place.
import { calmMotion } from './scene.js?3'

const clamp = (value, low = 0, high = 1) => Math.min(high, Math.max(low, value))
const DROP = { width: 74, height: 30 }

// In Chromium the drop is a real lens: this picture says how far each point bends what is behind it.
let lens = false
const grindLens = () => {
  if (lens || !navigator.userAgentData?.brands?.some(({ brand }) => brand === 'Chromium')) return lens
  const { width: w, height: h } = DROP, r = h / 2
  const map = Object.assign(document.createElement('canvas'), { width: w, height: h })
  const pen = map.getContext('2d'), data = pen.createImageData(w, h)
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    const dx = x + .5 - clamp(x + .5, r, w - r), dy = y + .5 - r
    const far = Math.hypot(dx, dy) || 1, lip = clamp(far / r) ** 3
    data.data.set([128 - dx / far * lip * 127, 128 - dy / far * lip * 127, 128, 255], (y * w + x) * 4)
  }
  pen.putImageData(data, 0, 0)
  document.body.insertAdjacentHTML('beforeend', `<svg class="sr" width="0" height="0" aria-hidden="true"><filter id="drop-lens" x="0" y="0" width="1" height="1" color-interpolation-filters="sRGB"><feImage href="${map.toDataURL()}" result="map" preserveAspectRatio="none" x="0" y="0" width="${w}" height="${h}"/><feDisplacementMap in="SourceGraphic" in2="map" scale="26" xChannelSelector="R" yChannelSelector="G"/></filter></svg>`)
  return lens = true
}

// `grab` and `drop` let a row that glides or snaps by itself step aside while the drop is held.
export const glassBar = (row, { grab = () => {}, drop = () => {} } = {}) => {
  // The row itself works with touch, wheel and keyboard, so this bar stays out of a screen reader's way.
  const bar = document.createElement('div')
  bar.className = 'slide'
  bar.setAttribute('aria-hidden', 'true')
  bar.innerHTML = '<i class="tube"><i></i></i><b></b>'
  bar.classList.toggle('lens', grindLens())
  row.classList.add('has-slide')
  row.after(bar)

  let at = 0, speed = 0, frame = 0, last = 0, held = null, seen = false, room = 1
  const range = () => row.scrollWidth - row.clientWidth
  const goal = () => clamp(row.scrollLeft / (range() || 1)) * room
  const draw = () => {
    const pull = clamp(Math.abs(speed) / 1500, 0, .55)
    bar.style.setProperty('--at', `${at.toFixed(2)}px`)
    bar.style.setProperty('--long', (1 + pull).toFixed(3))
    bar.style.setProperty('--thin', (1 - pull * .42).toFixed(3))
  }
  const step = now => {
    let left = Math.min(.05, (now - last) / 1000)
    last = now
    const to = goal()
    if (calmMotion.matches) { at = to; speed = 0 }
    // A spring in small steps, so that it behaves the same on every screen.
    for (; left > 0; left -= .004) {
      speed += ((to - at) * 420 - speed * 30) * .004
      at += speed * .004
    }
    const still = Math.abs(to - at) < .05 && Math.abs(speed) < 2
    if (still) { at = to; speed = 0 }
    draw()
    frame = still || !seen ? 0 : requestAnimationFrame(step)
  }
  const wake = () => { if (!frame && seen) { last = performance.now(); frame = requestAnimationFrame(step) } }
  const measure = () => {
    bar.hidden = range() < 8
    room = Math.max(1, bar.clientWidth - DROP.width)
    at = goal()
    draw()
  }

  row.addEventListener('scroll', wake, { passive: true })
  bar.addEventListener('pointerdown', event => {
    if (event.button) return
    event.preventDefault()
    bar.setPointerCapture(event.pointerId)
    const x = event.clientX - bar.getBoundingClientRect().left
    held = x >= at && x <= at + DROP.width ? x - at : DROP.width / 2
    bar.classList.add('held')
    grab()
    move(event)
  })
  const move = event => {
    if (held === null) return
    const x = event.clientX - bar.getBoundingClientRect().left - held
    row.scrollTo({ left: clamp(x / room) * range(), behavior: 'instant' })
  }
  bar.addEventListener('pointermove', move)
  const release = () => {
    if (held === null) return
    held = null
    bar.classList.remove('held')
    drop()
  }
  bar.addEventListener('pointerup', release)
  bar.addEventListener('pointercancel', release)

  new IntersectionObserver(([{ isIntersecting }]) => {
    seen = isIntersecting
    bar.classList.toggle('flows', seen)
    if (seen) wake()
  }).observe(bar)
  const size = new ResizeObserver(measure)
  size.observe(row)
  new MutationObserver(measure).observe(row, { childList: true })
  measure()
}
