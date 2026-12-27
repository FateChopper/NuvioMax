// Themes, builds, progress and news come from site.json, which is read again while the page is open.
import { calmMotion } from './scene.js?3'
import { setThemeLight } from './motion.js?5'

const $ = selector => document.querySelector(selector)
const section = $('#themes'), rail = $('#rail'), choices = $('#choices')
let themes = []
let current

const element = (tag, props, ...children) => {
  const made = Object.assign(document.createElement(tag), props)
  made.append(...children)
  return made
}

// ---- Themes

const picture = (theme, page, full = '') => `site/themes/${theme.id}-${page}${full}.webp?${theme.version}`

// The lighting code reads these colours when a theme is selected, even long after a refresh.
const usableTheme = theme => typeof theme?.id === 'string' && theme.id &&
  Array.isArray(theme.background) && theme.background.length &&
  [...theme.background, theme.accent, theme.glow ?? theme.accent, theme.ink].every(color => typeof color === 'string')

const wear = (theme, refresh = false) => {
  if (!refresh && current === theme.id) return
  const input = [...choices.querySelectorAll('input')].find(option => option.value === theme.id)
  if (!input && !refresh) return // A scroll event can outlive its row of choices.
  const { background } = theme
  const look = {
    '--bg': background.length > 1 ? `linear-gradient(160deg,${background.join()})` : background[0],
    '--fg': theme.ink,
    '--on': theme.accent,
    '--on-fg': theme.onAccent,
    '--font': theme.font,
    '--r': `${theme.corner}px`,
  }
  for (const [name, value] of Object.entries(look)) section.style.setProperty(name, value)
  setThemeLight(theme)
  $('#theme-name').textContent = theme.name
  $('#about').textContent = theme.soon ? `${theme.about} ${theme.soon}` : theme.about
  input.checked = true
  // Keep the chosen name in sight on a phone, without moving the page itself.
  const label = input.parentElement
  choices.scrollTo({ left: label.offsetLeft - (choices.clientWidth - label.offsetWidth) / 2, behavior: 'smooth' })
  rail.querySelectorAll('.settings').forEach(phone => phone.classList.remove('settings'))
  current = theme.id
}

const phones = () => [...rail.children]
const middle = () => {
  const width = phones()[0]?.offsetWidth || 1
  return rail.scrollLeft / width
}
const place = index => { rail.scrollLeft = index * (phones()[0]?.offsetWidth || 1) }

// Glides to a theme and puts it on at once. A touch or the wheel takes over at any moment.
let aim = null
let glide = 0
const letGo = () => {
  cancelAnimationFrame(glide)
  aim = null
  rail.classList.remove('held')
}
const goTo = index => {
  if (!themes[index]) return
  letGo()
  aim = index
  wear(themes[index])
  if (calmMotion.matches) { place(index); aim = null; return }
  rail.classList.add('held')
  const from = middle(), start = performance.now()
  const time = 520 + Math.min(Math.abs(index - from), 8) * 60
  const step = now => {
    const left = 1 - Math.min(1, Math.max(0, (now - start) / time))
    place(index + (from - index) * left ** 4)
    if (left) glide = requestAnimationFrame(step)
    else letGo()
  }
  glide = requestAnimationFrame(step)
}
for (const kind of ['touchstart', 'wheel']) rail.addEventListener(kind, letGo, { passive: true })

// The phones stand on a curve and turn towards the middle.
let bending = false
const bend = (available = themes) => {
  bending = false
  const at = middle()
  phones().forEach((phone, index) => {
    const off = index - at, far = Math.min(Math.abs(off), 4), side = Math.sign(off)
    const near = Math.min(far, 1)
    phone.style.transform = `translate3d(${(-side * (far - near) * 9).toFixed(2)}%,${(near * 4).toFixed(2)}%,${(-near * 130 - far * 40).toFixed(1)}px) rotateY(${(-side * near * 24).toFixed(2)}deg)`
    phone.style.zIndex = 20 - Math.round(far * 4)
  })
  const nearest = Math.round(at)
  if (aim === null && available[nearest]) wear(available[nearest])
}
rail.addEventListener('scroll', () => { if (!bending) { bending = true; requestAnimationFrame(() => bend()) } }, { passive: true })
new ResizeObserver(() => { if (themes.length) { letGo(); place(themes.findIndex(theme => theme.id === current)); bend() } }).observe(rail)

