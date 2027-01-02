<script setup lang="ts">
// U3-1/U3-2 — the moving layer of the battle replay on top of the map: shot lines, effects, enemy figures and
// projectiles. It reads the frame through inject (REPLAY_VIEW), so only this layer re-renders each frame.
import { computed, inject } from 'vue'
import { BLAST_RADIUS, zigzag } from '../replayFx'
import { REPLAY_VIEW } from '../replayView'
import EnemySprite from './EnemySprite.vue'

defineProps<{ c: (v: number) => number; s: number }>()
const view = inject(REPLAY_VIEW, null)
const v = computed(() => view?.value ?? null)

const deg = (rad: number) => (rad * 180) / Math.PI
const t = () => v.value?.t ?? 0
/** Walking rhythm per enemy type (Hz); slower when slowed; frozen while paused. */
const STEP_HZ: Record<string, number> = { normal: 2.5, fast: 4, armored: 2, tank: 1.2 }
/** Walking phase (radians) for the legs of the enemy figures. */
function step(type: string, id: number, slowed: boolean): number {
  return (t() * (STEP_HZ[type] ?? 2.5) * (slowed ? 0.6 : 1) + id * 0.37) * 2 * Math.PI
}
/** Walking bob (cells): a small up-down offset in step with the legs. */
const bob = (type: string, id: number, slowed: boolean) => Math.sin(step(type, id, slowed)) * 0.035
/** Figures face the walking direction: mirrored when the route goes left. */
const facing = (heading: number) => (Math.cos(heading) < -0.01 ? -1 : 1)
const ENEMY_LETTER: Record<string, string> = { normal: 'N', fast: 'F', armored: 'A', tank: 'T' }
const letter = (type: string) => ENEMY_LETTER[type] ?? type.charAt(0).toUpperCase()
</script>

