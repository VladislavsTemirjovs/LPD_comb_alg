<script setup lang="ts">
// P1-I3 — plays back one wave of the independent battle simulation from the backend's timestamped event log
// (POST /api/simulate with wave + events). Pause, speed and wave selection; nothing is re-simulated here.
import { computed, onUnmounted, ref, watch } from 'vue'
import { api, type Scenario } from '../api'
import type { PlacedTower } from '../geometry'
import { buildReplay, frameAt, type Replay, type ReplayDoc } from '../replay'
import MapView from './MapView.vue'

const props = withDefaults(defineProps<{
  scenario: Scenario
  towers: PlacedTower[]
  /** The /api/simulate body of the layout (scenarioId, towers, overrides) without wave and events. */
  request: Record<string, unknown>
  defaultWave?: number
  waves?: number
}>(), { defaultWave: 1, waves: 50 })

const SPEEDS = [0.5, 1, 2, 4, 8]
const wave = ref(props.defaultWave)
const speed = ref(2)
const t = ref(0)
const playing = ref(false)
const loading = ref(false)
const error = ref<string | null>(null)
const replay = ref<Replay | null>(null)
let raf = 0
let last = 0

watch(() => props.defaultWave, (w) => { wave.value = w })
watch(() => props.request, () => { stop(); replay.value = null }, { deep: true })

const frame = computed(() => (replay.value ? frameAt(replay.value, t.value) : null))
const towerPos = computed(() => new Map(props.towers.map((tw) => [tw.optionId, tw])))

async function load() {
  stop()
  loading.value = true
  error.value = null
  try {
    const res = await api.simulate({ ...props.request, wave: wave.value, events: true })
    if (!res?.replay) throw new Error('serveris neatgrieza replay')
    replay.value = buildReplay(res.replay as ReplayDoc)
    t.value = 0
    play()
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
    replay.value = null
  } finally {
    loading.value = false
  }
}

function tick(now: number) {
  if (!playing.value || !replay.value) return
  t.value = Math.min(replay.value.duration, t.value + ((now - last) / 1000) * speed.value)
  last = now
  if (t.value >= replay.value.duration) {
    playing.value = false
    return
  }
  raf = requestAnimationFrame(tick)
}
function play() {
  if (!replay.value) return
  if (t.value >= replay.value.duration) t.value = 0
  playing.value = true
  last = performance.now()
  raf = requestAnimationFrame(tick)
}
function stop() {
  playing.value = false
  cancelAnimationFrame(raf)
}
onUnmounted(stop)

const ENEMY_LETTER: Record<string, string> = { normal: 'N', fast: 'F', armored: 'A', tank: 'T' }
const letter = (type: string) => ENEMY_LETTER[type] ?? type.charAt(0).toUpperCase()
</script>

<template>
  <div class="replay" data-test="replay">
    <div class="controls">
      <label class="inline">Vilnis
        <input v-model.number="wave" type="number" min="1" :max="waves" data-test="replay-wave" />
      </label>
      <button type="button" :disabled="loading" data-test="replay-load" @click="load">
        {{ loading ? 'Ielādē…' : 'Atskaņot vilni' }}</button>
      <template v-if="replay">
        <button type="button" data-test="replay-toggle" @click="playing ? stop() : play()">
          {{ playing ? 'Pauze' : 'Turpināt' }}</button>
        <label class="inline">Ātrums
          <select v-model.number="speed" data-test="replay-speed">
            <option v-for="s in SPEEDS" :key="s" :value="s">{{ s }}×</option>
          </select>
        </label>
        <input v-model.number="t" class="scrub" type="range" min="0" :max="replay.duration" step="0.05"
               aria-label="Kaujas laiks" data-test="replay-scrub" @input="stop()" />
      </template>
    </div>
    <p class="hint">Neatkarīgs vilnis (bāze sāk ar pilnu HP, GAME_RULES §4.2). Pozīcijas starp notikumiem interpolētas
      pa maršrutu; fizika netiek pārrēķināta.</p>
    <p v-if="error" class="error" data-test="replay-error">{{ error }}</p>
    <template v-if="replay && frame">
      <div class="hud" data-test="replay-hud">
        <span>t = {{ frame.t.toFixed(2) }} / {{ replay.duration.toFixed(2) }} s</span>
        <span>bāzes HP <strong>{{ frame.baseHp }}</strong> / {{ replay.doc.baseHp }}</span>
        <span>uz kartes {{ frame.enemies.length }}</span>
        <span>nogalināti {{ frame.killed }}</span>
        <span>izlaisti {{ frame.leaked }}</span>
        <span>parādījušies {{ frame.spawned }} / {{ replay.tracks.length }}</span>
      </div>
      <MapView :scenario="scenario" :towers="towers">
        <template #overlay="{ c, s }">
          <g class="shots">
            <line v-for="(sh, i) in frame.shots" :key="`s${i}`" :x1="c(towerPos.get(sh.towerId)?.x ?? sh.x)"
                  :y1="c(towerPos.get(sh.towerId)?.y ?? sh.y)" :x2="c(sh.x)" :y2="c(sh.y)" class="shot" />
          </g>
          <g v-for="e in frame.enemies" :key="`e${e.id}`" class="enemy" :data-enemy="e.id">
            <circle :cx="c(e.x)" :cy="c(e.y)" :r="s * 0.22" :class="['enemy-dot', { slowed: e.slowed }]" />
            <text :x="c(e.x)" :y="c(e.y) + 3" class="enemy-letter">{{ letter(e.type) }}</text>
            <rect :x="c(e.x) - s * 0.25" :y="c(e.y) - s * 0.36" :width="s * 0.5" height="3" class="hp-bg" />
            <rect :x="c(e.x) - s * 0.25" :y="c(e.y) - s * 0.36" :width="s * 0.5 * e.hpFraction" height="3"
                  class="hp" />
          </g>
        </template>
      </MapView>
      <p class="legend-line">Pretinieki: N parasts · F ātrs · A bruņots · T tanks; zila mala = palēnināts (Ice);
        josla = atlikušais HP; līnija = šāviens.</p>
    </template>
  </div>
</template>

<style scoped>
.controls { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; margin-bottom: 4px; }
.controls input[type='number'] { width: 64px; }
.scrub { flex: 1 1 200px; }
.hud { display: flex; flex-wrap: wrap; gap: 4px 16px; font-size: 13px; margin: 6px 0; font-variant-numeric: tabular-nums; }
.enemy-dot { fill: #2b2f38; stroke: #ffffff; stroke-width: 1.5; }
.enemy-dot.slowed { stroke: #257de0; stroke-width: 2.5; }
.enemy-letter { font-size: 8px; font-weight: 700; fill: #ffffff; text-anchor: middle; pointer-events: none; }
.hp-bg { fill: #d9dce3; }
.hp { fill: #00a37a; }
.shot { stroke: #191919; stroke-width: 1; opacity: .55; }
.legend-line { font-size: 12px; color: #666666; margin: 6px 0 0; }
</style>
