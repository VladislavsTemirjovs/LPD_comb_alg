// P1-I3 — battle replay. The backend's replay document (schema td-replay/1) holds timestamped simulator events; the
// frontend never re-runs physics. Enemy positions are only known at events (SPAWN, SHOT target, HIT, LEAK, DEATH …),
// so between two known positions an enemy is moved along its route polyline, linearly in arc length — the route is
// the only path an enemy can take, so the shown position never cuts a corner.

import type { Position } from './api'

export type ReplayEventType =
  | 'WAVE_START' | 'SPAWN' | 'LEAK' | 'SHOT' | 'HIT' | 'SLOW' | 'DEATH' | 'PROJECTILE_EXPIRED' | 'WAVE_END'
  | 'BASE_DESTROYED'

export interface ReplayEvent {
  tick: number
  time: number
  type: ReplayEventType
  wave: number
  enemyId: number | null
  enemyType: string | null
  routeId: string | null
  towerId: string | null
  x: number | null
  y: number | null
  value: number
}

export interface ReplayTower { id: string; type: string; x: number; y: number; range: number; targeting: string }
export interface ReplayRoute { id: string; cells: Position[] }

export interface ReplayDoc {
  schema: string
  scenarioId: string
  tickSeconds: number
  baseHp: number
  mode: 'INDEPENDENT_WAVE' | 'FULL_BATTLE'
  waves: number[]
  towers: ReplayTower[]
  routes: ReplayRoute[]
  events: ReplayEvent[]
  eventChecksum: string
}

/** A route as a polyline with cumulative arc length per vertex. */
export interface RoutePath { id: string; pts: Position[]; cum: number[]; length: number }

export function routePath(r: ReplayRoute): RoutePath {
  const cum = [0]
  for (let i = 1; i < r.cells.length; i++) {
    cum.push(cum[i - 1] + Math.hypot(r.cells[i].x - r.cells[i - 1].x, r.cells[i].y - r.cells[i - 1].y))
  }
  return { id: r.id, pts: r.cells, cum, length: cum[cum.length - 1] }
}

/** Point at arc length s (clamped to the route). */
export function pointAt(p: RoutePath, s: number): Position {
  if (p.pts.length === 1 || s <= 0) return { ...p.pts[0] }
  if (s >= p.length) return { ...p.pts[p.pts.length - 1] }
  let i = 1
  while (p.cum[i] < s) i++
  const seg = p.cum[i] - p.cum[i - 1]
  const f = seg === 0 ? 0 : (s - p.cum[i - 1]) / seg
  return { x: p.pts[i - 1].x + f * (p.pts[i].x - p.pts[i - 1].x), y: p.pts[i - 1].y + f * (p.pts[i].y - p.pts[i - 1].y) }
}

/**
 * Arc length of point q on the route, searching forward from sMin (enemies never walk back). Routes may cross
 * themselves or merge, so the first segment from sMin that passes within `onPath` of q wins; otherwise the nearest.
 */
export function project(p: RoutePath, q: Position, sMin = 0, onPath = 0.05): number {
  let best = sMin
  let bestD = Infinity
  for (let i = 1; i < p.pts.length; i++) {
    if (p.cum[i] < sMin) continue
    const a = p.pts[i - 1]
    const b = p.pts[i]
    const dx = b.x - a.x
    const dy = b.y - a.y
    const len2 = dx * dx + dy * dy
    let f = len2 === 0 ? 0 : ((q.x - a.x) * dx + (q.y - a.y) * dy) / len2
    f = Math.min(1, Math.max(0, f))
    const s = Math.max(sMin, p.cum[i - 1] + f * (p.cum[i] - p.cum[i - 1]))
    const pt = pointAt(p, s)
    const d = Math.hypot(pt.x - q.x, pt.y - q.y)
    if (d <= onPath) return s
    if (d < bestD) {
      bestD = d
      best = s
    }
  }
  return best
}

