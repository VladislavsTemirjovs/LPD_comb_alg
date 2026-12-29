<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { BuildableCell, LayoutEvaluation, Scenario, SimulationResponse, SolutionReport } from '../api'
import { api, scenarioRefOf } from '../api'
import type { PlacedTower } from '../geometry'
import MapView from './MapView.vue'
import ResultPanel from './ResultPanel.vue'

const props = withDefaults(defineProps<{
  scenario: Scenario | null
  /** weights / budget / maxTowers / towerLimits of the settings form, so the manual layout is scored the same way */
  request: Record<string, unknown>
  /** the optimizer's best layout, to start editing from */
  best: SolutionReport | null
  /** false without a Timefold Enterprise license: evaluation (score analysis) is unavailable */
  scoreAnalysis?: boolean
}>(), { scoreAnalysis: true })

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
/** U1: tower types placed above their limit in the form (type → "count / max"). */
const overLimits = computed(() => {
  const limits = (props.request.towerLimits ?? {}) as Record<string, number>
  const count: Record<string, number> = {}
  for (const t of towers.value) count[t.towerType] = (count[t.towerType] ?? 0) + 1
  return Object.entries(count).filter(([type, n]) => type in limits && n > limits[type])
    .map(([type, n]) => `${type} ${n} / ${limits[type]}`)
})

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

/** P1-I2: the layout as one entry of benchmarks/p1/manual-layouts.json (schema td-manual/1). */
const copied = ref<string | null>(null)
function manualEntry(): string {
  const { budget, maxTowers, towerLimits } = props.request
  const scenarioId = props.request.scenarioId ?? props.scenario?.id
  const entry: Record<string, unknown> = { scenario: scenarioId, author: '', towers: towers.value.map((t) => t.optionId) }
  if (budget != null) entry.budget = budget
  if (maxTowers != null) entry.maxTowers = maxTowers
  if (towerLimits) entry.towerLimits = towerLimits
  return JSON.stringify(entry)
}
async function copyLayout() {
  copied.value = manualEntry()
  try {
    await navigator.clipboard?.writeText(copied.value)
  } catch {
    // clipboard not allowed (e.g. plain http): the text stays visible below to copy by hand
  }
}

function body(): Record<string, unknown> {
  const { weights, budget, maxTowers, towerLimits } = props.request
  return { ...scenarioRefOf(props.request), weights, budget, maxTowers, towerLimits,
    towers: towers.value.map((t) => t.optionId) }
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

/** budget / maxTowers / towerLimits of the form, as for /api/simulate (replay of the manual layout). */
const manualOverrides = computed(() => {
  const { budget, maxTowers, towerLimits } = props.request
  // a scenario loaded from a file travels with the replay request (scenarioId would name a built-in one)
  return { ...(props.request.scenario != null ? { scenario: props.request.scenario } : {}), budget, maxTowers, towerLimits }
})

async function simulate() {
  simulating.value = true
  error.value = null
  try {
    const { budget, maxTowers, towerLimits } = props.request
    simulation.value = await api.simulate({ ...scenarioRefOf(props.request), budget, maxTowers, towerLimits,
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
        <span v-if="towers.length > maxTowers || price > budget || overLimits.length" class="bad"> — pārsniegts
          ierobežojums<template v-if="overLimits.length"> (torņu limiti: {{ overLimits.join(', ') }})</template>
          (novērtējums parādīs hard pārkāpumus)</span>
      </p>
      <div class="actions">
        <button type="button" :disabled="busy || towers.length > maxTowers || !scoreAnalysis"
                :title="!scoreAnalysis ? 'Vajag Timefold Enterprise licenci (score analīze)' : undefined"
                data-test="evaluate" @click="evaluate">
          {{ busy ? 'Novērtē…' : 'Novērtēt' }}</button>
        <button type="button" :disabled="!best || best.scenarioId !== scenario.id" @click="fromBest">
          Ņemt optimizētāja risinājumu</button>
        <button type="button" :disabled="towers.length === 0" @click="layout = {}; evaluation = null">Notīrīt</button>
        <button type="button" :disabled="towers.length === 0" data-test="copy-layout" @click="copyLayout">
          Kopēt izkārtojumu</button>
      </div>
      <p v-if="copied" class="hint" data-test="copied">Ieraksts failam benchmarks/p1/manual-layouts.json (P1-I2
        salīdzinājumam ar Timefold); ieraksti autoru: <code>{{ copied }}</code></p>
      <p v-if="error" class="error" data-test="manual-error">{{ error }}</p>
    </template>
  </section>
  <ResultPanel v-if="evaluation" title="Manuālā izkārtojuma novērtējums" :report="evaluation.report"
               :analysis="evaluation" :simulation="simulation" :simulating="simulating" :scenario="scenario"
               :show-map="false" :overrides="manualOverrides" @simulate="simulate" />
</template>
