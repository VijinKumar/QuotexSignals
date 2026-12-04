"""Telegram + app signal bot. One trade at a time: scan pairs, publish the best signal, wait for expiry,
report WIN/LOSS, then scan again. Start/Stop, Telegram on/off and pair/timeframe filters come from
control.json (changed by the Android app). State lives in state.json (committed back to the repo)."""
import json, math, os, subprocess, time
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
import pandas as pd, requests
from strategy import features, SECS, HTF, tf_cfg

HERE = os.path.dirname(os.path.abspath(__file__))
STATE = os.path.join(HERE, "state.json")
BASE = os.environ.get("OANDA_BASE", "https://api-fxpractice.oanda.com/v3")
IST = timezone(timedelta(hours=5, minutes=30))


def clean_key(k):
    k = (k or "").strip().strip("\"'").strip()
    if k.lower().startswith("bearer "):
        k = k[7:].strip()
    return "".join(k.split())


TOKEN, CHAT = os.environ["TELEGRAM_BOT_TOKEN"].strip(), os.environ["TELEGRAM_CHAT_ID"].strip()
GH_TOKEN, REPO = os.environ.get("GITHUB_TOKEN", ""), os.environ.get("GITHUB_REPOSITORY", "")
cfg = json.load(open(os.path.join(HERE, "config.json")))
sess = requests.Session()
sess.headers["Authorization"] = "Bearer " + clean_key(os.environ.get("OANDA_API_KEY"))
QUAL = None  # None = no backtest yet
if os.path.exists(os.path.join(HERE, "qualified.json")):
    QUAL = json.load(open(os.path.join(HERE, "qualified.json")))

TUNED = {}
if os.path.exists(os.path.join(HERE, "tuned.json")):
    TUNED = json.load(open(os.path.join(HERE, "tuned.json")))
LEAD = int(cfg.get("lead_seconds", 15))

DEFAULT_CTL = {"running": True, "telegram": False, "strict": False, "session_filter": False, "pairs": "ALL", "timeframes": "ALL"}
_ctl = {"t": 0.0, "v": dict(DEFAULT_CTL)}
_last_push = [0.0]


def control():
    """control.json is read live from GitHub so the app can change it while the bot runs."""
    if time.time() - _ctl["t"] < 8:
        return _ctl["v"]
    try:
        r = requests.get(f"https://api.github.com/repos/{REPO}/contents/signal-bot/control.json",
                         headers={"Authorization": f"Bearer {GH_TOKEN}",
                                  "Accept": "application/vnd.github.raw+json"}, timeout=10)
        if r.status_code == 200:
            _ctl["v"] = {**DEFAULT_CTL, **r.json()}
    except Exception as e:
        log("control read failed", e)
    _ctl["t"] = time.time()
    return _ctl["v"]


def now_utc():
    return datetime.now(timezone.utc)


def log(*a):
    print(now_utc().strftime("%H:%M:%S"), *a, flush=True)


def tg(text, photo=None):
    try:
        if photo:
            with open(photo, "rb") as f:
                requests.post(f"https://api.telegram.org/bot{TOKEN}/sendPhoto",
                              data={"chat_id": CHAT, "caption": text, "parse_mode": "HTML"},
                              files={"photo": f}, timeout=30)
        else:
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
             float(c["mid"]["c"]), c.get("volume", 0), c["complete"]) for c in r.json()["candles"]]
    d = pd.DataFrame(rows, columns=["time", "open", "high", "low", "close", "volume", "complete"])
    d["time"] = pd.to_datetime(d["time"], utc=True)
    return d


def price_now(pair):
    return float(fetch(pair, "S5", 1).close.iloc[-1])


def price_at(pair, ts):
    ts = ts.replace(microsecond=0)
    ts -= timedelta(seconds=ts.second % 5)
    d = fetch(pair, "S5", 2, **{"from": ts.strftime("%Y-%m-%dT%H:%M:%SZ")})
    return float(d.open.iloc[0]) if len(d) else price_now(pair)


def dec(pair):
    return 3 if "JPY" in pair else 5


def fnum(x):
    return x is not None and not (isinstance(x, float) and math.isnan(x))


