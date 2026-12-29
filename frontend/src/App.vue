<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import {
  ApiError, FINAL_PHASES, api, buildSolveRequest, overridesOf, scenarioRefOf, FILE_SCENARIO,
  type JobStatus, type LayoutEvaluation, type Scenario, type ScenarioSummary, type SimulationResponse, type SolutionReport,
  type SolveSettings, type WeightPreset,
} from './api'
import SettingsPanel from './components/SettingsPanel.vue'
import JobPanel from './components/JobPanel.vue'
import ResultPanel from './components/ResultPanel.vue'
import ManualPanel from './components/ManualPanel.vue'

/** Polling interval of the job status (C1 contract: polling, no SSE in P0). */
const POLL_MS = 700

const scenarios = ref<ScenarioSummary[]>([])
const weights = ref<WeightPreset[]>([])
const algorithms = ref<string[]>([])
const scenario = ref<Scenario | null>(null)
/** A scenario loaded from a JSON file: shown in the list as an extra entry until another file replaces it. */
const fileScenario = ref<{ json: unknown; scenario: Scenario; fileName: string } | null>(null)
const settings = ref<SolveSettings>({
  scenarioId: '',
  weights: 'PROFILE_S1_S8',
  algorithm: 'LATE_ACCEPTANCE',
  budget: null,
  maxTowers: null,
  towerLimits: {},
  spentLimitSeconds: 30,
  unimprovedSpentLimitSeconds: 5,
  fullPairs: false,
})
const job = ref<JobStatus | null>(null)
const report = ref<SolutionReport | null>(null)
const simulation = ref<SimulationResponse | null>(null)
const analysis = ref<LayoutEvaluation | null>(null)
/** false when the server has no valid Timefold Enterprise license (score analysis unavailable) */
const scoreAnalysis = ref(true)
const tab = ref<'optimize' | 'manual'>('optimize')
/** The current form as request fields, for scoring a manual layout the same way as a job. */
const formRequest = computed(() => buildSolveRequest(settings.value, scenario.value))
const simulating = ref(false)
const error = ref<string | null>(null)
const errorDetails = ref<string[]>([])
let lastRequest: Record<string, unknown> = {}
/** Overrides of the job whose result is shown, for the replay of its simulation. */
const simOverrides = ref<Record<string, unknown>>({})
let timer: ReturnType<typeof setTimeout> | undefined
let seenUpdates = -1

const running = computed(() => job.value != null && !FINAL_PHASES.includes(job.value.phase))

function showError(e: unknown) {
  error.value = e instanceof Error ? e.message : String(e)
  errorDetails.value = e instanceof ApiError ? e.details : []
}

/** The form defaults of a scenario (its budget, tower count, all tower types allowed). */
function applyScenario(s: Scenario | null, id: string, json?: unknown) {
  scenario.value = s
  settings.value = {
    ...settings.value,
    scenarioId: id,
    scenarioJson: json,
    budget: s?.budget ?? null,
    maxTowers: s?.maxTowers ?? null,
    towerLimits: Object.fromEntries((s?.towerTypes ?? []).map((t) => [t.id, { use: true, max: null }])),
  }
  if (!s?.rules && settings.value.weights !== 'S1') settings.value.weights = 'S1'
}

async function selectScenario(id: string) {
  if (id === FILE_SCENARIO) {
    if (fileScenario.value) applyScenario(fileScenario.value.scenario, FILE_SCENARIO, fileScenario.value.json)
    return
  }
  try {
    applyScenario(await api.scenario(id), id)
  } catch (e) {
    showError(e)
  }
}

/** Reads a scenario JSON file, lets the server validate it and selects it; errors are shown in the job panel. */
async function loadScenarioFile(file: File) {
  error.value = null
  errorDetails.value = []
  let json: unknown
  try {
    json = JSON.parse(await file.text())
  } catch (e) {
    showError(new Error(`${file.name}: nav derīgs JSON (${e instanceof Error ? e.message : e})`))
    return
  }
  try {
    const s = await api.validateScenario(json)
    if (!s) return
    fileScenario.value = { json, scenario: s, fileName: file.name }
    applyScenario(s, FILE_SCENARIO, json)
  } catch (e) {
    showError(e instanceof ApiError ? new ApiError(e.status, `${file.name}: ${e.message}`, e.details) : e)
  }
}

