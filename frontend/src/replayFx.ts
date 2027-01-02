// U3-1 — visual effects of the battle replay, derived only from the backend's timestamped events (td-replay/1).
// Nothing is simulated here: a projectile is drawn between its SHOT and the HIT / PROJECTILE_EXPIRED that ends it,
// effects (blast, lightning, frost, hit flash, death, leak) live for a short fixed span of battle time after their
// event. Everything is a pure function of the event log and the battle time t, so pausing and scrubbing work.
//
// Pairing (the events carry no projectile id): an Archer/Cannon SHOT at enemy E opens a flight for (tower, E); the
// first later HIT on E by that tower, or PROJECTILE_EXPIRED for (tower, E), closes the oldest open flight of that
// pair. A Cannon blast also damages enemies it was not aimed at; those HITs close nothing unless that enemy has an
// open flight of the same cannon, which then is closed one impact early — rare, and only visual.

import type { Position } from './api'
import type { ReplayDoc } from './replay'

export type TowerKind = 'archer' | 'cannon' | 'magic' | 'ice' | 'other'

/** Tower kind by type id (the catalog ids of rules r1-*); an unknown id is drawn with the plain shot line. */
export function kindOf(typeId: string): TowerKind {
  const k = typeId.toLowerCase()
  return k === 'archer' || k === 'cannon' || k === 'magic' || k === 'ice' ? k : 'other'
}

export interface Flight {
  towerId: string
  kind: TowerKind
  enemyId: number
  t0: number
  /** End of the flight: HIT / PROJECTILE_EXPIRED time, or the end of the log if neither came. */
  t1: number
  fate: 'HIT' | 'EXPIRED' | 'OPEN'
  /** Impact (HIT: enemy position; EXPIRED: projectile position); null while open. */
  end: Position | null
}

export type FxKind = 'muzzle' | 'blast' | 'zap' | 'chain' | 'frost' | 'flash' | 'death' | 'leak'

export interface Fx {
  kind: FxKind
  t: number
  x: number
  y: number
  /** Second point of a line effect (zap, chain, frost beam). */
  x2?: number
  y2?: number
  towerId?: string
  enemyId?: number
  enemyType?: string
}

/** How long each effect stays visible, in seconds of battle time. */
export const FX_LIFE: Record<FxKind, number> = {
  muzzle: 0.1, blast: 0.35, zap: 0.18, chain: 0.18, frost: 0.4, flash: 0.12, death: 0.45, leak: 0.6,
}
const MAX_LIFE = Math.max(...Object.values(FX_LIFE))

/** Drawn radius of a Cannon blast in cells — the r1-0.2 splash radius, used only for the picture. */
export const BLAST_RADIUS = 1.0
/** Tower recoil after a shot (s). */
export const RECOIL = 0.15

export interface FxTimeline {
  flights: Flight[]
  /** Sorted by t. */
  fx: Fx[]
  /** Per tower its shots (time and target position at the shot), sorted by time. */
  shots: Map<string, { t: number; x: number; y: number }[]>
  maxFlight: number
}

