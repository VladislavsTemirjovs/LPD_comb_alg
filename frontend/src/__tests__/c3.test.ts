import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import { reactive } from 'vue'
import { buildSolveRequest, overridesOf, towerLimitsOf, type Scenario, type SolutionReport, type SolveSettings } from '../api'
import SettingsPanel from '../components/SettingsPanel.vue'
import ResultPanel from '../components/ResultPanel.vue'

const scenario: Scenario = {
  id: 'xs-8x8',
  name: 'XS',
  map: { width: 8, height: 8, obstacles: [], routes: [], buildableCells: Array.from({ length: 41 }, (_, i) => ({ id: `c${i}`, x: i, y: 0 })) },
  towerTypes: [
    { id: 'archer', name: 'Archer', price: 50, range: 3 },
    { id: 'cannon', name: 'Cannon', price: 100, range: 2.5 },
  ],
  budget: 300,
  maxTowers: 4,
  targeting: { archer: 'FIRST', cannon: 'FIRST' },
  rules: { version: 'r1-0.2' },
}

const settings = (over: Partial<SolveSettings> = {}): SolveSettings => ({
  scenarioId: 'xs-8x8',
  weights: 'PROFILE_S1_S8',
  algorithm: 'LATE_ACCEPTANCE',
  budget: 300,
  maxTowers: 4,
  towerLimits: { archer: { use: true, max: null }, cannon: { use: true, max: null } },
  spentLimitSeconds: 30,
  unimprovedSpentLimitSeconds: 5,
  fullPairs: false,
  ...over,
})

describe('buildSolveRequest', () => {
  it('sends only the settings that differ from the scenario', () => {
    expect(buildSolveRequest(settings(), scenario)).toEqual({
      scenarioId: 'xs-8x8', weights: 'PROFILE_S1_S8', algorithm: 'LATE_ACCEPTANCE',
      spentLimitSeconds: 30, unimprovedSpentLimitSeconds: 5,
    })
  })

  it('sends budget, tower count, tower limits and full pairs as overrides, never targeting', () => {
    const body = buildSolveRequest(settings({
      budget: 150, maxTowers: 3, fullPairs: true, algorithm: 'TABU_SEARCH',
      towerLimits: { archer: { use: true, max: 2 }, cannon: { use: false, max: 3 } },
    }), scenario)
    expect(body).toMatchObject({ budget: 150, maxTowers: 3, towerLimits: { archer: 2, cannon: 0 }, fullPairs: true,
      algorithm: 'TABU_SEARCH' })
    expect(body).not.toHaveProperty('targeting')
    expect(overridesOf(body)).toEqual({ budget: 150, maxTowers: 3, towerLimits: { archer: 2, cannon: 0 } })
  })

  it('maps the tower choice to API limits: unused = 0, empty max = no limit', () => {
    expect(towerLimitsOf({ a: { use: true, max: null }, b: { use: true, max: '' as unknown as number } })).toBeNull()
    expect(towerLimitsOf({ a: { use: false, max: null }, b: { use: true, max: 1.7 } })).toEqual({ a: 0, b: 1 })
  })
})

