// P1-I3 — replay reconstruction from the event log (no physics in the frontend).
import { describe, expect, it } from 'vitest'
import {
  arcAt, baseDestroyed, buildReplay, frameAt, pointAt, project, routePath, SHOT_VISIBLE, waveAt, waveMarks, type ReplayDoc,
  type ReplayEvent,
} from '../replay'

// an L-shaped route: (0,0) → (4,0) → (4,3); length 7
const ROUTE = { id: 'r1', cells: [0, 1, 2, 3, 4].map((x) => ({ x, y: 0 })).concat([1, 2, 3].map((y) => ({ x: 4, y }))) }

function ev(time: number, type: ReplayEvent['type'], extra: Partial<ReplayEvent> = {}): ReplayEvent {
  return {
    tick: Math.round(time / 0.05), time, type, wave: 7, enemyId: null, enemyType: null, routeId: null, towerId: null,
    x: null, y: null, value: 0, ...extra,
  }
}
const enemy = (id: number, type = 'normal') => ({ enemyId: id, enemyType: type, routeId: 'r1' })

function doc(events: ReplayEvent[]): ReplayDoc {
  return {
    schema: 'td-replay/1', scenarioId: 'xs', tickSeconds: 0.05, baseHp: 100, mode: 'INDEPENDENT_WAVE', waves: [7],
    towers: [{ id: 'c2-1/archer', type: 'archer', x: 2, y: 1, range: 2, targeting: 'FIRST' }],
    routes: [ROUTE], events, eventChecksum: 'x',
  }
}

describe('route geometry', () => {
  const p = routePath(ROUTE)
  it('measures arc length along the polyline and maps it back', () => {
    expect(p.length).toBe(7)
    expect(pointAt(p, 2.5)).toEqual({ x: 2.5, y: 0 })
    expect(pointAt(p, 5.5)).toEqual({ x: 4, y: 1.5 })
    expect(pointAt(p, -1)).toEqual({ x: 0, y: 0 })
    expect(pointAt(p, 99)).toEqual({ x: 4, y: 3 })
  })
  it('projects forward only, so a point is never matched to an earlier part of the route', () => {
    expect(project(p, { x: 4, y: 2 })).toBeCloseTo(6)
    expect(project(p, { x: 2, y: 0 }, 3)).toBeCloseTo(3)   // behind sMin: clamped, never walks back
    expect(project(p, { x: 3.9, y: 0.4 })).toBeGreaterThan(3.8)
  })
})

