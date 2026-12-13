# Tuning report (walk-forward)

Win% is for pooled trades of all pairs. Break-even at 85% payout is about 54.1%.

## M2
- pairs pooled: 22
- default: train [1693, 46.4], val [586, 52.9], test [597, 46.2]  ([trades, win%])
- no setting had enough trades and a stable win rate; defaults kept

## M5
- pairs pooled: 22
- default: train [2059, 52.1], val [676, 53.3], test [729, 49.0]  ([trades, win%])
- chosen (on train+val): {'min_adx': 30, 'min_score': 80, 'pb_tol': 0.2, 'max_dist': 99, 'rsi_hard': True}
- chosen: train [750, 52.5], val [248, 63.7], **test [231, 47.6]**
- applied by the bot: no (did not beat the default on the untouched test block)

## M15
- pairs pooled: 22
- default: train [1903, 50.6], val [656, 44.8], test [645, 48.7]  ([trades, win%])
- no setting had enough trades and a stable win rate; defaults kept