export interface EnemyTrack {
  id: number
  type: string
  routeId: string
  maxHp: number
  spawn: number
  /** Time of LEAK or DEATH; Infinity if the log ends first. */
  end: number
  fate: 'LEAK' | 'DEATH' | null
  /** Known (time, arc length) samples, increasing in both. */
  samples: { t: number; s: number }[]
  /** (time, hp after) from SPAWN and HIT events. */
  hp: { t: number; hp: number }[]
  /** SLOW events (time, slow fraction). */
  slows: { t: number; f: number }[]
}

export interface Shot { t: number; towerId: string; x: number; y: number }

export interface Replay {
  doc: ReplayDoc
  paths: Map<string, RoutePath>
  tracks: EnemyTrack[]
  shots: Shot[]
  /** Base HP after each LEAK / WAVE_END / BASE_DESTROYED event. */
  baseHp: { t: number; hp: number }[]
  duration: number
}

export function buildReplay(doc: ReplayDoc): Replay {
  const paths = new Map(doc.routes.map((r) => [r.id, routePath(r)]))
  const tracks = new Map<number, EnemyTrack>()
  const shots: Shot[] = []
  const baseHp: { t: number; hp: number }[] = []
  let duration = 0
  for (const e of doc.events) {
    duration = Math.max(duration, e.time)
    if (e.type === 'SHOT' && e.towerId && e.x != null && e.y != null) {
      shots.push({ t: e.time, towerId: e.towerId, x: e.x, y: e.y })
    }
    if (e.type === 'LEAK' || e.type === 'WAVE_END' || e.type === 'BASE_DESTROYED') baseHp.push({ t: e.time, hp: e.value })
    if (e.enemyId == null) continue
    let tr = tracks.get(e.enemyId)
    if (e.type === 'SPAWN' || !tr) {
      if (!tr) {
        tr = {
          id: e.enemyId, type: e.enemyType ?? '?', routeId: e.routeId ?? doc.routes[0]?.id ?? '', maxHp: 0,
          spawn: e.time, end: Infinity, fate: null, samples: [], hp: [], slows: [],
        }
        tracks.set(e.enemyId, tr)
      }
      if (e.type === 'SPAWN') {
        tr.maxHp = e.value
        tr.spawn = e.time
        tr.hp.push({ t: e.time, hp: e.value })
      }
    }
    const path = paths.get(tr.routeId)
    if (path && e.x != null && e.y != null && tr.fate == null) {
      const last = tr.samples[tr.samples.length - 1]
      const s = project(path, { x: e.x, y: e.y }, last ? last.s : 0)
      if (!last || e.time > last.t) tr.samples.push({ t: e.time, s })
      else last.s = Math.max(last.s, s)
    }
    if (e.type === 'HIT') {
      const prev = tr.hp.length ? tr.hp[tr.hp.length - 1].hp : tr.maxHp
      tr.hp.push({ t: e.time, hp: Math.max(0, prev - e.value) })
    } else if (e.type === 'SLOW') {
      tr.slows.push({ t: e.time, f: e.value })
    } else if ((e.type === 'LEAK' || e.type === 'DEATH') && tr.fate == null) {
      tr.fate = e.type
      tr.end = e.time
      if (e.type === 'LEAK' && path) {
        const last = tr.samples[tr.samples.length - 1]
        if (!last || last.t < e.time) tr.samples.push({ t: e.time, s: path.length })
      }
    }
  }
  return {
    doc, paths, tracks: [...tracks.values()].sort((a, b) => a.id - b.id), shots, baseHp,
    duration: duration + doc.tickSeconds,
  }
}

/** Arc length of an enemy at time t: linear between known samples, held at the last one. */
export function arcAt(tr: EnemyTrack, t: number): number {
  const s = tr.samples
  if (s.length === 0) return 0
  if (t <= s[0].t) return s[0].s
  for (let i = 1; i < s.length; i++) {
    if (t <= s[i].t) {
      const f = (t - s[i - 1].t) / (s[i].t - s[i - 1].t)
      return s[i - 1].s + f * (s[i].s - s[i - 1].s)
    }
  }
  return s[s.length - 1].s
}

