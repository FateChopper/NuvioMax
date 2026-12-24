const about = {
  plaza: 'Titles gather in a sunny plaza above pages of glossy tiles. There is a night version too.',
  handheld: 'One row of big square covers, with everything else out of the way. Comes in white and black.',
  liquid: 'Panes of glass float over slow northern lights.',
  binge: 'Black as a cinema, with one big poster and a numbered top row.',
  blue: 'Deep navy and wide cards, with a plain bar of tabs below.',
  storybook: 'A starry midnight, a rounded carousel and glowing worlds to step into.',
}
const section = document.getElementById('themes')
const home = document.getElementById('shot-home')
const settings = document.getElementById('shot-settings')
let wanted

const load = async src => {
  const image = new Image()
  image.src = src
  await image.decode()
  return src
}

const pick = async input => {
  const theme = wanted = input.value
  const name = input.nextElementSibling.textContent
  // Wait for both pictures, so the page and the phones change together.
  const shots = await Promise.allSettled(['home', 'settings'].map(page => load(`site/themes/${theme}-${page}.webp`)))
  if (wanted !== theme) return
  section.dataset.theme = theme
  document.getElementById('about').textContent = about[theme]
  if (shots[0].value) home.src = shots[0].value
  if (shots[1].value) settings.src = shots[1].value
  home.alt = `Home in the ${name} theme`
  settings.alt = `Settings in the ${name} theme`
}

section.addEventListener('change', event => pick(event.target))
// Some browsers keep the choice after a reload.
const kept = section.querySelector('input:checked')
if (kept.value !== section.dataset.theme) pick(kept)
