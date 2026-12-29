# Benchmark results (D2–D6, P1; 2026-12-28 … 2026-12-29)

Dataset `datasets/d1` (generator `d1-gen-2`): 5 size classes × 5 seeds — seeds 1–2 train, 3 validation, 4–5 test.
Rules `r1-0.2`. Machine: Intel i5-1335U (2P + 8E cores), 16 GB RAM, Windows 11, OpenJDK 21.0.13, Timefold Solver
Enterprise 2.9.0, one solver thread per run. Raw rows: `results/*.csv`, `d3/*.csv`; tables below are produced
with `analyze.py`.

*Gap* = best soft score seen for the instance (all runs, same weights) − the run's soft score; for XS the best seen
equals the exact optimum. *Hits* = runs (of 25) that reach that best. *Waves* = waves survived in the independent
50-wave battle of the final layout (base HP 100).

## 1. Algorithms (weights PROFILE_S1_S8, construction heuristic start, 5 seeds)

Equal wall time (XS 5 s, S 10 s, M 15 s, L 20 s, XL 30 s; one process alone on the machine), `results/d2-time.csv`:

| Class | CH only | LA | HC | TS | SA | Waves: CH → best local search |
|---|---:|---:|---:|---:|---:|---:|
| XS | 36 873 | 119 · 24 | 353 · 18 | **0 · 25** | 70 · 22 | 29.4 → 29.3 |
| S | 55 920 | 390 · 21 | 3 188 · 10 | **0 · 25** | 1 312 · 16 | 36.4 → 37.4 |
| M | 57 362 | 1 500 · 9 | 3 589 · 4 | **227 · 16** | 1 027 · 15 | 44.2 → 46.5 |
| L | 45 885 | 2 836 · 4 | 2 455 · 8 | 2 161 · 0 | **1 810 · 10** | 37.8 → 43.1 |
| XL | 32 393 | 7 607 · 0 | 3 429 · 11 | 3 487 · 0 | **1 726 · 10** | 44.8 → 48.2 |

Cells: mean gap · hits. Equal number of evaluated moves (XS 250k, S 850k, M 1.1M, L/XL 1.5M; reproducible,
`results/d2-moves-*.csv`) gives the same order: Tabu Search is best on XS–M, Simulated Annealing on L–XL.

Initial solutions (`results/d2-init.csv`, XS–M, equal moves): the custom greedy start has exactly the score of
Timefold's first-fit construction heuristic on every instance; from a random start (16–18 waves) the local search
recovers fully on XS/S, and on M Tabu Search from a random start is the best combination (gap 101, 22/25 hits).

## 2. Exact optimum and battle reference (XS)

`ExactEnumerator` enumerates all 23–32 million feasible layouts per XS instance (6–13 s); every instance has exactly
one optimal layout, and Tabu Search reaches it in all 25 runs. `BattleOracle` searches on the battle outcome
directly (hill climbing, 8 restarts; a lower bound of the battle optimum). Waves survived:

| Layout | s1 | s2 | s3 | s4 | s5 | Mean |
|---|---:|---:|---:|---:|---:|---:|
| Exact optimum, S1–S3 | 28 | 29 | 31 | 26 | 30 | 28.8 |
| Exact optimum, S1–S5 (= S1–S7) | 29 | 31 | 30 | 30 | 31 | 30.2 |
| Exact optimum, S1–S8 | 28 | 30 | 29 | 30 | 28 | 29.0 |
| Battle reference search | 32 | 33 | 33 | 31 | 34 | **32.6** |

## 3. Weight calibration (D3) and ablation on the test instances

Only the weights w1–w8 are calibrated (formulas fixed). Objective: mean waves, then mean base HP.
112 candidates (4 profiles, 8 single criteria, 100 uniform random points of the simplex, `d3/candidates-w42.txt`)
on the XS/S/M train instances → top 20 + profiles also on L/XL train → top 5 + profiles on validation (3 solver
seeds) → the winner **CAL = S1 0, S2 2, S3 4, S4 5, S5 1, S6 1, S7 2, S8 5** and the profiles on the 10 test
instances × 5 seeds (Tabu Search, equal moves), `d3/d3-test.csv`:

