<script setup lang="ts">
// U3-2 — a small side-view tower drawn in SVG (no image files): stone body, a band in the tower type's colour (the same
// colour as its range circle), the type letter on the wall and a weapon on top that turns to the aim angle.
// Local units: one cell = 32, centred on the cell; the parent translates it.
import { computed, inject } from 'vue'
import { kindOf } from '../replayFx'
import { REPLAY_VIEW } from '../replayView'

const props = withDefaults(defineProps<{
  type: string
  color: string
  letter: string
  /** Weapon angle (radians, SVG: 0 = right, −π/2 = up); idle −π/4 (up-right) so it stays off the cell above. */
  angle?: number
  /** 1 right after a shot, fading to 0. */
  recoil?: number
  /** Battle time (s) for idle motion (ice flake spin, magic orb float); 0 = still. */
  t?: number
  /** Placed tower option id: inside a battle replay, aim, recoil and time come from the replay frame (inject). */
  aimId?: string
}>(), { angle: -Math.PI / 4, recoil: 0, t: 0, aimId: undefined })

// Read here, not in MapView, so that a replay frame re-renders only the towers and not the whole map.
const view = inject(REPLAY_VIEW, null)
const aim = computed(() => (props.aimId ? view?.value?.fx?.aim.get(props.aimId) : undefined))
const kind = computed(() => kindOf(props.type))
const angle = computed(() => aim.value?.angle ?? props.angle)
const recoil = computed(() => aim.value?.recoil ?? props.recoil)
const time = computed(() => (props.aimId && view?.value?.fx ? view.value.t : props.t))
const deg = computed(() => (angle.value * 180) / Math.PI)
const kick = computed(() => -recoil.value * 2.5)
</script>

<template>
  <g class="tower-sprite" :data-kind="kind">
    <ellipse cx="0" cy="13.5" rx="11" ry="2.6" class="ts-shadow" />
    <path d="M-8.5,13 L-7,-3 L7,-3 L8.5,13 Z" class="ts-wall" />
    <path d="M-7.6,4 H7.6 M-8.1,9 H8.1 M-2,-3 V4 M3,4 V9 M-4,9 V13" class="ts-joints" />
    <path d="M-3,13 V9.5 A3,3 0 0 1 3,9.5 V13 Z" class="ts-door" />
    <rect x="-10" y="-7.5" width="20" height="5" rx="1" class="ts-band" :style="{ fill: color }" />
    <path d="M-10,-7.5 v-3 h4 v3 M-2,-7.5 v-3 h4 v3 M6,-7.5 v-3 h4 v3" class="ts-merlons" :style="{ fill: color }" />
    <text x="0" y="6.5" class="ts-letter">{{ letter }}</text>
    <!-- weapon: pivot on top of the tower, pointing along +x before rotation -->
    <g :transform="`translate(0,-11) rotate(${deg}) translate(${kick},0)`" :data-weapon="kind" class="ts-weapon">
      <template v-if="kind === 'archer'">
        <path d="M3,-7 Q10,0 3,7" class="ts-bow" />
        <line x1="3" y1="-7" x2="3" y2="7" class="ts-string" />
        <line x1="-1" y1="0" x2="10" y2="0" class="ts-shaft" />
        <path d="M12,0 L9,-1.8 L9,1.8 Z" class="ts-tip" />
      </template>
      <template v-else-if="kind === 'cannon'">
        <rect x="0" y="-2.6" width="9.5" height="5.2" rx="1.5" class="ts-barrel" />
        <rect x="8" y="-3.2" width="2.4" height="6.4" rx="1" class="ts-barrel" />
        <circle r="4.2" class="ts-hub" />
      </template>
      <template v-else-if="kind === 'magic'">
        <g :transform="`translate(0,${Math.sin(time * 3) * 1.2})`">
          <circle r="5.5" class="ts-glow" />
          <path d="M7,0 L0,-5 L-4,0 L0,5 Z" class="ts-crystal" />
          <path d="M7,0 L0,-5 L0,5 Z" class="ts-crystal-lit" />
        </g>
      </template>
      <template v-else-if="kind === 'ice'">
        <g :transform="`rotate(${time * 90})`" class="ts-flake">
          <line v-for="k in 3" :key="k" x1="-5.5" y1="0" x2="5.5" y2="0" :transform="`rotate(${k * 60})`" />
          <circle r="1.6" class="ts-flake-core" />
        </g>
      </template>
      <circle v-if="recoil > 0" :cx="kind === 'magic' || kind === 'ice' ? 0 : 11" cy="0" :r="3 + 5 * (1 - recoil)"
              :class="['ts-muzzle', kind]" :opacity="recoil" />
    </g>
  </g>
</template>

<style scoped>
.ts-shadow { fill: #000000; opacity: .15; }
.ts-wall { fill: #c8c1b4; stroke: #6f675c; stroke-width: 1; stroke-linejoin: round; }
.ts-joints { fill: none; stroke: #9d9486; stroke-width: .7; }
.ts-door { fill: #4a3b2c; }
.ts-band, .ts-merlons { stroke: #3b3f48; stroke-width: 1; stroke-linejoin: round; }
.ts-letter { font-size: 7px; font-weight: 700; text-anchor: middle; fill: #2b2f38; pointer-events: none; }
.ts-bow { fill: none; stroke: #7a4a22; stroke-width: 2.2; stroke-linecap: round; }
.ts-string { stroke: #e9e2d2; stroke-width: .7; }
.ts-shaft { stroke: #7a4a22; stroke-width: 1.2; }
.ts-tip { fill: #3a3f4a; }
.ts-barrel { fill: #3a3f4a; stroke: #1b1e25; stroke-width: .8; }
.ts-hub { fill: #2b2f38; stroke: #1b1e25; stroke-width: .8; }
.ts-glow { fill: #a678ff; opacity: .25; }
.ts-crystal { fill: #8e5cf0; stroke: #4a23a8; stroke-width: .9; stroke-linejoin: round; }
.ts-crystal-lit { fill: #c6a8ff; opacity: .8; }
.ts-flake line { stroke: #257de0; stroke-width: 1.8; stroke-linecap: round; }
.ts-flake-core { fill: #dff1ff; stroke: #257de0; stroke-width: .8; }
.ts-muzzle { fill: none; stroke-width: 1.8; stroke: #f2a600; }
.ts-muzzle.magic { stroke: #8e44ff; }
.ts-muzzle.ice { stroke: #7cc8ff; }
</style>
