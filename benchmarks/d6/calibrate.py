"""D6 — weight calibration from sampled layouts (LayoutSampler CSV).

The soft score is Q_w(L) = sum_c (w_c / sum w) * f_c(L) with normalised criterion values f_c (N1 bounds), so the
solver ranks layouts by w . f. This script finds weights that rank layouts the way the independent battle does
(D-Q2: waves first, then base HP), and compares them with criterion-only (objective) weighting methods.

Methods
  REG      pairwise ranking regression: minimise sum log(1 + exp(-w . (f_a - f_b))) + lam * |w|^2, w >= 0,
           over pairs of layouts of the SAME instance with y_a > y_b (y = waves + baseHp / 101);
           equal number of pairs per instance; lam chosen on validation instances (near-optimal pairwise accuracy).
  REG-NEAR the same on pairs among solver and neighbour layouts only (the region where the solver decides).
  REG-<cls> REG fitted per size class.
  CRITIC   Diakoulaki et al. (1995): w_j ~ sigma_j * sum_k (1 - r_jk) on per-instance min-max scaled criteria.
  ENTROPY  Shannon entropy weights: w_j ~ 1 - E_j, E_j = -1/ln(n) sum_i p_ij ln p_ij.
Uncertainty: cluster bootstrap over training instances (instances resampled with replacement), 95 % percentile CI.
Transfer: leave-one-class-out (fit on four classes, evaluate on the fifth).
Surrogate metrics on held-out instances (no solver): pairwise ranking accuracy and top-1 regret
(best battle result among the sampled layouts minus the battle result of the layout the weights rank first).

Usage: python calibrate.py samples.csv [more.csv ...] [--boot 200] [--out calibration.json]
Needs numpy and scipy.
"""
import csv
import json
import sys
from collections import defaultdict

import numpy as np
from scipy.optimize import minimize
from scipy.stats import spearmanr

C = 8
NAMES = [f"S{i}" for i in range(1, C + 1)]
TRAIN_SEEDS = {1, 2, 3, 6, 7, 8}
VALIDATION_SEEDS = {4, 5}
CLASSES = ["xs", "s", "m", "l", "xl"]
PAIRS_PER_INSTANCE = 4000
LAMBDAS = [1e-5, 1e-4, 1e-3, 1e-2, 1e-1]

# reference weight vectors (normalised before use)
REFERENCE = {
    "S1-S3": [1, 1, 1, 0, 0, 0, 0, 0],
    "S1-S5": [1, 1, 1, 1, 1, 0, 0, 0],
    "S1-S7": [1, 1, 1, 1, 1, 1, 1, 0],
    "S1-S8": [1, 1, 1, 1, 1, 1, 1, 1],
    "CAL(D3)": [0, 2, 4, 5, 1, 1, 2, 5],
}


class Instance:
    def __init__(self, iid, clazz, seed):
        self.id, self.clazz, self.seed = iid, clazz, seed
        self.f, self.y, self.source = [], [], []

    def freeze(self):
        self.f = np.array(self.f)
        self.y = np.array(self.y)
        self.source = np.array(self.source)
        # identical layouts can appear from several sources: keep the first copy
        _, first = np.unique(np.round(self.f, 9), axis=0, return_index=True)
        keep = np.sort(first)
        self.f, self.y, self.source = self.f[keep], self.y[keep], self.source[keep]


def load(files):
    inst = {}
    for fn in files:
        with open(fn, newline="", encoding="utf-8") as fh:
            for r in csv.DictReader(fh):
                key = r["instance"]
                if key not in inst:
                    inst[key] = Instance(key, r["class"], int(r["seed"]))
                i = inst[key]
                i.f.append([float(r[f"f{k}"]) for k in range(1, C + 1)])
                i.y.append(int(r["waves"]) + int(r["baseHp"]) / 101.0)
                i.source.append(r["source"])
    for i in inst.values():
        i.freeze()
    return inst


