"""Backtest every pair x timeframe on OANDA history and write qualified.json.
Trade model: signal on closed candle i, enter at open of candle i+1, expire at its close (expiry = timeframe).
A combo qualifies only if train(70%) AND test(30%, out-of-sample) win rates both pass."""
import json, os, sys, time
import numpy as np, pandas as pd, requests
from strategy import features, HTF, tf_cfg

HERE = os.path.dirname(os.path.abspath(__file__))
BASE = os.environ.get("OANDA_BASE", "https://api-fxpractice.oanda.com/v3")

def clean_key(k):
    k = (k or "").strip().strip("\"'").strip()
    if k.lower().startswith("bearer "):
        k = k[7:].strip()
    return "".join(k.split())



def fetch(sess, pair, gran, count=5000):
    last = ""
    for n in (count, 4000, 2500, 1000):
        r = sess.get(f"{BASE}/instruments/{pair}/candles",
                     params={"granularity": gran, "count": n, "price": "M"}, timeout=60)
        if r.status_code == 200:
            break
        last = f"HTTP {r.status_code} (count={n}): {r.text[:200]}"
    else:
        raise RuntimeError(last)
    rows = [(c["time"], float(c["mid"]["o"]), float(c["mid"]["h"]), float(c["mid"]["l"]),
             float(c["mid"]["c"])) for c in r.json()["candles"] if c["complete"]]
    d = pd.DataFrame(rows, columns=["time", "open", "high", "low", "close"])
    d["time"] = pd.to_datetime(d["time"], utc=True)
    return d


def outcomes(f):
    ent, ex = f.open.shift(-1), f.close.shift(-1)
    res = np.where(f.sig == 1, np.sign(ex - ent), np.where(f.sig == -1, np.sign(ent - ex), np.nan))
    res = pd.Series(res, index=f.index)
    res.iloc[:80] = np.nan  # indicator warm-up
    return res


def stats(r):
    r = r.dropna()
    w, l = int((r > 0).sum()), int((r < 0).sum())
    return w, l, (100.0 * w / (w + l) if w + l else 0.0)


def main():
    cfg = json.load(open(os.path.join(HERE, "config.json")))
    cfg = dict(cfg, session_utc=[0, 24])  # same as the bot's default (session filter off)
    tuned = {}
    if os.path.exists(os.path.join(HERE, "tuned.json")):
        tuned = json.load(open(os.path.join(HERE, "tuned.json")))
    sess = requests.Session()
    key = clean_key(os.environ.get("OANDA_API_KEY"))
    if not key:
        open(os.path.join(HERE, "backtest_report.md"), "w").write("# Backtest FAILED\nOANDA_API_KEY secret is empty or missing.")
        sys.exit("OANDA_API_KEY secret is empty or missing")
    sess.headers["Authorization"] = "Bearer " + key
    qualified, rows, errs = {}, [], []
    for pair in cfg["pairs"]:
        for tf in cfg["timeframes"]:
            try:
                df, h = fetch(sess, pair, tf), fetch(sess, pair, HTF[tf])
                f = features(df, h, tf, tf_cfg(cfg, tf, tuned))
                r = outcomes(f)
                cut = int(len(r) * 0.7)
                tw, tl, twr = stats(r.iloc[:cut])
                ow, ol, owr = stats(r.iloc[cut:])
                n = tw + tl + ow + ol
                ok = (n >= cfg["min_trades"] and twr >= cfg["min_winrate"]
                      and owr >= cfg["min_winrate"] - 2 and ow + ol >= 6)
                wr = 100.0 * (tw + ow) / n if n else 0
                rows.append((pair, tf, n, wr, twr, owr, ok))
                if ok:
                    qualified[f"{pair}|{tf}"] = {"wr": round(wr, 1), "n": n}
                print(f"{pair} {tf}: n={n} wr={wr:.1f}% train={twr:.1f}% test={owr:.1f}% {'QUALIFIED' if ok else ''}", flush=True)
            except Exception as e:
                print(f"{pair} {tf}: ERROR {e}", flush=True)
                if len(errs) < 6:
                    errs.append(f"{pair} {tf}: {type(e).__name__}: {str(e)[:300]}")
            time.sleep(0.2)
    if not rows:
        open(os.path.join(HERE, "backtest_report.md"), "w").write(
            "# Backtest FAILED\nNo pair could be tested.\n\n" + "\n".join("- " + e for e in errs))
        sys.exit("Backtest failed: no pair could be tested. See backtest_report.md")
    json.dump(qualified, open(os.path.join(HERE, "qualified.json"), "w"), indent=1)
    tot = sum(r[2] for r in rows)
    allwr = sum(r[2] * r[3] for r in rows) / tot if tot else 0
    lines = ["# Backtest report", f"Combos tested: {len(rows)}, qualified: {len(qualified)}",
             f"All-signals win rate: {allwr:.1f}% over {tot} trades (break-even at 85% payout is about 54.1%)", "",
             "| Pair | TF | Trades | Win% | Train% | Test% | Qualified |", "|---|---|---|---|---|---|---|"]
    for p, tf, n, wr, a, b, ok in sorted(rows, key=lambda x: -x[3]):
        lines.append(f"| {p} | {tf} | {n} | {wr:.1f} | {a:.1f} | {b:.1f} | {'yes' if ok else ''} |")
    open(os.path.join(HERE, "backtest_report.md"), "w").write("\n".join(lines))
    print("\n".join(lines[:4]))


if __name__ == "__main__":
    main()
