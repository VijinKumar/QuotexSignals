"""Telegram signal bot. One trade at a time: scan pairs, send best signal, wait for expiry,
report WIN/LOSS, then scan again. State lives in state.json (committed back to the repo)."""
import json, os, subprocess, sys, time
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
import pandas as pd, requests
from strategy import features, SECS, HTF

HERE = os.path.dirname(os.path.abspath(__file__))
STATE = os.path.join(HERE, "state.json")
BASE = os.environ.get("OANDA_BASE", "https://api-fxpractice.oanda.com/v3")

def clean_key(k):
    k = (k or "").strip().strip("\"'").strip()
    if k.lower().startswith("bearer "):
        k = k[7:].strip()
    return "".join(k.split())

TOKEN, CHAT = os.environ["TELEGRAM_BOT_TOKEN"].strip(), os.environ["TELEGRAM_CHAT_ID"].strip()
cfg = json.load(open(os.path.join(HERE, "config.json")))
sess = requests.Session()
sess.headers["Authorization"] = "Bearer " + clean_key(os.environ.get("OANDA_API_KEY"))
QUAL = None  # None = no backtest yet
if cfg.get("use_qualified") and os.path.exists(os.path.join(HERE, "qualified.json")):
    QUAL = json.load(open(os.path.join(HERE, "qualified.json")))
if not cfg.get("use_qualified"):
    QUAL = {}  # backtest filter off: every combo allowed


def now_utc():
    return datetime.now(timezone.utc)


def log(*a):
    print(now_utc().strftime("%H:%M:%S"), *a, flush=True)


def tg(text):
    try:
        requests.post(f"https://api.telegram.org/bot{TOKEN}/sendMessage",
                      json={"chat_id": CHAT, "text": text, "parse_mode": "HTML"}, timeout=15)
    except Exception as e:
        log("telegram error", e)


def load_state():
    if os.path.exists(STATE):
        return json.load(open(STATE))
    return {"active": None, "scanned": {}, "stats": {"win": 0, "loss": 0, "draw": 0}, "history": []}


def save_state(st, push=True):
    json.dump(st, open(STATE, "w"), indent=1)
    if not push:
        return
    try:
        run = lambda *c: subprocess.run(c, cwd=HERE, check=True, capture_output=True, text=True)
        run("git", "add", "state.json")
        if subprocess.run(["git", "diff", "--cached", "--quiet"], cwd=HERE).returncode:
            run("git", "commit", "-m", "bot state [skip ci]")
            subprocess.run(["git", "pull", "--rebase", "-X", "theirs"], cwd=HERE, capture_output=True)
            run("git", "push")
    except Exception as e:
        log("state push failed", getattr(e, "stderr", e))


def fetch(pair, gran, count=300, **kw):
    r = sess.get(f"{BASE}/instruments/{pair}/candles",
                 params={"granularity": gran, "count": count, "price": "M", **kw}, timeout=15)
    r.raise_for_status()
    rows = [(c["time"], float(c["mid"]["o"]), float(c["mid"]["h"]), float(c["mid"]["l"]),
             float(c["mid"]["c"]), c["complete"]) for c in r.json()["candles"]]
    d = pd.DataFrame(rows, columns=["time", "open", "high", "low", "close", "complete"])
    d["time"] = pd.to_datetime(d["time"], utc=True)
    return d


def price_now(pair):
    return float(fetch(pair, "S5", 1).close.iloc[-1])


def price_at(pair, ts):
    ts = ts.replace(microsecond=0)
    ts -= timedelta(seconds=ts.second % 5)
    d = fetch(pair, "S5", 2, **{"from": ts.strftime("%Y-%m-%dT%H:%M:%SZ")})
    return float(d.open.iloc[0]) if len(d) else price_now(pair)


def analyse(args):
    pair, tf, now = args
    try:
        df = fetch(pair, tf, 300)
        df = df[df.complete]
        if df.empty:
            return None
        close_t = df.time.iloc[-1] + pd.Timedelta(seconds=SECS[tf])
        age = (now - close_t.to_pydatetime()).total_seconds()
        if age < -1 or age > cfg["max_delay"][tf]:
            return None  # market closed or candle not fresh
        h = fetch(pair, HTF[tf], 200)
        h = h[h.complete]
        f = features(df, h, tf, cfg)
        last = f.iloc[-1]
        if last.sig == 0:
            return None
        return {"pair": pair, "tf": tf, "dir": "BUY" if last.sig == 1 else "SELL", "score": float(last.score)}
    except Exception as e:
        log("analyse error", pair, tf, e)
        return None


