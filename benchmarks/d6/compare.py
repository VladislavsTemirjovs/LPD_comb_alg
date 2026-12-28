"""D6 — statistical comparison of weight vectors on real solver runs (BenchmarkRunner CSV files).

Unit of analysis = instance (block): per (weights, instance) the mean over solver seeds of
y = waves + baseHp / 101 (D-Q2: waves first, then base HP). Seeds are repeated measurements, not independent units.
  * mean waves / mean y per class and overall;
  * Friedman test over all weight vectors (blocks = instances), mean ranks;
  * paired Wilcoxon signed-rank test of every vector against the baseline, Holm-corrected;
  * mean difference to the baseline with a 95 % bootstrap CI (instances resampled), wins / ties / losses.
Usage: python compare.py --baseline LABEL [--labels labels.txt] [--split test2] files.csv ...
labels.txt: lines "LABEL<TAB>weights spec as written in the CSV" (e.g. "REG\tS1=12;S2=4;..."); unlabelled specs keep
their spec as label. A vector run only on some classes (per-class weights) is compared on those instances only.
Needs numpy and scipy.
"""
import csv
import sys
from collections import defaultdict

import numpy as np
from scipy.stats import friedmanchisquare, wilcoxon

CLASSES = ["xs", "s", "m", "l", "xl"]


def holm(pvals):
    order = np.argsort(pvals)
    adj = np.empty(len(pvals))
    running = 0.0
    for k, idx in enumerate(order):
        running = max(running, (len(pvals) - k) * pvals[idx])
        adj[idx] = min(1.0, running)
    return adj


def main(argv):
    opts, files = {}, []
    i = 0
    while i < len(argv):
        if argv[i].startswith("--"):
            opts[argv[i]] = argv[i + 1]
            i += 2
        else:
            files.append(argv[i])
            i += 1
    labels = {}
    if "--labels" in opts:
        for line in open(opts["--labels"], encoding="utf-8"):
            if line.strip() and not line.startswith("#"):
                name, spec = line.rstrip("\n").split("\t")
                labels[spec.strip()] = name.strip()
    split = opts.get("--split")
    runs = defaultdict(list)     # (label, instance) -> [y]
    waves = defaultdict(list)
    clazz = {}
    for fn in files:
        with open(fn, newline="", encoding="utf-8") as fh:
            for r in csv.DictReader(fh):
                if split and r["split"] != split:
                    continue
                if r["feasible"] != "true":
                    raise SystemExit(f"infeasible run in {fn}: {r}")
                lab = labels.get(r["weights"], r["weights"])
                y = int(r["waves"]) + int(r["baseHp"]) / 101.0
                runs[(lab, r["instance"])].append(y)
                waves[(lab, r["instance"])].append(int(r["waves"]))
                clazz[r["instance"]] = r["class"]
    names = sorted({k[0] for k in runs}, key=lambda n: list(labels.values()).index(n) if n in labels.values() else 99)
    insts = sorted(clazz, key=lambda s: (CLASSES.index(clazz[s]), s))
    mean = {k: float(np.mean(v)) for k, v in runs.items()}
    mwaves = {k: float(np.mean(v)) for k, v in waves.items()}
    base = opts.get("--baseline", names[0])

    print(f"instances {len(insts)}; seeds per cell {sorted({len(v) for v in runs.values()})}")
    print(f"\nmean waves per class (y = waves + HP/101 in brackets for 'all'):")
    print(f"{'weights':14}" + "".join(f"{c:>7}" for c in CLASSES) + f"{'all':>8} {'y':>7}")
    for n in names:
        row = []
        for c in CLASSES:
            v = [mwaves[(n, s)] for s in insts if clazz[s] == c and (n, s) in mwaves]
            row.append(f"{np.mean(v):7.2f}" if v else "      -")
        allv = [mwaves[(n, s)] for s in insts if (n, s) in mwaves]
        ally = [mean[(n, s)] for s in insts if (n, s) in mean]
        print(f"{n:14}" + "".join(row) + f"{np.mean(allv):8.2f} {np.mean(ally):7.2f}")

    full = [n for n in names if all((n, s) in mean for s in insts)]
    if len(full) >= 3:
        mat = np.array([[mean[(n, s)] for s in insts] for n in full])
        stat, p = friedmanchisquare(*mat)
        ranks = np.array([np.argsort(np.argsort(-mat[:, j])) + 1 for j in range(len(insts))], dtype=float)
        # average ranks with ties
        for j in range(len(insts)):
            col = -mat[:, j]
            for v in np.unique(col):
                idx = np.flatnonzero(col == v)
                ranks[j, idx] = ranks[j, idx].mean()
        print(f"\nFriedman over {len(full)} vectors x {len(insts)} instances: chi2 = {stat:.2f}, p = {p:.4g}")
        print("mean rank (1 = best): " + ", ".join(f"{n} {r:.2f}" for n, r in
                                                    sorted(zip(full, ranks.mean(axis=0)), key=lambda t: t[1])))

    print(f"\nvs baseline {base} (paired by instance; Holm-corrected Wilcoxon; 95 % bootstrap CI of mean dy):")
    rng = np.random.default_rng(3)
    rows, pv = [], []
    for n in names:
        if n == base:
            continue
        common = [s for s in insts if (n, s) in mean and (base, s) in mean]
        d = np.array([mean[(n, s)] - mean[(base, s)] for s in common])
        if len(d) == 0:
            continue
        p = wilcoxon(d).pvalue if np.any(d != 0) else 1.0
        boot = [rng.choice(d, len(d)).mean() for _ in range(5000)]
        rows.append((n, len(d), d.mean(), np.percentile(boot, 2.5), np.percentile(boot, 97.5),
                     int((d > 0).sum()), int((d == 0).sum()), int((d < 0).sum())))
        pv.append(p)
    adj = holm(np.array(pv)) if pv else []
    print(f"{'weights':14} {'n':>3} {'mean dy':>8} {'95% CI':>17} {'W/T/L':>9} {'p':>8} {'p_Holm':>8}")
    for (n, k, m, lo, hi, w, t, l), p, pa in zip(rows, pv, adj):
        print(f"{n:14} {k:3d} {m:+8.2f} [{lo:+6.2f}, {hi:+6.2f}] {w:3d}/{t}/{l:<3d} {p:8.4f} {pa:8.4f}")


if __name__ == "__main__":
    main(sys.argv[1:])
