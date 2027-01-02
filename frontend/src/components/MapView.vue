<script setup lang="ts">
import { computed, ref } from 'vue'
import type { BuildableCell, Scenario } from '../api'
import { coverageCount, typeColor, typeLetter, type PlacedTower } from '../geometry'
import TowerSprite from './TowerSprite.vue'

const props = withDefaults(defineProps<{
  scenario: Scenario
  towers: PlacedTower[]
  editable?: boolean
  /** Extra per-tower lines for the tooltip (option id → text). */
  details?: Record<string, string[]>
}>(), { editable: false, details: () => ({}) })
const emit = defineEmits<{ cellClick: [cell: BuildableCell] }>()

/** One cell in SVG user units; the SVG scales to its container width. */
const S = 32
const showRanges = ref(true)
const hovered = ref<string | null>(null)

const typeIds = computed(() => props.scenario.towerTypes.map((t) => t.id))
const coverage = computed(() => coverageCount(props.scenario.map.routes, props.towers))
const routeCells = computed(() => [...coverage.value.entries()].map(([k, n]) => {
  const [x, y] = k.split(',').map(Number)
  return { x, y, n }
}))
const occupied = computed(() => new Set(props.towers.map((t) => t.cellId)))
const hoveredTower = computed(() => props.towers.find((t) => t.optionId === hovered.value) ?? null)
const c = (v: number) => (v + 0.5) * S

function coverageFill(n: number): string {
  return n === 0 ? 'var(--path-0)' : n === 1 ? 'var(--path-1)' : 'var(--path-2)'
}
function routePoints(i: number): string {
  return props.scenario.map.routes[i].cells.map((p) => `${c(p.x)},${c(p.y)}`).join(' ')
}
function tooltipStyle(t: PlacedTower) {
  const left = ((t.x + 1) / props.scenario.map.width) * 100
  const top = (t.y / props.scenario.map.height) * 100
  return { left: `min(${left}%, calc(100% - 220px))`, top: `${top}%` }
}
</script>

<template>
  <div class="map viz-root">
    <div class="map-tools">
      <label class="inline"><input v-model="showRanges" type="checkbox" data-test="ranges" /> rādīt rādiusus</label>
      <span v-if="editable" class="hint">Klikšķis uz būvējamas šūnas maina torni: tukšs → {{
        scenario.towerTypes.map((t) => t.name).join(' → ') }} → tukšs</span>
    </div>
    <div class="map-frame">
      <svg :viewBox="`0 0 ${scenario.map.width * S} ${scenario.map.height * S}`" role="img"
           :aria-label="`Karte ${scenario.id}: ${towers.length} torņi`" data-test="map">
        <defs>
          <marker id="arrow" viewBox="0 0 10 10" refX="5" refY="5" markerWidth="5" markerHeight="5"
                  orient="auto-start-reverse">
            <path d="M0,0 L10,5 L0,10 z" fill="var(--text-secondary)" />
          </marker>
        </defs>
        <!-- buildable cells -->
        <rect v-for="b in scenario.map.buildableCells" :key="b.id" :x="b.x * S + 1" :y="b.y * S + 1"
              :width="S - 2" :height="S - 2" rx="3" class="cell" :class="{ editable, occupied: occupied.has(b.id) }"
              :data-cell="b.id" @click="editable && emit('cellClick', b)" />
        <!-- obstacles -->
        <rect v-for="o in scenario.map.obstacles" :key="`o${o.x},${o.y}`" :x="o.x * S" :y="o.y * S" :width="S"
              :height="S" class="obstacle" />
        <!-- route cells shaded by how many towers cover them (same rule as S1/S2/S6) -->
        <rect v-for="p in routeCells" :key="`p${p.x},${p.y}`" :x="p.x * S" :y="p.y * S" :width="S" :height="S"
              :fill="coverageFill(p.n)" class="path" :data-covered="p.n">
          <title>({{ p.x }}, {{ p.y }}) — pārklāj {{ p.n }} torņi</title>
        </rect>
        <!-- route direction, spawn and base -->
        <g v-for="(r, i) in scenario.map.routes" :key="r.id">
          <polyline :points="routePoints(i)" class="route-line" marker-mid="url(#arrow)" marker-end="url(#arrow)" />
          <text :x="c(r.cells[0].x)" :y="c(r.cells[0].y) + 4" class="route-label">{{ r.id }}</text>
          <rect :x="r.cells[r.cells.length - 1].x * S + 4" :y="r.cells[r.cells.length - 1].y * S + 4" :width="S - 8"
                :height="S - 8" class="base"><title>Bāze (maršruts {{ r.id }})</title></rect>
        </g>
        <!-- ranges under the towers -->
        <template v-if="showRanges || hovered">
          <circle v-for="t in towers" v-show="showRanges || hovered === t.optionId" :key="`r${t.optionId}`"
                  :cx="c(t.x)" :cy="c(t.y)" :r="t.range * S" class="range"
                  :class="{ active: hovered === t.optionId, dim: hovered && hovered !== t.optionId }"
                  :style="{ stroke: typeColor(typeIds, t.towerType), fill: typeColor(typeIds, t.towerType) }" />
        </template>
      </svg>
      <!-- U3-2: towers and the replay's moving layer in their own SVG on top (own compositing layer), so a replay
           frame repaints only these and not the whole grid, routes and ranges below. Same viewBox and size. -->
      <svg :viewBox="`0 0 ${scenario.map.width * S} ${scenario.map.height * S}`" class="top-layer" aria-hidden="true">
        <!-- towers: U3-2 picture (weapon shape) + band in the type colour + letter (identity never by colour alone) -->
        <g v-for="t in towers" :key="t.optionId" class="tower" :data-tower="t.optionId"
           @mouseenter="hovered = t.optionId" @mouseleave="hovered = null"
           @click="editable && emit('cellClick', { id: t.cellId, x: t.x, y: t.y })">
          <circle :cx="c(t.x)" :cy="c(t.y)" :r="S * 0.5" fill="transparent" />
          <TowerSprite :transform="`translate(${c(t.x)},${c(t.y)}) scale(${S / 32})`" :type="t.towerType"
                       :color="typeColor(typeIds, t.towerType)" :letter="typeLetter(t.towerType)"
                       :aim-id="t.optionId" />
        </g>
        <!-- P1-I3: battle replay layer (enemies, shots) drawn by the parent in map units -->
        <slot name="overlay" :c="c" :s="S" />
      </svg>
      <div v-if="hoveredTower" class="tooltip" :style="tooltipStyle(hoveredTower)" data-test="tooltip">
        <strong>{{ hoveredTower.towerType }}</strong> {{ hoveredTower.cellId }}
        ({{ hoveredTower.x }}, {{ hoveredTower.y }})<br />
        rādiuss {{ hoveredTower.range }}
        <template v-for="line in details[hoveredTower.optionId] ?? []" :key="line"><br />{{ line }}</template>
      </div>
    </div>
    <ul class="legend" data-test="legend">
      <li v-for="t in scenario.towerTypes" :key="t.id">
        <svg class="swatch-tower" viewBox="-14 -17 28 32" aria-hidden="true">
          <TowerSprite :type="t.id" :color="typeColor(typeIds, t.id)" :letter="typeLetter(t.id)" />
        </svg>
        {{ t.name }} ({{ t.price }}, r {{ t.range }})
      </li>
      <li><span class="swatch" style="background: var(--path-0)" /> ceļš nepārklāts</li>
      <li><span class="swatch" style="background: var(--path-1)" /> 1 tornis</li>
      <li><span class="swatch" style="background: var(--path-2)" /> ≥ 2 torņi</li>
      <li><span class="swatch base-swatch" /> bāze</li>
      <li v-if="scenario.map.obstacles.length"><span class="swatch" style="background: var(--obstacle)" /> šķērslis</li>
    </ul>
  </div>
