// Themes, builds, progress and news come from site.json, which is read again while the page is open.
const section = document.getElementById('themes')
const choices = section.querySelector('fieldset')
const about = document.getElementById('about')
const shots = ['home', 'settings'].map(page => ({ page, image: document.getElementById(`shot-${page}`) }))
let themes = []
let builds = []
let news = []
let wanted

const element = (tag, props, ...children) => {
  const made = Object.assign(document.createElement(tag), props)
  made.append(...children)
  return made
}

const load = async src => {
  const image = new Image()
  image.src = src
  await image.decode()
  return src
}

const pick = async id => {
  const theme = themes.find(each => each.id === id)
  if (!theme) return
  wanted = id
  // Wait for both pictures, so the page and the phones change together.
  const loaded = await Promise.allSettled(shots.map(({ page }) => load(`site/themes/${id}-${page}.webp${theme.version ? `?${theme.version}` : ''}`)))
  if (wanted !== id) return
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
  about.textContent = theme.soon ? `${theme.about} ${theme.soon}` : theme.about
  shots.forEach(({ page, image }, index) => {
    if (loaded[index].value) image.src = loaded[index].value
    image.alt = `${page === 'home' ? 'Home' : 'Settings'} in the ${theme.name} theme`
  })
}

const showThemes = () => {
  const chosen = choices.querySelector('input:checked')?.value
  const current = themes.some(theme => theme.id === chosen) ? chosen : themes[0].id
  const focused = choices.contains(document.activeElement)
  choices.querySelectorAll('label').forEach(label => label.remove())
  for (const { id, name } of themes) {
    choices.append(element('label', {},
      element('input', { type: 'radio', name: 'theme', value: id, checked: id === current }),
      element('span', { textContent: name })))
  }
  if (focused) choices.querySelector('input:checked').focus()
  pick(current)
}

const showNews = () => {
  const entries = [
    ...news,
    ...builds.map(({ date, name }) => ({ date, text: `${name} is out.`, link: '#builds' })),
  ].sort((a, b) => b.date.localeCompare(a.date)).slice(0, 5)
  const area = document.getElementById('news')
  area.hidden = !entries.length
  area.querySelector('ol').replaceChildren(...entries.map(({ date, text, link }) => {
    // Noon keeps the day the same in every time zone.
    const day = new Date(`${date}T12:00`).toLocaleDateString('en', { day: 'numeric', month: 'short', year: 'numeric' })
    return element('li', {},
      element('time', { dateTime: date, textContent: day }),
      link ? element('a', { href: link, textContent: text }) : element('span', { textContent: text }))
  }))
}

const showDownloads = progress => {
  for (const [device, state] of Object.entries(progress)) {
    const cell = document.querySelector(`[data-device=${device}] .progress`).parentElement
    cell.querySelectorAll('.get').forEach(old => old.remove())
    const files = builds.flatMap(build => build.files).filter(file => file.device === device)
    cell.querySelector('.progress').hidden = files.length > 0
    cell.querySelector('.progress').textContent = state
    cell.append(...files.map(({ label, file, size }) =>
      element('a', { className: 'get', href: file, download: '' }, label, element('small', { textContent: ` ${Math.round(size / 1e6)} MB` }))))
  }
  const area = document.getElementById('builds')
  area.hidden = !builds.length
  area.replaceChildren(...builds.map(({ name, problems, source }) => element('section', {},
    element('h3', { textContent: `Good to know about ${name}` }),
    element('ul', {}, ...problems.map(text => element('li', { textContent: text }))),
    element('p', {}, element('a', { href: source, download: '', textContent: 'Source code of this version' })))))
}

let lastSite
const readSite = async () => {
  const response = await fetch('site/site.json', { cache: 'no-cache' })
  if (!response.ok) return
  const text = await response.text()
  if (text === lastSite) return
  const site = JSON.parse(text)
  lastSite = text
  themes = site.themes
  news = site.news
  builds = site.builds
  showDownloads(site.progress)
  showThemes()
  showNews()
}

// Without a connection the page keeps what it already shows.
let lastRead = 0
const refresh = () => {
  if (document.hidden || Date.now() - lastRead < 60_000) return
  lastRead = Date.now()
  readSite().catch(console.warn)
}

section.addEventListener('change', event => pick(event.target.value))
document.addEventListener('visibilitychange', refresh)
setInterval(refresh, 5 * 60_000)
refresh()