describe('buildReplay / frameAt', () => {
  const events = [
    ev(0, 'WAVE_START'),
    ev(0, 'SPAWN', { ...enemy(1), x: 0, y: 0, value: 100 }),
    ev(1, 'SPAWN', { ...enemy(2, 'fast'), x: 0, y: 0, value: 50 }),
    ev(2, 'SHOT', { ...enemy(1), towerId: 'c2-1/archer', x: 2, y: 0 }),
    ev(2.2, 'HIT', { ...enemy(1), towerId: 'c2-1/archer', x: 2.2, y: 0, value: 40 }),
    ev(2.5, 'SLOW', { ...enemy(2, 'fast'), towerId: 'c2-1/ice', x: 1.5, y: 0, value: 0.5 }),
    ev(3, 'HIT', { ...enemy(1), towerId: 'c2-1/archer', x: 3, y: 0, value: 60 }),
    ev(3, 'DEATH', { ...enemy(1), towerId: 'c2-1/archer', x: 3, y: 0 }),
    ev(6, 'LEAK', { ...enemy(2, 'fast'), x: 4, y: 3, value: 95 }),
    ev(6, 'WAVE_END', { value: 95 }),
  ]
  const r = buildReplay(doc(events))

  it('builds one track per enemy with fate, hp and samples', () => {
    expect(r.tracks.map((t) => [t.id, t.type, t.maxHp, t.fate, t.end])).toEqual([
      [1, 'normal', 100, 'DEATH', 3], [2, 'fast', 50, 'LEAK', 6]])
    expect(r.tracks[0].hp.map((h) => h.hp)).toEqual([100, 60, 0])
    expect(r.tracks[1].samples.at(-1)).toEqual({ t: 6, s: 7 })   // a leak ends at the base
    expect(r.duration).toBeCloseTo(6.05)
  })

  it('interpolates position along the route between known samples', () => {
    expect(arcAt(r.tracks[0], 1)).toBeCloseTo(1)      // 0 at t=0, 2 at t=2
    const f = frameAt(r, 4.5)
    const e2 = f.enemies.find((e) => e.id === 2)!
    // samples of enemy 2: (1, 0), (2.5, 1.5), (6, 7) → at 4.5: 1.5 + 2/3.5 * 5.5
    const s = 1.5 + (2 / 3.5) * 5.5
    expect(e2.x).toBeCloseTo(4)
    expect(e2.y).toBeCloseTo(s - 4)
  })

  it('counts spawned, killed, leaked and tracks base HP over time', () => {
    expect(frameAt(r, 0.5)).toMatchObject({ spawned: 1, killed: 0, leaked: 0, baseHp: 100 })
    expect(frameAt(r, 2.6).enemies.map((e) => [e.id, e.hpFraction, e.slowed])).toEqual([[1, 0.6, false], [2, 1, true]])
    expect(frameAt(r, 3).enemies.map((e) => e.id)).toEqual([2])
    expect(frameAt(r, 3.6).enemies.find((e) => e.id === 2)!.slowed).toBe(false)
    expect(frameAt(r, 6.01)).toMatchObject({ spawned: 2, killed: 1, leaked: 1, baseHp: 95, enemies: [] })
  })

  it('shows a shot only for a short moment', () => {
    expect(frameAt(r, 2).shots).toHaveLength(1)
    expect(frameAt(r, 2 + SHOT_VISIBLE + 0.01).shots).toHaveLength(0)
    expect(frameAt(r, 1.9).shots).toHaveLength(0)
  })
})

// U3-4 — a whole battle: two waves with the base HP carried over; the base falls in wave 2
const fullEvents = [
  ev(0, 'WAVE_START', { wave: 1 }),
  ev(0, 'SPAWN', { ...enemy(1), wave: 1, x: 0, y: 0, value: 100 }),
  ev(2, 'SHOT', { ...enemy(1), wave: 1, towerId: 'c2-1/archer', x: 2, y: 0 }),
  ev(3, 'DEATH', { ...enemy(1), wave: 1, towerId: 'c2-1/archer', x: 3, y: 0 }),
  ev(3, 'WAVE_END', { wave: 1, value: 100 }),
  ev(10, 'WAVE_START', { wave: 2 }),
  ev(10, 'SPAWN', { ...enemy(2, 'tank'), wave: 2, x: 0, y: 0, value: 500 }),
  ev(17, 'LEAK', { ...enemy(2, 'tank'), wave: 2, x: 4, y: 3, value: -20 }),   // a leak can overshoot below 0
  ev(17, 'BASE_DESTROYED', { wave: 2, value: -20 }),
]
function fullDoc(): ReplayDoc { return { ...doc(fullEvents), mode: 'FULL_BATTLE', waves: [1, 2] } }

describe('whole battle (U3-4)', () => {
  it('finds wave starts, the wave at any time and when the base fell', () => {
    const m = waveMarks(fullDoc())
    expect(m).toEqual([{ wave: 1, t: 0 }, { wave: 2, t: 10 }])
    expect([waveAt(m, 0), waveAt(m, 5), waveAt(m, 9.99), waveAt(m, 10), waveAt(m, 99)]).toEqual([1, 1, 1, 2, 2])
    expect(waveAt([], 3)).toBeNull()
    expect(baseDestroyed(fullDoc())).toEqual({ wave: 2, t: 17 })
    expect(baseDestroyed(doc([ev(0, 'WAVE_START')]))).toBeNull()
  })
  it('carries ids, kills and base HP across waves', () => {
    const r = buildReplay(fullDoc())
    expect(frameAt(r, 12)).toMatchObject({ spawned: 2, killed: 1, baseHp: 100 })
    expect(frameAt(r, 12).enemies.map((e) => e.id)).toEqual([2])
    expect(frameAt(r, 17.01)).toMatchObject({ leaked: 1, enemies: [] })
  })
})