| Weights | Waves | Base HP | XS | S | M | L | XL |
|---|---:|---:|---:|---:|---:|---:|---:|
| S1–S3 | 38.74 | 6.4 | 28.0 | 37.0 | 40.9 | 44.7 | 43.1 |
| S1–S5 | 39.58 | 17.3 | 30.5 | 36.5 | 42.5 | 46.5 | 41.9 |
| S1–S7 | 39.06 | 2.0 | 30.5 | 36.5 | 42.5 | 44.5 | 41.3 |
| S1–S8 (equal) | 39.50 | 10.5 | 29.0 | 35.5 | 43.1 | 45.4 | 44.5 |
| CAL | **40.56** | **23.6** | 28.0 | 35.0 | 43.5 | 49.2 | 47.1 |

Per test instance (mean over seeds) CAL beats S1–S8 on 7 of 10 instances but S1–S5 on only 4 of 10 (5 worse):
the gain comes from the large maps and is not statistically conclusive.

## 4. Weight calibration from data (D6)

Goal: weights w1–w8 with a stated, reproducible justification instead of "the best of many random tries" (D3).
Because the soft score is linear, `Q(L) = Σ_c (w_c/Σw) · f_c(L)` with the normalised criterion values
`f_c = raw_c / U_c`, the solver needs weights that **order layouts the way the battle does**. That is a learning-to-rank
problem that can be fitted from data without running the solver.

**Data (D6a, `LayoutSampler`).** 40 maps of the d1 family: train = seeds 1, 2, 3, 6, 7, 8 (30 maps), validation =
seeds 4, 5 (10 maps; the D3 test maps, already reported once). Per map 300 random feasible layouts, the final layouts of
40 short solver runs with different weights (Tabu Search / Simulated Annealing) and 5 small feasible changes of each
solver layout: 21 600 layouts, each with f1…f8 and the full 50-wave battle (`d6/d6-samples-*.csv`). A test checks that
`Σ (w_c/Σw) f_c` equals the Timefold soft score up to rounding. A fresh test set **test2** (seeds 11–15, 25 maps) was
generated and not looked at before the weights were frozen.

> **Methodological note — which result is independent.** The validation maps (d1 seeds 4–5) are the maps that were
> the D3 *test* set. D6 reused them to choose λ and the weight vector, so they are no longer a clean test set and the
> D6c validation result below is supporting evidence only. **The main independent test of D6 is test2** (d6 maps,
> seeds 11–15): no calibration (neither D3 nor D6) saw these maps before the weights were frozen (D6-2), and every
> conclusion about the weights rests on test2.

**Model (D6b, `d6/calibrate.py`).** Pairwise logistic ranking with non-negative weights:
minimise `Σ log(1 + exp(−w·(f_a − f_b))) + λ|w|²` over pairs of layouts of the same map with battle outcome
`y_a > y_b` (`y = waves + baseHp/101`, decision D-Q2); the same number of pairs per map; λ chosen on validation.
Uncertainty: 95 % cluster bootstrap over training maps (200 resamples).

| Criterion | S1 | S2 | S3 | S4 | S5 | S6 | S7 | S8 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Spearman with battle (within map) | 0.94 | 0.81–0.89 | 0.93–0.95 | 0.92–0.97 | 0.92–0.96 | 0.84–0.90 | −0.44…−0.70 | −0.16…+0.67 |
| VIF (collinearity) | 248 | 24 | 202 | 47 | 35 | 32 | 1.6 | 1.2 |
| **REG weight** | 0.14 | 0.07 | 0.16 | 0.22 | 0.21 | 0.00 | 0.00 | 0.20 |
| 95 % CI | 0.12–0.15 | 0.04–0.09 | 0.13–0.19 | 0.19–0.25 | 0.18–0.25 | 0.00–0.02 | 0.00 | 0.18–0.23 |

As integers (only ratios matter): **REG = S1 14, S2 7, S3 16, S4 22, S5 21, S6 0, S7 0, S8 20.** S1 and S3 are nearly
interchangeable (VIF > 200; the variant fitted on near-optimal layouts only, REG-NEAR, gives S1 0 / S3 31), so only
their sum (~0.30) is interpretable. Objective weighting methods that ignore the battle — CRITIC (Diakoulaki et al.
1995) and Shannon entropy — put the largest weight on S7 and rank layouts worse than equal weights (pairwise accuracy
0.78 / 0.83 vs 0.87; REG 0.94). Per-class weights: leave-one-class-out shows that weights learned on the other four
classes rank the held-out class better than that class's own weights in all five classes, so one universal vector is
used.