def pairs(instances, rng, near=False, per=PAIRS_PER_INSTANCE):
    """Feature differences f_a - f_b with y_a > y_b, an equal number per instance."""
    out = []
    for i in instances:
        idx = np.arange(len(i.y))
        if near:
            idx = idx[np.isin(i.source[idx], ["solver", "neighbor"])]
        if len(idx) < 2:
            continue
        a = rng.choice(idx, size=per * 3)
        b = rng.choice(idx, size=per * 3)
        ok = i.y[a] != i.y[b]
        a, b = a[ok][:per], b[ok][:per]
        hi = np.where(i.y[a] > i.y[b], a, b)
        lo = np.where(i.y[a] > i.y[b], b, a)
        out.append(i.f[hi] - i.f[lo])
    return np.vstack(out) if out else np.zeros((0, C))


def fit_rank(d, lam):
    """Non-negative pairwise logistic ranking; returns raw w (scale = confidence)."""
    if len(d) == 0:
        return np.ones(C)

    def loss(w):
        z = d @ w
        l = np.logaddexp(0, -z).mean() + lam * w @ w
        s = -(d * (1 / (1 + np.exp(z)))[:, None]).mean(axis=0) + 2 * lam * w
        return l, s

    r = minimize(loss, np.full(C, 0.1), jac=True, method="L-BFGS-B", bounds=[(0, None)] * C)
    return r.x


def norm(w):
    w = np.maximum(np.asarray(w, dtype=float), 0)
    return w / w.sum() if w.sum() > 0 else np.full(C, 1 / C)


def integer(w, total=100):
    """Integer weights summing to about `total` (EvaluationWeights takes integers; only ratios matter)."""
    v = np.round(norm(w) * total).astype(int)
    if v.sum() == 0:
        v[np.argmax(w)] = 1
    return v


def spec(v):
    return ",".join(f"S{k + 1}={int(x)}" for k, x in enumerate(v))


def _accuracy(q, y, idx, rng):
    if len(idx) < 2:
        return np.nan
    a, b = rng.choice(idx, 20000), rng.choice(idx, 20000)
    ok = (y[a] != y[b]) & (q[a] != q[b])
    return np.mean(np.sign(y[a] - y[b])[ok] == np.sign(q[a] - q[b])[ok]) if ok.any() else np.nan


def metrics(w, instances):
    """Per instance, averaged (also per class): pairwise ranking accuracy on all layouts and on the near-optimal
    ones (solver + neighbour), and top-1 regret = best sampled battle result − result of the top-ranked layout."""
    acc, near, reg = [], [], []
    per = defaultdict(lambda: [[], [], []])
    rng = np.random.default_rng(7)
    for i in instances:
        q = i.f @ w
        hit = _accuracy(q, i.y, np.arange(len(i.y)), rng)
        hn = _accuracy(q, i.y, np.flatnonzero(np.isin(i.source, ["solver", "neighbor"])), rng)
        top = np.flatnonzero(q == q.max())
        r = i.y.max() - i.y[top].mean()
        for lst, v in ((acc, hit), (near, hn), (reg, r)):
            lst.append(v)
        for k, v in enumerate((hit, hn, r)):
            per[i.clazz][k].append(v)
    return {"accuracy": float(np.nanmean(acc)), "nearAccuracy": float(np.nanmean(near)),
            "regret": float(np.mean(reg)),
            "byClass": {c: {"accuracy": float(np.nanmean(v[0])), "nearAccuracy": float(np.nanmean(v[1])),
                            "regret": float(np.mean(v[2]))}
                        for c, v in sorted(per.items(), key=lambda kv: CLASSES.index(kv[0]))}}


def critic(instances):
    ws = []
    for i in instances:
        x = i.f
        span = x.max(axis=0) - x.min(axis=0)
        z = np.where(span > 0, (x - x.min(axis=0)) / np.where(span > 0, span, 1), 0)
        sd = z.std(axis=0)
        with np.errstate(invalid="ignore"):
            r = np.corrcoef(z, rowvar=False)
        r = np.nan_to_num(r, nan=0.0)
        ws.append(norm(sd * (1 - r).sum(axis=0)))
    return norm(np.mean(ws, axis=0))


