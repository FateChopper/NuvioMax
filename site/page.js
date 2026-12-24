const about = {
  plaza: 'Titles gather in a sunny plaza above pages of glossy tiles. There is a night version too.',
  handheld: 'One row of big square covers, with everything else out of the way. Comes in white and black.',
  liquid: 'Panes of glass float over slow northern lights.',
  binge: 'Black as a cinema, with a big billboard and a numbered top row.',
  blue: 'Deep navy and wide cards, with tabs along the top when you unfold.',
  storybook: 'A starry midnight, a rounded carousel and glowing worlds to step into.',
}
const section = document.getElementById('themes')
const open = document.getElementById('shot-open')
const cover = document.getElementById('shot-cover')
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
  const shots = await Promise.allSettled(['open', 'cover'].map(size => load(`site/themes/${theme}-${size}.webp`)))
  if (wanted !== theme) return
  section.dataset.theme = theme
  document.getElementById('about').textContent = about[theme]
  if (shots[0].value) open.src = shots[0].value
  if (shots[1].value) cover.src = shots[1].value
  open.alt = `Home on an unfolded phone in the ${name} theme`
  cover.alt = `Home on a phone in the ${name} theme`
}

section.addEventListener('change', event => pick(event.target))
// Some browsers keep the choice after a reload.
const kept = section.querySelector('input:checked')
if (kept.value !== section.dataset.theme) pick(kept)