describe('ReplayPanel', () => {
  it('asks the server for one wave with events and plays it back with pause, speed and scrubbing', async () => {
    const { flushPromises, mount } = await import('@vue/test-utils')
    const { vi } = await import('vitest')
    const ReplayPanel = (await import('../components/ReplayPanel.vue')).default
    const replayDoc = doc([
      ev(0, 'SPAWN', { ...enemy(1), x: 0, y: 0, value: 100 }),
      ev(2, 'SHOT', { ...enemy(1), towerId: 'c2-1/archer', x: 2, y: 0 }),
      ev(3, 'DEATH', { ...enemy(1), towerId: 'c2-1/archer', x: 3, y: 0 }),
    ])
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({
      scenarioId: 'xs', towers: ['c2-1/archer'], result: {}, representativeWaves: [], replay: replayDoc,
    }), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)
    vi.stubGlobal('requestAnimationFrame', () => 0)
    vi.stubGlobal('cancelAnimationFrame', () => undefined)
    const scenario = {
      id: 'xs', name: 'XS', map: { width: 5, height: 4, obstacles: [], routes: [ROUTE],
        buildableCells: [{ id: 'c2-1', x: 2, y: 1 }] },
      towerTypes: [{ id: 'archer', name: 'Archer', price: 50, range: 2 }],
      budget: 100, maxTowers: 1, targeting: { archer: 'FIRST' as const }, rules: { version: 'r' },
    }
    const towers = [{ optionId: 'c2-1/archer', cellId: 'c2-1', x: 2, y: 1, towerType: 'archer', range: 2 }]
    const w = mount(ReplayPanel, { props: { scenario, towers, request: { scenarioId: 'xs', towers: ['c2-1/archer'],
      budget: 100 }, defaultWave: 7 } })
    expect((w.find('[data-test="replay-wave"]').element as HTMLInputElement).value).toBe('7')
    await w.find('[data-test="replay-load"]').trigger('click')
    await flushPromises()
    expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual(
      { scenarioId: 'xs', towers: ['c2-1/archer'], budget: 100, wave: 7, events: true })
    expect(w.find('[data-test="replay-hud"]').text()).toContain('parādījušies 1 / 1')
    expect(w.find('[data-test="replay-toggle"]').text()).toBe('Pauze')
    await w.find('[data-test="replay-toggle"]').trigger('click')
    expect(w.find('[data-test="replay-toggle"]').text()).toBe('Turpināt')
    await w.find('[data-test="replay-scrub"]').setValue('2')
    expect(w.findAll('[data-enemy]')).toHaveLength(1)
    // U3-1: animations on by default — the Archer shot is an arrow in flight and the bow turns to the target
    expect((w.find('[data-test="replay-fx"]').element as HTMLInputElement).checked).toBe(true)
    expect(w.findAll('[data-fx="arrow"]')).toHaveLength(1)
    const bow = w.findAll('[data-tower] [data-weapon="archer"]')
    expect(bow).toHaveLength(1)
    expect(bow[0].attributes('transform')).not.toMatch(/translate\(0,0\)$/)   // U3-2: aim data reached the map (recoil after the shot)
    expect(w.findAll('[data-enemy] [data-sprite]')).toHaveLength(1)       // U3-2: enemy figure, not a dot
    expect(w.findAll('.enemy-dot')).toHaveLength(0)
    expect(w.findAll('.shot')).toHaveLength(0)
    // animations off: the plain shot line and round enemy markers as before
    await w.find('[data-test="replay-fx"]').setValue(false)
    expect(w.findAll('[data-fx="arrow"]')).toHaveLength(0)
    expect(w.findAll('.shot')).toHaveLength(1)
    expect(w.findAll('.enemy-dot')).toHaveLength(1)
    expect(w.findAll('[data-enemy] [data-sprite]')).toHaveLength(0)
    await w.find('[data-test="replay-fx"]').setValue(true)
    await w.find('[data-test="replay-scrub"]').setValue('3')
    expect(w.findAll('[data-enemy]')).toHaveLength(0)
    expect(w.find('[data-test="replay-hud"]').text()).toContain('nogalināti 1')
    await w.find('[data-test="replay-speed"]').setValue('8')
    vi.unstubAllGlobals()
  })
  it('plays the whole battle: no wave in the request, current wave, jump to a wave, base fallen', async () => {
    const { flushPromises, mount } = await import('@vue/test-utils')
    const { vi } = await import('vitest')
    const ReplayPanel = (await import('../components/ReplayPanel.vue')).default
    const fetchMock = vi.fn().mockImplementation(async () => new Response(JSON.stringify({
      scenarioId: 'xs', towers: ['c2-1/archer'], result: {}, representativeWaves: [], replay: fullDoc(),
    }), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)
    vi.stubGlobal('requestAnimationFrame', () => 0)
    vi.stubGlobal('cancelAnimationFrame', () => undefined)
    const scenario = {
      id: 'xs', name: 'XS', map: { width: 5, height: 4, obstacles: [], routes: [ROUTE],
        buildableCells: [{ id: 'c2-1', x: 2, y: 1 }] },
      towerTypes: [{ id: 'archer', name: 'Archer', price: 50, range: 2 }],
      budget: 100, maxTowers: 1, targeting: { archer: 'FIRST' as const }, rules: { version: 'r' },
    }
    const towers = [{ optionId: 'c2-1/archer', cellId: 'c2-1', x: 2, y: 1, towerType: 'archer', range: 2 }]
    const w = mount(ReplayPanel, { props: { scenario, towers, request: { scenarioId: 'xs', towers: ['c2-1/archer'] } } })
    expect(w.find('[data-test="replay-jump"]').exists()).toBe(false)
    await w.find('[data-test="replay-load-full"]').trigger('click')
    await flushPromises()
    expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual({ scenarioId: 'xs', towers: ['c2-1/archer'], events: true })
    expect(w.find('[data-test="replay-current-wave"]').text()).toBe('vilnis 1 / 50')
    expect((w.find('[data-test="replay-speed"]').element as HTMLSelectElement).value).toBe('16')   // long battle: faster
    expect(w.findAll('#replay-wave-marks option').map((o) => o.attributes('value'))).toEqual(['0', '10'])
    await w.find('[data-test="replay-jump"]').setValue('2')
    expect((w.find('[data-test="replay-scrub"]').element as HTMLInputElement).value).toBe('10')
    expect(w.find('[data-test="replay-current-wave"]').text()).toBe('vilnis 2 / 50')
    expect(w.find('[data-test="replay-fallen"]').exists()).toBe(false)
    await w.find('[data-test="replay-scrub"]').setValue('17.02')
    expect(w.find('[data-test="replay-fallen"]').text()).toBe('bāze krita 2. vilnī')
    expect(w.find('[data-test="replay-base"]').text()).toContain('bāzes HP 0 / 100')
    // back to a single wave: no wave selector, the request carries the wave
    await w.find('[data-test="replay-load"]').trigger('click')
    await flushPromises()
    expect(JSON.parse(fetchMock.mock.calls[1][1].body).wave).toBe(1)
    expect(w.find('[data-test="replay-jump"]').exists()).toBe(false)
    vi.unstubAllGlobals()
  })
})