</template>

<style scoped>
.viz-root {
  --surface-1: #ffffff;
  --text-primary: #191919;
  --text-secondary: #666666;
  --series-1: #257de0;
  --series-2: #f47230;
  --series-3: #00b894;
  --series-4: #f2a600;
  --path-0: #ece6d8;
  --path-1: #d9d1f7;
  --path-2: #a998ee;
  --obstacle: #59606e;
  --buildable: #f6f7f9;
}
.map-tools { display: flex; gap: 16px; align-items: center; flex-wrap: wrap; margin-bottom: 6px; }
.map-tools .hint { margin: 0; }
.map-frame { position: relative; max-width: 720px; }
svg { width: 100%; height: auto; display: block; background: var(--surface-1); border: 1px solid #d9dce3; border-radius: 6px; }
.top-layer { position: absolute; inset: 0; pointer-events: none; background: none; border-color: transparent; will-change: transform; }
.top-layer .tower { pointer-events: auto; }
.cell { fill: var(--buildable); stroke: #e3e5ea; }
.cell.editable { cursor: pointer; }
.cell.editable:hover { fill: #e4ecf8; }
.obstacle { fill: var(--obstacle); }
.path { stroke: var(--surface-1); stroke-width: 1; }
.route-line { fill: none; stroke: var(--text-secondary); stroke-width: 1.5; stroke-dasharray: 3 4; opacity: .7; }
.route-label { font-size: 9px; fill: var(--text-secondary); text-anchor: middle; font-weight: 600; }
.base { fill: none; stroke: var(--text-primary); stroke-width: 2.5; }
.range { fill-opacity: .07; stroke-width: 1.5; stroke-dasharray: 4 3; pointer-events: none; }
.range.active { fill-opacity: .16; stroke-dasharray: none; stroke-width: 2; }
.range.dim { opacity: .3; }
.tower { cursor: default; }
.tooltip { position: absolute; transform: translateY(-50%); background: #1d2433; color: #fff; font-size: 12px; padding: 6px 8px; border-radius: 4px; pointer-events: none; width: 200px; line-height: 1.4; }
.legend { display: flex; flex-wrap: wrap; gap: 4px 14px; list-style: none; padding: 0; margin: 8px 0 0; font-size: 12px; color: var(--text-secondary); }
.legend li { display: flex; align-items: center; gap: 5px; }
.swatch { display: inline-block; width: 14px; height: 14px; border-radius: 3px; }
.swatch-tower { width: 20px; height: 22px; }
.swatch.dot { width: 16px; height: 16px; border-radius: 50%; font-size: 10px; font-weight: 700; text-align: center; line-height: 16px; color: var(--text-primary); }
.base-swatch { border: 2.5px solid var(--text-primary); box-sizing: border-box; }
</style>
