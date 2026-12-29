# Benchmarks

Batch experiments for the Tower Defense placement optimizer. All tools live in
`backend/src/main/java/lv/towerdefense/bench/` and run from the compiled backend (no web server needed).
Instances are in [`../datasets/d1`](../datasets/d1) (see its README).

| Tool | What it does | Output |
|---|---|---|
| `ScenarioGenerator` | regenerates the D1 instance set deterministically (seed → map) and writes `manifest.json` with SHA-256 | `datasets/d1/*.json` |
| `InstanceProfiler` | per instance: evaluation-table precompute time and simulation count, heap, one reference LA run, battle | CSV on stdout |
| `BenchmarkRunner` | one row per run (instance × weights × algorithm × initial solution × seed × control) | CSV, appended (resumable) |
| `LayoutSampler` | D6: per instance random, solver and neighbour layouts with the normalised criteria f1…f8 and the battle result | CSV (`d6/d6-samples-*.csv`) |
| `d6/calibrate.py` | D6: correlations, VIF, pairwise ranking regression with bootstrap CIs, CRITIC/entropy, leave-one-class-out (numpy, scipy) | `d6/calibration.json` |
| `d6/compare.py` | D6: per-class means, Friedman, Wilcoxon + Holm, bootstrap CI against a baseline vector | stdout |
| `ManualComparison` | P1-I2: manual layouts from `p1/manual-layouts.json` (copied in the UI) against Timefold TS runs and optionally the battle oracle, same instance and settings | CSV (`p1/p1i2-manual.csv`) + summary |
| `ExactEnumerator` | exact static optimum of the soft score by full enumeration (XS only) and the battle of that optimum | CSV on stdout |

## Build the classpath once

```bash
cd backend
./mvnw -B -q compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt -Dmdep.includeScope=runtime
CP="target/classes;$(cat target/cp.txt)"        # use ':' instead of ';' on Linux/macOS
```

The evaluation tables (wave and pair tables) are cached in files keyed by a signature of the scenario, rules,
targeting, weights-independent parameters and budget. Point all tools to the same cache directory:
`-Dtd.cache.dir=../benchmarks/cache` (git-ignored). The first run of an instance computes its tables (see the
profiler's `waveComputeMs` / `pairComputeMs`); later runs load them, so solver timings never include precompute.

The solver needs the Timefold Enterprise license configured in the environment (see `../.env.example`); it is never
stored in this repository.

## Commands

```bash
J="java -Xmx8g -Dtd.cache.dir=../benchmarks/cache -cp $CP"

# instance set (reproducible; the test ScenarioGeneratorTest checks the committed files byte for byte)
$J lv.towerdefense.bench.ScenarioGenerator ../datasets/d1

# precompute cost + a 10 s reference run per instance
$J lv.towerdefense.bench.InstanceProfiler 10 ../datasets/d1/d1-m-*.json

# equal wall time (run alone on the machine, one process)
$J lv.towerdefense.bench.BenchmarkRunner --out results/d2-time.csv --control time \
   --limit xs=5,s=10,m=15,l=20,xl=30 --algorithms LA,HC,TS,SA,CH_ONLY --inits CH --seeds 0,1,2,3,4 \
   --weights PROFILE_S1_S8 --tag d2-time ../datasets/d1/*.json

# equal number of evaluated moves (CPU-independent, may run in parallel processes)
$J lv.towerdefense.bench.BenchmarkRunner --out results/d2-moves.csv --control moves \
   --limit xs=20000,s=40000 --algorithms LA,HC,TS,SA --inits CH --seeds 0,1,2,3,4 --tag d2-moves ...

# D6: layout samples for the weight calibration, the regression, and the final comparison on test2
$J lv.towerdefense.bench.LayoutSampler --out d6/d6-samples-d1.csv --random 300 --solver 40 --neighbors 5 --threads 4 ../datasets/d1/*.json
python d6/calibrate.py d6/d6-samples-d1.csv d6/d6-samples-d6.csv --boot 200 --out d6/calibration.json
$J lv.towerdefense.bench.BenchmarkRunner --out d6/d6d-test2.csv --control moves \
   --limit xs=250000,s=850000,m=1100000,l=1500000,xl=1500000 --algorithms TS --inits CH --seeds 0,1,2,3,4 \
   --threads 8 --weights-file d6/weights-d6d.txt --tag d6d ../datasets/d6/d1-*-s1[1-5].json
python d6/compare.py --labels d6/labels-d6.txt --baseline S1-S8 d6/d6d-test2.csv

# P1-N1/N2: local search move sets (FULL, without SynergyMove, + NearbyMove, single change only) on test2
$J lv.towerdefense.bench.BenchmarkRunner --out p1/p1n-test2.csv --control moves \
   --limit xs=250000,s=850000,m=1100000,l=1500000,xl=1500000 --algorithms TS --inits CH --seeds 0,1,2,3,4 \
   --threads 8 --weights PROFILE_REG --neighborhoods FULL,NO_SYNERGY,NEARBY,CHANGE_ONLY --tag p1n ../datasets/d6/d1-*-s1[1-5].json

# P1-I2: manual layouts (fill p1/manual-layouts.json from the UI first)
$J lv.towerdefense.bench.ManualComparison --manual p1/manual-layouts.json --out p1/p1i2-manual.csv --oracle 8

# R-VER: compare a re-run with the original rows (moves: identical rows; time: distributions; samples)
python rever/compare_rever.py moves d6/d6d-test2.csv rever/d6d-test2-rever.csv

# exact optimum on the smallest class
$J lv.towerdefense.bench.ExactEnumerator --weights PROFILE_S1_S8 ../datasets/d1/d1-xs-*.json
```

`--algorithms`: `LA` Late Acceptance, `HC` Hill Climbing, `TS` Tabu Search, `SA` Simulated Annealing,
`CH_ONLY` construction heuristic alone, `INIT_ONLY` the GREEDY/RANDOM layout without search (baselines).
`--inits`: `CH` (Timefold first-fit construction heuristic), `GREEDY` (best marginal soft score per slot),
`RANDOM` (seeded random feasible layout). `--weights`: a profile (`PROFILE_S1_S3`, `PROFILE_S1_S5`,
`PROFILE_S1_S7`, `PROFILE_S1_S8`) or an inline vector such as `S1=3,S2=1,S5=2`.

## CSV columns (`BenchmarkRunner`)

`tag, instance, class, split, weights, control, limit, algorithm, init, seed` identify the run;
`initHard, initSoft` = score of the initial layout; `hard, soft` = final score; `feasible` = hard score 0;
`timeMs` = solver time, `timeToBestMs` = time of the last improvement; `moves` = evaluated moves (all phases),
`movesPerSec`; `towers, price, budget`; `waves, baseHp, killed, leaked` = the independent 50-wave battle of the
final layout (base HP starts at 100); `layout` = the towers as `cell/type` separated by `;`.
Effort columns (R-VER, appended; absent in files written before 2026-12-29): `prepareMs` = plan building incl.
evaluation cache; `chSteps`, `lsSteps` = completed steps of the construction heuristic / local search (a step is one
accepted move, not one evaluated move); `lsBestStep` = local search step of the last improvement (−1 none);
`scoreCalcs` = score calculations. Each output also gets `<out>.env.json` (arguments, threads, wall time, JVM, OS,
CPU model, heap, Timefold version, git commit; no host, user or environment values).

Wall-time results depend on the machine: each results file is accompanied by the environment (JVM, CPU, RAM)
in the experiment notes. Move-limited runs are reproducible for a given seed.
