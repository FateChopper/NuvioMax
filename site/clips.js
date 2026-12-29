// The clips play like GIFs: without sound, over and over, and only while they are in sight.
import { calmMotion } from './scene.js?3'

const clips = [...document.querySelectorAll('.reel video')], hush = document.querySelector('#hush')
const seen = new Set()
let quiet = calmMotion.matches

const settle = clip => {
  if (quiet || !seen.has(clip)) return clip.pause()
  if (!clip.src) clip.src = clip.dataset.src
  clip.play().catch(() => {})
}
const say = () => {
  hush.textContent = quiet ? 'Play the clips' : 'Pause the clips'
  clips.forEach(settle)
}

const watch = new IntersectionObserver(entries => {
  for (const { target, isIntersecting } of entries) {
    seen[isIntersecting ? 'add' : 'delete'](target)
    settle(target)
  }
}, { threshold: .35 })

for (const clip of clips) {
  watch.observe(clip)
  if (!clip.dataset.names) continue
  // The caption names the theme or the language you are looking at.
  const names = JSON.parse(clip.dataset.names), label = clip.parentElement.querySelector('i')
  const name = () => { label.textContent = names[Math.floor((clip.currentTime + .2) / (clip.duration || 60) * names.length) % names.length] }
  name()
  clip.addEventListener('timeupdate', name)
}

hush.addEventListener('click', () => { quiet = !quiet; say() })
calmMotion.addEventListener('change', () => { quiet = calmMotion.matches; say() })
say()
