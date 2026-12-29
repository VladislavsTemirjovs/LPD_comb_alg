<script setup lang="ts">
import { weightLabel, type JobStatus } from '../api'
import { ALGORITHM_LABELS, PHASE_LABELS, num, seconds } from '../labels'

defineProps<{ job: JobStatus | null; error: string | null; errorDetails: string[] }>()
</script>

<template>
  <section class="panel job">
    <h2>Darbs</h2>
    <div v-if="error" class="error" data-test="error">
      {{ error }}
      <ul v-if="errorDetails.length">
        <li v-for="d in errorDetails" :key="d">{{ d }}</li>
      </ul>
    </div>
    <p v-if="!job" class="hint">Vēl nav palaists neviens darbs.</p>
    <dl v-else>
      <dt>Fāze</dt>
      <dd data-test="phase" :class="`phase-${job.phase}`">{{ PHASE_LABELS[job.phase] ?? job.phase }}
        <small>({{ job.solverStatus }})</small></dd>
      <dt>Labākais score</dt>
      <dd data-test="bestScore">{{ job.bestScore ?? '–' }}
        <span v-if="job.feasible === false" class="bad">nederīgs</span></dd>
    </dl>
    <details v-if="job" class="section" data-test="job-details">
      <summary>Timefold detaļas</summary>
      <dl>
        <dt>Uzlabojumi</dt>
        <dd>{{ job.bestUpdates }}</dd>
        <dt>Sagatavošana</dt>
        <dd>{{ seconds(job.prepareMillis) }}</dd>
        <dt>Risināšana</dt>
        <dd>{{ seconds(job.solvingMillis) }} no {{ job.spentLimitSeconds }} s
          (apstājas pēc {{ job.unimprovedSpentLimitSeconds }} s bez uzlabojuma)</dd>
        <dt>Novērtētie gājieni</dt>
        <dd>{{ num(job.moveEvaluationCount) }} <small>({{ num(job.moveEvaluationSpeed) }}/s)</small></dd>
        <dt>Konfigurācija</dt>
        <dd>{{ job.scenarioId }}, {{ weightLabel(job.weights) }}, {{ ALGORITHM_LABELS[job.algorithm] ?? job.algorithm }},
          budžets {{ job.budget }}, ≤ {{ job.maxTowers }} torņi</dd>
      </dl>
    </details>
    <dl v-if="job && job.error">
      <dt>Kļūda</dt>
      <dd class="bad">{{ job.error }}</dd>
    </dl>
  </section>
</template>

<style scoped>
details.section { margin-top: 8px; }
details.section > summary { cursor: pointer; font-weight: 600; }
</style>
