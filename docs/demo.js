// Local simulation only. Keep the fixtures and colors in sync with all-phones.png.
const phones = ['Galaxy S23 Ultra', 'Pixel 9 Pro', 'Xiaomi 14']
const traces = [
  ['Irancell', -80, '#ffcc42'], ['Hamrah Aval', -92, '#42d9da'],
  ['Rightel', -87, '#b499ff'], ['Shatel Mobile', -96, '#ff937a'],
  ['Samantel', -82, '#7de5a2'], ['Irancell', -90, '#79adff']
].map(([name, base, color], index) => ({
  name, base, color, phone: Math.floor(index / 2), samples: [base]
}))
const demo = document.querySelector('#demo')
const canvas = demo.querySelector('canvas')
const ctx = canvas.getContext('2d')
const all = demo.querySelector('#all')
const pause = demo.querySelector('#pause')
let selected = -1
let paused = matchMedia('(prefers-reduced-motion: reduce)').matches

const buttons = phones.map((name, index) => {
  const button = document.createElement('button')
  const sims = traces.filter(t => t.phone === index)
  button.style.setProperty('--accent', sims[1].color)
  button.innerHTML = '<i></i><strong>' + name + '</strong>'
  for (const sim of sims) {
    const row = document.createElement('span')
    row.style.color = sim.color
    row.textContent = sim.name
    sim.value = document.createElement('b')
    row.append(sim.value)
    button.append(row)
  }
  button.onclick = () => select(selected === index ? -1 : index)
  demo.querySelector('#phones').append(button)
  return button
})

function select(index) {
  selected = index
  buttons.forEach((button, i) => button.setAttribute('aria-pressed', i === index))
  all.setAttribute('aria-pressed', index === -1)
  draw()
}

function sample() {
  for (const {samples, base, value} of traces) {
    const last = samples[samples.length - 1]
    const next = Math.round(last + (base - last) * .2 + (Math.random() - .5) * 3.4)
    samples.push(Math.min(-71, Math.max(-104, next)))
    if (samples.length > 61) samples.shift()
    value.textContent = samples[60] ?? next
  }
}

function draw() {
  const {clientWidth:w, clientHeight:h} = canvas
  const scale = window.devicePixelRatio || 1
  canvas.width = w * scale
  canvas.height = h * scale
  ctx.scale(scale, scale)
  const x = i => 36 + (w - 44) * i / 60
  const y = v => 10 + (h - 36) * (-70 - v) / 35
  ctx.strokeStyle = '#263448'
  ctx.fillStyle = '#a3b5cc'
  ctx.font = '12px system-ui'
  ctx.beginPath()
  for (let v = -70; v >= -105; v -= 5) {
    ctx.fillText(v, 0, y(v) + 4)
    ctx.moveTo(x(0), y(v))
    ctx.lineTo(x(60), y(v))
  }
  for (let i = 0; i <= 60; i += w < 440 ? 20 : 10) {
    ctx.moveTo(x(i), y(-70))
    ctx.lineTo(x(i), y(-105))
    ctx.fillText(i === 60 ? 'Now' : (60 - i) + 's', x(i) - (i === 60 ? 24 : 6), h - 4)
  }
  ctx.stroke()
  ctx.lineWidth = 2
  ctx.lineJoin = 'round'
  for (const {phone, color, samples} of traces) {
    if (selected !== -1 && selected !== phone) continue
    ctx.strokeStyle = ctx.fillStyle = color
    ctx.beginPath()
    samples.forEach((v, i) => ctx.lineTo(x(i), y(v)))
    ctx.stroke()
    ctx.beginPath()
    ctx.arc(x(60), y(samples[60]), 4, 0, 2 * Math.PI)
    ctx.fill()
  }
}

all.onclick = () => select(-1)
function updateLabel() {
  pause.textContent = paused ? 'Play' : 'Pause'
}
pause.onclick = () => {
  paused = !paused
  updateLabel()
}
updateLabel()
for (let i = 0; i < 60; i++) sample()
demo.hidden = false
select(-1)
document.querySelector('#preview').remove()
new ResizeObserver(draw).observe(canvas)
setInterval(() => {
  if (paused || document.hidden) return
  sample()
  draw()
}, 1000)