<template>
  <g v-if="v" class="replay-overlay">
    <g class="shots">
      <line v-for="(sh, i) in v.plainShots" :key="`s${i}`"
            :x1="c(v.towerPos.get(sh.towerId)?.x ?? sh.x)" :y1="c(v.towerPos.get(sh.towerId)?.y ?? sh.y)"
            :x2="c(sh.x)" :y2="c(sh.y)" class="shot" />
    </g>
    <!-- effects under the enemies (blasts, beams, lightning) -->
    <g v-if="v.fx" class="fx">
      <template v-for="(f, i) in v.fx.effects" :key="`f${i}`">
        <circle v-if="f.kind === 'blast'" :cx="c(f.x)" :cy="c(f.y)" :r="BLAST_RADIUS * s * (0.3 + 0.7 * f.p)"
                class="blast" :opacity="1 - f.p" data-fx="blast" />
        <polyline v-else-if="f.kind === 'zap' || f.kind === 'chain'" data-fx="zap"
                  :points="zigzag(c(f.x), c(f.y), c(f.x2 ?? f.x), c(f.y2 ?? f.y), f.kind === 'zap' ? 6 : 4, f.kind === 'zap' ? 3 : 2)"
                  :class="['zap', f.kind]" :opacity="1 - f.p" />
        <g v-else-if="f.kind === 'frost'" :opacity="1 - f.p" data-fx="frost">
          <line :x1="c(f.x)" :y1="c(f.y)" :x2="c(f.x2 ?? f.x)" :y2="c(f.y2 ?? f.y)" class="frost-beam" />
          <line v-for="k in 6" :key="k" :x1="c(f.x2 ?? f.x)" :y1="c(f.y2 ?? f.y)"
                :x2="c(f.x2 ?? f.x) + Math.cos((k * Math.PI) / 3) * s * 0.3 * (0.5 + f.p)"
                :y2="c(f.y2 ?? f.y) + Math.sin((k * Math.PI) / 3) * s * 0.3 * (0.5 + f.p)" class="frost-ray" />
        </g>
        <g v-else-if="f.kind === 'death'" :opacity="1 - f.p" data-fx="death">
          <circle :cx="c(f.x)" :cy="c(f.y)" :r="s * (0.2 + 0.35 * f.p)" class="death-ring" />
          <circle v-for="k in 4" :key="k" :r="s * 0.05"
                  :cx="c(f.x) + Math.cos((k * Math.PI) / 2 + 0.6) * s * 0.45 * f.p"
                  :cy="c(f.y) + Math.sin((k * Math.PI) / 2 + 0.6) * s * 0.45 * f.p" class="death-bit" />
        </g>
        <rect v-else-if="f.kind === 'leak'" :x="c(f.x) - s * 0.5" :y="c(f.y) - s * 0.5" :width="s" :height="s"
              class="leak" :opacity="0.6 * (1 - f.p)" data-fx="leak" />
      </template>
    </g>
    <g v-for="e in v.frame.enemies" :key="`e${e.id}`" class="enemy" :data-enemy="e.id" :data-type="e.type">
      <template v-if="v.fx">
        <g :transform="`translate(${c(e.x)},${c(e.y + bob(e.type, e.id, e.slowed))})`">
          <ellipse v-if="e.slowed" cx="0" :cy="s * 0.28" :rx="s * 0.36" :ry="s * 0.13" class="ice-ring" />
          <g :transform="`scale(${(facing(e.heading) * s) / 32},${s / 32})`">
            <EnemySprite :type="e.type" :step="step(e.type, e.id, e.slowed)" :slowed="e.slowed"
                         :hit="v.fx.flashed.has(e.id)" />
          </g>
          <circle v-if="v.fx.flashed.has(e.id)" :r="s * 0.3" class="enemy-flash" data-fx="flash" />
        </g>
      </template>
      <template v-else>
        <circle :cx="c(e.x)" :cy="c(e.y)" :r="s * 0.22" :class="['enemy-dot', { slowed: e.slowed }]" />
        <text :x="c(e.x)" :y="c(e.y) + 3" class="enemy-letter">{{ letter(e.type) }}</text>
      </template>
      <rect :x="c(e.x) - s * 0.25" :y="c(e.y) - s * 0.42" :width="s * 0.5" height="3" class="hp-bg" />
      <rect :x="c(e.x) - s * 0.25" :y="c(e.y) - s * 0.42" :width="s * 0.5 * e.hpFraction" height="3" class="hp" />
    </g>
    <!-- projectiles above the enemies -->
    <g v-if="v.fx" class="projectiles">
      <template v-for="(p, i) in v.fx.projectiles" :key="`p${i}`">
        <g v-if="p.kind === 'archer'" :transform="`translate(${c(p.x)},${c(p.y)}) rotate(${deg(p.angle)})`" data-fx="arrow">
          <line :x1="-s * 0.22" y1="0" :x2="s * 0.08" y2="0" class="arrow" />
          <polygon :points="`${s * 0.14},0 ${s * 0.04},${-s * 0.05} ${s * 0.04},${s * 0.05}`" class="arrow-head" />
        </g>
        <g v-else-if="p.kind === 'cannon'" data-fx="ball">
          <ellipse :cx="c(p.x)" :cy="c(p.y)" :rx="s * 0.08" :ry="s * 0.04" class="ball-shadow" />
          <circle :cx="c(p.x)" :cy="c(p.y) - Math.sin(Math.PI * p.f) * s * 0.35" :r="s * 0.085" class="ball" />
        </g>
        <circle v-else :cx="c(p.x)" :cy="c(p.y)" :r="s * 0.06" class="ball" />
      </template>
    </g>
  </g>
</template>

<style scoped>
.enemy-dot { fill: #2b2f38; stroke: #ffffff; stroke-width: 1.5; }
.enemy-dot.slowed { stroke: #257de0; stroke-width: 2.5; }
.enemy-letter { font-size: 8px; font-weight: 700; fill: #ffffff; text-anchor: middle; pointer-events: none; }
.hp-bg { fill: #d9dce3; }
.hp { fill: #00a37a; }
.shot { stroke: #191919; stroke-width: 1; opacity: .55; }
.enemy-flash { fill: #ffffff; fill-opacity: .35; stroke: #ffffff; stroke-width: 2; opacity: .9; }
.ice-ring { fill: #bfe3ff; fill-opacity: .35; stroke: #257de0; stroke-width: 1.5; stroke-dasharray: 2 2; }
.blast { fill: #f47230; fill-opacity: .3; stroke: #f47230; stroke-width: 2; }
.zap { fill: none; stroke: #8e44ff; stroke-width: 2; stroke-linejoin: round; }
.zap.chain { stroke-width: 1.5; stroke-dasharray: 3 2; }
.frost-beam { stroke: #7cc8ff; stroke-width: 2.5; stroke-linecap: round; }
.frost-ray { stroke: #257de0; stroke-width: 1.2; stroke-linecap: round; }
.death-ring { fill: none; stroke: #2b2f38; stroke-width: 1.5; }
.death-bit { fill: #2b2f38; }
.leak { fill: #e5484d; }
.arrow { stroke: #6b4423; stroke-width: 1.6; }
.arrow-head { fill: #3a3f4a; }
.ball { fill: #1b1e25; }
.ball-shadow { fill: #000000; opacity: .2; }
</style>