**Validation with the solver (D6c).** 10 validation maps × 5 seeds, Tabu Search, equal moves as in D3 (reference rows
reused from D3 after checking that they reproduce identically). REG 40.76 waves vs equal S1–S8 39.50: +1.44,
95 % CI [+0.62, +2.60], 8 better / 2 equal / 0 worse, Wilcoxon p = 0.008. Sensitivity: changing any REG weight by
×0.5 or ×1.5 (zero weights +10) changes the result by at most 0.63 waves and never significantly, except S8 × 1.5
(−1.49 waves, 0/3/7, p = 0.016). REG was frozen as the primary candidate before test2 (decision D6-2). These maps were used for selection (see the
note above), so this is not an independent test.

**Final test on unseen maps (D6d, test2: 25 maps × 5 seeds, `d6/d6d-test2.csv`).**

| Weights | Waves | XS | S | M | L | XL | Mean rank | Δy vs S1–S8 [95 % CI] | W/T/L | Wilcoxon p (Holm) |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|---|
| **REG** | **43.67** | 32.6 | **38.6** | 50.0 | 47.3 | **49.9** | **3.20** | +0.98 [−0.44, +2.32] | 14/5/6 | 0.028 (0.17) |
| REG-NEAR | 43.50 | 32.8 | 38.4 | 50.0 | 46.6 | 49.7 | 3.76 | +0.76 [−0.93, +2.19] | 12/6/7 | 0.099 (0.49) |
| S1–S8 (equal) | 42.89 | 31.8 | 36.4 | 49.3 | **48.1** | 48.8 | 4.80 | — | — | — |
| S1–S5 | 42.62 | 32.8 | 37.2 | 50.0 | 44.4 | 48.8 | 3.64 | −0.15 [−1.65, +1.10] | 14/6/5 | 0.23 (0.91) |
| S1–S7 | 42.62 | 32.6 | 36.6 | 50.0 | 45.3 | 48.6 | 4.32 | −0.22 | 14/4/7 | 0.65 |
| S1–S3 | 42.52 | 32.6 | 36.0 | 50.0 | 45.9 | 48.1 | 5.10 | −0.33 | 11/4/10 | 0.86 |
| CAL (D3) | 42.22 | 29.0 | 35.6 | 50.0 | 46.6 | 49.9 | 5.06 | −0.57 [−2.13, +0.77] | 12/1/12 | 0.75 |
| ENTROPY | 40.65 | 26.8 | 34.4 | 48.8 | 44.4 | 48.8 | 6.82 | −2.33 [−3.61, −1.20] | 2/5/18 | 0.0002 (0.0015) |
| CRITIC | 34.91 | 24.4 | 31.2 | 47.0 | 45.6 | 26.4 | 8.30 | −8.12 [−11.99, −4.82] | 0/1/24 | <0.0001 (0.0001) |

Δy = mean over maps of (y − y of S1–S8), y = waves + baseHp/101, per map the mean of 5 seeds; W/T/L = maps where
the vector is better / equal / worse than S1–S8; Holm correction over the eight comparisons. Friedman over
all 9 vectors χ² = 77.9, p = 1.3·10⁻¹³; over the 7 vectors without CRITIC/entropy χ² = 18.3, p = 0.0055.
The pre-registered primary comparison REG vs S1–S8 is significant on its own (one-sided Wilcoxon p = 0.014), but
the bootstrap CI of the mean difference includes 0 and the difference does not survive Holm correction over all eight
comparisons. The mean is pulled down by one map (l-s12, −11.3 waves): with four of five seeds REG leaves the third
route without a tower and the base falls in wave 33, while equal weights survive to 47–48 — the low weight of S2
(weakest-route coverage, 0.07) is right on average but allows this rare failure. The D3 vector CAL did not generalise
(−0.57). Magic/Ice appear only with S8-heavy weights (CAL 30/125 runs, REG 10/125, profiles 0/125). The M class of
test2 is almost trivial (nearly all runs survive 50 waves), which lowers the power of the test.

**Answer to "how are the weights justified":** they are the coefficients of a ranking model of the battle outcome,
with bootstrap confidence intervals, chosen on validation maps (the reused D3 test maps) and confirmed on the unseen test2 maps (seeds 11–15) — the
independent test; criteria with no
evidence (S6, S7) get weight 0; criterion-only weighting methods (CRITIC, entropy) are measurably worse. The gain over
equal weights is about one wave (≈ 2 %) and is consistent on S, XL and most L maps, but not large.

