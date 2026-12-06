# Tuning report (walk-forward)

Win% is for pooled trades of all pairs. Break-even at 85% payout is about 54.1%.

## M2
- pairs pooled: 22
- default: train [1665, 47.6], val [689, 51.5], test [543, 45.5]  ([trades, win%])
- chosen (on train+val): {'min_adx': 30, 'min_score': 95, 'pb_tol': 0.2, 'max_dist': 1.0, 'rsi_hard': False}
- chosen: train [157, 52.2], val [79, 54.4], **test [53, 37.7]**
- applied by the bot: no (did not beat the default on the untouched test block)

## M5
- pairs pooled: 22
- default: train [2078, 50.4], val [670, 53.1], test [730, 53.7]  ([trades, win%])
- chosen (on train+val): {'min_adx': 22, 'min_score': 95, 'pb_tol': 0.2, 'max_dist': 99, 'rsi_hard': False}
- chosen: train [854, 52.0], val [294, 51.4], **test [300, 52.3]**
- applied by the bot: no (did not beat the default on the untouched test block)

## M15
- pairs pooled: 22
- default: train [1825, 49.6], val [735, 50.2], test [659, 46.0]  ([trades, win%])
- no setting had enough trades and a stable win rate; defaults kept
