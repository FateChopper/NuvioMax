// Real films and series: posters to browse and their official trailers, played by YouTube once someone asks.
const $ = selector => document.querySelector(selector)
const section = $('#tonight'), wall = $('#wall'), row = $('#posters'), player = $('#player'), play = $('#tonight-play'), close = $('#tonight-close')
const IMAGES = 'https://image.tmdb.org/t/p/'
const sizes = (path, widths, full) => [...widths.map(width => `${IMAGES}w${width}${path} ${width}w`), `${IMAGES}original${path} ${full}w`].join()

let films = []
let shown = -1

const facts = ({ year, genres, minutes, seasons }) => [
  year, genres.join(' and ').replace(/ and (.)/, (_, first) => ` and ${first.toLowerCase()}`),
  minutes ? `${Math.floor(minutes / 60)}\u00a0h\u00a0${minutes % 60}\u00a0min` : `${seasons} ${seasons === 1 ? 'season' : 'seasons'}`,
].join(', ')

const stop = () => {
  player.replaceChildren()
  section.classList.remove('playing')
  close.hidden = true
  play.hidden = false
}

const start = () => {
  const { name, trailer } = films[shown]
  const frame = document.createElement('iframe')
  Object.assign(frame, {
    src: `https://www.youtube-nocookie.com/embed/${trailer}?autoplay=1&rel=0&playsinline=1`,
    title: `${name}, official trailer`, allow: 'autoplay; encrypted-media; fullscreen; picture-in-picture', allowFullscreen: true,
    referrerPolicy: 'strict-origin-when-cross-origin',
  })
  player.replaceChildren(frame)
  section.classList.add('playing')
  play.hidden = true
  close.hidden = false
  player.scrollIntoView({ block: 'center' })
}

// The new picture fades in over the old one as soon as it has arrived.
const paint = ({ backdrop }) => {
  const picture = Object.assign(new Image(), { alt: '', decoding: 'async' })
  picture.sizes = 'max(100vw, 160svh)'
  picture.srcset = sizes(backdrop, [780, 1280], 3840)
  const film = shown
  picture.decode().catch(() => {}).then(() => {
    if (film !== shown) return
    wall.append(picture)
    picture.getBoundingClientRect()
    picture.className = 'here'
    const old = [...wall.children].slice(0, -1)
    setTimeout(() => old.forEach(each => each.remove()), 900)
  })
}

const show = index => {
  if (index === shown) return
  shown = index
  const film = films[index]
  $('#tonight-name').textContent = film.name
  $('#tonight-facts').textContent = facts(film)
  const credit = $('#tonight-credit')
  credit.href = `https://www.youtube.com/watch?v=${film.trailer}`
  credit.textContent = `Official trailer from ${film.channel} on YouTube`
  paint(film)
  const posters = [...row.children]
  posters.forEach((poster, i) => poster.firstChild.setAttribute('aria-pressed', i === index))
  const poster = posters[index]
  row.scrollTo({ left: poster.offsetLeft - (row.clientWidth - poster.offsetWidth) / 2, behavior: 'smooth' })
}

// A mouse can drag the row. Touch already can.
let grip = null
let dragged = false
row.addEventListener('pointerdown', event => {
  dragged = false
  if (event.pointerType === 'mouse' && event.button === 0) grip = { x: event.clientX, left: row.scrollLeft }
})
addEventListener('pointermove', event => {
  if (!grip) return
  if (Math.abs(event.clientX - grip.x) > 5) dragged = true
  if (dragged) row.scrollTo({ left: grip.left - (event.clientX - grip.x), behavior: 'instant' })
})
for (const kind of ['pointerup', 'pointercancel']) addEventListener(kind, () => { grip = null })

row.addEventListener('click', event => {
  if (dragged && event.detail) return
  const poster = event.target.closest('li')
  if (!poster) return
  const playing = section.classList.contains('playing')
  const index = [...row.children].indexOf(poster)
  if (index === shown && !playing) return start()
  if (index === shown) return
  show(index)
  if (playing) start()
})
play.addEventListener('click', () => { start(); close.focus() })
close.addEventListener('click', () => { stop(); play.focus() })

const response = await fetch('site/films.json')
films = await response.json()
row.append(...films.map(({ name, year, poster }) => {
  const item = document.createElement('li'), button = document.createElement('button'), picture = new Image()
  button.type = 'button'
  Object.assign(picture, { loading: 'lazy', decoding: 'async', draggable: false, width: 500, height: 750, alt: `${name}, ${year}` })
  picture.sizes = '(max-width:760px) 34vw, 200px'
  picture.srcset = sizes(poster, [342, 500, 780], 2000)
  button.append(picture)
  item.append(button)
  return item
}))
section.hidden = false
// The large picture is only fetched when someone comes near.
new IntersectionObserver(([entry], watch) => {
  if (!entry.isIntersecting) return
  watch.disconnect()
  show(0)
}, { rootMargin: '900px' }).observe(section)
