// node --test tests/page.test.mjs
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { createContext, runInContext } from 'node:vm'

// Supply the two motion imports in the test context. The real fetch, render,
// cache and selection code runs against an independent in-memory page per test.
const script = readFileSync(new URL('../site/page.js', import.meta.url), 'utf8').replace(/^import .*$/gm, '')

class Element {
  constructor(tag) { this.tag = tag }
  children = []
  events = {}
  style = { setProperty() {} }
  classList = { remove() {}, add() {} }
  offsetWidth = 100
  addEventListener(name, fn) { this.events[name] = fn }
  contains() { return false }
  scrollTo() {}
  setAttribute() {}
  removeAttribute(key) { delete this[key] }
  remove() { this.parentElement.children = this.parentElement.children.filter(child => child !== this) }
  append(...children) {
    for (const child of children) {
      if (typeof child !== 'string') child.parentElement = this
      this.children.push(child)
    }
  }
  replaceChildren(...children) { this.children = []; this.append(...children) }
  querySelectorAll(selector) {
    const all = this.children.filter(child => child instanceof Element)
    return all.filter(child => selector === child.tag || selector === '.' + child.className)
      .concat(all.flatMap(node => node.querySelectorAll(selector)))
  }
  querySelector(selector) { return this.querySelectorAll(selector)[0] }
}

function page() {
  const nodes = Object.fromEntries(['#themes', '#rail', '#choices', '#theme-name', '#about', '#go',
    '#others', '#builds', '#news', '[data-device=mobile] .state'].map(id => [id, new Element(id)]))
  const state = nodes['[data-device=mobile] .state']
  state.previousElementSibling = new Element('div')
  state.append(Object.assign(new Element('span'), { className: 'progress' }))
  nodes['#news'].append(new Element('ol'))
  let body, calls = 0, fail = false
  const context = createContext({
    document: { hidden: true, querySelector: id => nodes[id], addEventListener() {}, createElement: tag => new Element(tag) },
    navigator: { userAgent: 'Android' },
    ResizeObserver: class { observe() {} },
    addEventListener() {}, setInterval() {}, cancelAnimationFrame() {},
    calmMotion: { matches: true },
    setThemeLight() {
      calls++
      if (fail) { fail = false; throw new Error('light unavailable') }
    },
    fetch: async () => ({ ok: true, text: async () => body }),
  })
  runInContext(script, context)
  return {
    nodes,
    failOnce() { fail = true },
    get calls() { return calls },
    read(data) { body = JSON.stringify(data); return runInContext('readSite()', context) },
    get saved() { return runInContext('lastSite', context) },
    get themes() { return runInContext('JSON.stringify(themes)', context) },
  }
}

function feed(version) {
  const theme = id => ({ id, version, name: `${id} ${version}`, background: ['#123456'], ink: '#ffffff', accent: '#abcdef' })
  return {
    news: [], progress: { mobile: 'Available' },
    themes: [theme('plaza'), theme('liquid-glass')],
    builds: [{ name: `NUVIO MAX ${version} for mobile`, date: '2026-01-01', problems: [],
      files: [{ device: 'mobile', label: 'Download', file: `v${version}.apk`, size: 2000000 }] }],
  }
}

test('retries an identical response when drawing themes failed, then skips an unchanged page', async () => {
  const p = page(), before = feed(1), after = feed(2)
  await p.read(before)
  assert.equal(p.nodes['#theme-name'].textContent, 'liquid-glass 1')
  p.nodes['#choices'].events.change({ target: { value: 'plaza' } })
  p.failOnce()
  await assert.rejects(p.read(after), /light unavailable/)
  assert.equal(p.saved, JSON.stringify(before))
  assert.equal(p.themes, JSON.stringify(before.themes))
  await p.read(after)
  assert.equal(p.nodes['#theme-name'].textContent, 'plaza 2')
  assert.equal(p.nodes['#go'].href, 'v2.apk')
  const calls = p.calls
  await p.read(after)
  await p.read({ ...after, news: [{ text: 'News', date: '2026-01-02' }] })
  assert.equal(p.calls, calls)
  assert.equal(p.nodes['#news'].querySelector('ol').children.length, 2)
})

test('a return to the previous feed repairs a partial render', async () => {
  const p = page(), before = feed(1)
  await p.read(before)
  p.failOnce()
  await assert.rejects(p.read(feed(2)), /light unavailable/)
  await p.read(before)
  assert.equal(p.nodes['#go'].href, 'v1.apk')
  assert.equal(p.nodes['#theme-name'].textContent, 'liquid-glass 1')
  assert.match(p.nodes['#rail'].querySelector('img').srcset, /webp\?1 /)
})

test('invalid theme data leaves the working selection and downloads intact', async () => {
  const p = page(), before = feed(1)
  await p.read(before)
  await assert.rejects(p.read({ ...feed(2), themes: [] }), /Invalid themes/)
  const broken = feed(2)
  broken.themes[0].background = null
  await assert.rejects(p.read(broken), /Invalid themes/)
  assert.equal(p.saved, JSON.stringify(before))
  assert.equal(p.nodes['#go'].href, 'v1.apk')
  assert.equal(p.nodes['#rail'].children.length, 2)
})