def entropy(instances):
    ws = []
    for i in instances:
        x = i.f
        span = x.max(axis=0) - x.min(axis=0)
        z = np.where(span > 0, (x - x.min(axis=0)) / np.where(span > 0, span, 1), 0) + 1e-9
        p = z / z.sum(axis=0)
        e = -(p * np.log(p)).sum(axis=0) / np.log(len(x))
        d = np.where(span > 0, 1 - e, 0)
        ws.append(norm(d))
    return norm(np.mean(ws, axis=0))


def correlations(instances):
    """Within-instance Spearman: criteria vs battle (mean per class) and criteria vs criteria (pooled mean)."""
    with_y = defaultdict(list)
    between = []
    for i in instances:
        rho_y = [spearmanr(i.f[:, k], i.y).statistic if np.ptp(i.f[:, k]) > 0 else np.nan for k in range(C)]
        with_y[i.clazz].append(rho_y)
        m = spearmanr(i.f).statistic
        between.append(np.nan_to_num(m, nan=0.0))
    vy = {c: [None if np.isnan(v) else round(float(v), 3) for v in np.nanmean(np.array(r), axis=0)]
          for c, r in sorted(with_y.items(), key=lambda kv: CLASSES.index(kv[0]))}
    return vy, np.round(np.mean(between, axis=0), 3).tolist()


def vif(instances):
    """Variance inflation factors on within-instance standardised criteria (multicollinearity check)."""
    z = []
    for i in instances:
        sd = i.f.std(axis=0)
        z.append(np.where(sd > 0, (i.f - i.f.mean(axis=0)) / np.where(sd > 0, sd, 1), 0))
    z = np.vstack(z)
    out = []
    for k in range(C):
        others = np.delete(z, k, axis=1)
        beta, *_ = np.linalg.lstsq(others, z[:, k], rcond=None)
        resid = z[:, k] - others @ beta
        r2 = 1 - resid.var() / z[:, k].var() if z[:, k].var() > 0 else 0
        out.append(round(float(1 / (1 - r2)) if r2 < 1 else float("inf"), 2))
    return out


def bootstrap(instances, lam, near, boots, seed=11):
    rng = np.random.default_rng(seed)
    ws = []
    for _ in range(boots):
        sample = [instances[j] for j in rng.integers(0, len(instances), len(instances))]
        ws.append(norm(fit_rank(pairs(sample, rng, near), lam)))
    ws = np.array(ws)
    return np.percentile(ws, 2.5, axis=0), np.percentile(ws, 97.5, axis=0)