def analyse(args):
    pair, tf, now, eff = args
    try:
        df = fetch(pair, tf, 300)
        df = df[df.complete]
        if df.empty:
            return {"status": "stale"}
        close_t = df.time.iloc[-1] + pd.Timedelta(seconds=SECS[tf])
        age = (now - close_t.to_pydatetime()).total_seconds()
        if age < -1 or age > cfg["max_delay"][tf]:
            return {"status": "stale"}  # market closed or candle not fresh
        h = fetch(pair, HTF[tf], 200)
        h = h[h.complete]
        f = features(df, h, tf, eff)
        last = f.iloc[-1]
        if last.sig == 0:
            return {"status": "none"}
        buy = last.sig == 1
        d = dec(pair)
        near = ""
        if abs(last.close - last.res) <= 0.5 * last.atr:
            near = " | Near Resistance"
        elif abs(last.close - last.sup) <= 0.5 * last.atr:
            near = " | Near Support"
        trend = "Uptrend (EMA9 > EMA21 > EMA50)" if buy else "Downtrend (EMA9 < EMA21 < EMA50)"
        explain = (f"{trend}; {HTF[tf]} trend agrees; pullback to EMA21 then {last.trig}.")
        volr = float(last.volr) if fnum(last.volr) else None
        cand = []
        for _, r in df.tail(3).iterrows():
            cand.append({"t": r.time.isoformat(), "o": r.open, "h": r.high, "l": r.low, "c": r.close, "v": int(r.volume)})
        return {"status": "signal", "pair": pair, "tf": tf, "dir": "BUY" if buy else "SELL", "score": float(last.score),
                "rule": last.trig, "explain": explain,
                "sr": f"Support: {last.sup:.{d}f} | Resistance: {last.res:.{d}f}{near}",
                "ind": f"RSI {last.rsi:.0f} · ADX {last.adx:.0f} · EMA trend aligned",
                "vol": (f"Volume {volr:.2f}x avg" if volr is not None else "Volume n/a"),
                "candles": cand, "_df": df,
                "chart": [[round(float(x), 6) for x in (r.open, r.high, r.low, r.close)] for _, r in df.tail(60).iterrows()]}
    except Exception as e:
        log("analyse error", pair, tf, e)
        return {"status": "error"}


def fmt_pair(p):
    return p.replace("_", "/")


def scan(tfs, now, ctl):
    pairs = cfg["pairs"] if ctl["pairs"] == "ALL" else [ctl["pairs"]]
    strict = ctl.get("strict", False)
    eff = dict(cfg)
    if not ctl.get("session_filter", False):
        eff["session_utc"] = [0, 24]
    tasks = [(p, tf, now, tf_cfg(eff, tf, TUNED)) for p in pairs for tf in tfs if not strict or f"{p}|{tf}" in (QUAL or {})]
    with ThreadPoolExecutor(max_workers=8) as ex:
        out = list(ex.map(analyse, tasks))
    res = [r for r in out if r.get("status") == "signal"]
    for r in res:
        log(f"setup {r['pair']} {r['tf']} {r['dir']} score={r['score']:.0f}")
    summ = {"time": now.isoformat(), "tfs": list(tfs), "checked": len(tasks),
            "stale": sum(1 for r in out if r.get("status") == "stale"),
            "errors": sum(1 for r in out if r.get("status") == "error"),
            "setups": [{"pair": r["pair"], "tf": r["tf"], "dir": r["dir"], "score": r["score"]} for r in res]}
    prio = {"M15": 2, "M5": 1, "M2": 0}
    best = max(res, key=lambda r: (r["score"], prio[r["tf"]])) if res else None
    return best, summ


def chart_png(df, title, path):
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    d = df.tail(60).reset_index(drop=True)
    fig, ax = plt.subplots(figsize=(9, 5), dpi=100)
    fig.patch.set_facecolor("#05070d")
    ax.set_facecolor("#05070d")
    for i, r in d.iterrows():
        col = "#26a65b" if r.close >= r.open else "#e5534b"
        ax.vlines(i, r.low, r.high, color=col, linewidth=1)
        ax.add_patch(plt.Rectangle((i - 0.35, min(r.open, r.close)), 0.7, max(abs(r.close - r.open), 1e-9), color=col))
    ax.set_xlim(-1, len(d) + 1)
    ax.set_title(title, color="white", loc="left", fontsize=10)
    ax.tick_params(colors="#8a93a6", labelsize=7)
    ax.yaxis.tick_right()
    for sp in ax.spines.values():
        sp.set_color("#1b2233")
    ax.grid(color="#121826", linewidth=0.5)
    fig.tight_layout()
    fig.savefig(path, facecolor=fig.get_facecolor())
    plt.close(fig)


