/** Attack effects: tiny pixel drawings, slashes and rings on a canvas, chunky so that they match the pixel-art sprites. */

type Point = { x: number; y: number }
type Bit = Point & { vx: number; vy: number; gravity: number; size: number; color: string; born: number; life: number; spin?: number
  /** A drawing instead of a plain square, growing on its way, and swaying across it. */
  glyph?: HTMLCanvasElement; grow?: boolean; sway?: { x: number; y: number; speed: number; phase: number } }
type Slash = { from: Point; to: Point; width: number; color: string; born: number; life: number }
type Bolt = { points: Point[]; color: string; born: number; life: number }
type Ring = Point & { from: number; to: number; color: string; born: number; life: number }

/** Light to dark. */
export const PALETTE: Record<string, [string, string, string]> = {
  NORMAL: ['#ffffff', '#f0ead2', '#c9c3a5'], FIRE: ['#fff2a8', '#ff9d2e', '#e2401f'], WATER: ['#d8f1ff', '#5aa9ff', '#2560d8'],
  GRASS: ['#dcff9e', '#6fd04a', '#2f8f3a'], ELECTRIC: ['#fffde0', '#ffe14a', '#f0a818'], ICE: ['#ffffff', '#b8f3ff', '#6fd0ea'],
  FIGHTING: ['#ffe3c2', '#ff8a4a', '#c2382c'], POISON: ['#f3c2ff', '#c05ad0', '#7a2c92'], GROUND: ['#f7e3a6', '#d3a24a', '#8e6428'],
  FLYING: ['#ffffff', '#d5ccff', '#9a8bf0'], PSYCHIC: ['#ffe0f0', '#ff77b5', '#c73aa8'], BUG: ['#f3ffa3', '#b8cf2e', '#73871a'],
  ROCK: ['#e8dcae', '#b09a50', '#6e5c2c'], GHOST: ['#d9c8ff', '#8064c8', '#3f2c7a'], DRAGON: ['#cfe0ff', '#7a5cff', '#3b22b8'],
  DARK: ['#b7a6d8', '#5a4672', '#231a33'], STEEL: ['#ffffff', '#ccd3e4', '#8a93ad'],
}
/** Digits are shades of the type's palette, a dot is empty. */
const GLYPHS: Record<string, string[]> = {
  FIRE: ['...2...', '..22...', '..2122.', '.211122', '2110112', '2100012', '.21012.'],
  WATER: ['...1...', '...1...', '..101..', '.10111.', '1011112', '1111122', '.11222.'],
  GRASS: ['.....11', '...1101', '..11011', '.110112', '1101122', '.11122.', '2.22...'],
  ICE: ['...0...', '.1.0.1.', '..000..', '0002000', '..000..', '.1.0.1.', '...0...'],
  POISON: ['.1111.', '100112', '101112', '111112', '111122', '.2222.'],
  ROCK: ['..000..', '.00111.', '0011112', '0111122', '1111222', '.22222.'],
  GROUND: ['.00..', '00110', '01112', '.1122', '..22.'],
  FLYING: ['00000...', '..00000.', '...11111', '.....111'],
  GHOST: ['..1111..', '.100011.', '10000011', '10000111', '11001112', '.1111122', '..22222.'],
  DRAGON: ['...0...', '..001..', '.00112.', '0011122', '.11122.', '..122..', '...2...'],
  BUG: ['1...1', '.121.', '12021', '.121.', '1...1'],
  STEEL: ['...0...', '...0...', '..010..', '0010100', '..010..', '...0...', '...0...'],
  NORMAL: ['....0....', '0...0...0', '.0.010.0.', '..01110..', '000121000', '..01110..', '.0.010.0.', '0...0...0', '....0....'],
  FIGHTING: ['....0....', '0...0...0', '.0.010.0.', '..01110..', '000121000', '..01110..', '.0.010.0.', '0...0...0', '....0....'],
}
const CONFETTI = ['#ffe14a', '#ff77b5', '#5aa9ff', '#6fd04a', '#ff8a4a', '#ffffff']
const pick = <T,>(list: readonly T[]) => list[Math.floor(Math.random() * list.length)]
const spread = (by: number) => (Math.random() - 0.5) * 2 * by

