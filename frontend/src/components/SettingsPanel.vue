<script setup lang="ts">
import { computed } from 'vue'
import type { Scenario, ScenarioSummary, SolveSettings, WeightPreset } from '../api'
import { TARGET_PRIORITIES } from '../api'
import { ALGORITHM_LABELS, PRIORITY_LABELS } from '../labels'

const props = defineProps<{
  scenarios: ScenarioSummary[]
  weights: WeightPreset[]
  algorithms: string[]
  scenario: Scenario | null
  running: boolean
}>()
const settings = defineModel<SolveSettings>({ required: true })
const emit = defineEmits<{ start: []; stop: []; scenarioChange: [id: string] }>()

const preset = computed(() => props.weights.find((w) => w.name === settings.value.weights))
const usesS8 = computed(() => (preset.value?.weights.S8_SYNERGY ?? 0) > 0 || settings.value.weights === 'S8')
const maxTowersLimit = computed(() => props.scenario?.map.buildableCells.length ?? 1)
const limitsValid = computed(
  () =>
    settings.value.spentLimitSeconds >= 1 &&
    settings.value.spentLimitSeconds <= 600 &&
    settings.value.unimprovedSpentLimitSeconds >= 1 &&
    settings.value.unimprovedSpentLimitSeconds <= 600,
)

function onScenario(e: Event) {
  emit('scenarioChange', (e.target as HTMLSelectElement).value)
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
      </select>
    </label>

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

    <fieldset v-if="scenario" :disabled="running">
      <legend>Mērķēšana (lietotāja izvēle, netiek optimizēta)</legend>
      <label v-for="t in scenario.towerTypes" :key="t.id" class="inline">
        <span class="type">{{ t.name }} <small>({{ t.price }}, r {{ t.range }})</small></span>
        <select v-model="settings.targeting[t.id]" :data-test="`targeting-${t.id}`">
          <option v-for="p in TARGET_PRIORITIES" :key="p" :value="p">{{ PRIORITY_LABELS[p] }}</option>
        </select>
      </label>
    </fieldset>

    <label>
      Svaru profils
      <select v-model="settings.weights" :disabled="running" data-test="weights">
        <option v-for="w in weights" :key="w.name" :value="w.name">{{ w.name }} ({{ w.weightsVersion }})</option>
        <option v-for="c in ['S1', 'S2', 'S3', 'S4', 'S5', 'S6', 'S7', 'S8']" :key="c" :value="c">
          tikai {{ c }} (neapstrādāts)
        </option>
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