function lastAtOrBefore<T extends { t: number }>(list: T[], t: number): T | undefined {
  let out: T | undefined
  for (const x of list) {
    if (x.t > t) break
    out = x
  }
  return out
}

export interface EnemyFrame {
  id: number
  type: string
  x: number
  y: number
  hpFraction: number
  slowed: boolean
  /** Direction of travel along the route (radians, SVG axes: 0 = +x, π/2 = +y). */
  heading: number
}

export interface Frame {
  t: number
  enemies: EnemyFrame[]
  shots: Shot[]
  baseHp: number
  killed: number
  leaked: number
  spawned: number
}

/** Direction of travel at arc length s (from the route just before and after s). */
export function headingOf(p: RoutePath, s: number): number {
  const a = pointAt(p, Math.max(0, s - 0.05))
  const b = pointAt(p, Math.min(p.length, s + 0.05))
  return a.x === b.x && a.y === b.y ? 0 : Math.atan2(b.y - a.y, b.x - a.x)
}

/** How long a SHOT line and a slow tint stay visible (seconds of battle time). */
export const SHOT_VISIBLE = 0.15
export const SLOW_VISIBLE = 1.0

/** Everything visible at battle time t. */
export function frameAt(r: Replay, t: number): Frame {
  const enemies: EnemyFrame[] = []
  let killed = 0
  let leaked = 0
  let spawned = 0
  for (const tr of r.tracks) {
    if (tr.spawn > t) continue
    spawned++
    if (tr.end <= t) {
      if (tr.fate === 'DEATH') killed++
      else if (tr.fate === 'LEAK') leaked++
      continue
    }
    const path = r.paths.get(tr.routeId)
    const s = arcAt(tr, t)
    const p = path ? pointAt(path, s) : { x: 0, y: 0 }
    const hp = lastAtOrBefore(tr.hp, t)?.hp ?? tr.maxHp
    const slow = lastAtOrBefore(tr.slows, t)
    enemies.push({
      id: tr.id, type: tr.type, x: p.x, y: p.y, hpFraction: tr.maxHp > 0 ? hp / tr.maxHp : 1,
      slowed: slow != null && t - slow.t < SLOW_VISIBLE,
      heading: path ? headingOf(path, s) : 0,
    })
  }
  // shots are in time order (the event log is); binary search keeps this cheap in a full battle (10 000+ shots)
  const shots: Shot[] = []
  let lo = 0
  let hi = r.shots.length
  while (lo < hi) {
    const mid = (lo + hi) >> 1
    if (r.shots[mid].t <= t - SHOT_VISIBLE) lo = mid + 1
    else hi = mid
  }
  for (let i = lo; i < r.shots.length && r.shots[i].t <= t; i++) shots.push(r.shots[i])
  const baseHp = lastAtOrBefore(r.baseHp, t)?.hp ?? r.doc.baseHp
  return { t, enemies, shots, baseHp, killed, leaked, spawned }
}

/** U3-4: start of each wave in the log (WAVE_START), in time order; one entry for an independent wave. */
export interface WaveMark { wave: number; t: number }

export function waveMarks(doc: ReplayDoc): WaveMark[] {
  return doc.events.filter((e) => e.type === 'WAVE_START').map((e) => ({ wave: e.wave, t: e.time }))
}

/** The wave running at battle time t (the last one started at or before t); the first wave before it starts. */
export function waveAt(marks: WaveMark[], t: number): number | null {
  if (marks.length === 0) return null
  let lo = 0
  let hi = marks.length
  while (lo < hi) {
    const mid = (lo + hi) >> 1
    if (marks[mid].t <= t) lo = mid + 1
    else hi = mid
  }
  return marks[Math.max(0, lo - 1)].wave
}

/** When and in which wave the base fell (BASE_DESTROYED), or null if it survived. */
export function baseDestroyed(doc: ReplayDoc): WaveMark | null {
  const e = doc.events.find((x) => x.type === 'BASE_DESTROYED')
  return e ? { wave: e.wave, t: e.time } : null
}
