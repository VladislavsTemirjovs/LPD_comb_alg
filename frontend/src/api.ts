// Typed client of the backend REST API (C1 jobs, C2 catalog/evaluate/simulate, C3 settings).
// Shapes mirror the Java records in backend/src/main/java/lv/towerdefense/api.

export type TargetPriority = 'FIRST' | 'LAST' | 'STRONGEST' | 'WEAKEST'
export const TARGET_PRIORITIES: TargetPriority[] = ['FIRST', 'LAST', 'STRONGEST', 'WEAKEST']

export interface ScenarioSummary {
  id: string
  name: string
  width: number
  height: number
  routes: number
  buildableCells: number
  towerTypes: number
  budget: number
  maxTowers: number
  rules: string | null
}

export interface Position { x: number; y: number }
export interface Route { id: string; cells: Position[] }
export interface BuildableCell { id: string; x: number; y: number }
export interface TowerType { id: string; name: string; price: number; range: number }

export interface Scenario {
  id: string
  name: string
  map: { width: number; height: number; obstacles: Position[]; routes: Route[]; buildableCells: BuildableCell[] }
  towerTypes: TowerType[]
  budget: number
  maxTowers: number
  targeting: Record<string, TargetPriority>
  rules: { version: string } | null
}

export interface WeightPreset {
  name: string
  weightsVersion: string
  mode: 'RAW' | 'NORMALIZED'
  weights: Record<string, number>
}

export type JobPhase = 'QUEUED' | 'PREPARING' | 'SOLVING' | 'DONE' | 'STOPPED' | 'FAILED'
export const FINAL_PHASES: JobPhase[] = ['DONE', 'STOPPED', 'FAILED']

export interface JobStatus {
  jobId: string
  scenarioId: string
  weights: string
  algorithm: string
  budget: number
  maxTowers: number
  phase: JobPhase
  solverStatus: string
  bestScore: string | null
  feasible: boolean | null
  bestUpdates: number
  createdAt: string
  endedAt: string | null
  prepareMillis: number
  solvingMillis: number
  moveEvaluationCount: number
  moveEvaluationSpeed: number
  spentLimitSeconds: number
  unimprovedSpentLimitSeconds: number
  error: string | null
}

export interface CriterionScore {
  criterion: string
  weight: number
  raw: number
  bound: number | null
  normalized: number | null
  points: number
}

export interface RouteCoverage { routeId: string; covered: number; size: number; sharePpm: number }
export interface PairSynergy { a: string; b: string; s8Ppm: number }

export interface ReportTower {
  slotId: string
  optionId: string
  cellId: string
  x: number
  y: number
  towerType: string
  price: number
  range: number
  routeCoverage: number
  angleScore: number
  costEfficiency: number
  wave25: number
  wave50: number
}

export interface SolutionReport {
  scenarioId: string
  score: string | null
  hardScore: number
  softScore: number
  feasible: boolean
  totalPrice: number
  budget: number
  towerCount: number
  maxTowers: number
  precomputeMillis: number
  uniqueRouteCoverage: number
  weightMode: string
  weightPreset: string | null
  weightsVersion: string | null
  normalizationVersion: string | null
  criteria: CriterionScore[]
  routes: RouteCoverage[]
  pairs: PairSynergy[]
  towers: ReportTower[]
}

export interface MatchScore { score: string; facts: string[] }
export interface ConstraintScore {
  constraint: string
  hard: number
  soft: number
  matchCount: number
  matches: MatchScore[]
}
export interface LayoutEvaluation { report: SolutionReport; constraints: ConstraintScore[] }

export interface WaveResult {
  wave: number
  spawned: number
  leaked: number
  killed: number
  baseDamage: number
  completed: boolean
}

export interface BattleResult {
  mode: 'INDEPENDENT_WAVE' | 'FULL_BATTLE'
  wavesCompleted: number
  baseHp: number
  baseHpRemaining: number
  baseDamageTaken: number
  enemiesSpawned: number
  enemiesLeaked: number
  enemiesKilled: number
  survived: boolean
  waves: WaveResult[]
}

export interface RepresentativeWave {
  wave: number
  baseDamage: number
  potentialLeakDamage: number
  killed: number
  enemies: number
  preventedFraction: number
  usefulFraction: number
  effectiveness: number
}

export interface SimulationResponse {
  scenarioId: string
  towers: string[]
  result: BattleResult
  representativeWaves: RepresentativeWave[]
  replay: unknown | null
}

/** The C3 settings form. Empty numbers mean "use the scenario's / server's default". */
export interface SolveSettings {
  scenarioId: string
  weights: string
  algorithm: string
  budget: number | null
  maxTowers: number | null
  /** U1: per tower type — used at all, and the most towers of it (null = no own limit). */
  towerLimits: Record<string, TowerLimit>
  spentLimitSeconds: number
  unimprovedSpentLimitSeconds: number
  fullPairs: boolean
  /** A scenario loaded from a JSON file (sent inline instead of scenarioId); absent for built-in scenarios. */
  scenarioJson?: unknown
}

/** U1 choice of one tower type in the form. */
export interface TowerLimit { use: boolean; max: number | null }

