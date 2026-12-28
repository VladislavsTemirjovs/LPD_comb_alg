"""Summaries of the benchmark CSVs (D2, D3). Standard library only.

usage:
  python analyze.py algorithms results/d2-time.csv [more.csv ...]   # gap to best known, hits, waves per class/algorithm
  python analyze.py inits results/d2-init.csv                        # initial solution comparison
  python analyze.py weights d3/d3-train-*.csv [--top 15]             # rank weight vectors: mean waves, then mean base HP
  python analyze.py correlation results/d2-time.csv                 # soft score vs battle per instance (Spearman)

"Gap" is the best soft score seen for that instance in the given files minus the run's soft score (for XS the best
seen equals the exact optimum, see ExactEnumerator). Different weight vectors have different soft scales, so gaps
are only compared within one weight vector.
"""
import csv
import statistics as st
import sys
from collections import defaultdict

CLASS_ORDER = ["xs", "s", "m", "l", "xl", "other"]


def rows(files):
    out = []
    for f in files:
        with open(f, newline="", encoding="utf-8") as h:
            out.extend(csv.DictReader(h))
    return out


def mean(xs):
    return st.mean(xs) if xs else float("nan")


def sd(xs):
    return st.pstdev(xs) if len(xs) > 1 else 0.0


def algorithms(rs, key="algorithm"):
    best = defaultdict(lambda: -10**18)
    for r in rs:
        k = (r["instance"], r["weights"])
        best[k] = max(best[k], int(r["soft"]))
    groups = defaultdict(list)
    for r in rs:
        groups[(r["class"], r["control"], r[key])].append(r)
    print("class,control,%s,runs,gapMean,gapSd,gapMedian,gapMax,hitsBest,wavesMean,wavesSd,baseHpMean,"
          "timeToBestMedianMs,movesMedian" % key)
    for (c, ctl, a), g in sorted(groups.items(), key=lambda x: (CLASS_ORDER.index(x[0][0])
                                                                 if x[0][0] in CLASS_ORDER else 9, x[0][1], x[0][2])):
        gaps = [best[(r["instance"], r["weights"])] - int(r["soft"]) for r in g]
        waves = [int(r["waves"]) for r in g]
        print(",".join(str(x) for x in [c, ctl, a, len(g), round(mean(gaps)), round(sd(gaps)), round(st.median(gaps)),
                                         max(gaps), sum(x == 0 for x in gaps), round(mean(waves), 2),
                                         round(sd(waves), 2), round(mean([int(r["baseHp"]) for r in g]), 1),
                                         int(st.median([int(r["timeToBestMs"]) for r in g])),
                                         int(st.median([int(r["moves"]) for r in g]))]))


def inits(rs):
    for r in rs:
        r["algInit"] = r["algorithm"] + "/" + r["init"]
    algorithms(rs, "algInit")


def rank(rs, top):
    by = defaultdict(list)
    for r in rs:
        by[r["weights"]].append(r)
    n = max(len(g) for g in by.values())
    complete = {w: g for w, g in by.items() if len(g) == n}
    res = []
    for w, g in complete.items():
        res.append((mean([int(r["waves"]) for r in g]), mean([int(r["baseHp"]) for r in g]), w,
                    sum(("magic" in r["layout"]) or ("ice" in r["layout"]) for r in g), len(g)))
    res.sort(key=lambda x: (-x[0], -x[1], x[2]))
    print("rank,weights,runs,wavesMean,baseHpMean,runsWithMagicOrIce")
    for i, (wv, hp, w, mi, k) in enumerate(res[:top] + ([] if len(res) <= top else res[-3:])):
        print(",".join(str(x) for x in [i + 1 if i < top else "tail", w, k, round(wv, 3), round(hp, 2), mi]))
    print("# complete vectors: %d of %d (runs per vector %d)" % (len(complete), len(by), n))


def spearman(a, b):
    def ranks(v):
        order = sorted(range(len(v)), key=lambda i: v[i])
        r = [0.0] * len(v)
        i = 0
        while i < len(v):
            j = i
            while j + 1 < len(v) and v[order[j + 1]] == v[order[i]]:
                j += 1
            for k in range(i, j + 1):
                r[order[k]] = (i + j) / 2
            i = j + 1
        return r
    ra, rb = ranks(a), ranks(b)
    ma, mb = mean(ra), mean(rb)
    num = sum((x - ma) * (y - mb) for x, y in zip(ra, rb))
    den = (sum((x - ma) ** 2 for x in ra) * sum((y - mb) ** 2 for y in rb)) ** 0.5
    return num / den if den else float("nan")


def correlation(rs):
    """Does a higher internal soft score mean a better battle? Within one instance and one weight vector (one score
    scale), Spearman rank correlation between the soft score of the runs (all algorithms and seeds) and the battle
    outcome waves + baseHp/100. Groups with fewer than 5 runs or a constant score are skipped (nan)."""
    by = defaultdict(list)
    for r in rs:
        by[(r["instance"], r["weights"])].append(r)
    print("instance,weights,runs,distinctSoft,spearman(soft,battle)")
    for (i, w), g in sorted(by.items()):
        if len(g) < 5:
            continue
        s = [int(r["soft"]) for r in g]
        b = [int(r["waves"]) + int(r["baseHp"]) / 100 for r in g]
        print("%s,%s,%d,%d,%.3f" % (i, w, len(g), len(set(s)), spearman(s, b)))


if __name__ == "__main__":
    cmd, args = sys.argv[1], sys.argv[2:]
    top = 15
    if "--top" in args:
        top = int(args[args.index("--top") + 1])
        args = args[:args.index("--top")] + args[args.index("--top") + 2:]
    data = rows(args)
    {"algorithms": algorithms, "inits": inits, "correlation": correlation}.get(cmd, lambda d: rank(d, top))(data)