export function buildFx(doc: ReplayDoc, duration: number): FxTimeline {
  const kinds = new Map(doc.towers.map((t) => [t.id, kindOf(t.type)]))
  const pos = new Map(doc.towers.map((t) => [t.id, { x: t.x, y: t.y }]))
  const flights: Flight[] = []
  const open = new Map<string, number[]>()
  const fx: Fx[] = []
  const shots = new Map<string, { t: number; x: number; y: number }[]>()
  // Magic: the primary target of the last SHOT per tower, to tell a chain HIT from the primary one
  const magicShot = new Map<string, { tick: number; enemyId: number; x: number; y: number }>()

  for (const e of doc.events) {
    const tw = e.towerId
    const kind = tw ? kinds.get(tw) ?? 'other' : 'other'
    const at = tw ? pos.get(tw) : undefined
    const hasXY = e.x != null && e.y != null
    switch (e.type) {
      case 'SHOT': {
        if (!tw || !hasXY || e.enemyId == null) break
        const list = shots.get(tw) ?? []
        list.push({ t: e.time, x: e.x!, y: e.y! })
        shots.set(tw, list)
        if (at) fx.push({ kind: 'muzzle', t: e.time, x: at.x, y: at.y, towerId: tw })
        if (kind === 'archer' || kind === 'cannon') {
          const key = `${tw}|${e.enemyId}`
          const q = open.get(key) ?? []
          q.push(flights.length)
          open.set(key, q)
          flights.push({ towerId: tw, kind, enemyId: e.enemyId, t0: e.time, t1: duration, fate: 'OPEN', end: null })
        } else if (kind === 'magic' && at) {
          magicShot.set(tw, { tick: e.tick, enemyId: e.enemyId, x: e.x!, y: e.y! })
          fx.push({ kind: 'zap', t: e.time, x: at.x, y: at.y, x2: e.x!, y2: e.y!, towerId: tw, enemyId: e.enemyId })
        } else if (kind === 'ice' && at) {
          fx.push({ kind: 'frost', t: e.time, x: at.x, y: at.y, x2: e.x!, y2: e.y!, towerId: tw, enemyId: e.enemyId })
        }
        break
      }
      case 'HIT': {
        if (e.enemyId == null || !hasXY) break
        fx.push({ kind: 'flash', t: e.time, x: e.x!, y: e.y!, enemyId: e.enemyId, towerId: tw ?? undefined })
        if (!tw) break
        if (kind === 'archer' || kind === 'cannon') {
          const q = open.get(`${tw}|${e.enemyId}`)
          const i = q?.find((k) => flights[k].t0 < e.time)
          if (q && i != null) {
            q.splice(q.indexOf(i), 1)
            const f = flights[i]
            f.t1 = e.time
            f.fate = 'HIT'
            f.end = { x: e.x!, y: e.y! }
            if (kind === 'cannon') fx.push({ kind: 'blast', t: e.time, x: e.x!, y: e.y!, towerId: tw })
          }
        } else if (kind === 'magic') {
          const s = magicShot.get(tw)
          if (s && s.tick === e.tick && s.enemyId !== e.enemyId) {
            fx.push({ kind: 'chain', t: e.time, x: s.x, y: s.y, x2: e.x!, y2: e.y!, towerId: tw, enemyId: e.enemyId })
          }
        }
        break
      }
      case 'PROJECTILE_EXPIRED': {
        if (!tw || e.enemyId == null) break
        const q = open.get(`${tw}|${e.enemyId}`)
        if (q && q.length) {
          const f = flights[q.shift()!]
          f.t1 = e.time
          f.fate = 'EXPIRED'
          f.end = hasXY ? { x: e.x!, y: e.y! } : null
        }
        break
      }
      case 'DEATH':
        if (hasXY) fx.push({ kind: 'death', t: e.time, x: e.x!, y: e.y!, enemyId: e.enemyId ?? undefined,
          enemyType: e.enemyType ?? undefined })
        break
      case 'LEAK':
        if (hasXY) fx.push({ kind: 'leak', t: e.time, x: e.x!, y: e.y!, enemyId: e.enemyId ?? undefined })
        break
    }
  }
  fx.sort((a, b) => a.t - b.t)
  flights.sort((a, b) => a.t0 - b.t0)
  const maxFlight = flights.reduce((m, f) => Math.max(m, f.t1 - f.t0), 0)
  return { flights, fx, shots, maxFlight }
}

/** First index in a t-sorted list whose t is greater than `t`. */
function upper<T>(list: T[], t: number, key: (x: T) => number): number {
  let lo = 0
  let hi = list.length
  while (lo < hi) {
    const mid = (lo + hi) >> 1
    if (key(list[mid]) <= t) lo = mid + 1
    else hi = mid
  }
  return lo
}