## 5. Local search move sets (P1-N1, P1-N2)

Test2 (25 maps, seeds 11–15), Tabu Search, CH start, PROFILE_REG, 5 seeds, equal number of evaluated moves per class
(as D6d: XS 250 000, S 850 000, M 1 100 000, L/XL 1 500 000). Only the local search neighbourhood differs
(`--neighborhoods`, `solver/Neighborhood.java`):

- FULL: change, double change, SynergyMove (the shipped `solverConfig.xml`);
- NO_SYNERGY: change and double change, without SynergyMove;
- NEARBY: FULL plus NearbyMove (a built tower moves to a cell within Chebyshev distance 2, any type);
- CHANGE_ONLY: single change moves only.

| class | FULL waves | CHANGE_ONLY | NEARBY | NO_SYNERGY | FULL soft | CHANGE_ONLY | NEARBY | NO_SYNERGY |
|---|---|---|---|---|---|---|---|---|
| XS | 32.60 | 33.32 | 32.60 | 32.60 | 710 855 | 659 156 | 710 855 | 710 855 |
| S | 38.60 | 35.20 | 38.60 | 38.60 | 648 131 | 539 304 | 648 131 | 648 131 |
| M | 50.00 | 50.00 | 50.00 | 50.00 | 571 277 | 497 346 | 570 309 | 571 105 |
| L | 47.28 | 47.36 | 46.60 | 48.72 | 590 610 | 547 437 | 591 137 | 591 142 |
| XL | 49.88 | 46.80 | 50.00 | 50.00 | 433 452 | 395 569 | 434 239 | 434 605 |
| all | 43.67 | 42.54 | 43.56 | 43.98 | 590 865 | 527 762 | 590 934 | 591 167 |

Paired against FULL (125 instance × seed pairs; Wilcoxon two-sided, Holm over the three move sets, 95 % cluster
bootstrap CI over maps). Friedman over the four sets: waves p = 7.7e-8, soft p = 1.0e-47.

| move set | waves d [CI] | better/worse/tie | p (Holm) | soft d [CI] | better/worse/tie | p (Holm) |
|---|---|---|---|---|---|---|
| CHANGE_ONLY | −1.14 [−2.26, −0.15] | 17/45/63 | 4.2e-5 | −63 103 [−78 789, −45 700] | 5/105/15 | 4.4e-19 |
| NEARBY | −0.11 [−0.41, +0.07] | 1/1/123 | 1 | +69 [−550, +599] | 39/12/74 | 0.0036 |
| NO_SYNERGY | +0.31 [−0.05, +0.96] | 4/2/119 | 0.38 | +302 [−121, +789] | 36/14/75 | 0.0053 |

Mean evaluated moves per second: FULL 31 916, CHANGE_ONLY 68 156, NEARBY 19 836, NO_SYNERGY 20 765 (runs shared the
CPU with 8 threads and other jobs, so these speeds are indicative only; the comparison itself is move-controlled).
Reproducibility: the 125 FULL runs are identical (soft, waves, layout) to the PROFILE_REG rows of D6d.

Findings:
- The double change move is essential: without it (CHANGE_ONLY) the soft score is 10.7 % lower and the battle
  1.1 waves worse. On XS alone CHANGE_ONLY battles better (33.3 vs 32.6) despite a lower soft score — another case
  of soft score and battle disagreeing on small maps.
- SynergyMove (P1-N2) does not help at an equal move budget: without it the soft score is slightly higher (36/14
  pairs, median effect significant, mean CI includes 0) and the battle not worse. The battle differences come almost
  only from d1-l-s12, the map where PROFILE_REG can leave route 3 uncovered (D6d): 4 of its 5 seeds change. SynergyMove
  stays in the shipped configuration (decision B8-4) until a decision is taken; the result is reported as negative.
- NearbyMove (P1-N1) adds nothing measurable: soft +69 (39/12 pairs, significant median, CI includes 0), battle
  unchanged, and it slows move evaluation. Not proposed for the default configuration.
- Layouts differ between move sets in 120 of 125 pairs while the battle result is equal in 119–123: the battle is
  insensitive to the small soft-score differences that separate the neighbourhoods.

## 6. Re-verification with the final code (R-VER, 2026-12-29)

