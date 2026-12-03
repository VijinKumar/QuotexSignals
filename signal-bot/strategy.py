"""CWRV-style high-confluence signal engine (shared by bot.py and backtest.py).

A signal needs ALL of: trend (EMA9>21>50), higher-timeframe agreement, pullback to EMA21,
a trigger candle (engulfing / pin bar / strong body), ADX strength, volatility and session.
Score (0-100) only ranks the setups that already passed the hard rules.
"""
import numpy as np
import pandas as pd

SECS = {"M2": 120, "M5": 300, "M10": 600, "M15": 900, "H1": 3600}
HTF = {"M2": "M10", "M5": "M15", "M15": "H1"}
NS = "datetime64[ns, UTC]"


def ema(s, n):
    return s.ewm(span=n, adjust=False).mean()


def rsi(c, n=14):
    d = c.diff()
    ru = d.clip(lower=0).ewm(alpha=1 / n, adjust=False).mean()
    rd = (-d.clip(upper=0)).ewm(alpha=1 / n, adjust=False).mean()
    return 100 - 100 / (1 + ru / rd.replace(0, np.nan))


def atr(df, n=14):
    pc = df.close.shift()
    tr = pd.concat([df.high - df.low, (df.high - pc).abs(), (df.low - pc).abs()], axis=1).max(axis=1)
    return tr.ewm(alpha=1 / n, adjust=False).mean()


def adx(df, n=14):
    up, dn = df.high.diff(), -df.low.diff()
    plus = pd.Series(np.where((up > dn) & (up > 0), up, 0.0), index=df.index)
    minus = pd.Series(np.where((dn > up) & (dn > 0), dn, 0.0), index=df.index)
    a = atr(df, n)
    pdi = 100 * plus.ewm(alpha=1 / n, adjust=False).mean() / a
    mdi = 100 * minus.ewm(alpha=1 / n, adjust=False).mean() / a
    dx = 100 * (pdi - mdi).abs() / (pdi + mdi).replace(0, np.nan)
    return dx.ewm(alpha=1 / n, adjust=False).mean()


def features(df, h, tf, cfg):
    """df: completed candles (time, open, high, low, close). h: completed higher-TF candles.
    Returns df with columns sig (1 buy / -1 sell / 0 none) and score."""
    d = df.reset_index(drop=True).copy()
    d["time"] = d["time"].astype(NS)
    c, o, hi, lo = d.close, d.open, d.high, d.low
    d["e9"], d["e21"], d["e50"] = ema(c, 9), ema(c, 21), ema(c, 50)
    d["rsi"], d["atr"], d["adx"] = rsi(c), atr(d), adx(d)

    h = h.reset_index(drop=True)
    e20, e50 = ema(h.close, 20), ema(h.close, 50)
    ht = pd.DataFrame({
        "avail": h["time"].astype(NS) + pd.Timedelta(seconds=SECS[HTF[tf]]),
        "htf": np.where((e20 > e50) & (h.close > e20), 1, np.where((e20 < e50) & (h.close < e20), -1, 0)),
    }).sort_values("avail")
    d["close_t"] = d["time"] + pd.Timedelta(seconds=SECS[tf])
    d = pd.merge_asof(d.sort_values("close_t"), ht, left_on="close_t", right_on="avail", direction="backward")
    d["htf"] = d["htf"].fillna(0)
    c, o, hi, lo = d.close, d.open, d.high, d.low

    rng = (hi - lo).replace(0, np.nan)
    body = (c - o).abs()
    bull, bear = c > o, c < o
    uw = hi - d[["open", "close"]].max(axis=1)
    lw = d[["open", "close"]].min(axis=1) - lo
    eng_b = bull & bear.shift(1, fill_value=False) & (c >= o.shift(1)) & (o <= c.shift(1))
    eng_s = bear & bull.shift(1, fill_value=False) & (c <= o.shift(1)) & (o >= c.shift(1))
    pin_b = bull & (lw >= 2 * body) & (lw >= 0.5 * rng)
    pin_s = bear & (uw >= 2 * body) & (uw >= 0.5 * rng)
    str_b, str_s = bull & (body >= 0.6 * rng), bear & (body >= 0.6 * rng)
    trig_b = np.where(eng_b, 20, np.where(pin_b, 15, np.where(str_b, 10, 0)))
    trig_s = np.where(eng_s, 20, np.where(pin_s, 15, np.where(str_s, 10, 0)))
    name_b = np.where(eng_b, "bullish engulfing", np.where(pin_b, "bullish pin bar (lower wick rejection)", "strong bullish candle"))
    name_s = np.where(eng_s, "bearish engulfing", np.where(pin_s, "bearish pin bar (upper wick rejection)", "strong bearish candle"))

    up = (d.e9 > d.e21) & (d.e21 > d.e50) & (c > d.e50) & (d.e50 > d.e50.shift(5))
    dn = (d.e9 < d.e21) & (d.e21 < d.e50) & (c < d.e50) & (d.e50 < d.e50.shift(5))
    touch_b = (lo.rolling(3).min() <= d.e21 + 0.3 * d.atr) & (c > d.e21)
    touch_s = (hi.rolling(3).max() >= d.e21 - 0.3 * d.atr) & (c < d.e21)
    adx_ok = d.adx >= cfg["min_adx"]
    vol_ok = (d.atr / c >= cfg.get("min_atr_rel", 4e-5)) & (rng <= 2.5 * d.atr)
    s0, s1 = cfg["session_utc"]
    sess = (d.close_t.dt.hour >= s0) & (d.close_t.dt.hour < s1)
    base = adx_ok & vol_ok & sess

    buy = base & up & (d.htf == 1) & touch_b & (trig_b > 0)
    sell = base & dn & (d.htf == -1) & touch_s & (trig_s > 0)
    sb = (25 * up.astype(int) + 20 * (d.htf == 1).astype(int) + 15 * touch_b.astype(int) + trig_b
          + 10 * ((d.rsi >= 42) & (d.rsi <= 65)).astype(int) + 10 * adx_ok.astype(int))
    ss = (25 * dn.astype(int) + 20 * (d.htf == -1).astype(int) + 15 * touch_s.astype(int) + trig_s
          + 10 * ((d.rsi >= 35) & (d.rsi <= 58)).astype(int) + 10 * adx_ok.astype(int))
    m = cfg["min_score"]
    d["sig"] = np.where(buy & (sb >= m), 1, np.where(sell & (ss >= m), -1, 0))
    d["score"] = np.where(d.sig == 1, sb, np.where(d.sig == -1, ss, 0))
    d["trig"] = np.where(d.sig == 1, name_b, np.where(d.sig == -1, name_s, ""))
    d["sup"] = lo.rolling(30, min_periods=5).min()
    d["res"] = hi.rolling(30, min_periods=5).max()
    d["volr"] = (d["volume"] / d["volume"].rolling(20, min_periods=5).mean()) if "volume" in d.columns else np.nan
    return d
