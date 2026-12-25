// Themes, progress and news come from site.json. Download buttons come from the
// project's GitHub releases. Both are read again while the page is open.
const releasesUrl = 'https://api.github.com/repos/FateChopper/NuvioMax/releases?per_page=30'
const files = {
  mobile: [['Download', name => name.endsWith('.apk') && !/tv/.test(name)]],
  tv: [['Download', name => name.endsWith('.apk') && /tv/.test(name)]],
  linux: [['Download', name => name.endsWith('.appimage')]],
  windows: [
    ['Download installer', name => name.endsWith('.exe')],
    ['Portable folder', name => name.endsWith('.zip') && /windows/.test(name)],
  ],
  mac: [['Download', name => name.endsWith('.dmg')]],
}

const section = document.getElementById('themes')
const choices = section.querySelector('fieldset')
const about = document.getElementById('about')
const shots = ['home', 'settings'].map(page => ({ page, image: document.getElementById(`shot-${page}`) }))
let themes = []
let releases = []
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
  about.textContent = theme.about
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
    ...releases.map(release => ({
      date: release.published_at.slice(0, 10),
      text: `${release.name || release.tag_name} is out.`,
      link: release.html_url,
    })),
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

const showDownloads = () => {
  for (const [device, kinds] of Object.entries(files)) {
    const cell = document.querySelector(`[data-device=${device}] .progress`).parentElement
    cell.querySelectorAll('.get, .version').forEach(old => old.remove())
    let newest
    const buttons = kinds.flatMap(([label, fits]) => {
      // GitHub lists the newest release first.
      for (const release of releases) {
        const asset = release.assets.find(({ name }) => fits(name.toLowerCase()))
        if (asset) {
          newest ??= release
          return element('a', { className: 'get', href: asset.browser_download_url, textContent: label, title: asset.name })
        }
      }
      return []
    })
    cell.querySelector('.progress').hidden = buttons.length > 0
    cell.append(...buttons)
    // The version's page has the known problems and the source code.
    if (newest) cell.append(element('a', { className: 'version', href: newest.html_url, textContent: `About ${newest.name || newest.tag_name}` }))
  }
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
  for (const [device, state] of Object.entries(site.progress)) {
    document.querySelector(`[data-device=${device}] .progress`).textContent = state
  }
  showThemes()
  showNews()
}

const readReleases = async () => {
  const response = await fetch(releasesUrl)
  if (!response.ok) return
  releases = (await response.json()).filter(release => !release.draft && release.assets.length)
  showDownloads()
  showNews()
}

// Without a connection the page keeps what it already shows.
let lastRead = 0
const refresh = () => {
  if (document.hidden || Date.now() - lastRead < 60_000) return
  lastRead = Date.now()
  readSite().catch(console.warn)
  readReleases().catch(console.warn)
}

section.addEventListener('change', event => pick(event.target.value))
document.addEventListener('visibilitychange', refresh)
setInterval(refresh, 5 * 60_000)
refresh()