def main(argv):
    files = [a for a in argv if not a.startswith("--") and not a.replace(".", "").isdigit()]
    opts = dict(zip(argv[::1], argv[1::1]))
    boots = int(opts.get("--boot", 200))
    out = opts.get("--out", "calibration.json")
    files = [f for f in files if f != out]
    inst = load(files)
    train = [i for i in inst.values() if i.seed in TRAIN_SEEDS]
    val = [i for i in inst.values() if i.seed in VALIDATION_SEEDS]
    print(f"instances: train {len(train)}, validation {len(val)}; layouts "
          f"{sum(len(i.y) for i in train)} / {sum(len(i.y) for i in val)}")
    rng = np.random.default_rng(42)
    res = {"trainInstances": [i.id for i in train], "validationInstances": [i.id for i in val],
           "layouts": {"train": int(sum(len(i.y) for i in train)), "validation": int(sum(len(i.y) for i in val))}}

    # 1. criteria vs battle and vs each other
    vy, between = correlations(train)
    res["spearmanWithBattle"] = vy
    res["spearmanBetween"] = between
    res["vif"] = vif(train)
    print("Spearman criterion vs battle (train, mean within instance):")
    for c, v in vy.items():
        print(f"  {c:3}", " ".join("  nan " if x is None else f"{x:+.2f}" for x in v))
    print("VIF:", dict(zip(NAMES, res["vif"])))

    # 2. ranking regression: lambda on validation
    d_all, d_near = pairs(train, rng), pairs(train, rng, near=True)
    best = {}
    for name, d, near in [("REG", d_all, False), ("REG-NEAR", d_near, True)]:
        scores = []
        for lam in LAMBDAS:
            w = fit_rank(d, lam)
            m = metrics(w, val)
            scores.append((-m["nearAccuracy"], -m["accuracy"], lam, w))
            print(f"  {name} lam={lam:g}: val accuracy {m['accuracy']:.3f}, near {m['nearAccuracy']:.3f},"
                  f" regret {m['regret']:.2f}")
        scores.sort(key=lambda t: (t[0], t[1]))
        best[name] = (scores[0][2], scores[0][3], near)
    candidates = {}
    for name, (lam, w, near) in best.items():
        lo, hi = bootstrap(train, lam, near, boots)
        candidates[name] = {"w": norm(w), "lambda": lam, "ci": [lo.round(3).tolist(), hi.round(3).tolist()]}

    # 3. per class + leave-one-class-out
    lam = best["REG"][0]
    loco = {}
    for c in CLASSES:
        tr_c = [i for i in train if i.clazz == c]
        if not tr_c:
            continue
        w_c = fit_rank(pairs(tr_c, rng), lam)
        lo, hi = bootstrap(tr_c, lam, False, max(50, boots // 4))
        candidates[f"REG-{c.upper()}"] = {"w": norm(w_c), "lambda": lam, "ci": [lo.round(3).tolist(),
                                                                              hi.round(3).tolist()]}
        w_o = fit_rank(pairs([i for i in train if i.clazz != c], rng), lam)
        held = [i for i in train + val if i.clazz == c]
        loco[c] = {"wOthers": norm(w_o).round(3).tolist(), "others": metrics(w_o, held),
                   "own": metrics(w_c, [i for i in val if i.clazz == c])}
    res["leaveOneClassOut"] = loco

    # 4. objective (criterion-only) weighting methods and references
    candidates["CRITIC"] = {"w": critic(train)}
    candidates["ENTROPY"] = {"w": entropy(train)}
    for k, v in REFERENCE.items():
        candidates[k] = {"w": norm(v)}

    # 5. surrogate evaluation on validation instances
    print("\nvalidation (held-out instances, sampled layouts):")
    print(f"{'weights':12} {'acc':>6} {'near':>6} {'regret':>7}  " + " ".join(f"{c:>6}" for c in CLASSES)
          + "  integer spec")
    table = {}
    for name, cand in candidates.items():
        if name.startswith("REG-") and name not in ("REG-NEAR",):
            cls = name[4:].lower()
            m = metrics(cand["w"], [i for i in val if i.clazz == cls])
        else:
            m = metrics(cand["w"], val)
        v = integer(cand["w"])
        table[name] = {"w": np.round(cand["w"], 4).tolist(), "integer": v.tolist(), "spec": spec(v),
                       "lambda": cand.get("lambda"), "ci95": cand.get("ci"), "validation": m}
        byc = " ".join(f"{m['byClass'].get(c, {}).get('regret', float('nan')):6.2f}" for c in CLASSES)
        print(f"{name:12} {m['accuracy']:6.3f} {m['nearAccuracy']:6.3f} {m['regret']:7.2f}  {byc}  {spec(v)}")
    res["candidates"] = table
    print("\nbootstrap 95 % CI (normalised weights):")
    for name in ["REG", "REG-NEAR"]:
        c = table[name]
        print(f"  {name}: " + "  ".join(f"{n} {w:.2f} [{lo:.2f},{hi:.2f}]" for n, w, lo, hi in
                                         zip(NAMES, c["w"], c["ci95"][0], c["ci95"][1])))
    print("\nleave-one-class-out (held-out class: weights fitted on the other classes vs on the own class):")
    for c, v in loco.items():
        print(f"  {c:3} others: regret {v['others']['regret']:.2f}, near acc {v['others']['nearAccuracy']:.3f} |"
              f" own class (validation): regret {v['own']['regret']:.2f}, near acc {v['own']['nearAccuracy']:.3f}")
    with open(out, "w", encoding="utf-8") as fh:
        json.dump(res, fh, indent=1)
    print("written", out)


if __name__ == "__main__":
    main(sys.argv[1:])
