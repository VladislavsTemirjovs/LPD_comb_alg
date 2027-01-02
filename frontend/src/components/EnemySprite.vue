<script setup lang="ts">
// U3-2 — side-view enemy figures drawn in SVG (no image files), facing +x; the parent flips them to the walking
// direction. Local units: one cell = 32, centred on the enemy. `step` is the walking phase (radians) for the legs.
import { computed } from 'vue'

const props = withDefaults(defineProps<{ type: string; step?: number; slowed?: boolean; hit?: boolean }>(),
  { step: 0, slowed: false, hit: false })

const swing = computed(() => Math.sin(props.step) * 22)
const known = computed(() => ['normal', 'fast', 'armored', 'tank'].includes(props.type))
</script>

<template>
  <g :class="['enemy-sprite', type, { slowed, hit }]" :data-sprite="known ? type : 'other'">
    <ellipse cx="0" cy="9.5" :rx="type === 'tank' ? 10 : 7" ry="2" class="es-shadow" />

    <!-- Normal: goblin with a club -->
    <template v-if="type === 'normal'">
      <g class="es-limb">
        <line x1="-1.5" y1="4" x2="-1.5" y2="9.5" :transform="`rotate(${swing},-1.5,4)`" />
        <line x1="1.5" y1="4" x2="1.5" y2="9.5" :transform="`rotate(${-swing},1.5,4)`" />
      </g>
      <ellipse cx="0" cy="1.5" rx="4.5" ry="4.2" class="es-skin" />
      <path d="M-1,-7 L-5,-11 L-2,-5 Z" class="es-skin" />
      <circle cx="1" cy="-4.5" r="4.2" class="es-skin" />
      <circle cx="3" cy="-5.2" r="1.4" class="es-eye" />
      <circle cx="3.5" cy="-5.2" r=".7" class="es-pupil" />
      <path d="M3,1 L8,-4" class="es-club" :transform="`rotate(${swing * 0.4},3,1)`" />
    </template>

    <!-- Fast: wolf-like runner with speed lines -->
    <template v-else-if="type === 'fast'">
      <g class="es-speed"><line x1="-15" y1="-2" x2="-10" y2="-2" /><line x1="-14" y1="2" x2="-10" y2="2" /></g>
      <g class="es-limb">
        <line x1="-4.5" y1="3" x2="-4.5" y2="9.5" :transform="`rotate(${swing * 1.4},-4.5,3)`" />
        <line x1="4" y1="3" x2="4" y2="9.5" :transform="`rotate(${-swing * 1.4},4,3)`" />
      </g>
      <path d="M-7,0 L-11,-3.5 L-8,1.5 Z" class="es-fur" />
      <ellipse cx="0" cy="1" rx="7.5" ry="3.6" class="es-fur" />
      <path d="M5,-1 L9,-5.5 L12,-2 L10,1.5 Z" class="es-fur" />
      <path d="M8,-4.5 L8.5,-8 L10.5,-5 Z" class="es-fur" />
      <circle cx="9.8" cy="-3" r=".9" class="es-pupil" />
    </template>

    <!-- Armored: knight with helmet and shield -->
    <template v-else-if="type === 'armored'">
      <g class="es-limb dark">
        <line x1="-2" y1="4" x2="-2" y2="9.5" :transform="`rotate(${swing * 0.7},-2,4)`" />
        <line x1="2" y1="4" x2="2" y2="9.5" :transform="`rotate(${-swing * 0.7},2,4)`" />
      </g>
      <rect x="-4.5" y="-3" width="9" height="8" rx="2" class="es-steel" />
      <path d="M-4.2,-5 A4.6,4.6 0 0 1 4.6,-5 V-3 H-4.2 Z" class="es-steel" />
      <rect x="-4.2" y="-9.6" width="8.8" height="6.6" rx="3" class="es-steel" />
      <line x1="0.5" y1="-6.5" x2="4.6" y2="-6.5" class="es-visor" />
      <path d="M3,-3 H9.5 V2 Q9.5,6.5 6.2,8 Q3,6.5 3,2 Z" class="es-shield" />
      <line x1="6.2" y1="-2.5" x2="6.2" y2="7" class="es-shield-mark" />
    </template>

    <!-- Tank: big ogre with horns -->
    <template v-else-if="type === 'tank'">
      <g class="es-limb thick">
        <line x1="-4" y1="5" x2="-4" y2="9.5" :transform="`rotate(${swing * 0.5},-4,5)`" />
        <line x1="4" y1="5" x2="4" y2="9.5" :transform="`rotate(${-swing * 0.5},4,5)`" />
      </g>
      <path d="M-9,6 Q-11,-6 -2,-8 Q9,-9 9,2 Q9,7 4,7 H-6 Q-9,7 -9,6 Z" class="es-hide" />
      <circle cx="5" cy="-7" r="4.2" class="es-hide" />
      <path d="M3,-10 L2,-14 L5,-11 Z M7,-10 L9,-13.5 L8.6,-9.5 Z" class="es-horn" />
      <circle cx="7" cy="-7.5" r="1" class="es-pupil" />
      <path d="M6,-1 Q12,1 10,6" class="es-arm" :transform="`rotate(${swing * 0.3},6,-1)`" />
      <circle cx="10" cy="6" r="2.4" class="es-hide" :transform="`rotate(${swing * 0.3},6,-1)`" />
    </template>

    <circle v-else r="6" class="es-other" />
    <!-- slowed: a frosty veil over the figure (the replay also draws an ice ring at the feet) -->
    <ellipse v-if="slowed" cx="0" cy="-1" :rx="type === 'tank' ? 11 : 8" :ry="type === 'tank' ? 11 : 9" class="es-frost" />
  </g>
</template>

<style scoped>
/* no CSS filters here: on SVG they cost a re-raster per enemy per frame (U3-2 fps check) */
.es-frost { fill: #bfe3ff; opacity: .45; }
.es-shadow { fill: #000000; opacity: .18; }
.es-limb line { stroke: #2f3a22; stroke-width: 2; stroke-linecap: round; }
.es-limb.dark line { stroke: #3b414c; stroke-width: 2.4; }
.es-limb.thick line { stroke: #4b3427; stroke-width: 3.6; }
.es-skin { fill: #6e9b3c; stroke: #2f4a1c; stroke-width: 1; stroke-linejoin: round; }
.es-eye { fill: #fff6c8; }
.es-pupil { fill: #1b1e25; }
.es-club { stroke: #7a4a22; stroke-width: 2.4; stroke-linecap: round; fill: none; }
.es-fur { fill: #d9822b; stroke: #7a3f0e; stroke-width: 1; stroke-linejoin: round; }
.es-speed line { stroke: #d9822b; stroke-width: 1.2; stroke-linecap: round; opacity: .6; }
.es-steel { fill: #a9b1bd; stroke: #3b414c; stroke-width: 1; stroke-linejoin: round; }
.es-visor { stroke: #1b1e25; stroke-width: 1.4; stroke-linecap: round; }
.es-shield { fill: #4d6a9a; stroke: #1f2f4d; stroke-width: 1; stroke-linejoin: round; }
.es-shield-mark { stroke: #e3c565; stroke-width: 1.2; }
.es-hide { fill: #8a5a44; stroke: #3e2519; stroke-width: 1.1; stroke-linejoin: round; }
.es-horn { fill: #efe6d2; stroke: #6b5a3e; stroke-width: .7; }
.es-arm { fill: none; stroke: #3e2519; stroke-width: 4.2; stroke-linecap: round; }
.es-other { fill: #2b2f38; stroke: #ffffff; stroke-width: 1.5; }
</style>
