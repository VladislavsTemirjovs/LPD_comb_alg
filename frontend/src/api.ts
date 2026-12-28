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
  targeting: Record<string, TargetPriority>
  spentLimitSeconds: number
  unimprovedSpentLimitSeconds: number
  fullPairs: boolean
}

/** Settings → POST /api/jobs body; only targeting that differs from the scenario is sent. */
export function buildSolveRequest(s: SolveSettings, scenario?: Scenario | null): Record<string, unknown> {
  const body: Record<string, unknown> = {
    scenarioId: s.scenarioId,
    weights: s.weights,
    algorithm: s.algorithm,
    spentLimitSeconds: s.spentLimitSeconds,
    unimprovedSpentLimitSeconds: s.unimprovedSpentLimitSeconds,
  }
  if (s.fullPairs) body.fullPairs = true
  if (s.budget != null && (!scenario || s.budget !== scenario.budget)) body.budget = s.budget
  if (s.maxTowers != null && (!scenario || s.maxTowers !== scenario.maxTowers)) body.maxTowers = s.maxTowers
  const changed = Object.entries(s.targeting).filter(([type, p]) => !scenario || scenario.targeting[type] !== p)
  if (changed.length > 0) body.targeting = Object.fromEntries(changed)
  return body
}

/** The overrides of a job's settings, reused for /api/evaluate and /api/simulate of its result. */
export function overridesOf(body: Record<string, unknown>): Record<string, unknown> {
  const out: Record<string, unknown> = {}
  for (const k of ['budget', 'maxTowers', 'targeting']) if (k in body) out[k] = body[k]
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

export const api = {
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
