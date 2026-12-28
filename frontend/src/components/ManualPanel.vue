<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { BuildableCell, LayoutEvaluation, Scenario, SimulationResponse, SolutionReport } from '../api'
import { api } from '../api'
import type { PlacedTower } from '../geometry'
import MapView from './MapView.vue'
import ResultPanel from './ResultPanel.vue'

const props = defineProps<{
  scenario: Scenario | null
  /** weights / budget / maxTowers / targeting of the settings form, so the manual layout is scored the same way */
  request: Record<string, unknown>
  /** the optimizer's best layout, to start editing from */
  best: SolutionReport | null
}>()

/** cell id → tower type id */
const layout = ref<Record<string, string>>({})
const evaluation = ref<LayoutEvaluation | null>(null)
const simulation = ref<SimulationResponse | null>(null)
const busy = ref(false)
const simulating = ref(false)
const error = ref<string | null>(null)

watch(() => props.scenario?.id, () => {
  layout.value = {}
  evaluation.value = null
  simulation.value = null
})

const towers = computed<PlacedTower[]>(() => {
  const s = props.scenario
  if (!s) return []
  const cells = new Map(s.map.buildableCells.map((b) => [b.id, b]))
  return Object.entries(layout.value).flatMap(([cellId, type]) => {
    const cell = cells.get(cellId)
    const tt = s.towerTypes.find((t) => t.id === type)
    return cell && tt ? [{ optionId: `${cellId}/${type}`, cellId, x: cell.x, y: cell.y, towerType: type, range: tt.range }] : []
  })
})
const price = computed(() => towers.value.reduce(
  (sum, t) => sum + (props.scenario?.towerTypes.find((x) => x.id === t.towerType)?.price ?? 0), 0))
const budget = computed(() => (props.request.budget as number | undefined) ?? props.scenario?.budget ?? 0)
const maxTowers = computed(() => (props.request.maxTowers as number | undefined) ?? props.scenario?.maxTowers ?? 0)

/** Cycles the cell: empty → first type → … → last type → empty. */
function cycle(cell: BuildableCell) {
  const types = props.scenario?.towerTypes.map((t) => t.id) ?? []
  const current = layout.value[cell.id]
  const next = current == null ? types[0] : types[types.indexOf(current) + 1]
  const copy = { ...layout.value }
  if (next == null) delete copy[cell.id]
  else copy[cell.id] = next
  layout.value = copy
  evaluation.value = null
  simulation.value = null
}

function fromBest() {
  if (!props.best) return
  layout.value = Object.fromEntries(props.best.towers.map((t) => [t.cellId, t.towerType]))
  evaluation.value = null
  simulation.value = null
}

function body(): Record<string, unknown> {
  const { scenarioId, weights, budget, maxTowers, targeting } = props.request
  return { scenarioId, weights, budget, maxTowers, targeting, towers: towers.value.map((t) => t.optionId) }
}

async function evaluate() {
  busy.value = true
  error.value = null
  try {
    evaluation.value = await api.evaluate(body())
    simulation.value = null
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    busy.value = false
  }
}

async function simulate() {
  simulating.value = true
  error.value = null
  try {
    const { scenarioId, budget, maxTowers, targeting } = props.request
    simulation.value = await api.simulate({ scenarioId, budget, maxTowers, targeting,
      towers: towers.value.map((t) => t.optionId) })
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    simulating.value = false
  }
}
</script>

<template>
  <section class="panel manual">
    <h2>Manuāla izvietošana</h2>
    <p v-if="!scenario" class="hint">Izvēlies scenāriju.</p>
    <template v-else>
      <MapView :scenario="scenario" :towers="towers" editable @cell-click="cycle" />
      <p class="status" data-test="manual-status">
        {{ towers.length }} / {{ maxTowers }} torņi, cena {{ price }} / {{ budget }}
        <span v-if="towers.length > maxTowers || price > budget" class="bad"> — pārsniegts ierobežojums
          (novērtējums parādīs hard pārkāpumus)</span>
      </p>
      <div class="actions">
        <button type="button" :disabled="busy || towers.length > maxTowers" data-test="evaluate" @click="evaluate">
          {{ busy ? 'Novērtē…' : 'Novērtēt' }}</button>
        <button type="button" :disabled="!best || best.scenarioId !== scenario.id" @click="fromBest">
          Ņemt optimizētāja risinājumu</button>
        <button type="button" :disabled="towers.length === 0" @click="layout = {}; evaluation = null">Notīrīt</button>
      </div>
      <p v-if="error" class="error" data-test="manual-error">{{ error }}</p>
    </template>
  </section>
  <ResultPanel v-if="evaluation" title="Manuālā izkārtojuma novērtējums" :report="evaluation.report"
               :analysis="evaluation" :simulation="simulation" :simulating="simulating" @simulate="simulate" />
</template>
