<script setup lang="ts">
import { computed, ref } from 'vue'
import type { ConstraintScore, CriterionScore } from '../api'
import { CRITERION_LABELS, num, pct } from '../labels'

const props = defineProps<{ criteria: CriterionScore[]; softScore: number; constraints: ConstraintScore[] | null }>()

const hovered = ref<string | null>(null)
const open = ref<Set<string>>(new Set())

/** Shared scale: the bars start at 0, so a negative S8 contribution extends to the left of the baseline. */
const scale = computed(() => {
  const vals = props.criteria.map((c) => c.points)
  const min = Math.min(0, ...vals)
  const max = Math.max(0, ...vals, 1)
  return { min, max, span: max - min }
})
const zeroPct = computed(() => ((0 - scale.value.min) / scale.value.span) * 100)
function bar(c: CriterionScore) {
  const w = (Math.abs(c.points) / scale.value.span) * 100
  const left = c.points >= 0 ? zeroPct.value : zeroPct.value - w
  return { left: `${left}%`, width: `${Math.max(w, 0.4)}%` }
}
const hard = computed(() => (props.constraints ?? []).filter((k) => k.hard !== 0))
const sortedConstraints = computed(() => [...(props.constraints ?? [])]
  .sort((a, b) => (a.hard !== 0 ? -1 : 0) - (b.hard !== 0 ? -1 : 0) || Math.abs(b.soft) - Math.abs(a.soft)))
function toggle(name: string) {
  const s = new Set(open.value)
  if (s.has(name)) s.delete(name)
  else s.add(name)
  open.value = s
}
</script>

<template>
  <div class="breakdown viz-root">
    <p class="caption">Katra kritērija ieguldījums soft score punktos (summa = {{ num(softScore) }}).
      Josla sākas pie 0; negatīvs ieguldījums (piem., S8 lieki pārklājoši pāri) iet pa kreisi.</p>
    <div class="bars" data-test="bars">
      <div v-for="c in criteria" :key="c.criterion" class="bar-row" @mouseenter="hovered = c.criterion"
           @mouseleave="hovered = null">
        <span class="bar-label">{{ CRITERION_LABELS[c.criterion] ?? c.criterion }}</span>
        <span class="track">
          <span class="zero" :style="{ left: `${zeroPct}%` }" />
          <span class="bar" :class="{ neg: c.points < 0, active: hovered === c.criterion }" :style="bar(c)" />
        </span>
        <span class="bar-value">{{ num(c.points) }}</span>
        <span v-if="hovered === c.criterion" class="tooltip" role="tooltip">
          S<sub>c</sub> = {{ num(c.raw) }}<template v-if="c.bound != null">, U<sub>c</sub> = {{ num(c.bound) }},
            S<sub>c</sub>/U<sub>c</sub> = {{ pct(c.normalized) }}</template>; svars {{ c.weight }} →
          {{ num(c.points) }} punkti
        </span>
      </div>
    </div>

    <template v-if="constraints">
      <h3>Timefold ierobežojumu analīze</h3>
      <p v-if="hard.length" class="hard-warning" data-test="hard">
        Nederīgs izkārtojums: {{ hard.map((h) => `${h.constraint} (${h.matchCount}×, ${h.hard} hard)`).join('; ') }}
      </p>
      <table data-test="constraints">
        <thead><tr><th>Ierobežojums</th><th>Hard</th><th>Soft</th><th>Sakritības</th><th /></tr></thead>
        <tbody>
          <template v-for="k in sortedConstraints" :key="k.constraint">
            <tr :class="{ 'hard-row': k.hard !== 0 }">
              <td>{{ k.constraint }}</td>
              <td class="n">{{ num(k.hard) }}</td>
              <td class="n">{{ num(k.soft) }}</td>
              <td class="n">{{ k.matchCount }}</td>
              <td><button v-if="k.matches.length" type="button" class="link" @click="toggle(k.constraint)">
                {{ open.has(k.constraint) ? 'slēpt' : 'rādīt' }}</button></td>
            </tr>
            <tr v-if="open.has(k.constraint)" class="matches">
              <td colspan="5">
                <ul>
                  <li v-for="(m, i) in k.matches" :key="i">{{ m.score }} — {{ m.facts.join(', ') || '(viss izkārtojums)' }}</li>
                </ul>
                <small v-if="k.matchCount > k.matches.length">rādītas {{ k.matches.length }} no {{ k.matchCount }}</small>
              </td>
            </tr>
          </template>
        </tbody>
      </table>
    </template>
  </div>
</template>

<style scoped>
.viz-root { --series-1: #257de0; --text-secondary: #666666; --grid: #e3e5ea; }
.caption { font-size: 12px; color: var(--text-secondary); margin: 0 0 8px; }
.bars { display: grid; gap: 6px; }
.bar-row { position: relative; display: grid; grid-template-columns: 200px 1fr 80px; gap: 8px; align-items: center; font-size: 13px; padding: 2px 0; }
.bar-label { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.track { position: relative; height: 14px; }
.zero { position: absolute; top: -3px; bottom: -3px; width: 1px; background: var(--text-secondary); }
.bar { position: absolute; top: 0; height: 14px; background: var(--series-1); border-radius: 0 4px 4px 0; }
.bar.neg { border-radius: 4px 0 0 4px; }
.bar.active { filter: brightness(0.85); }
.bar-value { text-align: right; font-variant-numeric: tabular-nums; }
.tooltip { position: absolute; z-index: 2; left: 208px; top: 22px; background: #1d2433; color: #fff; font-size: 12px; padding: 6px 8px; border-radius: 4px; pointer-events: none; }
.hard-warning { color: #b3261e; background: #fbeceb; padding: 6px 10px; border-radius: 4px; font-size: 13px; }
.hard-row td { color: #b3261e; font-weight: 600; }
.matches ul { margin: 0; padding-left: 18px; font-size: 12px; }
button.link { background: none; border: none; color: #2f5fb3; padding: 0; cursor: pointer; font-size: 12px; }
</style>
