"""Walk-forward tuning of the signal gate.
For each timeframe all pairs are pooled (thousands of trades, not dozens) and a small grid of gate settings is
scored on three consecutive time blocks: train (60%), validation (20%), test (20%).
The setting is CHOSEN on train + validation only; the test block is never used for choosing, so the test
win rate is an honest estimate. The tuned setting is applied by the bot only if it beats the default on test."""
import itertools, json, os, sys, time
import numpy as np
import requests
from backtest import fetch, clean_key, HERE
from strategy import prepare, signals, HTF

GRID = {
    "min_adx": [18, 22, 26, 30],
    "min_score": [80, 85, 90, 95],
    "pb_tol": [0.2, 0.3, 0.5],
    "max_dist": [1.0, 1.5, 99],
    "rsi_hard": [False, True],
}


def combos():
    keys = list(GRID)
    for vals in itertools.product(*[GRID[k] for k in keys]):
        yield dict(zip(keys, vals))


def stat(w, l):
    n = int(w + l)
    return [n, float(round(100.0 * w / n, 1)) if n else 0.0]


def main(fetcher=None, pairs=None):
    cfg = json.load(open(os.path.join(HERE, "config.json")))
    base = dict(cfg, session_utc=[0, 24])
    sess = requests.Session()
    key = clean_key(os.environ.get("OANDA_API_KEY"))
    sess.headers["Authorization"] = "Bearer " + key
    fetcher = fetcher or fetch
    pairs = pairs or cfg["pairs"]
    default = {"min_adx": cfg["min_adx"], "min_score": cfg["min_score"], "pb_tol": 0.3, "max_dist": 99, "rsi_hard": False}
    tuned, lines = {}, ["# Tuning report (walk-forward)", "",
                        "Win% is for pooled trades of all pairs. Break-even at 85% payout is about 54.1%.", ""]
    for tf in cfg["timeframes"]:
        data = []
        for pair in pairs:
            try:
                df, h = fetcher(sess, pair, tf), fetcher(sess, pair, HTF[tf])
                d = prepare(df, h, tf)
                ret = np.sign(d.close.shift(-1).values - d.open.shift(-1).values)
                n, idx = len(d), np.arange(len(d))
                cut1, cut2 = int(n * 0.6), int(n * 0.8)
                data.append((d, ret, [(idx >= 80) & (idx < cut1), (idx >= cut1) & (idx < cut2), idx >= cut2]))
            except Exception as e:
                print(f"{pair} {tf}: ERROR {e}", flush=True)
            time.sleep(0.2)
        if not data:
            continue

        def evaluate(params):
            c = {**base, **params}
            tot = np.zeros((3, 2), dtype=int)
            for d, ret, masks in data:
                sig, _ = signals(d, c)
                r = sig * ret
                for k, m in enumerate(masks):
                    tot[k, 0] += int(((r > 0) & m).sum())
                    tot[k, 1] += int(((r < 0) & m).sum())
            return tot

        b = evaluate(default)
        best = None
        for p in combos():
            t = evaluate(p)
            (tn, twr), (vn, vwr) = stat(*t[0]), stat(*t[1])
            if tn >= 150 and vn >= 60 and twr >= 52:
                k = (vwr, vn)
                if best is None or k > best[0]:
                    best = (k, p, t)
        rec = {"baseline": {"params": default, "train": stat(*b[0]), "val": stat(*b[1]), "test": stat(*b[2])}}
        if best:
            _, p, t = best
            test, base_test = stat(*t[2]), stat(*b[2])
            applied = test[0] >= 40 and test[1] >= base_test[1] and test[1] >= 52
            rec.update({"params": p, "applied": bool(applied), "train": stat(*t[0]), "val": stat(*t[1]), "test": test})
        else:
            rec.update({"params": default, "applied": False})
        tuned[tf] = rec
        lines += [f"## {tf}", f"- pairs pooled: {len(data)}",
                  f"- default: train {rec['baseline']['train']}, val {rec['baseline']['val']}, test {rec['baseline']['test']}  ([trades, win%])"]
        if best:
            lines += [f"- chosen (on train+val): {rec['params']}",
                      f"- chosen: train {rec['train']}, val {rec['val']}, **test {rec['test']}**",
                      f"- applied by the bot: {'yes' if rec['applied'] else 'no (did not beat the default on the untouched test block)'}", ""]
        else:
            lines += ["- no setting had enough trades and a stable win rate; defaults kept", ""]
        print(tf, json.dumps(rec)[:300], flush=True)
    json.dump(tuned, open(os.path.join(HERE, "tuned.json"), "w"), indent=1)
    open(os.path.join(HERE, "tuning_report.md"), "w").write("\n".join(lines))


if __name__ == "__main__":
    main()
