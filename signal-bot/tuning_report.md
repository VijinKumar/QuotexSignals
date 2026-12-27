# Tuning report (walk-forward)

Win% is for pooled trades of all pairs. Break-even at 85% payout is about 54.1%.

## M2
- pairs pooled: 22
- default: train [1936, 49.7], val [582, 45.7], test [593, 46.5]  ([trades, win%])
- chosen (on train+val): {'min_adx': 18, 'min_score': 80, 'pb_tol': 0.3, 'max_dist': 1.0, 'rsi_hard': True}
- chosen: train [1410, 52.0], val [437, 47.6], **test [471, 45.2]**
- applied by the bot: no (did not beat the default on the untouched test block)

## M5
- pairs pooled: 22
- default: train [2067, 51.4], val [738, 49.9], test [707, 49.4]  ([trades, win%])
- chosen (on train+val): {'min_adx': 30, 'min_score': 95, 'pb_tol': 0.2, 'max_dist': 1.5, 'rsi_hard': False}
- chosen: train [307, 56.0], val [124, 64.5], **test [119, 48.7]**
- applied by the bot: no (did not beat the default on the untouched test block)

## M15
- pairs pooled: 22
- default: train [1949, 49.5], val [608, 49.0], test [770, 49.2]  ([trades, win%])
- no setting had enough trades and a stable win rate; defaults kept
