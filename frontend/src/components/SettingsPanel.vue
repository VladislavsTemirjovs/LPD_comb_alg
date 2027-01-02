<script setup lang="ts">
import { computed } from 'vue'
import type { Scenario, ScenarioSummary, SolveSettings, WeightPreset } from '../api'
import { FILE_SCENARIO, WEIGHT_CHOICES } from '../api'
import { ALGORITHM_LABELS } from '../labels'

const props = defineProps<{
  scenarios: ScenarioSummary[]
  weights: WeightPreset[]
  algorithms: string[]
  scenario: Scenario | null
  running: boolean
  /** a scenario loaded from a JSON file, listed as an extra entry */
  fileScenario?: { scenario: Scenario; fileName: string } | null
}>()
const settings = defineModel<SolveSettings>({ required: true })
const emit = defineEmits<{ start: []; stop: []; scenarioChange: [id: string]; scenarioFile: [file: File] }>()

const preset = computed(() => props.weights.find((w) => w.name === settings.value.weights))
/** Only equal and calibrated weights (U1); a scenario without game rules can use S1 alone. */
const weightChoices = computed(() => props.scenario && !props.scenario.rules
  ? [{ name: 'S1', label: 'tikai S1 (scenārijam nav spēles noteikumu)' }]
  : WEIGHT_CHOICES.filter((c) => props.weights.some((w) => w.name === c.name)))
const usedTypes = computed(() => (props.scenario?.towerTypes ?? [])
  .filter((t) => settings.value.towerLimits[t.id]?.use !== false))
const usesS8 = computed(() => (preset.value?.weights.S8_SYNERGY ?? 0) > 0 || settings.value.weights === 'S8')
const maxTowersLimit = computed(() => props.scenario?.map.buildableCells.length ?? 1)
const limitsValid = computed(
  () =>
    settings.value.spentLimitSeconds >= 1 &&
    settings.value.spentLimitSeconds <= 600 &&
    settings.value.unimprovedSpentLimitSeconds >= 1 &&
    settings.value.unimprovedSpentLimitSeconds <= 600 &&
    usedTypes.value.length > 0,
)

function onScenario(e: Event) {
  emit('scenarioChange', (e.target as HTMLSelectElement).value)
}

function onFile(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  if (file) emit('scenarioFile', file)
  input.value = ''   // choosing the same file again loads it again
}
</script>