def send_signal(st, s, ctl):
    entry = price_now(s["pair"])
    now = now_utc()
    start = now + timedelta(seconds=LEAD)
    exp = start + timedelta(seconds=SECS[s["tf"]])
    df = s.pop("_df")
    use_tg = bool(ctl.get("telegram"))
    t0 = st["stats"]
    tot0 = t0["win"] + t0["loss"]
    rec = f"{t0['win']}W / {t0['loss']}L ({100 * t0['win'] / tot0:.0f}%)" if tot0 else f"{t0['win']}W / {t0['loss']}L (-)"
    st["active"] = {**s, "rec": rec, "entry": entry, "signal_time": now.isoformat(),
                    "entry_time": start.isoformat(), "start": start.isoformat(), "started": False, "expiry": exp.isoformat(),
                    "min_score": cfg["min_score"], "tg": use_tg}
    log("SIGNAL", {k: v for k, v in st["active"].items() if k != "candles"}, "telegram" if use_tg else "app only")
    if use_tg:
        q = (QUAL or {}).get(f"{s['pair']}|{s['tf']}")
        t = st["stats"]
        tot = t["win"] + t["loss"]
        wr = f"{100 * t['win'] / tot:.0f}%" if tot else "-"
        sig = "🟢 CALL (BUY)" if s["dir"] == "BUY" else "🔴 PUT (SELL)"
        txt = (f"🔷 <b>CWRV QUOTEX SIGNAL BOT</b>\n━━━━━━━━━━━━━━\n"
               f"📊 Asset: <b>{fmt_pair(s['pair'])}</b>\n"
               f"🕐 Entry Time: <b>{start.astimezone(IST).strftime('%H:%M:%S')}</b> IST\n"
               f"⏳ Expiry: <b>{SECS[s['tf']] // 60} Minutes</b>\n"
               f"🎯 Signal: <b>{sig}</b>\n"
               f"💲 Entry ref: {entry}\n"
               f"🧠 Analysis: {s['explain']}\n"
               f"📈 Confidence: {s['score']:.0f}/100 · {s['rule']}\n"
               + (f"🧪 Backtest: {q['wr']}% over {q['n']} trades\n" if q else "") +
               f"━━━━━━━━━━━━━━\nRecord: {t['win']}W / {t['loss']}L ({wr})")
        photo = None
        try:
            photo = "/tmp/chart.png"
            chart_png(df, f"{fmt_pair(s['pair'])} | TF: {s['tf']}", photo)
        except Exception as e:
            log("chart failed", e)
            photo = None
        tg(txt, photo)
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
    st["last"] = {**a, "exit": exit_p, "result": res}
    st["active"] = None
    t = st["stats"]
    tot = t["win"] + t["loss"]
    wr = f"{100 * t['win'] / tot:.0f}%" if tot else "-"
    if a.get("tg"):
        icon = {"win": "Profit ✅", "loss": "Loss ❌", "draw": "Draw ⚪"}[res]
        tg(f"📅 <b>{fmt_pair(a['pair'])}</b> ({a['tf'][1:]}m {a['dir']}) {icon}\n"
           f"Entry {a['entry']} → Exit {exit_p}\nRecord: {t['win']}W / {t['loss']}L / {t['draw']}D ({wr})")
    log("RESULT", res)
    save_state(st)


def main():
    st = load_state()
    start = time.time()
    log("bot start; qualified combos:", len(QUAL or {}))
    while time.time() - start < cfg["run_seconds"]:
        now = now_utc()
        a = st["active"]
        if a:
            if not a.get("started", True):
                until = (datetime.fromisoformat(a["start"]) - now).total_seconds()
                if until > 0:
                    time.sleep(min(1, until))
                    continue
                try:
                    a["entry"] = price_now(a["pair"])
                except Exception as e:
                    log("entry price failed", e)
                a["started"] = True
                log("TRADE START", a["pair"], a["entry"])
                save_state(st)
                continue
            left = (datetime.fromisoformat(a["expiry"]) - now).total_seconds()
            if left <= 0:
                time.sleep(1)  # let the expiry price tick exist
                resolve(st)
            else:
                time.sleep(min(5, left))
            continue
        ctl = control()
        if not ctl.get("running", True):
            time.sleep(4)
            continue
        if ctl.get("strict", False) and not QUAL:
            log("No qualified pairs (run 'Backtest pairs', or turn the strict switch off in the app).")
            time.sleep(20)
            continue
        ts = now.timestamp()
        due = []
        for tf in cfg["timeframes"]:
            if ctl["timeframes"] != "ALL" and tf != ctl["timeframes"]:
                continue
            sec = SECS[tf]
            since, bid = ts % sec, int(ts // sec)
            if 2 <= since <= cfg["max_delay"][tf] and st["scanned"].get(tf) != bid:
                due.append((tf, bid))
        if not due:
            time.sleep(1)
            continue
        for tf, bid in due:
            st["scanned"][tf] = bid
        best, summ = scan([tf for tf, _ in due], now, ctl)
        st["scan"] = summ
        log("scan", {k: v for k, v in summ.items() if k != "setups"}, "setups:", len(summ["setups"]))
        if best:
            send_signal(st, best, ctl)
            _last_push[0] = time.time()
        else:
            push = time.time() - _last_push[0] > 100
            if push:
                _last_push[0] = time.time()
            save_state(st, push=push)
    save_state(st)


if __name__ == "__main__":
    main()