describe('SettingsPanel', () => {
  const mountPanel = (running = false) => mount(SettingsPanel, {
    props: {
      modelValue: reactive(settings()),
      scenarios: [{ id: 'xs-8x8', name: 'XS', width: 8, height: 8, routes: 1, buildableCells: 41, towerTypes: 2,
        budget: 300, maxTowers: 4, rules: 'r1-0.2' }],
      weights: [{ name: 'PROFILE_S1_S8', weightsVersion: 'w1', mode: 'NORMALIZED' as const,
        weights: { S1_COVERAGE: 1, S8_SYNERGY: 1 } },
      { name: 'PROFILE_S1_S3', weightsVersion: 'w1', mode: 'NORMALIZED' as const, weights: { S1_COVERAGE: 1 } },
      { name: 'PROFILE_REG', weightsVersion: 'w2', mode: 'NORMALIZED' as const, weights: { S1_COVERAGE: 14 } }],
      algorithms: ['LATE_ACCEPTANCE', 'HILL_CLIMBING', 'TABU_SEARCH', 'SIMULATED_ANNEALING'],
      scenario,
      running,
    },
  })

  it('offers only equal and calibrated weights, a tower choice per type, no targeting, all algorithms', async () => {
    const w = mountPanel()
    expect(w.findAll('[data-test=weights] option').map((o) => o.attributes('value')))
      .toEqual(['PROFILE_S1_S8', 'PROFILE_REG'])
    expect(w.find('[data-test^=targeting]').exists()).toBe(false)
    expect(w.find('[data-test=use-archer]').exists()).toBe(true)
    expect(w.find('[data-test=max-cannon]').exists()).toBe(true)
    await w.find('[data-test=use-cannon]').setValue(false)
    expect((w.find('[data-test=max-cannon]').element as HTMLInputElement).disabled).toBe(true)
    await w.find('[data-test=use-archer]').setValue(false)
    expect(w.find('[data-test=no-types]').exists()).toBe(true)
    expect(w.find('[data-test=start]').attributes('disabled')).toBeDefined()
    expect(w.findAll('[data-test=algorithm] option').map((o) => o.text()))
      .toEqual(['Late Acceptance', 'Hill Climbing', 'Tabu Search', 'Simulated Annealing'])
    expect(w.text()).toContain('S1·1 + S8·1')
  })

  it('emits start on submit and locks the form while a job runs', async () => {
    const idle = mountPanel()
    await idle.find('form').trigger('submit')
    expect(idle.emitted('start')).toHaveLength(1)
    expect(idle.find('[data-test=stop]').attributes('disabled')).toBeDefined()

    const busy = mountPanel(true)
    expect(busy.find('[data-test=start]').attributes('disabled')).toBeDefined()
    expect(busy.find('[data-test=budget]').attributes('disabled')).toBeDefined()
    await busy.find('[data-test=stop]').trigger('click')
    expect(busy.emitted('stop')).toHaveLength(1)
  })
})

describe('ResultPanel', () => {
  const report: SolutionReport = {
    scenarioId: 'xs-8x8', score: '0hard/650143soft', hardScore: 0, softScore: 650143, feasible: true,
    totalPrice: 300, budget: 300, towerCount: 2, maxTowers: 4, precomputeMillis: 10, uniqueRouteCoverage: 20,
    weightMode: 'NORMALIZED', weightPreset: 'PROFILE_S1_S8', weightsVersion: 'w1', normalizationVersion: 'N1',
    criteria: [
      { criterion: 'S1_COVERAGE', weight: 1, raw: 47, bound: 60, normalized: 47 / 60, points: 400000 },
      { criterion: 'S8_SYNERGY', weight: 1, raw: -5000, bound: 90000, normalized: -0.05, points: 250143 },
    ],
    routes: [{ routeId: 'main', covered: 20, size: 23, sharePpm: 869565 }],
    pairs: [{ a: 'c4-2/cannon', b: 'c3-5/cannon', s8Ppm: -5000 }],
    towers: [
      { slotId: 'slot-0', optionId: 'c4-2/cannon', cellId: 'c4-2', x: 4, y: 2, towerType: 'cannon', price: 100,
        range: 2.5, routeCoverage: 12, angleScore: 1, costEfficiency: 1, wave25: 500000, wave50: 250000 },
    ],
  }

  it('lists every criterion with its points and the soft score', () => {
    const w = mount(ResultPanel, { props: { report, simulation: null, simulating: false } })
    const rows = w.findAll('[data-test=criteria] tbody tr')
    expect(rows).toHaveLength(2)
    expect(rows[0].text()).toContain('S1 maršruta pārklājums')
    expect(w.find('[data-test=criteria] tfoot').text()).toContain('650')
    expect(w.text()).toContain('c4-2/cannon + c3-5/cannon')
  })

  it('asks for a battle simulation and shows its outcome', async () => {
    const w = mount(ResultPanel, { props: { report, simulation: null, simulating: false } })
    await w.find('[data-test=simulate]').trigger('click')
    expect(w.emitted('simulate')).toHaveLength(1)
    await w.setProps({
      simulation: {
        scenarioId: 'xs-8x8', towers: ['c4-2/cannon'], replay: null,
        result: { mode: 'FULL_BATTLE', wavesCompleted: 40, baseHp: 100, baseHpRemaining: 0, baseDamageTaken: 100,
          enemiesSpawned: 900, enemiesLeaked: 30, enemiesKilled: 870, survived: false, waves: [] },
        representativeWaves: [{ wave: 25, baseDamage: 0, potentialLeakDamage: 50, killed: 20, enemies: 20,
          preventedFraction: 1, usefulFraction: 0.9, effectiveness: 0.97 }],
      },
    })
    expect(w.find('[data-test=battle]').text()).toContain('40 / 50')
  })
})