Purpose: check that the reported calibration and benchmark results still hold after all later changes (D6-3, P1,
U1 tower type limit H4, review fixes) and record the effort of each run: time, evaluated moves, **steps**, score
calculations and preparation time. Code: commit `463eecd` plus the uncommitted R-VER changes (`gitDirty = true` in
the manifests). Environment (`rever/*.env.json`): Java 21.0.13, Timefold Solver Enterprise 2.9.0, Windows 11 amd64,
Intel64 Family 6 Model 186 (12 logical CPUs), `-Xmx8g`. Files: `rever/`; comparison `rever/compare_rever.py`.

New `BenchmarkRunner` columns (appended after `layout`, old columns unchanged): `prepareMs` = building the plan
including loading/computing the evaluation cache; `chSteps`, `lsSteps` = completed steps of the construction
heuristic and local search phase; `lsBestStep` = local search step of the last improvement (−1 = none);
`scoreCalcs` = score calculations. A *step* is one accepted move; each step evaluates many moves, so step count ≠
evaluated moves (decision in CLAUDE.md). Every output file gets `<out>.env.json` (tool, arguments, threads, runs,
start/end, wall time, JVM, OS, CPU model, heap, Timefold version, git commit / dirty flag; no host, user,
environment values or license data).

| Check | Runs | Control | Threads | Wall time | Result |
|---|---|---|---|---|---|
| D6 calibration (`calibrate.py`, 21 600 + test2 layouts, 200 bootstrap) | 1 | — | 1 | 160 s | `calibration.json` **identical** (0 differences) |
| D6a layout samples, maps d1-xs-s1 and d1-m-s2 | 82 tasks, 1 080 rows | moves | 4 | 64 s | **1 080 / 1 080 rows identical** |
| D6d test2, S1–S8 and REG, TS (main independent test) | 250 | moves | 8 | 1 256 s | **250 / 250 rows identical** (score, layout, battle) |
| D2 equal moves, XS+S, LA/HC/TS/SA | 200 | moves | 8 | 464 s | **200 / 200 rows identical** |
| D2 equal wall time, XS+S, LA/HC/TS/SA/CH | 210 | time 5 s / 10 s | 1 | 1 511 s | not row-comparable; means within ±0.12 waves |
| Exact optimum XS (`ExactEnumerator`, S1–S8) | 5 maps | — | 1 | 9 s | same optima and waves 28/30/29/30/28; TS mean 704 547 = exact mean |

Effort per run on test2 (means of 25 runs; Tabu Search, equal evaluated moves):

| Class | Weights | Moves | Time s | Moves/s | CH steps | LS steps | LS best step | Score calc. | Prepare ms | Waves |
|---|---|---|---|---|---|---|---|---|---|---|
| XS | S1–S8 | 250 000 | 6.1 | 41 327 | 4 | 230 | 8 | 250 003 | 23 | 31.80 |
| XS | REG | 250 000 | 4.5 | 55 822 | 4 | 232 | 13 | 250 003 | 13 | 32.60 |
| S | S1–S8 | 850 000 | 29.1 | 29 277 | 6 | 798 | 55 | 850 003 | 55 | 36.40 |
| S | REG | 850 000 | 21.1 | 40 417 | 6 | 791 | 90 | 850 003 | 33 | 38.60 |
| M | S1–S8 | 1 100 000 | 43.3 | 25 446 | 8 | 1 053 | 377 | 1 100 003 | 85 | 49.32 |
| M | REG | 1 100 000 | 33.2 | 33 335 | 8 | 1 041 | 390 | 1 100 003 | 52 | 50.00 |
| L | S1–S8 | 1 500 000 | 65.3 | 23 110 | 10 | 1 374 | 586 | 1 500 003 | 473 | 48.08 |
| L | REG | 1 500 000 | 46.4 | 32 892 | 10 | 1 360 | 541 | 1 500 003 | 90 | 47.28 |
| XL | S1–S8 | 1 500 000 | 79.3 | 18 924 | 12 | 1 454 | 607 | 1 500 003 | 186 | 48.84 |
| XL | REG | 1 500 000 | 67.5 | 22 377 | 12 | 1 452 | 884 | 1 500 003 | 132 | 49.88 |

Steps by algorithm (D2, S class, 850 000 moves): HC 143 steps, SA 249, TS 783, LA 3 684 — the number of steps
differs 26× at the same number of evaluated moves, which is why equal *moves* (not steps) is the controlled budget.
Equal wall time on this machine (S class, 10 s): HC 702 395 moves, LA 764 975, SA 713 659, TS 656 511.

