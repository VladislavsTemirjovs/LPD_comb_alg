// U3-1 — replay effects derived from the event log (pairing, lifetimes, aim); no physics in the frontend.
import { describe, expect, it } from 'vitest'
import { headingOf, routePath, type ReplayDoc, type ReplayEvent } from '../replay'
import { buildFx, FX_LIFE, fxFrame, kindOf, RECOIL, zigzag } from '../replayFx'

function ev(time: number, type: ReplayEvent['type'], extra: Partial<ReplayEvent> = {}): ReplayEvent {
  return {
    tick: Math.round(time / 0.05), time, type, wave: 7, enemyId: null, enemyType: null, routeId: null, towerId: null,
    x: null, y: null, value: 0, ...extra,
  }
}
const TOWERS = [
  { id: 'a', type: 'archer', x: 0, y: 2, range: 2.5, targeting: 'FIRST' },
  { id: 'c', type: 'cannon', x: 4, y: 2, range: 3, targeting: 'FIRST' },
  { id: 'm', type: 'magic', x: 2, y: 2, range: 2.5, targeting: 'STRONGEST' },
  { id: 'i', type: 'ice', x: 6, y: 2, range: 2, targeting: 'FIRST' },
  { id: 'z', type: 'laser', x: 8, y: 2, range: 2, targeting: 'FIRST' },
]
const ROUTE = { id: 'r1', cells: [0, 1, 2, 3, 4, 5, 6, 7, 8].map((x) => ({ x, y: 0 })) }
function doc(events: ReplayEvent[]): ReplayDoc {
  return {
    schema: 'td-replay/1', scenarioId: 'fx', tickSeconds: 0.05, baseHp: 100, mode: 'INDEPENDENT_WAVE', waves: [7],
    towers: TOWERS, routes: [ROUTE], events, eventChecksum: 'x',
  }
}
const on = (id: number, x: number, extra: Partial<ReplayEvent> = {}) =>
  ({ enemyId: id, enemyType: 'normal', routeId: 'r1', x, y: 0, ...extra })

describe('tower kinds', () => {
  it('maps the catalog ids and leaves unknown types to the plain shot line', () => {
    expect(['archer', 'Cannon', 'magic', 'ice', 'laser'].map(kindOf)).toEqual(['archer', 'cannon', 'magic', 'ice', 'other'])
  })
})

describe('projectile flights', () => {
  it('pairs an Archer SHOT with the later HIT and homes on the target', () => {
    const d = doc([ev(1, 'SHOT', { ...on(1, 2), towerId: 'a' }), ev(1.5, 'HIT', { ...on(1, 3), towerId: 'a', value: 12 })])
    const tl = buildFx(d, 10)
    expect(tl.flights).toEqual([{ towerId: 'a', kind: 'archer', enemyId: 1, t0: 1, t1: 1.5, fate: 'HIT', end: { x: 3, y: 0 } }])
    // halfway through the flight the arrow is halfway from the tower (0,2) to the target's current position (2.5,0)
    const f = fxFrame(tl, d, 1.25, () => ({ x: 2.5, y: 0 }))
    expect(f.projectiles).toHaveLength(1)
    expect(f.projectiles[0]).toMatchObject({ kind: 'archer', x: 1.25, y: 1, f: 0.5 })
    expect(fxFrame(tl, d, 1.5, () => ({ x: 3, y: 0 })).projectiles).toHaveLength(0)
    expect(fxFrame(tl, d, 0.99, () => ({ x: 2, y: 0 })).projectiles).toHaveLength(0)
  })

  it('an expired projectile flies to where the simulator removed it; an unanswered one stays until the log ends', () => {
    const d = doc([
      ev(1, 'SHOT', { ...on(1, 2), towerId: 'a' }),
      ev(1, 'SHOT', { ...on(2, 4), towerId: 'c' }),
      ev(2, 'PROJECTILE_EXPIRED', { ...on(1, 1), towerId: 'a' }),
    ])
    const tl = buildFx(d, 10)
    expect(tl.flights.map((f) => [f.towerId, f.fate, f.t1])).toEqual([['a', 'EXPIRED', 2], ['c', 'OPEN', 10]])
    const p = fxFrame(tl, d, 1.5, () => null).projectiles.find((x) => x.kind === 'archer')!
    expect(p).toMatchObject({ x: 0.5, y: 1 })   // halfway from (0,2) to the expiry point (1,0)
  })

  it('a Cannon impact makes one blast; splash HITs on other enemies only flash them', () => {
    const d = doc([
      ev(1, 'SHOT', { ...on(1, 4), towerId: 'c' }),
      ev(1.6, 'HIT', { ...on(2, 4.6), towerId: 'c', value: 20 }),
      ev(1.6, 'HIT', { ...on(1, 5), towerId: 'c', value: 30 }),
    ])
    const tl = buildFx(d, 10)
    expect(tl.flights[0]).toMatchObject({ fate: 'HIT', t1: 1.6, end: { x: 5, y: 0 } })
    expect(tl.fx.filter((f) => f.kind === 'blast')).toEqual([{ kind: 'blast', t: 1.6, x: 5, y: 0, towerId: 'c' }])
    const f = fxFrame(tl, d, 1.65, () => null)
    expect([...f.flashed].sort()).toEqual([1, 2])
    expect(f.effects.find((x) => x.kind === 'blast')!.p).toBeCloseTo(0.05 / FX_LIFE.blast)
  })

  it('a HIT in the same tick as the SHOT does not close the flight (projectiles move from the next tick)', () => {
    const d = doc([ev(1, 'SHOT', { ...on(1, 2), towerId: 'a' }), ev(1, 'HIT', { ...on(1, 2), towerId: 'a' })])
    expect(buildFx(d, 5).flights[0].fate).toBe('OPEN')
  })
})

