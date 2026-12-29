"""P1-N1/N2: compare local search move sets (tags p1n, p1n/NO_SYNERGY, p1n/NEARBY, p1n/CHANGE_ONLY).

Paired by (instance, seed): mean battle waves and soft score per class, Friedman over all move sets, Wilcoxon
signed-rank (two-sided) + Holm against FULL, and a cluster bootstrap CI (clusters = instances) of the mean difference.
Usage: python p1/compare_nb.py p1/p1n-test2.csv
"""
import csv
import sys
from collections import defaultdict

import numpy as np
from scipy import stats

BASE = "FULL"


def label(tag: str) -> str:
    return tag.split("/", 1)[1] if "/" in tag else BASE


def main(path: str) -> None:
    rows = list(csv.DictReader(open(path, encoding="utf-8")))
    data = defaultdict(dict)   # (instance, seed) -> label -> row
    for r in rows:
        data[(r["instance"], r["seed"])][label(r["tag"])] = r
    labels = sorted({label(r["tag"]) for r in rows}, key=lambda l: (l != BASE, l))
    keys = sorted(k for k, v in data.items() if all(l in v for l in labels))
    print(f"complete pairs: {len(keys)} (instances x seeds), move sets: {', '.join(labels)}")
    classes = sorted({data[k][BASE]["class"] for k in keys}, key=["xs", "s", "m", "l", "xl"].index)

    for metric in ("waves", "soft"):
        print(f"\nmean {metric} per class")
        print("class".ljust(8) + "".join(l.rjust(14) for l in labels))
        for c in classes + ["all"]:
            ks = [k for k in keys if c == "all" or data[k][BASE]["class"] == c]
            print(c.ljust(8) + "".join(f"{np.mean([float(data[k][l][metric]) for k in ks]):14.2f}" for l in labels))

    waves = np.array([[float(data[k][l]["waves"]) for l in labels] for k in keys])
    soft = np.array([[float(data[k][l]["soft"]) for l in labels] for k in keys])
    if len(labels) > 2:
        print(f"\nFriedman waves p = {stats.friedmanchisquare(*waves.T).pvalue:.3g}, "
              f"soft p = {stats.friedmanchisquare(*soft.T).pvalue:.3g}")
    inst = np.array([k[0] for k in keys])
    uniq = np.unique(inst)
    rng = np.random.default_rng(0)
    for name, m in (("waves", waves), ("soft", soft)):
        res = []
        for j, l in enumerate(labels[1:], start=1):
            d = m[:, j] - m[:, 0]
            nz = d[d != 0]
            p = stats.wilcoxon(nz).pvalue if len(nz) > 0 else 1.0
            boots = []
            for _ in range(2000):
                pick = rng.choice(uniq, size=len(uniq), replace=True)
                boots.append(np.concatenate([d[inst == u] for u in pick]).mean())
            lo, hi = np.percentile(boots, [2.5, 97.5])
            res.append((l, d.mean(), lo, hi, int((d > 0).sum()), int((d < 0).sum()), int((d == 0).sum()), p))
        order = sorted(range(len(res)), key=lambda i: res[i][7])
        holm = [0.0] * len(res)
        running = 0.0
        for rank, i in enumerate(order):
            running = max(running, min(1.0, (len(res) - rank) * res[i][7]))
            holm[i] = running
        print(f"\n{name}: move set - {BASE}  mean d [95% bootstrap CI]  better/worse/tie  Wilcoxon p  Holm p")
        for (l, mean, lo, hi, b, w, t, p), h in zip(res, holm):
            print(f"  {l:12s} {mean:+10.2f} [{lo:+.2f}, {hi:+.2f}]  {b}/{w}/{t}  p={p:.3g}  Holm={h:.3g}")

    print("\nmean evaluated moves/s per move set:",
          ", ".join(f"{l} {np.mean([float(data[k][l]['movesPerSec']) for k in keys]):.0f}" for l in labels))


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "p1/p1n-test2.csv")