Observations:
- All move-limited results, the layout samples and the calibration are bit-for-bit reproducible with the final code,
  so the later changes (H4 tower type limit, P1 move selectors, weights-v2) did not alter any reported result.
- CH steps = number of slots (maxTowers); `scoreCalcs = moves + 3` (CH start/end and the initial score).
- On small maps the last improvement comes early (XS TS: step 8–13 of ~230; S: 55–90 of ~790): XS and S budgets are
  generous; on M–XL the best step is in the middle (377–884 of 1 041–1 454), the budget is still used.
- REG runs evaluate 30–40 % more moves per second than S1–S8 at the same budget; wall time per run falls by 15–29 %. Cause
  not measured (likely: S6/S7 have weight 0 in REG, and different layouts change the incremental cost). `prepareMs`
  is lower for REG partly because the S1–S8 runs went first and the cache files were already warm.
- Wall-time runs are not reproducible row by row: local search on XS evaluated 2.2–2.3× more moves/s than in the
  original D2 run (≈ 114 k vs 50 k) and on S 0.9–1.1×; mean soft changed by at most 0.07 % and mean waves by at most
  0.12. Wall-time comparisons
  therefore stay secondary to the equal-moves results.
- The re-run solver time of the test2 rows was 1.09× the original (machine state); the results are identical.

## 6b. Boundary of the AUTO algorithm choice (DEF-1, 2026-12-29)

The default algorithm `AUTO` uses Tabu Search on maps of at most 400 cells and Simulated Annealing above
(`Algorithm.AUTO_TABU_MAX_CELLS`), because D2 measured TS best on XS–M (≤ 256 cells) and SA best on L–XL (≥ 576).
Probe at the boundary itself: five 20×20 maps from the D1 generator with PROPOSED in-between parameters
(3 routes, 1 waypoint, obstacles 8 %, maxTowers 9, budget 550; `boundary/Gen20.java`, seeds 11–15) plus the built-in
`v08-m-20x20` (renamed `d1-v08-s0`); PROFILE_REG, CH start, 5 seeds, 1 300 000 evaluated moves per run, TS vs SA.
Files: `boundary/m20.csv`, `boundary/m20.csv.env.json`, `boundary/maps/`.

| Algorithm | Waves | y | Mean gap (soft) | Hits (best seen) | Mean time s |
|---|---:|---:|---:|---:|---:|
| Tabu Search | 47.33 | 47.74 | 875 | 20 / 30 | 77 |
| Simulated Annealing | 47.30 | 47.72 | 428 | 23 / 30 | 81 |

Per map the battle results are equal except d1-m20-s13 (TS 44.0, SA 43.8 waves); SA is closer to the best soft score
on 3 maps, TS on 1, equal on 2. At 20×20 the two algorithms are equivalent in battle and SA is slightly better in soft score, so the
boundary lies at about this size; 400 cells is kept (the battle, the primary measure, does not distinguish them).
Six maps are too few for a significance test; this is a plausibility check, not a calibration.

## 7. Findings and limitations

- Local search always improves the construction heuristic substantially; XS is solved exactly.
- No single algorithm is best for all sizes (Tabu Search ≤ M, Simulated Annealing ≥ L).
- A higher internal score does not imply a better battle on small maps: within one instance, the Spearman rank
  correlation of soft score and battle outcome is −1.0 to −0.98 on three XS instances, mixed on S, and mostly positive
  on M–XL. On XS the score optimum is 2.4–3.6 waves below the best battle layout found.
- Wave-based criteria (S4/S5) help; pairwise synergy (S8) and the calibrated weights help on large maps and hurt on
  small ones.
- D3 calibration (random search) rested on few instances and did not generalise (CAL −0.57 on test2). The D6
  regression weights did (Δy +0.98 vs equal weights, +0.78 in mean waves, best mean rank), but the effect is about one wave and borderline
  significant.
- The criteria S1–S6 are strongly collinear; individual S1/S3 weights are not identifiable, only their sum.
- A small weight on S2 lets the optimiser occasionally leave one route without a tower (l-s12): a minimum-coverage
  rule per route would be a natural extension.
- Difficulty is driven by route length, not budget; class budgets were chosen by the rule documented in
  `datasets/README.md`.