describe('instant attacks and effects', () => {
  it('Magic draws lightning to its target and a chain only to a second enemy hit in the same tick', () => {
    const d = doc([
      ev(2, 'SHOT', { ...on(1, 3), towerId: 'm' }),
      ev(2, 'HIT', { ...on(1, 3), towerId: 'm', value: 18 }),
      ev(2, 'HIT', { ...on(2, 4), towerId: 'm', value: 9 }),
      ev(3, 'HIT', { ...on(2, 5), towerId: 'm', value: 9 }),   // a later tick: not a chain of the first shot
    ])
    const kinds = buildFx(d, 5).fx.filter((f) => f.kind === 'zap' || f.kind === 'chain')
    expect(kinds).toEqual([
      { kind: 'zap', t: 2, x: 2, y: 2, x2: 3, y2: 0, towerId: 'm', enemyId: 1 },
      { kind: 'chain', t: 2, x: 3, y: 0, x2: 4, y2: 0, towerId: 'm', enemyId: 2 },
    ])
  })

  it('Ice draws a frost beam; deaths and leaks live for their fixed span; a leak marks the base', () => {
    const d = doc([
      ev(1, 'SHOT', { ...on(1, 6), towerId: 'i' }),
      ev(1, 'SLOW', { ...on(1, 6), towerId: 'i', value: 0.4 }),
      ev(2, 'DEATH', { ...on(1, 6), towerId: 'a' }),
      ev(3, 'LEAK', { ...on(2, 8), value: 99 }),
    ])
    const tl = buildFx(d, 5)
    expect(tl.fx.find((f) => f.kind === 'frost')).toMatchObject({ x: 6, y: 2, x2: 6, y2: 0 })
    expect(fxFrame(tl, d, 2 + FX_LIFE.death / 2, () => null).effects.map((f) => f.kind)).toEqual(['death'])
    expect(fxFrame(tl, d, 2 + FX_LIFE.death, () => null).effects).toEqual([])
    expect(fxFrame(tl, d, 3.1, () => null).leaking).toBe(true)
    expect(fxFrame(tl, d, 3 + FX_LIFE.leak, () => null).leaking).toBe(false)
  })

  it('towers aim at their last target and recoil right after a shot; unknown kinds get no flight', () => {
    const d = doc([
      ev(1, 'SHOT', { ...on(1, 2), towerId: 'a' }),        // from (0,2) towards (2,0): −45°
      ev(1, 'SHOT', { ...on(1, 8), towerId: 'z' }),
    ])
    const tl = buildFx(d, 5)
    expect(tl.flights.map((f) => f.towerId)).toEqual(['a'])
    const f = fxFrame(tl, d, 1 + RECOIL / 2, () => ({ x: 2, y: 0 }))
    expect(f.aim.get('a')!.angle).toBeCloseTo(-Math.PI / 4)
    expect(f.aim.get('a')!.recoil).toBeCloseTo(0.5)
    expect(fxFrame(tl, d, 0.5, () => null).aim.size).toBe(0)
  })
})

describe('geometry helpers', () => {
  it('zig-zag starts and ends on the given points and is deterministic', () => {
    const z = zigzag(0, 0, 10, 0, 4, 2)
    expect(z).toBe('0,0 2.5,2 5,-2 7.5,2 10,0')
    expect(zigzag(0, 0, 10, 0, 4, 2)).toBe(z)
  })

  it('heading follows the route direction, also round a corner', () => {
    const p = routePath({ id: 'L', cells: [{ x: 0, y: 0 }, { x: 2, y: 0 }, { x: 2, y: 2 }] })
    expect(headingOf(p, 1)).toBeCloseTo(0)
    expect(headingOf(p, 3)).toBeCloseTo(Math.PI / 2)
    expect(headingOf(p, 2)).toBeCloseTo(Math.PI / 4)
  })
})
