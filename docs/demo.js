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
const motion = matchMedia('(prefers-reduced-motion: reduce)')
let paused = motion.matches

const plot = demo.querySelector('#plot')
const handset = demo.querySelector('#handset')
const values = demo.querySelector('#simValues')
const specs = [
  [16, 6.4, 12, 112, 256, 82, 29, -51],
  [23, 8.2, 16, 74, 128, 76, 31, -63],
  [12, 5.6, 12, 128, 256, 94, 28, -58]
]
function details() {
  if (selected < 0) return
  const [cpu, ram, total, used, disk, battery, temp, wifi] = specs[selected]
  const sims = traces.filter(t => t.phone === selected)
  handset.style.setProperty('--accent', sims[1].color)
  handset.querySelector('time').textContent = new Date().toTimeString().slice(0, 5)
  handset.querySelector('strong').textContent = phones[selected]
  const rows = [
    ['CPU', cpu + '%', cpu], ['RAM', ram + ' / ' + total + ' GB', ram / total * 100],
    ['Storage', used + ' / ' + disk + ' GB', used / disk * 100],
    ['Battery', battery + '%', battery], ['Temp', temp + ' °C'], ['Wi-Fi', wifi + ' dBm']
  ]
  handset.querySelector('dl').innerHTML = rows.map(([key, label, percent]) =>
    '<dt>' + key + '</dt><dd>' + label + '</dd>' +
    (percent ? '<meter aria-label="' + key + '" max="100" value="' + percent + '"></meter>' : '')
  ).join('')
  values.innerHTML = sims.map((t,i) => '<div style="color:' + t.color + '">' + t.name +
    '<small>SIM ' + (i+1) + ' · 4G LTE</small><b>' + t.samples[60] + ' dBm</b></div>').join('')
}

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
  const changed = selected !== index
  selected = index
  plot.classList.toggle('focus', index >= 0)
  handset.hidden = index < 0
  values.replaceChildren()
  details()
  buttons.forEach((button, i) => button.setAttribute('aria-pressed', i === index))
  all.setAttribute('aria-pressed', index === -1)
  draw()
  if (changed && !motion.matches) {
    plot.getAnimations().forEach(animation => animation.cancel())
    plot.animate([{opacity: .35, transform: 'translateY(6px)'}, {opacity: 1, transform: 'none'}],
      {duration: 240, easing: 'ease-out'})
  }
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

function draw(offset = 0) {
  const {clientWidth:w, clientHeight:h} = canvas
  const scale = window.devicePixelRatio || 1
  if (canvas.width !== Math.round(w*scale) || canvas.height !== Math.round(h*scale)) {
    canvas.width = Math.round(w*scale)
    canvas.height = Math.round(h*scale)
  }
  ctx.setTransform(scale, 0, 0, scale, 0, 0)
  ctx.clearRect(0, 0, w, h)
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
  ctx.save()
  ctx.beginPath()
  ctx.rect(36, 0, w-36, h-20)
  ctx.clip()
  for (const {phone, color, samples} of traces) {
    if (selected !== -1 && selected !== phone) continue
    ctx.strokeStyle = ctx.fillStyle = color
    ctx.beginPath()
    samples.forEach((v, i) => ctx.lineTo(x(i-offset), y(v)))
    ctx.stroke()
    ctx.beginPath()
    ctx.arc(x(60-offset), y(samples[60]), 4, 0, 2 * Math.PI)
    ctx.fill()
    ctx.globalAlpha = .2
    ctx.beginPath()
    ctx.arc(x(60-offset), y(samples[60]), 7, 0, 2*Math.PI)
    ctx.fill()
    ctx.globalAlpha = 1
  }
  ctx.restore()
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
let elapsed = 0
let previous = 0
let frame = 0
function paint() {
  draw(motion.matches ? 0 : elapsed / 1000)
}
function animate(now) {
  if (previous) elapsed += now - previous
  previous = now
  if (elapsed >= 1000) {
    elapsed %= 1000
    sample()
    for (const spec of specs) spec[0] = Math.max(5, Math.min(48, spec[0] + Math.round(Math.random()*8-4)))
    details()
  }
  paint()
  frame = requestAnimationFrame(animate)
}
function syncAnimation() {
  cancelAnimationFrame(frame)
  previous = 0
  if (!paused && !document.hidden) frame = requestAnimationFrame(animate)
}
motion.addEventListener('change', () => {
  if (motion.matches) {
    paused = true
    updateLabel()
    syncAnimation()
    paint()
  }
})
pause.addEventListener('click', syncAnimation)
document.addEventListener('visibilitychange', syncAnimation)
new ResizeObserver(paint).observe(canvas)
syncAnimation()
