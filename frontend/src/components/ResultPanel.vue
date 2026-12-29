<script setup lang="ts">
import { computed } from 'vue'
import type { LayoutEvaluation, Scenario, SimulationResponse, SolutionReport } from '../api'
import { CRITERION_LABELS, num, pct, ppmPct } from '../labels'
import { weightLabel } from '../api'
import MapView from './MapView.vue'
import ScoreBreakdown from './ScoreBreakdown.vue'
import ReplayPanel from './ReplayPanel.vue'

const props = withDefaults(defineProps<{
  report: SolutionReport | null
  simulation: SimulationResponse | null
  simulating: boolean
  scenario?: Scenario | null
  analysis?: LayoutEvaluation | null
  title?: string
  /** Settings overrides (budget, maxTowers, targeting) used for the simulation, reused by the replay. */
  overrides?: Record<string, unknown>
  /** false where the parent already shows the map (manual placement). */
  showMap?: boolean
}>(), { scenario: null, analysis: null, title: 'Rezultāts', overrides: () => ({}), showMap: true })

/** The /api/simulate body of the simulated layout, for the replay (P1-I3). */
const replayRequest = computed(() => props.simulation
  ? { ...('scenario' in props.overrides ? {} : { scenarioId: props.simulation.scenarioId }),
      towers: props.simulation.towers, ...props.overrides }
  : null)
/** First wave the base did not survive, else the last wave: the most telling wave to watch. */
const replayWave = computed(() => {
  const r = props.simulation?.result
  if (!r) return 1
  return r.survived ? 50 : Math.min(50, r.wavesCompleted + 1)
})

/** Tooltip lines per tower on the map: the precomputed per-tower criterion values. */
const details = computed(() => Object.fromEntries((props.report?.towers ?? []).map((t) => [t.optionId, [
  `cena ${t.price}, ${t.slotId}`,
  `S1 pārklātās ceļa šūnas ${t.routeCoverage}`,
  `E25 ${ppmPct(t.wave25)}, E50 ${ppmPct(t.wave50)}`,
]])))
const emit = defineEmits<{ simulate: [] }>()
</script>

