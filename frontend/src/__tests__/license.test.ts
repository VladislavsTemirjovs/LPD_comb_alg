import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import type { Scenario } from '../api'
import App from '../App.vue'
import ManualPanel from '../components/ManualPanel.vue'

/** fetch stub answering by URL: /api/info with the given flag, empty catalogs otherwise */
function server(scoreAnalysis: boolean) {
  return vi.fn((url: string) => {
    const body = url === '/api/info'
      ? { scoreAnalysis, message: scoreAnalysis ? null : 'no license' }
      : []
    return Promise.resolve(new Response(JSON.stringify(body), { status: 200 }))
  })
}

const scenario: Scenario = {
  id: 't', name: 'T',
  map: { width: 3, height: 3, obstacles: [], routes: [{ id: 'a', cells: [0, 1, 2].map((x) => ({ x, y: 1 })) }],
    buildableCells: [{ id: 'c0-0', x: 0, y: 0 }] },
  towerTypes: [{ id: 'archer', name: 'Archer', price: 50, range: 1.5 }],
  budget: 100, maxTowers: 1, targeting: { archer: 'FIRST' }, rules: { version: 'r1-0.2' },
}

afterEach(() => vi.unstubAllGlobals())

describe('missing Timefold license', () => {
  it('shows a warning when the server reports no score analysis', async () => {
    vi.stubGlobal('fetch', server(false))
    const w = mount(App)
    await flushPromises()
    const warning = w.find('[data-test=license-warning]')
    expect(warning.exists()).toBe(true)
    expect(warning.text()).toContain('licence nav pievienota')
    expect(warning.text()).toContain('TIMEFOLD_LICENSE_PATH')
  })

  it('shows no warning with a license', async () => {
    vi.stubGlobal('fetch', server(true))
    const w = mount(App)
    await flushPromises()
    expect(w.find('[data-test=license-warning]').exists()).toBe(false)
  })

  it('disables manual evaluation without score analysis and explains why', async () => {
    const w = mount(ManualPanel, { props: { scenario, request: { scenarioId: 't' }, best: null, scoreAnalysis: false } })
    await w.find('[data-cell=c0-0]').trigger('click')
    const button = w.find('[data-test=evaluate]')
    expect(button.attributes('disabled')).toBeDefined()
    expect(button.attributes('title')).toContain('licenci')
  })
})