/** The weight profiles offered in the UI: the D6 calibrated ones (default, Q-W-1) and equal weights (others stay API-only). */
export const WEIGHT_CHOICES: { name: string; label: string }[] = [
  { name: 'PROFILE_REG', label: 'Kalibrētie svari (D6 regresija)' },
  { name: 'PROFILE_S1_S8', label: 'Vienādi svari (S1–S8)' },
]

/** UI label of a weights name (the name itself for API-only presets). */
export const weightLabel = (name: string | null | undefined): string =>
  WEIGHT_CHOICES.find((c) => c.name === name)?.label ?? name ?? '–'

/** Form choice → API towerLimits (type → max; 0 = not used); null when nothing is limited. */
export function towerLimitsOf(limits: Record<string, TowerLimit>): Record<string, number> | null {
  const out: Record<string, number> = {}
  for (const [type, l] of Object.entries(limits)) {
    if (!l.use) out[type] = 0
    else if (l.max != null && Number.isFinite(l.max)) out[type] = Math.max(0, Math.floor(l.max))
  }
  return Object.keys(out).length ? out : null
}

/** Settings → POST /api/jobs body; only settings that differ from the scenario are sent. */
export function buildSolveRequest(s: SolveSettings, scenario?: Scenario | null): Record<string, unknown> {
  const body: Record<string, unknown> = {
    ...(s.scenarioJson != null ? { scenario: s.scenarioJson } : { scenarioId: s.scenarioId }),
    weights: s.weights,
    algorithm: s.algorithm,
    spentLimitSeconds: s.spentLimitSeconds,
    unimprovedSpentLimitSeconds: s.unimprovedSpentLimitSeconds,
  }
  if (s.fullPairs) body.fullPairs = true
  if (s.budget != null && (!scenario || s.budget !== scenario.budget)) body.budget = s.budget
  if (s.maxTowers != null && (!scenario || s.maxTowers !== scenario.maxTowers)) body.maxTowers = s.maxTowers
  const limits = towerLimitsOf(s.towerLimits)
  if (limits) body.towerLimits = limits
  return body
}

/** Value of the scenario list entry for a scenario loaded from a JSON file. */
export const FILE_SCENARIO = '__file__'

/**
 * The scenario of a request body as the API takes it: {@code {scenario}} for a loaded JSON file, else
 * {@code {scenarioId}} (exactly one of them may be sent).
 */
export function scenarioRefOf(body: Record<string, unknown>): Record<string, unknown> {
  return body.scenario != null ? { scenario: body.scenario } : { scenarioId: body.scenarioId }
}

/** The overrides of a job's settings, reused for /api/evaluate and /api/simulate of its result. */
export function overridesOf(body: Record<string, unknown>): Record<string, unknown> {
  const out: Record<string, unknown> = {}
  for (const k of ['budget', 'maxTowers', 'towerLimits']) if (k in body) out[k] = body[k]
  return out
}

export class ApiError extends Error {
  constructor(public readonly status: number, message: string, public readonly details: string[] = []) {
    super(message)
  }
}

async function request<T>(method: string, path: string, body?: unknown): Promise<T | null> {
  const res = await fetch(path, {
    method,
    headers: body === undefined ? undefined : { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  if (res.status === 204) return null
  const text = await res.text()
  const json = text ? JSON.parse(text) : null
  if (!res.ok) {
    throw new ApiError(res.status, json?.error ?? `${res.status} ${res.statusText}`, json?.details ?? [])
  }
  return json as T
}

/** GET /api/info: whether score analysis (Timefold Enterprise license) is available. */
export interface ServiceInfo { scoreAnalysis: boolean; message: string | null }

export const api = {
  info: () => request<ServiceInfo>('GET', '/api/info'),
  /** Validates a user scenario JSON; 400 with details when it breaks a rule. */
  validateScenario: (json: unknown) => request<Scenario>('POST', '/api/scenarios/validate', json),
  scenarios: () => request<ScenarioSummary[]>('GET', '/api/scenarios').then((r) => r ?? []),
  scenario: (id: string) => request<Scenario>('GET', `/api/scenarios/${encodeURIComponent(id)}`),
  weights: () => request<WeightPreset[]>('GET', '/api/weights').then((r) => r ?? []),
  algorithms: () => request<string[]>('GET', '/api/algorithms').then((r) => r ?? []),
  startJob: (body: Record<string, unknown>) => request<JobStatus>('POST', '/api/jobs', body),
  job: (id: string) => request<JobStatus>('GET', `/api/jobs/${id}`),
  stopJob: (id: string) => request<JobStatus>('POST', `/api/jobs/${id}/stop`),
  solution: (id: string) => request<SolutionReport>('GET', `/api/jobs/${id}/solution`),
  analysis: (id: string) => request<LayoutEvaluation>('GET', `/api/jobs/${id}/analysis`),
  evaluate: (body: Record<string, unknown>) => request<LayoutEvaluation>('POST', '/api/evaluate', body),
  simulate: (body: Record<string, unknown>) => request<SimulationResponse>('POST', '/api/simulate', body),
}
