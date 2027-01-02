<script setup lang="ts">
// P1-I3 — plays back one wave of the independent battle simulation from the backend's timestamped event log
// (POST /api/simulate with wave + events). Pause, speed and wave selection; nothing is re-simulated here.
import { computed, onUnmounted, provide, ref, watch } from 'vue'
import { api, type Scenario } from '../api'
import type { PlacedTower } from '../geometry'
import { buildReplay, frameAt, type Replay, type ReplayDoc } from '../replay'
import { buildFx, fxFrame, kindOf, type FxTimeline } from '../replayFx'
import { REPLAY_VIEW } from '../replayView'
import MapView from './MapView.vue'
import ReplayOverlay from './ReplayOverlay.vue'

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
const fxLine = ref<FxTimeline | null>(null)
/** U3-1: animated enemies, towers, projectiles and effects; off by default when the OS asks for reduced motion. */
const animate = ref(!(typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches))
let raf = 0
let last = 0

watch(() => props.defaultWave, (w) => { wave.value = w })
watch(() => props.request, () => { stop(); replay.value = null }, { deep: true })

const frame = computed(() => (replay.value ? frameAt(replay.value, t.value) : null))
const towerPos = computed(() => new Map(props.towers.map((tw) => [tw.optionId, tw])))
const fx = computed(() => {
  if (!animate.value || !replay.value || !fxLine.value || !frame.value) return null
  const at = new Map(frame.value.enemies.map((e) => [e.id, e]))
  return fxFrame(fxLine.value, replay.value.doc, t.value, (id) => at.get(id) ?? null)
})
/** Shot lines of towers without an animation (unknown kind), or all of them when animations are off. */
const plainShots = computed(() => (frame.value?.shots ?? []).filter((sh) => !animate.value
  || kindOf(towerPos.value.get(sh.towerId)?.towerType ?? '') === 'other'))

/** U3-2: the frame for the map's moving layer and tower weapons (read by ReplayOverlay and TowerSprite only). */
provide(REPLAY_VIEW, computed(() => (frame.value
  ? { frame: frame.value, fx: fx.value, plainShots: plainShots.value, towerPos: towerPos.value, t: t.value }
  : null)))

async function load() {
  stop()
  loading.value = true
  error.value = null
  try {
    const res = await api.simulate({ ...props.request, wave: wave.value, events: true })
    if (!res?.replay) throw new Error('serveris neatgrieza replay')
    replay.value = buildReplay(res.replay as ReplayDoc)
    fxLine.value = buildFx(replay.value.doc, replay.value.duration)
    t.value = 0
    play()
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
    replay.value = null
    fxLine.value = null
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
        <label class="inline"><input v-model="animate" type="checkbox" data-test="replay-fx" /> animācijas</label>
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
        <span :class="{ 'base-hit': fx?.leaking }" data-test="replay-base">bāzes HP <strong>{{ frame.baseHp }}</strong> / {{ replay.doc.baseHp }}</span>
        <span>uz kartes {{ frame.enemies.length }}</span>
        <span>nogalināti {{ frame.killed }}</span>
        <span>izlaisti {{ frame.leaked }}</span>
        <span>parādījušies {{ frame.spawned }} / {{ replay.tracks.length }}</span>
      </div>
      <MapView :scenario="scenario" :towers="towers">
        <template #overlay="{ c, s }">
          <ReplayOverlay :c="c" :s="s" />
        </template>
      </MapView>
      <p v-if="fx" class="legend-line" data-test="replay-legend">Pretinieki: goblins ar vāli = parasts (N), oranžs
        skrējējs = ātrs (F), bruņinieks ar vairogu = bruņots (A), liels ogrs ar ragiem = tanks (T); zils aplis zem kājām
        un bālākas krāsas = palēnināts (Ice); balts uzzibsnījums = trāpījums; josla = atlikušais HP. Šāviņi: bulta
        (Archer), lode ar sprādzienu (Cannon), zibens un ķēde (Magic), sals (Ice). Animācija tikai attēlo simulatora
        notikumus; šāviņa ceļš starp šāvienu un trāpījumu ir interpolēts.</p>
      <p v-else class="legend-line">Pretinieki: N parasts · F ātrs · A bruņots · T tanks; zila mala = palēnināts (Ice);
        josla = atlikušais HP; līnija = šāviens.</p>
    </template>
  </div>
</template>

<style scoped>
.controls { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; margin-bottom: 4px; }
.controls input[type='number'] { width: 64px; }
.scrub { flex: 1 1 200px; }
.hud { display: flex; flex-wrap: wrap; gap: 4px 16px; font-size: 13px; margin: 6px 0; font-variant-numeric: tabular-nums; }
.base-hit strong { color: #e5484d; }
.legend-line { font-size: 12px; color: #666666; margin: 6px 0 0; }
</style>
