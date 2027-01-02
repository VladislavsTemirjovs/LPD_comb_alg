<script setup lang="ts">
// P1-I3 — plays back one wave of the independent battle simulation from the backend's timestamped event log
// (POST /api/simulate with wave + events). Pause, speed and wave selection; nothing is re-simulated here.
// U3-4: or the whole battle (waves 1…50 with the base HP carried over, POST /api/simulate without wave).
import { computed, onUnmounted, provide, ref, shallowRef, watch } from 'vue'
import { api, type Scenario } from '../api'
import type { PlacedTower } from '../geometry'
import { baseDestroyed, buildReplay, frameAt, waveAt, waveMarks, type Replay, type ReplayDoc, type WaveMark } from '../replay'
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

/** Up to 64×: a whole XL battle lasts about an hour of battle time (U3-4). */
const SPEEDS = [0.5, 1, 2, 4, 8, 16, 32, 64]
const wave = ref(props.defaultWave)
const speed = ref(2)
const t = ref(0)
const playing = ref(false)
const loading = ref(false)
const error = ref<string | null>(null)
// shallowRef: a full battle holds ~27 000 events; a deep ref would wrap them all in reactive proxies and slow every frame
const replay = shallowRef<Replay | null>(null)
const fxLine = shallowRef<FxTimeline | null>(null)
/** U3-4: what is loaded — one independent wave or the whole battle. */
const mode = ref<'wave' | 'full'>('wave')
const marks = shallowRef<WaveMark[]>([])
const fallen = shallowRef<WaveMark | null>(null)
/** U3-1: animated enemies, towers, projectiles and effects; off by default when the OS asks for reduced motion. */
const animate = ref(!(typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches))
let raf = 0
let last = 0

watch(() => props.defaultWave, (w) => { wave.value = w })
watch(() => props.request, () => { stop(); replay.value = null }, { deep: true })

const frame = computed(() => (replay.value ? frameAt(replay.value, t.value) : null))
const currentWave = computed(() => waveAt(marks.value, t.value))
const baseFallen = computed(() => fallen.value != null && t.value >= fallen.value.t)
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

/** Loads one wave (full = false) or the whole battle (full = true) and starts playing. */
async function load(full = false) {
  stop()
  loading.value = true
  error.value = null
  try {
    const body = full ? { ...props.request, events: true } : { ...props.request, wave: wave.value, events: true }
    const res = await api.simulate(body)
    if (!res?.replay) throw new Error('serveris neatgrieza replay')
    const doc = res.replay as ReplayDoc
    replay.value = buildReplay(doc)
    fxLine.value = buildFx(doc, replay.value.duration)
    marks.value = waveMarks(doc)
    fallen.value = baseDestroyed(doc)
    mode.value = full ? 'full' : 'wave'
    if (full && speed.value < 16) speed.value = 16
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

/** U3-4: jump to the start of a wave (keeps playing if it was). */
function jumpTo(waveNo: number) {
  const m = marks.value.find((x) => x.wave === waveNo)
  if (m) t.value = m.t
}
/** Battle time as m:ss (or seconds with two decimals below a minute). */
function clock(sec: number): string {
  if (replay.value && replay.value.duration < 60) return `${sec.toFixed(2)} s`
  const m = Math.floor(sec / 60)
  return `${m}:${String(Math.floor(sec - m * 60)).padStart(2, '0')}`
}

</script>

<template>
  <div class="replay" data-test="replay">
    <div class="controls">
      <label class="inline">Vilnis
        <input v-model.number="wave" type="number" min="1" :max="waves" data-test="replay-wave" />
      </label>
      <button type="button" :disabled="loading" data-test="replay-load" @click="load(false)">
        {{ loading ? 'Ielādē…' : 'Atskaņot vilni' }}</button>
      <button type="button" :disabled="loading" data-test="replay-load-full" @click="load(true)">
        Atskaņot visu kauju</button>
      <template v-if="replay">
        <button type="button" data-test="replay-toggle" @click="playing ? stop() : play()">
          {{ playing ? 'Pauze' : 'Turpināt' }}</button>
        <label class="inline">Ātrums
          <select v-model.number="speed" data-test="replay-speed">
            <option v-for="s in SPEEDS" :key="s" :value="s">{{ s }}×</option>
          </select>
        </label>
        <label class="inline"><input v-model="animate" type="checkbox" data-test="replay-fx" /> animācijas</label>
        <label v-if="mode === 'full'" class="inline">Pāriet uz
          <select :value="currentWave ?? undefined" data-test="replay-jump"
                  @change="jumpTo(Number(($event.target as HTMLSelectElement).value))">
            <option v-for="m in marks" :key="m.wave" :value="m.wave">{{ m.wave }}. vilni</option>
          </select>
        </label>
        <input v-model.number="t" class="scrub" type="range" min="0" :max="replay.duration" step="0.05"
               :list="mode === 'full' ? 'replay-wave-marks' : undefined"
               aria-label="Kaujas laiks" data-test="replay-scrub" @input="stop()" />
        <!-- wave starts as tick marks on the time slider -->
        <datalist v-if="mode === 'full'" id="replay-wave-marks">
          <option v-for="m in marks" :key="m.wave" :value="m.t" />
        </datalist>
      </template>
    </div>
    <p class="hint"><b>Vilnis</b> — neatkarīgs vilnis (bāze sāk ar pilnu HP, GAME_RULES §4.2). <b>Visa kauja</b> — viļņi
      1…{{ waves }} pēc kārtas ar uzkrātu bāzes HP, kā kaujas rezultātā; beidzas, kad bāze krīt. Pozīcijas starp
      notikumiem interpolētas pa maršrutu; fizika netiek pārrēķināta.</p>
    <p v-if="error" class="error" data-test="replay-error">{{ error }}</p>
    <template v-if="replay && frame">
      <div class="hud" data-test="replay-hud">
        <span v-if="currentWave != null" data-test="replay-current-wave">vilnis <strong>{{ currentWave }}</strong><template
          v-if="mode === 'full'"> / {{ waves }}</template></span>
        <span>t = {{ clock(frame.t) }} / {{ clock(replay.duration) }}</span>
        <span :class="{ 'base-hit': fx?.leaking }" data-test="replay-base">bāzes HP <strong>{{ Math.max(0, frame.baseHp) }}</strong> / {{ replay.doc.baseHp }}</span>
        <span>uz kartes {{ frame.enemies.length }}</span>
        <span>nogalināti {{ frame.killed }}</span>
        <span>izlaisti {{ frame.leaked }}</span>
        <span>parādījušies {{ frame.spawned }} / {{ replay.tracks.length }}</span>
        <span v-if="baseFallen" class="fallen" data-test="replay-fallen">bāze krita {{ fallen?.wave }}. vilnī</span>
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
.fallen { color: #b3261e; font-weight: 600; }
.legend-line { font-size: 12px; color: #666666; margin: 6px 0 0; }
</style>
