import { describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import type { Scenario } from '../api'
import { coverageCount, covers, routeShares, typeColor } from '../geometry'
import MapView from '../components/MapView.vue'
import ScoreBreakdown from '../components/ScoreBreakdown.vue'
import ManualPanel from '../components/ManualPanel.vue'

// 6×4 map: route along y = 1 from x = 0 to x = 5, a second route along x = 3 joining it; one obstacle.
const scenario: Scenario = {
  id: 't', name: 'T',
  map: {
    width: 6, height: 4,
    obstacles: [{ x: 0, y: 3 }],
    routes: [
      { id: 'a', cells: [0, 1, 2, 3, 4, 5].map((x) => ({ x, y: 1 })) },
      { id: 'b', cells: [{ x: 3, y: 3 }, { x: 3, y: 2 }, { x: 3, y: 1 }, { x: 4, y: 1 }, { x: 5, y: 1 }] },
    ],
    buildableCells: [
      { id: 'c0-0', x: 0, y: 0 }, { id: 'c1-0', x: 1, y: 0 }, { id: 'c5-3', x: 5, y: 3 }, { id: 'c1-2', x: 1, y: 2 },
    ],
  },
  towerTypes: [
    { id: 'archer', name: 'Archer', price: 50, range: 1.5 },
    { id: 'cannon', name: 'Cannon', price: 100, range: 1 },
  ],
  budget: 120, maxTowers: 2, targeting: { archer: 'FIRST', cannon: 'FIRST' }, rules: { version: 'r1-0.2' },
}
const archer = { optionId: 'c1-0/archer', cellId: 'c1-0', x: 1, y: 0, towerType: 'archer', range: 1.5 }

describe('geometry (same rule as the backend RouteCoverage.covers)', () => {
  it('is inclusive at the range and uses cell centres', () => {
    expect(covers({ x: 0, y: 0 }, 1, { x: 1, y: 0 })).toBe(true)
    expect(covers({ x: 0, y: 0 }, 1, { x: 1, y: 1 })).toBe(false)
    expect(covers({ x: 0, y: 0 }, Math.sqrt(2), { x: 1, y: 1 })).toBe(true)   // exactly on the circle
    expect(covers({ x: 0, y: 0 }, Math.sqrt(5), { x: 2, y: 1 })).toBe(true)
  })

  it('counts each shared route cell once and gives per-route shares', () => {
    const count = coverageCount(scenario.map.routes, [archer])
    expect(count.size).toBe(8)   // 6 cells of a + (3,3), (3,2); (3,1), (4,1), (5,1) are shared
    expect([...count.entries()].filter(([, n]) => n > 0).map(([k]) => k)).toEqual(['0,1', '1,1', '2,1'])
    expect(routeShares(scenario.map.routes, [archer])).toEqual([
      { routeId: 'a', covered: 3, size: 6 }, { routeId: 'b', covered: 0, size: 5 }])
  })

  it('colours follow the tower type order, not the rank on the map', () => {
    expect(typeColor(['archer', 'cannon'], 'cannon')).toBe('var(--series-2)')
    expect(typeColor(['archer', 'cannon'], 'laser')).toBe('var(--text-secondary)')
  })
})

describe('MapView', () => {
  it('draws obstacles, route coverage, bases, towers with letters and a legend', () => {
    const w = mount(MapView, { props: { scenario, towers: [archer] } })
    expect(w.findAll('.obstacle')).toHaveLength(1)
    expect(w.findAll('[data-covered]')).toHaveLength(8)
    expect(w.findAll('[data-covered="1"]')).toHaveLength(3)
    expect(w.findAll('.base')).toHaveLength(2)
    expect(w.find('[data-tower="c1-0/archer"] text').text()).toBe('A')
    expect(w.findAll('circle.range')).toHaveLength(1)
    expect(w.find('[data-test=legend]').text()).toContain('Cannon (100, r 1)')
  })

  it('shows a tooltip on hover and hides ranges on request', async () => {
    const w = mount(MapView, { props: { scenario, towers: [archer], details: { 'c1-0/archer': ['E25 50 %'] } } })
    await w.find('[data-tower="c1-0/archer"]').trigger('mouseenter')
    expect(w.find('[data-test=tooltip]').text()).toContain('E25 50 %')
    await w.find('[data-tower="c1-0/archer"]').trigger('mouseleave')
    await w.find('[data-test=ranges]').setValue(false)
    expect(w.find('circle.range').exists()).toBe(false)
  })

  it('emits cell clicks only when editable', async () => {
    const ro = mount(MapView, { props: { scenario, towers: [] } })
    await ro.find('[data-cell=c0-0]').trigger('click')
    expect(ro.emitted('cellClick')).toBeUndefined()
    const ed = mount(MapView, { props: { scenario, towers: [], editable: true } })
    await ed.find('[data-cell=c0-0]').trigger('click')
    expect(ed.emitted('cellClick')?.[0]).toEqual([{ id: 'c0-0', x: 0, y: 0 }])
  })
})

describe('ScoreBreakdown', () => {
  const criteria = [
    { criterion: 'S1_COVERAGE', weight: 1, raw: 47, bound: 60, normalized: 0.78, points: 600 },
    { criterion: 'S8_SYNERGY', weight: 1, raw: -10, bound: 100, normalized: -0.1, points: -200 },
  ]

  it('puts a negative contribution left of the zero line', () => {
    const w = mount(ScoreBreakdown, { props: { criteria, softScore: 400, constraints: null } })
    const zero = parseFloat((w.find('.zero').element as HTMLElement).style.left)
    expect(zero).toBeCloseTo(25)   // span −200…600
    const bars = w.findAll('.bar')
    expect(parseFloat((bars[0].element as HTMLElement).style.left)).toBeCloseTo(25)
    expect(parseFloat((bars[0].element as HTMLElement).style.width)).toBeCloseTo(75)
    expect(parseFloat((bars[1].element as HTMLElement).style.left)).toBeCloseTo(0)
    expect(bars[1].classes()).toContain('neg')
  })

  it('lists hard violations first with their matches', async () => {
    const w = mount(ScoreBreakdown, { props: { criteria, softScore: 400, constraints: [
      { constraint: 'Route coverage (S1)', hard: 0, soft: 600, matchCount: 2, matches: [] },
      { constraint: 'Budget', hard: -50, soft: 0, matchCount: 1, matches: [{ score: '-50hard/0soft', facts: [] }] },
    ] } })
    expect(w.find('[data-test=hard]').text()).toContain('Budget (1×, -50 hard)')
    expect(w.findAll('[data-test=constraints] tbody tr')[0].text()).toContain('Budget')
    await w.find('button.link').trigger('click')
    expect(w.find('.matches').text()).toContain('(viss izkārtojums)')
  })
})

describe('ManualPanel', () => {
  it('cycles a cell through the tower types and evaluates the layout with the form settings', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({
      report: { scenarioId: 't', score: '0hard/1soft', hardScore: 0, softScore: 1, feasible: true, totalPrice: 100,
        budget: 120, towerCount: 1, maxTowers: 2, precomputeMillis: 0, uniqueRouteCoverage: 1, weightMode: 'RAW',
        weightPreset: null, weightsVersion: null, normalizationVersion: null,
        criteria: [{ criterion: 'S1_COVERAGE', weight: 1, raw: 1, bound: null, normalized: null, points: 1 }],
        routes: [], pairs: [], towers: [] },
      constraints: [] }), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)
    const w = mount(ManualPanel, { props: { scenario, request: { scenarioId: 't', weights: 'S1', budget: 120 },
      best: null } })
    const cell = () => w.find('[data-cell=c0-0]')
    await cell().trigger('click')
    expect(w.find('[data-tower="c0-0/archer"]').exists()).toBe(true)
    await cell().trigger('click')
    expect(w.find('[data-tower="c0-0/cannon"]').exists()).toBe(true)
    expect(w.find('[data-test=manual-status]').text()).toContain('cena 100 / 120')
    await w.find('[data-test=evaluate]').trigger('click')
    await flushPromises()
    expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual(
      { scenarioId: 't', weights: 'S1', budget: 120, towers: ['c0-0/cannon'] })
    expect(w.text()).toContain('Manuālā izkārtojuma novērtējums')
    // clicking the tower again removes it (cannon is the last type)
    await w.find('[data-tower="c0-0/cannon"]').trigger('click')
    expect(w.find('[data-tower]').exists()).toBe(false)
    vi.unstubAllGlobals()
  })

  it('copies the layout as an entry of the P1-I2 manual layouts file', async () => {
    const w = mount(ManualPanel, { props: { scenario, request: { scenarioId: 't', weights: 'S1', budget: 120,
      towerLimits: { cannon: 0 } }, best: null } })
    expect((w.find('[data-test=copy-layout]').element as HTMLButtonElement).disabled).toBe(true)
    await w.find('[data-cell=c0-0]').trigger('click')
    await w.find('[data-test=copy-layout]').trigger('click')
    await flushPromises()
    const entry = JSON.parse(w.find('[data-test=copied] code').text())
    expect(entry).toEqual({ scenario: 't', author: '', towers: ['c0-0/archer'], budget: 120,
      towerLimits: { cannon: 0 } })
    // a second click puts a cannon there: above its limit 0, shown before evaluating
    await w.find('[data-tower="c0-0/archer"]').trigger('click')
    expect(w.find('[data-test=manual-status]').text()).toContain('torņu limiti: cannon 1 / 0')
  })
})
