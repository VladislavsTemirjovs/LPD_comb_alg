// Map geometry shared by the map view and its tests. covers() is the same rule as the backend's
// RouteCoverage.covers: Euclidean distance between cell centres <= range, inclusive (1e-9 tolerance).

import type { Position, Route } from './api'

const EPSILON = 1e-9

export interface PlacedTower {
  optionId: string
  cellId: string
  x: number
  y: number
  towerType: string
  range: number
}

export function covers(tower: Position, range: number, cell: Position): boolean {
  const dx = cell.x - tower.x
  const dy = cell.y - tower.y
  return dx * dx + dy * dy <= range * range + EPSILON
}

/** Number of towers covering each route cell ("x,y" → count); cells shared by routes are counted once per cell. */
export function coverageCount(routes: Route[], towers: PlacedTower[]): Map<string, number> {
  const out = new Map<string, number>()
  for (const r of routes) {
    for (const c of r.cells) {
      const k = `${c.x},${c.y}`
      if (out.has(k)) continue
      out.set(k, towers.filter((t) => covers(t, t.range, c)).length)
    }
  }
  return out
}

/** Covered / total distinct cells per route — the S2 detail shown next to the backend's numbers. */
export function routeShares(routes: Route[], towers: PlacedTower[]): { routeId: string; covered: number; size: number }[] {
  return routes.map((r) => {
    const cells = new Map(r.cells.map((c) => [`${c.x},${c.y}`, c]))
    let covered = 0
    for (const c of cells.values()) if (towers.some((t) => covers(t, t.range, c))) covered++
    return { routeId: r.id, covered, size: cells.size }
  })
}

/** Tower type → categorical colour slot (fixed order of the scenario's tower types, never by rank) and glyph. */
export const TYPE_SLOTS = ['var(--series-1)', 'var(--series-2)', 'var(--series-3)', 'var(--series-4)']
export function typeColor(typeIds: string[], type: string): string {
  const i = typeIds.indexOf(type)
  return i >= 0 && i < TYPE_SLOTS.length ? TYPE_SLOTS[i] : 'var(--text-secondary)'
}
export const typeLetter = (type: string): string => type.charAt(0).toUpperCase()