<template>
  <section class="panel result">
    <h2>{{ title }}</h2>
    <p v-if="!report" class="hint">Labākais risinājums parādīsies šeit, tiklīdz solveris to atradīs.</p>
    <template v-else>
      <div class="summary" data-test="summary">
        <div><span>Score</span><strong>{{ report.score }}</strong></div>
        <div><span>Derīgs</span><strong :class="report.feasible ? 'ok' : 'bad'">{{ report.feasible ? 'jā' : 'nē' }}</strong></div>
        <div><span>Cena</span><strong>{{ report.totalPrice }} / {{ report.budget }}</strong></div>
        <div><span>Torņi</span><strong>{{ report.towerCount }} / {{ report.maxTowers }}</strong></div>
        <div><span>Svari</span><strong>{{ report.weightPreset ? weightLabel(report.weightPreset) : report.weightMode }}</strong></div>
      </div>

      <template v-if="showMap && scenario && scenario.id === report.scenarioId">
        <h3>Karte</h3>
        <MapView :scenario="scenario" :towers="report.towers" :details="details" />
      </template>

      <h3>Kauja (neatkarīga simulācija, viļņi 1–50)</h3>
      <button type="button" :disabled="simulating || !report.feasible" data-test="simulate" @click="emit('simulate')">
        {{ simulating ? 'Simulē…' : 'Simulēt kauju' }}
      </button>
      <div v-if="simulation" class="battle" data-test="battle">
        <p>
          <strong>{{ simulation.result.wavesCompleted }} / 50</strong> viļņi nosargāti,
          bāzes HP {{ simulation.result.baseHpRemaining }} / {{ simulation.result.baseHp }},
          nogalināti {{ simulation.result.enemiesKilled }} / {{ simulation.result.enemiesSpawned }},
          izlaisti {{ simulation.result.enemiesLeaked }}.
        </p>
        <table>
          <thead><tr><th>Reprezentatīvais vilnis</th><th>Novērsts</th><th>Lietderīgais dmg</th><th>E</th></tr></thead>
          <tbody>
            <tr v-for="w in simulation.representativeWaves" :key="w.wave">
              <td>{{ w.wave }}</td><td class="n">{{ pct(w.preventedFraction) }}</td>
              <td class="n">{{ pct(w.usefulFraction) }}</td><td class="n">{{ pct(w.effectiveness) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <details v-if="scenario && replayRequest && simulation && scenario.id === simulation.scenarioId" open
               class="section" data-test="replay-section">
        <summary>Kaujas atskaņošana</summary>
        <ReplayPanel :scenario="scenario" :towers="report.towers" :request="replayRequest"
                     :default-wave="replayWave" />
      </details>
      <p v-if="!report.feasible" class="bad" data-test="infeasible">Izkārtojums pārkāpj hard ierobežojumus —
        skat. „Optimizācijas dati” (atvērts).</p>
      <details class="section" data-test="opt-data" :open="!report.feasible">
        <summary>Optimizācijas dati (Timefold): score sadalījums, kritēriji, torņi, maršruti, pāri</summary>
        <h3>Score sadalījums</h3>
        <ScoreBreakdown :criteria="report.criteria" :soft-score="report.softScore"
                        :constraints="analysis?.constraints ?? null" />

        <h3>Kritēriji (tabula)</h3>
        <table data-test="criteria">
          <thead>
            <tr><th>Kritērijs</th><th>Svars</th><th>Vērtība S<sub>c</sub></th><th>Robeža U<sub>c</sub></th>
              <th>S<sub>c</sub>/U<sub>c</sub></th><th>Punkti</th></tr>
          </thead>
          <tbody>
            <tr v-for="c in report.criteria" :key="c.criterion">
              <td>{{ CRITERION_LABELS[c.criterion] ?? c.criterion }}</td>
              <td class="n">{{ c.weight }}</td>
              <td class="n">{{ num(c.raw) }}</td>
              <td class="n">{{ num(c.bound) }}</td>
              <td class="n">{{ pct(c.normalized) }}</td>
              <td class="n">{{ num(c.points) }}</td>
            </tr>
          </tbody>
          <tfoot>
            <tr><td colspan="5">Soft score (punktu summa)</td><td class="n">{{ num(report.softScore) }}</td></tr>
          </tfoot>
        </table>

        <h3>Torņi</h3>
        <table data-test="towers">
          <thead>
            <tr><th>Slots</th><th>Šūna</th><th>Tips</th><th>Cena</th><th>Rādiuss</th><th>S1 pārkl.</th>
              <th>E25</th><th>E50</th></tr>
          </thead>
          <tbody>
            <tr v-for="t in report.towers" :key="t.slotId">
              <td>{{ t.slotId }}</td><td>{{ t.cellId }} ({{ t.x }}, {{ t.y }})</td><td>{{ t.towerType }}</td>
              <td class="n">{{ t.price }}</td><td class="n">{{ t.range }}</td><td class="n">{{ t.routeCoverage }}</td>
              <td class="n">{{ ppmPct(t.wave25) }}</td><td class="n">{{ ppmPct(t.wave50) }}</td>
            </tr>
          </tbody>
        </table>

        <h3>Maršruti</h3>
        <ul class="routes">
          <li v-for="r in report.routes" :key="r.routeId">
            {{ r.routeId }}: {{ r.covered }} / {{ r.size }} šūnas ({{ ppmPct(r.sharePpm) }})
          </li>
        </ul>

        <template v-if="report.pairs.length">
          <h3>Pāru sinerģija (S8)</h3>
          <ul class="pairs">
            <li v-for="p in report.pairs" :key="p.a + p.b" :class="p.s8Ppm >= 0 ? 'ok' : 'bad'">
              {{ p.a }} + {{ p.b }}: {{ p.s8Ppm >= 0 ? '+' : '' }}{{ ppmPct(p.s8Ppm) }}
            </li>
          </ul>
        </template>
      </details>
    </template>
  </section>
</template>

<style scoped>
details.section { margin: 14px 0 0; border: 1px solid #d9dce3; border-radius: 6px; padding: 6px 12px 10px; }
details.section > summary { cursor: pointer; font-weight: 600; padding: 4px 0; }
details.section[open] > summary { margin-bottom: 6px; }
</style>
