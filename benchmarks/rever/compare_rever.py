"""R-VER: compare re-run benchmark rows with the original ones and summarise effort (time, moves, steps).

usage: python rever/compare_rever.py moves OLD.csv NEW.csv     (move-limited: rows must be identical)
       python rever/compare_rever.py time   OLD.csv NEW.csv     (wall-time: distributions, not rows)
       python rever/compare_rever.py samples OLD.csv NEW.csv    (LayoutSampler rows of the re-run maps)
"""
import csv
import statistics as st
import sys
from collections import defaultdict

KEY = ("tag", "instance", "weights", "control", "limit", "algorithm", "init", "seed")
WALL = {"timeMs", "timeToBestMs", "movesPerSec", "prepareMs"}          # machine dependent
NEW_ONLY = {"prepareMs", "chSteps", "lsSteps", "lsBestStep", "scoreCalcs"}


def rows(path):
    with open(path, encoding="utf-8") as f:
        return list(csv.DictReader(f))


def mean(xs):
    return st.mean(xs) if xs else float("nan")


def effort(new, group):
    print(f"\n{'group':<34}{'n':>4}{'time s':>9}{'moves':>11}{'moves/s':>10}{'CH st':>7}{'LS steps':>10}"
          f"{'LS best':>9}{'score calc':>12}{'prep ms':>9}{'waves':>7}")
    g = defaultdict(list)
    for r in new:
        g[group(r)].append(r)
    for k in sorted(g):
        v = g[k]
        f = lambda c: mean([float(r[c]) for r in v])
        print(f"{k:<34}{len(v):>4}{f('timeMs') / 1000:>9.2f}{f('moves'):>11.0f}{f('movesPerSec'):>10.0f}"
              f"{f('chSteps'):>7.0f}{f('lsSteps'):>10.0f}{f('lsBestStep'):>9.0f}{f('scoreCalcs'):>12.0f}"
              f"{f('prepareMs'):>9.0f}{f('waves'):>7.2f}")


def moves(old, new):
    idx = {tuple(r[k] for k in KEY): r for r in old}
    same = diff = missing = 0
    for r in new:
        o = idx.get(tuple(r[k] for k in KEY))
        if o is None:
            missing += 1
            continue
        cols = [c for c in o if c not in WALL and c not in NEW_ONLY]
        bad = [c for c in cols if o[c] != r[c]]
        if bad:
            diff += 1
            print("DIFF", tuple(r[k] for k in KEY), {c: (o[c], r[c]) for c in bad})
        else:
            same += 1
    print(f"rows: {len(new)} re-run, identical {same}, different {diff}, not in original {missing}")
    t_old = sum(int(idx[tuple(r[k] for k in KEY)]["timeMs"]) for r in new if tuple(r[k] for k in KEY) in idx)
    t_new = sum(int(r["timeMs"]) for r in new)
    print(f"solver time of these rows: original {t_old / 1000:.0f} s, re-run {t_new / 1000:.0f} s "
          f"(ratio {t_new / max(t_old, 1):.2f})")
    effort(new, lambda r: f"{r['class']} {r['algorithm'][:12]} {r['weights'][:14]}")


def time(old, new):
    print(f"{'class/algorithm':<28}{'n old':>6}{'n new':>6}{'soft old':>11}{'soft new':>11}{'waves old':>10}"
          f"{'waves new':>10}{'mv/s old':>10}{'mv/s new':>10}")
    keys = sorted({(r["class"], r["algorithm"]) for r in new})
    for c, a in keys:
        o = [r for r in old if r["class"] == c and r["algorithm"] == a]
        n = [r for r in new if r["class"] == c and r["algorithm"] == a]
        f = lambda v, col: mean([float(r[col]) for r in v])
        print(f"{c + ' ' + a:<28}{len(o):>6}{len(n):>6}{f(o, 'soft'):>11.0f}{f(n, 'soft'):>11.0f}"
              f"{f(o, 'waves'):>10.2f}{f(n, 'waves'):>10.2f}{f(o, 'movesPerSec'):>10.0f}{f(n, 'movesPerSec'):>10.0f}")
    effort(new, lambda r: f"{r['class']} {r['algorithm'][:20]}")


def samples(old, new):
    maps = {r["instance"] for r in new}
    key = lambda r: (r["instance"], r["source"], r["sourceId"])
    o = {key(r): r for r in old if r["instance"] in maps}
    same = sum(1 for r in new if o.get(key(r)) == r)
    print(f"maps {sorted(maps)}: {len(new)} re-run rows, {len(o)} original rows, identical {same}")
    for r in new:
        if o.get(key(r)) != r:
            orig = o.get(key(r))
            print("DIFF", key(r), None if orig is None else {c: (orig[c], r[c]) for c in r if orig[c] != r[c]})
            break


if __name__ == "__main__":
    mode, a, b = sys.argv[1:4]
    {"moves": moves, "time": time, "samples": samples}[mode](rows(a), rows(b))