export interface ActiveFx extends Fx { /** 0 at the event, 1 when the effect ends. */ p: number }
export interface Projectile { kind: TowerKind; x: number; y: number; angle: number; /** 0…1 of the flight */ f: number }
export interface TowerAim { angle: number; /** 1 right after a shot, 0 after RECOIL seconds */ recoil: number }

export interface FxFrame {
  effects: ActiveFx[]
  projectiles: Projectile[]
  aim: Map<string, TowerAim>
  /** Enemies hit in the last FX_LIFE.flash seconds. */
  flashed: Set<number>
  /** A leak happened in the last FX_LIFE.leak seconds. */
  leaking: boolean
}

/**
 * Everything drawn at battle time t. `enemyAt` gives an enemy's current position (null if it is no longer on the
 * map); a projectile homes on it, so it is drawn on the straight line from the tower to the target's current
 * position, the fraction of the way given by the elapsed share of the flight; it reaches the target exactly at
 * the HIT. An expired projectile flies to the point where the simulator removed it.
 */
export function fxFrame(tl: FxTimeline, doc: ReplayDoc, t: number,
                        enemyAt: (id: number) => Position | null): FxFrame {
  const pos = new Map(doc.towers.map((tw) => [tw.id, tw]))
  const effects: ActiveFx[] = []
  const flashed = new Set<number>()
  let leaking = false
  for (let i = upper(tl.fx, t, (x) => x.t) - 1; i >= 0 && tl.fx[i].t >= t - MAX_LIFE; i--) {
    const f = tl.fx[i]
    const life = FX_LIFE[f.kind]
    const age = t - f.t
    if (age < 0 || age >= life) continue
    effects.push({ ...f, p: age / life })
    if (f.kind === 'flash' && f.enemyId != null) flashed.add(f.enemyId)
    if (f.kind === 'leak') leaking = true
  }
  effects.reverse()

  const projectiles: Projectile[] = []
  for (let i = upper(tl.flights, t, (x) => x.t0) - 1; i >= 0 && tl.flights[i].t0 >= t - tl.maxFlight; i--) {
    const fl = tl.flights[i]
    if (t < fl.t0 || t >= fl.t1) continue
    const from = pos.get(fl.towerId)
    if (!from) continue
    const to = fl.fate === 'EXPIRED' && fl.end ? fl.end : enemyAt(fl.enemyId) ?? fl.end
    if (!to) continue
    const f = fl.t1 > fl.t0 ? (t - fl.t0) / (fl.t1 - fl.t0) : 1
    const x = from.x + f * (to.x - from.x)
    const y = from.y + f * (to.y - from.y)
    projectiles.push({ kind: fl.kind, x, y, angle: Math.atan2(to.y - from.y, to.x - from.x), f })
  }

  const aim = new Map<string, TowerAim>()
  for (const [id, list] of tl.shots) {
    const k = upper(list, t, (s) => s.t) - 1
    const tw = pos.get(id)
    if (k < 0 || !tw) continue
    const s = list[k]
    aim.set(id, { angle: Math.atan2(s.y - tw.y, s.x - tw.x), recoil: Math.max(0, 1 - (t - s.t) / RECOIL) })
  }
  return { effects, projectiles, aim, flashed, leaking }
}

/**
 * A zig-zag lightning polyline from (x1,y1) to (x2,y2) in SVG units: `n` segments with alternating perpendicular
 * offsets; deterministic (no randomness), so a paused frame does not flicker.
 */
export function zigzag(x1: number, y1: number, x2: number, y2: number, n = 5, amp = 3): string {
  const dx = x2 - x1
  const dy = y2 - y1
  const len = Math.hypot(dx, dy) || 1
  const nx = -dy / len
  const ny = dx / len
  const pts = [`${x1},${y1}`]
  for (let i = 1; i < n; i++) {
    const o = (i % 2 === 0 ? -1 : 1) * amp
    pts.push(`${x1 + (dx * i) / n + nx * o},${y1 + (dy * i) / n + ny * o}`)
  }
  pts.push(`${x2},${y2}`)
  return pts.join(' ')
}