export function createEffects(canvas: HTMLCanvasElement) {
  const g = canvas.getContext('2d')!
  let bits: Bit[] = [], bolts: Bolt[] = [], rings: Ring[] = [], slashes: Slash[] = []
  const drawn = new Map<string, HTMLCanvasElement>()
  const glyph = (type: string) => {
    let image = drawn.get(type)
    if (!image) {
      const rows = GLYPHS[type] ?? GLYPHS.NORMAL
      image = document.createElement('canvas')
      image.width = rows[0].length
      image.height = rows.length
      const pen = image.getContext('2d')!
      rows.forEach((row, y) => [...row].forEach((c, x) => { if (c !== '.') { pen.fillStyle = (PALETTE[type] ?? PALETTE.NORMAL)[Number(c)]; pen.fillRect(x, y, 1, 1) } }))
      drawn.set(type, image)
    }
    return image
  }
  let frame = 0, last = 0, scale = 1

  const start = () => {
    if (frame) return
    const { clientWidth: w, clientHeight: h } = canvas
    scale = Math.min(devicePixelRatio || 1, 2)
    if (canvas.width !== w * scale || canvas.height !== h * scale) { canvas.width = w * scale; canvas.height = h * scale }
    last = performance.now()
    frame = requestAnimationFrame(draw)
  }
  const draw = (t: number) => {
    const dt = Math.min(0.04, (t - last) / 1000)
    last = t
    g.setTransform(scale, 0, 0, scale, 0, 0)
    g.clearRect(0, 0, canvas.width, canvas.height)
    bits = bits.filter((b) => t < b.born + b.life)
    for (const b of bits) {
      if (t < b.born) continue
      b.vy += b.gravity * dt
      b.x += b.vx * dt
      b.y += b.vy * dt
      const left = 1 - (t - b.born) / b.life
      const s = Math.max(2, Math.round((b.size * Math.min(1, left * 1.8)) / 2) * 2)
      const w = b.spin ? Math.max(2, Math.abs(Math.cos(t / b.spin)) * s) : s
      if (b.glyph) {
        const cell = Math.max(2, Math.round((b.size * (b.grow ? 0.5 + 0.7 * (1 - left) : 1)) / b.glyph.width))   // whole pixels only
        const push = b.sway ? Math.sin((t - b.born) * b.sway.speed + b.sway.phase) : 0
        g.imageSmoothingEnabled = false
        g.globalAlpha = Math.min(1, left * 5)
        g.drawImage(b.glyph, Math.round(b.x + push * (b.sway?.x ?? 0) - (cell * b.glyph.width) / 2), Math.round(b.y + push * (b.sway?.y ?? 0) - (cell * b.glyph.height) / 2),
          cell * b.glyph.width, cell * b.glyph.height)
        g.globalAlpha = 1
        continue
      }
      g.fillStyle = b.color
      g.fillRect(Math.round((b.x - w / 2) / 2) * 2, Math.round((b.y - s / 2) / 2) * 2, w, s)   // snapped to a grid of 2
    }
    rings = rings.filter((r) => t < r.born + r.life)
    for (const r of rings) {
      if (t < r.born) continue
      const k = (t - r.born) / r.life, radius = r.from + (r.to - r.from) * (1 - (1 - k) ** 2), count = Math.max(12, Math.round(radius / 3))
      g.fillStyle = r.color
      g.globalAlpha = 1 - k
      for (let i = 0; i < count; i++) {
        const a = (i / count) * Math.PI * 2
        g.fillRect(Math.round((r.x + Math.cos(a) * radius) / 4) * 4, Math.round((r.y + Math.sin(a) * radius * 0.8) / 4) * 4, 6, 6)
      }
      g.globalAlpha = 1
    }
    bolts = bolts.filter((b) => t < b.born + b.life)
    for (const b of bolts) {
      if (t < b.born || Math.floor((t - b.born) / 40) % 3 === 2) continue   // flickers
      for (const [width, color] of [[12, b.color], [4, '#fff']] as const) {
        g.strokeStyle = color
        g.lineWidth = width
        g.beginPath()
        b.points.forEach((p, i) => (i ? g.lineTo(p.x, p.y) : g.moveTo(p.x, p.y)))
        g.stroke()
      }
    }
    slashes = slashes.filter((c) => t < c.born + c.life)
    for (const c of slashes) {
      if (t < c.born) continue
      const k = (t - c.born) / c.life, head = Math.min(1, k * 2.6), tail = Math.max(0, k * 2.2 - 1.2)
      const on = (p: number) => ({ x: c.from.x + (c.to.x - c.from.x) * p, y: c.from.y + (c.to.y - c.from.y) * p })
      const a = on(tail), b = on(head), length = Math.hypot(c.to.x - c.from.x, c.to.y - c.from.y)
      const nx = -(c.to.y - c.from.y) / length, ny = (c.to.x - c.from.x) / length, mid = on((head + tail) / 2)
      for (const [width, color] of [[c.width + 8, c.color], [c.width, '#fff']] as const) {   // pointed at both ends
        g.fillStyle = color
        g.beginPath()
        g.moveTo(a.x, a.y)
        g.lineTo(mid.x + (nx * width) / 2, mid.y + (ny * width) / 2)
        g.lineTo(b.x, b.y)
        g.lineTo(mid.x - (nx * width) / 2, mid.y - (ny * width) / 2)
        g.fill()
      }
    }
    if (bits.length || bolts.length || rings.length || slashes.length) frame = requestAnimationFrame(draw)
    else { frame = 0; g.clearRect(0, 0, canvas.width, canvas.height) }
  }

  const add = (b: Partial<Bit> & Point & { color: string }, wait = 0) =>
    bits.push({ vx: 0, vy: 0, gravity: 0, size: 8, life: 500, ...b, born: performance.now() + wait })
  const ring = (at: Point, color: string, to: number, wait = 0, from = 8) =>
    rings.push({ ...at, from, to, color, born: performance.now() + wait, life: 450 })

  const burst = (at: Point, colors: readonly string[], count: number, speed: number) => {
    for (let i = 0; i < count; i++) {
      const a = Math.random() * Math.PI * 2, v = speed * (0.35 + Math.random() * 0.65)
      add({ x: at.x, y: at.y, vx: Math.cos(a) * v, vy: Math.sin(a) * v - 60, gravity: 520, size: 6 + Math.random() * 10, color: pick(colors), life: 350 + Math.random() * 300 })
    }
  }

  type Flight = { count?: number; size?: number; spread?: number; time?: number; sway?: number; arc?: number; grow?: boolean }
  /** Drawings of a type flying from one Pokemon to the other for about half a second. */
  const stream = (type: string, from: Point, to: Point, { count = 30, size = 28, spread: wide = 40, time = 0.4, sway = 0, arc = 0, grow }: Flight) => {
    const dx = to.x - from.x, dy = to.y - from.y, length = Math.hypot(dx, dy) || 1
    for (let i = 0; i < count; i++) {
      add({
        x: from.x + spread(8), y: from.y + spread(8), glyph: glyph(type), color: '', size: size * (0.7 + Math.random() * 0.6), life: time * 1000 + 40, grow, gravity: arc,
        vx: (dx + spread(wide)) / time, vy: (dy + spread(wide)) / time - (arc * time) / 2,
        sway: sway ? { x: (-dy / length) * sway, y: (dx / length) * sway, speed: 0.016, phase: i * 0.5 } : undefined,
      }, (i / count) * 360)
    }
  }
  const slash = (at: Point, color: string, count: number, wait: number, gap = 34, tilt = 1) => {
    for (let i = 0; i < count; i++) {
      const o = (i - (count - 1) / 2) * gap
      slashes.push({ from: { x: at.x + 78 * tilt + o, y: at.y - 84 }, to: { x: at.x - 78 * tilt + o, y: at.y + 84 }, width: 15, color, born: performance.now() + wait + i * 45, life: 330 })
    }
  }

  const api = {
    /** The attack leaves the user. Physical moves are mostly the lunge of the sprite; they add what happens at the target. */
    attack(type: string, physical: boolean, from: Point, to: Point) {
      const c = PALETTE[type] ?? PALETTE.NORMAL
      switch (type) {
        case 'FIRE': stream(type, from, to, { count: 46, size: 44, spread: 90, grow: true }); break
        case 'WATER': stream(type, from, to, { count: 60, size: 26, spread: 26, time: 0.36, arc: 900 }); break
        case 'GRASS': stream(type, from, to, { count: 17, size: 38, spread: 44, time: 0.5, sway: 44 }); break
        case 'ICE': stream(type, from, to, { count: 26, size: 36, spread: 70, time: 0.34 }); ring(to, c[0], 100, 420); break
        case 'DRAGON': stream(type, from, to, { count: 54, size: 38, spread: 10, time: 0.42, sway: 46, grow: true }); break
        case 'POISON': stream(type, from, to, { count: 14, size: 36, spread: 80, time: 0.5, arc: 1500 }); break
        case 'GHOST': stream(type, from, to, { count: 7, size: 60, spread: 20, time: 0.55, sway: 26, grow: true }); break
        case 'ELECTRIC':
          for (let n = 0; n < 4; n++) {
            const x = to.x + spread(60), points = Array.from({ length: 9 }, (_, i) => ({ x: x + (i === 8 ? 0 : spread(40)), y: (to.y + 50) * (i / 8) }))
            bolts.push({ points, color: c[1], born: performance.now() + 100 + n * 110, life: 190 })
          }
          burst(from, c, 14, 180)
          break
        case 'PSYCHIC':
          for (let n = 0; n < 5; n++) ring(to, c[n % 3], 120, 40 + n * 95)
          for (let n = 0; n < 3; n++) ring(from, c[n], 70, n * 70)
          break
        case 'ROCK':
          for (let i = 0; i < 13; i++) add({ x: to.x + spread(85), y: to.y - 230, vy: 420 + Math.random() * 120, gravity: 700, size: 34 + Math.random() * 34, glyph: glyph(type), color: '', life: 520 }, i * 30)
          break
        case 'GROUND':
          for (let i = 0; i < 26; i++) add({ x: to.x + spread(110), y: to.y + 70, vx: spread(70), vy: -260 - Math.random() * 260, gravity: 1000, size: 22 + Math.random() * 26, glyph: glyph(type), color: '', life: 600 }, 100 + i * 14)
          break
        case 'DARK':
          slash(to, c[1], 2, 140, 60)
          slash(to, c[1], 2, 330, 60, -1)
          break
        case 'BUG': stream(type, from, to, { count: 16, size: 28, spread: 60, sway: 24 }); slash(to, c[1], 2, 380); break
        case 'FLYING': stream(type, from, to, { count: 16, size: 44, spread: 110, time: 0.32 }); slash(to, c[2], 1, 360); break
        case 'FIGHTING':
          for (let n = 0; n < 3; n++) add({ x: to.x + spread(45), y: to.y + spread(45), glyph: glyph(type), color: '', size: 108, life: 200 }, 240 + n * 130)
          break
        case 'STEEL': stream(type, from, to, { count: 12, size: 34, spread: 60 }); slash(to, c[2], 2, 360, 44); break
        default: if (physical) slash(to, c[2], 3, 320); else stream('NORMAL', from, to, { count: 24, size: 34, spread: 50 })
      }
      start()
    },
    impact(type: string, at: Point, strong: boolean) {
      const c = PALETTE[type] ?? PALETTE.NORMAL
      burst(at, c, strong ? 46 : 22, strong ? 420 : 260)
      ring(at, c[0], strong ? 130 : 70)
      if (GLYPHS[type]) for (let i = 0; i < (strong ? 9 : 4); i++) add({ x: at.x, y: at.y, vx: spread(300), vy: -120 - Math.random() * 260, gravity: 900, size: 26 + Math.random() * 14, glyph: glyph(type), color: '', life: 620 })
      if (strong) ring(at, c[1], 170, 70)
      start()
    },
    /** Rising squares for good news, falling ones for bad news. */
    aura(colors: readonly string[], at: Point, up: boolean) {
      for (let i = 0; i < 26; i++) {
        add({ x: at.x + spread(62), y: at.y + (up ? 60 : -60) + spread(20), vy: (up ? -1 : 1) * (130 + Math.random() * 110), size: 6 + Math.random() * 6, color: pick(colors), life: 560 }, i * 14)
      }
      start()
    },
    enter(type: string, at: Point) {
      ring(at, '#ffffff', 120)
      burst(at, ['#ffffff', (PALETTE[type] ?? PALETTE.NORMAL)[1]], 20, 300)
      start()
    },
    shield(at: Point) {
      for (let n = 0; n < 2; n++) ring(at, n ? '#8ff0c8' : '#ffffff', 96, n * 120, 60)
      start()
    },
    confetti() {
      const { clientWidth: w } = canvas
      for (let i = 0; i < 170; i++) {
        add({ x: Math.random() * w, y: -20, vx: spread(60), vy: 90 + Math.random() * 170, gravity: 90, size: 10 + Math.random() * 6, color: pick(CONFETTI), life: 2600, spin: 80 + Math.random() * 90 }, Math.random() * 1300)
      }
      start()
    },
    stop() { cancelAnimationFrame(frame); frame = 0; bits = []; bolts = []; rings = []; slashes = [] },
  }
  return api
}
export type Effects = ReturnType<typeof createEffects>