def fmt_pair(p):
    return p.replace("_", "/")


def scan(tfs, now):
    tasks = [(p, tf, now) for p in cfg["pairs"] for tf in tfs
             if not cfg.get("use_qualified") or f"{p}|{tf}" in QUAL]
    with ThreadPoolExecutor(max_workers=8) as ex:
        res = [r for r in ex.map(analyse, tasks) if r]
    for r in res:
        log(f"setup {r['pair']} {r['tf']} {r['dir']} score={r['score']:.0f}")
    prio = {"M15": 2, "M5": 1, "M2": 0}
    return max(res, key=lambda r: (r["score"], prio[r["tf"]])) if res else None


def send_signal(st, s):
    entry = price_now(s["pair"])
    now = now_utc()
    exp = now + timedelta(seconds=SECS[s["tf"]])
    st["active"] = {**s, "entry": entry, "entry_time": now.isoformat(), "expiry": exp.isoformat()}
    q = (QUAL or {}).get(f"{s['pair']}|{s['tf']}")
    arrow = "🟢 BUY (CALL) ⬆️" if s["dir"] == "BUY" else "🔴 SELL (PUT) ⬇️"
    t = st["stats"]
    tot = t["win"] + t["loss"]
    wr = f"{100 * t['win'] / tot:.0f}%" if tot else "-"
    tg(f"📡 <b>SIGNAL</b>\n<b>{fmt_pair(s['pair'])}</b>  |  {s['tf'][1:]}m\n{arrow}\n"
       f"Timer: <b>{SECS[s['tf']] // 60} min</b>  (enter now)\nEntry ref: {entry}\n"
       f"Setup score: {s['score']:.0f}/100" + (f"\nBacktest: {q['wr']}% over {q['n']} trades" if q else "") +
       f"\nToday record: {t['win']}W / {t['loss']}L ({wr})")
    log("SIGNAL", s)
    save_state(st)


def resolve(st):
    a = st["active"]
    exp = datetime.fromisoformat(a["expiry"])
    exit_p = price_at(a["pair"], exp)
    diff = exit_p - a["entry"]
    if diff == 0:
        res = "draw"
    elif (diff > 0) == (a["dir"] == "BUY"):
        res = "win"
    else:
        res = "loss"
    st["stats"][res] += 1
    st["history"] = (st["history"] + [{"pair": a["pair"], "tf": a["tf"], "dir": a["dir"], "entry": a["entry"],
                                       "exit": exit_p, "result": res, "time": a["entry_time"]}])[-100:]
    st["active"] = None
    t = st["stats"]
    tot = t["win"] + t["loss"]
    wr = f"{100 * t['win'] / tot:.0f}%" if tot else "-"
    icon = {"win": "✅ WIN", "loss": "❌ LOSS", "draw": "⚪ DRAW"}[res]
    tg(f"{icon}\n<b>{fmt_pair(a['pair'])}</b> {a['tf'][1:]}m {a['dir']}\n"
       f"Entry {a['entry']} → Exit {exit_p}\nRecord: {t['win']}W / {t['loss']}L / {t['draw']}D ({wr})")
    log("RESULT", res)
    save_state(st)


def main():
    st = load_state()
    start = time.time()
    if cfg.get("use_qualified") and not QUAL:
        log("No qualified pairs yet (run the 'Backtest pairs' workflow, or none passed). Not sending signals.")
        return
    log("bot start; combos:", len(QUAL) if cfg.get("use_qualified") else "all")
    while time.time() - start < cfg["run_seconds"]:
        now = now_utc()
        a = st["active"]
        if a:
            left = (datetime.fromisoformat(a["expiry"]) - now).total_seconds()
            if left <= 0:
                time.sleep(1)  # let the expiry price tick exist
                resolve(st)
            else:
                time.sleep(min(5, left))
            continue
        ts = now.timestamp()
        due = []
        for tf in cfg["timeframes"]:
            sec = SECS[tf]
            since, bid = ts % sec, int(ts // sec)
            if 2 <= since <= cfg["max_delay"][tf] and st["scanned"].get(tf) != bid:
                due.append((tf, bid))
        if not due:
            time.sleep(1)
            continue
        for tf, bid in due:
            st["scanned"][tf] = bid
        best = scan([tf for tf, _ in due], now)
        if best:
            send_signal(st, best)
        else:
            log("no setup for", [tf for tf, _ in due])
            save_state(st, push=False)
    save_state(st)


if __name__ == "__main__":
    main()
