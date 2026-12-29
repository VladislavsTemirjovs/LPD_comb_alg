// Latvian UI labels and number formatting shared by the panels.

export const CRITERION_LABELS: Record<string, string> = {
  S1_COVERAGE: 'S1 maršruta pārklājums',
  S2_WEAKEST_ROUTE: 'S2 vājākā maršruta pārklājums',
  S3_ANGLE: 'S3 uzbrukuma leņķis',
  S4_WAVE_25: 'S4 efektivitāte 25. vilnī',
  S5_WAVE_50: 'S5 efektivitāte 50. vilnī',
  S6_UNIQUE_COVERAGE: 'S6 unikālais pārklājums',
  S7_SAVINGS: 'S7 ietaupījums',
  S8_SYNERGY: 'S8 pāru sinerģija',
  LEGACY_COST_EFFICIENCY: 'Mantotā izmaksu efektivitāte (v1)',
}

export const PHASE_LABELS: Record<string, string> = {
  QUEUED: 'rindā',
  PREPARING: 'sagatavo (viļņu/pāru tabulas)',
  SOLVING: 'risina',
  DONE: 'pabeigts',
  STOPPED: 'apturēts',
  FAILED: 'kļūda',
}

export const ALGORITHM_LABELS: Record<string, string> = {
  AUTO: 'Automātiski (Tabu Search līdz 20×20, Simulated Annealing lielākām kartēm)',
  LATE_ACCEPTANCE: 'Late Acceptance',
  HILL_CLIMBING: 'Hill Climbing',
  TABU_SEARCH: 'Tabu Search',
  SIMULATED_ANNEALING: 'Simulated Annealing',
}

export const PRIORITY_LABELS: Record<string, string> = {
  FIRST: 'pirmais (tuvāk bāzei)',
  LAST: 'pēdējais',
  STRONGEST: 'stiprākais (HP)',
  WEAKEST: 'vājākais (HP)',
}

const nf = new Intl.NumberFormat('lv-LV')
export const num = (v: number | null | undefined): string => (v == null ? '–' : nf.format(v))
export const pct = (v: number | null | undefined, digits = 1): string =>
  v == null ? '–' : `${(v * 100).toFixed(digits).replace('.', ',')} %`
export const ppmPct = (ppm: number): string => pct(ppm / 1_000_000)
export const seconds = (ms: number): string => `${(ms / 1000).toFixed(1).replace('.', ',')} s`