<template>
  <form class="panel settings" @submit.prevent="emit('start')">
    <h2>Iestatījumi</h2>

    <label>
      Scenārijs
      <select :value="settings.scenarioId" :disabled="running" data-test="scenario" @change="onScenario">
        <option v-for="s in scenarios" :key="s.id" :value="s.id">
          {{ s.id }} — {{ s.width }}×{{ s.height }}, {{ s.routes }} maršr., {{ s.buildableCells }} šūnas
        </option>
        <option v-if="fileScenario" :value="FILE_SCENARIO" data-test="file-scenario">
          📄 {{ fileScenario.scenario.id }} — {{ fileScenario.scenario.map.width }}×{{ fileScenario.scenario.map.height }},
          {{ fileScenario.scenario.map.routes.length }} maršr., {{ fileScenario.scenario.map.buildableCells.length }} šūnas
          ({{ fileScenario.fileName }})
        </option>
      </select>
    </label>
    <label class="file-load" :class="{ disabled: running }">
      <input type="file" accept=".json,application/json" :disabled="running" data-test="scenario-file"
             @change="onFile" />
      <span>📂 Ielādēt scenāriju (JSON)</span>
    </label>
    <p class="hint">Formāts kā iebūvētajiem scenārijiem (schemaVersion 2): karte, maršruti, šķēršļi, budžets,
      maxTowers, <code>"rules": "r1-0.2"</code>. Serveris failu pārbauda; kļūdas parādās zem iestatījumiem.</p>

    <div class="row">
      <label>
        Budžets
        <input v-model.number="settings.budget" type="number" min="0" max="1000000" step="10" :disabled="running"
               data-test="budget" />
      </label>
      <label>
        Torņu skaits (maxTowers)
        <input v-model.number="settings.maxTowers" type="number" min="1" :max="maxTowersLimit" :disabled="running"
               data-test="maxTowers" />
      </label>
    </div>

    <fieldset v-if="scenario" :disabled="running" data-test="tower-types">
      <legend>Torņi (kurus izmantot un cik daudz)</legend>
      <div v-for="t in scenario.towerTypes.filter((x) => settings.towerLimits[x.id])" :key="t.id"
           class="tower-row">
        <label class="inline">
          <input v-model="settings.towerLimits[t.id].use" type="checkbox" :data-test="`use-${t.id}`" />
          <span class="type">{{ t.name }} <small>({{ t.price }}, r {{ t.range }})</small></span>
        </label>
        <label class="inline max">
          max
          <input v-model.number="settings.towerLimits[t.id].max" type="number" min="0" step="1"
                 :max="settings.maxTowers ?? undefined" placeholder="—" :disabled="!settings.towerLimits[t.id].use"
                 :data-test="`max-${t.id}`" />
        </label>
      </div>
      <p class="hint">Tukšs max = bez sava limita (der kopējais torņu skaits un budžets). Ierobežojums ir hard
        (H4): solveris to nepārkāpj.</p>
      <p v-if="usedTypes.length === 0" class="error" data-test="no-types">Izvēlies vismaz vienu torņa tipu.</p>
    </fieldset>

    <label>
      Svari
      <select v-model="settings.weights" :disabled="running" data-test="weights">
        <option v-for="c in weightChoices" :key="c.name" :value="c.name">{{ c.label }}</option>
      </select>
    </label>
    <p v-if="preset" class="hint">
      {{ Object.entries(preset.weights).map(([k, v]) => `${k.split('_')[0]}·${v}`).join(' + ') }}
      — {{ preset.mode === 'NORMALIZED' ? 'normalizēts N1' : 'neapstrādāts' }}
    </p>

    <label>
      Algoritms (lokālā meklēšana pēc FIRST_FIT)
      <select v-model="settings.algorithm" :disabled="running" data-test="algorithm">
        <option v-for="a in algorithms" :key="a" :value="a">{{ ALGORITHM_LABELS[a] ?? a }}</option>
      </select>
    </label>
    <p v-if="settings.algorithm === 'AUTO'" class="hint" data-test="algorithm-auto-hint">Tabu Search (TS) kartēm līdz
      400 šūnām (20×20), citādi Simulated Annealing (SA).</p>

    <div class="row">
      <label>
        Laika limits, s
        <input v-model.number="settings.spentLimitSeconds" type="number" min="1" max="600" :disabled="running"
               data-test="limit" />
      </label>
      <label>
        Bez uzlabojuma, s
        <input v-model.number="settings.unimprovedSpentLimitSeconds" type="number" min="1" max="600"
               :disabled="running" />
      </label>
    </div>

    <label v-if="usesS8" class="inline">
      <input v-model="settings.fullPairs" type="checkbox" :disabled="running" />
      S8: visi pāri (lēnāk; noklusēti — retinātie kandidāti)
    </label>

    <div class="actions">
      <button type="submit" :disabled="running || !settings.scenarioId || !limitsValid" data-test="start">
        Optimizēt
      </button>
      <button type="button" :disabled="!running" data-test="stop" @click="emit('stop')">Apturēt</button>
    </div>
  </form>
</template>

<style scoped>
.file-load { display: inline-flex; align-items: center; gap: 6px; margin-top: 6px; padding: 6px 10px; cursor: pointer;
  border: 1px dashed #8a94a6; border-radius: 4px; font-size: .875rem; width: fit-content; }
.file-load:hover { background: #f3f5f9; }
.file-load.disabled { opacity: .5; cursor: not-allowed; }
.file-load input { position: absolute; width: 1px; height: 1px; opacity: 0; }
.tower-row { display: flex; gap: 12px; align-items: center; justify-content: space-between; }
.tower-row .max input { width: 64px; }
</style>