rail.addEventListener('click', event => {
  const phone = event.target.closest('button')
  if (!phone || dragged) return
  const index = phones().indexOf(phone)
  if (Math.abs(index - middle()) > .5) goTo(index)
  else phone.classList.toggle('settings')
})

// A mouse can drag the row. Touch already can.
let grip = null
let dragged = false
rail.addEventListener('pointerdown', event => {
  dragged = false
  if (event.pointerType === 'mouse' && event.button === 0) grip = { x: event.clientX, left: rail.scrollLeft, speed: 0, last: event.clientX }
})
addEventListener('pointermove', event => {
  if (!grip) return
  if (!dragged && Math.abs(event.clientX - grip.x) < 5) return
  if (!dragged) letGo()
  dragged = true
  rail.classList.add('held')
  grip.speed = event.clientX - grip.last
  grip.last = event.clientX
  rail.scrollLeft = grip.left - (event.clientX - grip.x) * 1.1
})
addEventListener('pointerup', () => {
  if (!grip) return
  if (dragged) goTo(Math.min(themes.length - 1, Math.max(0, Math.round(middle() - grip.speed / 40))))
  grip = null
})

choices.addEventListener('change', event => {
  goTo(themes.findIndex(theme => theme.id === event.target.value))
})

const showThemes = next => {
  const start = next.find(theme => theme.id === current) ?? next.find(theme => theme.id === 'liquid-glass') ?? next[0]
  const focused = choices.contains(document.activeElement)
  const labels = next.map(({ id, name }) => element('label', {},
    element('input', { type: 'radio', name: 'theme', value: id }), element('span', { textContent: name })))
  const phones = next.map(theme => {
    const shot = page => element('span', { className: 'device phone' },
      element('img', { loading: 'lazy', decoding: 'async', width: 640, height: 1422, sizes: '(max-width:760px) 60vw, 330px', srcset: `${picture(theme, page)} 640w, ${picture(theme, page, '-full')} 1440w`, alt: `${page === 'home' ? 'Home' : 'Settings'} in the ${theme.name} theme` }))
    // The names below do the same for a keyboard, so the phones stay out of its way.
    return element('button', { type: 'button', tabIndex: -1 }, element('span', { className: 'flip' }, shot('home'), shot('settings')))
  })
  choices.querySelectorAll('label').forEach(label => label.remove())
  choices.append(...labels)
  rail.replaceChildren(...phones)
  wear(start, true)
  if (focused) choices.querySelector('input:checked').focus()
  letGo()
  place(next.indexOf(start))
  bend(next)
}

// ---- Downloads

const NAMES = { mobile: 'Android', tv: 'Android TV', windows: 'Windows', linux: 'Linux', mac: 'Mac' }
const yours = (() => {
  const agent = navigator.userAgent
  if (/android/i.test(agent)) return /\bTV\b|AFT|BRAVIA|SHIELD|Chromecast/i.test(agent) ? 'tv' : 'mobile'
  if (/iphone|ipad|ipod/i.test(agent) || (/mac/i.test(agent) && navigator.maxTouchPoints > 1)) return null
  return /windows/i.test(agent) ? 'windows' : /mac/i.test(agent) ? 'mac' : /linux/i.test(agent) ? 'linux' : null
})()
document.querySelector(`[data-device=${yours}]`)?.classList.add('yours')

const megabytes = size => element('small', { textContent: `${Math.round(size / 1e6)} MB` })

