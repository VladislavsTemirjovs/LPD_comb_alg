import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import type { Scenario, SolveSettings } from '../api'
import { buildSolveRequest, scenarioRefOf } from '../api'
import App from '../App.vue'

const json = { schemaVersion: 2, id: 'my-map', name: 'My map', rules: 'r1-0.2', budget: 200, maxTowers: 2,
  map: { width: 6, height: 4, obstacles: [], routes: [{ id: 'r', cells: [0, 1, 2, 3, 4, 5].map((x) => ({ x, y: 1 })) }] } }
const validated: Scenario = {
  id: 'my-map', name: 'My map',
  map: { width: 6, height: 4, obstacles: [], routes: json.map.routes,
    buildableCells: [{ id: 'c0-0', x: 0, y: 0 }, { id: 'c1-0', x: 1, y: 0 }] },
  towerTypes: [{ id: 'archer', name: 'Archer', price: 50, range: 2.5 }],
  budget: 200, maxTowers: 2, targeting: { archer: 'FIRST' }, rules: { version: 'r1-0.2' },
}

const settings: SolveSettings = { scenarioId: '__file__', weights: 'PROFILE_S1_S8', algorithm: 'TABU_SEARCH',
  budget: 200, maxTowers: 2, towerLimits: {}, spentLimitSeconds: 10, unimprovedSpentLimitSeconds: 5,
  fullPairs: false, scenarioJson: json }

afterEach(() => vi.unstubAllGlobals())

function fileOf(text: string, name = 'my-map.json'): File {
  return new File([text], name, { type: 'application/json' })
}

async function choose(w: ReturnType<typeof mount>, file: File) {
  const input = w.find('[data-test=scenario-file]')
  Object.defineProperty(input.element, 'files', { value: [file], configurable: true })
  await input.trigger('change')
  await flushPromises()
}

describe('scenario loaded from a JSON file', () => {
  it('is sent inline instead of a scenario id', () => {
    const body = buildSolveRequest(settings, validated)
    expect(body.scenario).toEqual(json)
    expect('scenarioId' in body).toBe(false)
    expect(scenarioRefOf(body)).toEqual({ scenario: json })
    expect(scenarioRefOf({ scenarioId: 'xs-8x8' })).toEqual({ scenarioId: 'xs-8x8' })
    expect(buildSolveRequest({ ...settings, scenarioId: 'xs-8x8', scenarioJson: undefined }).scenarioId).toBe('xs-8x8')
  })

  it('is validated by the server, listed and selected', async () => {
    const fetchMock = vi.fn((url: string, init?: RequestInit) => {
      const body = url === '/api/scenarios/validate' ? validated
        : url === '/api/info' ? { scoreAnalysis: true, message: null } : []
      if (url === '/api/scenarios/validate') expect(JSON.parse(String(init?.body))).toEqual(json)
      return Promise.resolve(new Response(JSON.stringify(body), { status: 200 }))
    })
    vi.stubGlobal('fetch', fetchMock)
    const w = mount(App)
    await flushPromises()
    await choose(w, fileOf(JSON.stringify(json)))
    expect(w.find('[data-test=file-scenario]').text()).toContain('my-map')
    expect(w.find('[data-test=file-scenario]').text()).toContain('my-map.json')
    expect((w.find('[data-test=scenario]').element as HTMLSelectElement).value).toBe('__file__')
    expect((w.find('[data-test=budget]').element as HTMLInputElement).value).toBe('200')
  })

  it('shows the server validation errors and a JSON syntax error', async () => {
    vi.stubGlobal('fetch', vi.fn((url: string) => Promise.resolve(url === '/api/scenarios/validate'
      ? new Response(JSON.stringify({ error: 'invalid scenario', details: ['route r: cells 2 and 3 are not adjacent'] }),
        { status: 400 })
      : new Response(JSON.stringify(url === '/api/info' ? { scoreAnalysis: true, message: null } : []), { status: 200 }))))
    const w = mount(App)
    await flushPromises()
    await choose(w, fileOf(JSON.stringify(json), 'bad.json'))
    expect(w.text()).toContain('bad.json: invalid scenario')
    expect(w.text()).toContain('not adjacent')
    expect(w.find('[data-test=file-scenario]').exists()).toBe(false)
    await choose(w, fileOf('{not json', 'broken.json'))
    expect(w.text()).toContain('broken.json: nav derīgs JSON')
  })
})