async function start() {
  error.value = null
  errorDetails.value = []
  report.value = null
  simulation.value = null
  analysis.value = null
  seenUpdates = -1
  try {
    lastRequest = buildSolveRequest(settings.value, scenario.value)
    job.value = await api.startJob(lastRequest)
    schedulePoll()
  } catch (e) {
    showError(e)
  }
}

async function stop() {
  if (!job.value) return
  try {
    job.value = await api.stopJob(job.value.jobId)
  } catch (e) {
    showError(e)
  }
}

function schedulePoll() {
  clearTimeout(timer)
  timer = setTimeout(poll, POLL_MS)
}

async function poll() {
  const current = job.value
  if (!current) return
  try {
    const status = await api.job(current.jobId)
    if (!status || job.value?.jobId !== current.jobId) return
    job.value = status
    const done = FINAL_PHASES.includes(status.phase)
    if (status.bestUpdates !== seenUpdates || done) {
      seenUpdates = status.bestUpdates
      report.value = (await api.solution(status.jobId)) ?? report.value
    }
    if (done && status.bestScore != null && scoreAnalysis.value) analysis.value = await api.analysis(status.jobId)
    if (!done) schedulePoll()
  } catch (e) {
    showError(e)
    schedulePoll()
  }
}

async function simulate() {
  if (!report.value) return
  simulating.value = true
  try {
    // a scenario loaded from a file travels with the request (and with the replay of this simulation)
    simOverrides.value = { ...overridesOf(lastRequest), ...('scenario' in lastRequest ? scenarioRefOf(lastRequest) : {}) }
    simulation.value = await api.simulate({
      ...('scenario' in simOverrides.value ? {} : { scenarioId: report.value.scenarioId }),
      ...simOverrides.value,
      towers: report.value.towers.map((t) => t.optionId),
    })
  } catch (e) {
    showError(e)
  } finally {
    simulating.value = false
  }
}

onMounted(async () => {
  api.info().then((i) => { if (i) scoreAnalysis.value = i.scoreAnalysis }).catch(() => {})
  try {
    const [s, w, a] = await Promise.all([api.scenarios(), api.weights(), api.algorithms()])
    scenarios.value = s
    weights.value = w
    algorithms.value = a
    if (s.length > 0) await selectScenario(s[0].id)
  } catch (e) {
    showError(e)
  }
})
onUnmounted(() => clearTimeout(timer))
</script>

<template>
  <header>
    <h1>Tower Defense — torņu izvietojuma optimizācija</h1>
    <p>Statisks izvietojums pirms 1. viļņa · Timefold Solver · neatkarīga kaujas simulācija</p>
  </header>
  <div v-if="!scoreAnalysis" class="license-warning" role="alert" data-test="license-warning">
    <strong>⚠ Timefold Enterprise licence nav pievienota vai nav derīga.</strong>
    Optimizācija, kaujas simulācija un atskaņošana strādā, bet score skaidrojums nav pieejams: manuālā izkārtojuma
    novērtēšana (un tā kauja) un Timefold ierobežojumu analīze. Pievienojiet licenci, palaižot serveri vai konteineru
    (<code>TIMEFOLD_LICENSE_PATH</code> vai <code>TIMEFOLD_LICENSE</code>, skat. README).
  </div>
  <main>
    <div class="left">
      <SettingsPanel v-model="settings" :scenarios="scenarios" :weights="weights" :algorithms="algorithms"
                     :scenario="scenario" :running="running" :file-scenario="fileScenario" @start="start" @stop="stop"
                     @scenario-change="selectScenario" @scenario-file="loadScenarioFile" />
      <JobPanel :job="job" :error="error" :error-details="errorDetails" />
    </div>
    <div class="right">
      <nav class="tabs" role="tablist">
        <button type="button" role="tab" :aria-selected="tab === 'optimize'" :class="{ on: tab === 'optimize' }"
                data-test="tab-optimize" @click="tab = 'optimize'">Optimizācija</button>
        <button type="button" role="tab" :aria-selected="tab === 'manual'" :class="{ on: tab === 'manual' }"
                data-test="tab-manual" @click="tab = 'manual'">Manuāla izvietošana</button>
      </nav>
      <ResultPanel v-if="tab === 'optimize'" :report="report" :simulation="simulation" :simulating="simulating"
                   :scenario="scenario" :analysis="analysis" :overrides="simOverrides" @simulate="simulate" />
      <ManualPanel v-else :scenario="scenario" :request="formRequest" :best="report" :score-analysis="scoreAnalysis" />
    </div>
  </main>
</template>