// Noon keeps the day the same in every time zone.
const day = date => new Date(`${date}T12:00`).toLocaleDateString('en', { day: 'numeric', month: 'short', year: 'numeric' })

const showDownloads = ({ builds, progress }) => {
  const filesFor = device => builds.flatMap(build => build.files).filter(file => file.device === device)
  for (const [device, state] of Object.entries(progress)) {
    const cell = document.querySelector(`[data-device=${device}] .state`)
    const files = filesFor(device)
    const about = cell.previousElementSibling
    about.querySelector('.version')?.remove()
    const build = builds.find(each => each.files.some(file => file.device === device))
    if (build) about.append(element('p', { className: 'version', textContent: `Version ${build.name.split(' ')[2]}, ${day(build.date)}` }))
    cell.querySelectorAll('.get').forEach(old => old.remove())
    cell.querySelector('.progress').hidden = files.length > 0
    cell.querySelector('.progress').textContent = state
    cell.append(...files.map(({ label, file, size }) => {
      const button = element('a', { className: 'button get', href: file, download: '' }, `${label} `, megabytes(size))
      button.setAttribute('aria-label', `${label} for ${NAMES[device]}, ${Math.round(size / 1e6)} MB`)
      return button
    }))
  }

  const [first] = yours ? filesFor(yours) : []
  const go = $('#go')
  go.replaceChildren(first ? `Download for ${NAMES[yours]} ` : 'See the downloads', ...first ? [megabytes(first.size)] : [])
  go.href = first ? first.file : '#devices'
  if (first) go.download = ''
  else go.removeAttribute('download')
  $('#others').hidden = !first

  const area = $('#builds')
  area.hidden = !builds.length
  area.replaceChildren(...builds.map(({ name, problems, source }) => element('section', {},
    element('h3', { textContent: `Good to know about ${name}` }),
    element('ul', {}, ...problems.map(text => element('li', { textContent: text }))),
    element('p', {}, element('a', { href: source, download: '', textContent: 'Source code of this version' })))))
}

const showNews = ({ news, builds }) => {
  const entries = [
    ...news,
    ...builds.map(({ date, name }) => ({ date, text: `${name} is out.`, link: '#devices' })),
  ].sort((a, b) => b.date.localeCompare(a.date)).slice(0, 6)
  const area = $('#news')
  area.hidden = !entries.length
  area.querySelector('ol').replaceChildren(...entries.map(({ date, text, link }) => {
    return element('li', {},
      element('time', { dateTime: date, textContent: day(date) }),
      link ? element('a', { href: link, textContent: text }) : element('span', { textContent: text }))
  }))
}

// ---- Reading it, again and again

let lastSite
let needsRender = false
const readSite = async () => {
  const response = await fetch('site/site.json', { cache: 'no-cache' })
  if (!response.ok) return
  const text = await response.text()
  if (!needsRender && text === lastSite) return
  const site = JSON.parse(text)
  if (!Array.isArray(site.themes) || (themes.length && !site.themes.length) || !site.themes.every(usableTheme)) {
    throw new Error('Invalid themes in site.json')
  }
  // A failed update may have changed parts of the page. Retry even if the server
  // returns the same response, or goes back to the last successful one.
  const redrawThemes = site.themes.length && (needsRender || JSON.stringify(themes) !== JSON.stringify(site.themes))
  needsRender = true
  showDownloads(site)
  showNews(site)
  if (redrawThemes) {
    showThemes(site.themes)
    themes = site.themes
  }
  lastSite = text
  needsRender = false
}

// Without a connection the page keeps what it already shows.
let lastRead = 0
const refresh = () => {
  if (document.hidden || Date.now() - lastRead < 60_000) return
  lastRead = Date.now()
  readSite().catch(console.warn)
}
document.addEventListener('visibilitychange', refresh)
setInterval(refresh, 5 * 60_000)
refresh()
